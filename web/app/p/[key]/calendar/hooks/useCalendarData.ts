"use client";

// YPJ-410(spec 0295 §2.2):日历数据源 = 甘特同源(只读计划条)。
// YPJ-412(spec 0298 §2.1):范围并集(board 与 scope=group 两类请求,前端按 itemId 去重并集);
// 并行拉 project(statuses)、groups?type=sprint(范围选项)、members(负责人选项)。
// 全量行(含父行)保留在 hook 内:未排期判定(叶/借锚)需要父链(spec 0298 §2.2);输出叶行渲染。
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api } from "@/lib/api";
import { activeTierMap } from "../../gantt/statusTint";
import type {
  GanttRow,
  MilestoneMarker,
  ReleaseMarker,
} from "../../gantt/types";
import type { CalendarRow } from "../utils/monthGrid";
import { unscheduledOf, dueOnlyOf } from "../utils/filters";
import { buildDayMarkers, type DayMarker } from "../utils/markers";
import type { CalendarProj } from "../utils/weekGrid";
import { listSprints } from "@/lib/sprints";
import type { EstimateScale } from "@/lib/estimate";

export type ScopeSel = {
  /** 看板(缺省选项) */
  board: boolean;
  /** 选中 sprint 组 id(OR 并集,后端 groupMemberItemObjectIds 天然多组) */
  sprintIds: string[];
};

export type CalendarData = {
  /** 叶行(渲染网格用) */
  rows: CalendarRow[] | null;
  /** 未排期抽屉内容(SRS §3.9,全量口径,不受筛选影响) */
  unscheduled: CalendarRow[];
  /** due-only 历史坏数据(SRS §12-D1,YPJ-517):抽屉尾部,不可拖、不计入 N */
  dueOnly: CalendarRow[];
  /** ACTIVE 状态名→浓淡档序号(spec 0165,同甘特 tiers) */
  tiers: { map: Map<string, number>; count: number };
  /** workflow 状态名选项 */
  statuses: { name: string; statusType: string; position: number }[];
  /** 范围选项:sprint 组 */
  sprintOpts: { groupId: string; name: string }[];
  /** YPJ-413(spec 0303):sprint 全字段(带底色用 start/end) */
  sprints: {
    sprintId: string;
    name: string;
    startDate: string | null;
    endDate: string | null;
  }[];
  /** YPJ-413(spec 0303):按日归一的 milestone/release 旗标(不受筛选,项目级时点) */
  markers: Map<string, DayMarker[]>;
  /** 负责人选项 */
  assigneeOpts: { memberId: string; displayName: string }[];
  /** 项目设置(周起始日/工作制,YPJ-411 周视图消费;506/508 已交付契约) */
  proj: CalendarProj | null;
  /** YPJ-518(spec 0302 §2.2):无预估弹窗的档位与必填(同 /api/projects/{key} 契约) */
  estScales: EstimateScale[];
  estRequired: boolean;
  loading: boolean;
  error: string | null;
  reload: () => void;
  /** YPJ-516(spec 0302 §2.2):拖拽乐观更新,就地改 allRows(叶/父同源派生,抽屉 N/网格随之) */
  mutateRowLocal: (
    itemId: string,
    dates: { startDate?: string; dueDate?: string },
  ) => void;
};

const toRow = (r: GanttRow): CalendarRow => ({
  itemId: r.itemId,
  parentItemId: r.parentItemId,
  number: r.number,
  title: r.title,
  startDate: r.startDate,
  dueDate: r.dueDate,
  statusName: r.statusName,
  statusType: r.statusType,
  assigneeName: r.assigneeName,
  anchorDate: r.anchorDate,
  actualStart: r.actualStart,
  actualEnd: r.actualEnd,
  overdue: r.overdue, // YPJ-413(spec 0303):后端已算(now>due 且非 FINAL)
  estimateValue: r.estimateValue ?? null,
  estimateUnit: r.estimateUnit ?? null,
});

/** 叶行(无任何子条目的 item);全量行保留供未排期判定 */
const leafRows = (all: CalendarRow[]): CalendarRow[] => {
  const parents = new Set(
    all.map((r) => r.parentItemId).filter((p): p is string => !!p),
  );
  return all.filter((r) => !parents.has(r.itemId));
};

export default function useCalendarData(
  key: string,
  scope: ScopeSel,
): CalendarData {
  const [allRows, setAllRows] = useState<CalendarRow[] | null>(null);
  const [statuses, setStatuses] = useState<
    { name: string; statusType: string; position: number }[]
  >([]);
  const [sprintOpts, setSprintOpts] = useState<
    { groupId: string; name: string }[]
  >([]);
  // YPJ-413(spec 0303):sprint 全字段(带底色)+ milestone/release 旗标
  const [sprints, setSprints] = useState<
    {
      sprintId: string;
      name: string;
      startDate: string | null;
      endDate: string | null;
    }[]
  >([]);
  const [ms, setMs] = useState<MilestoneMarker[]>([]);
  const [rel, setRel] = useState<ReleaseMarker[]>([]);
  const [assigneeOpts, setAssigneeOpts] = useState<
    { memberId: string; displayName: string }[]
  >([]);
  const [proj, setProj] = useState<CalendarProj | null>(null);
  const [estScales, setEstScales] = useState<EstimateScale[]>([]);
  const [estRequired, setEstRequired] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const seqRef = useRef(0);

  // 范围摘要:变化才重拉(选项类数据随主请求同批,无独立 effect)
  const scopeKey = `${scope.board}|${scope.sprintIds.join(",")}`;

  const load = useCallback(async () => {
    const seq = ++seqRef.current;
    setError(null);
    try {
      // 范围并集(spec 0298 §3 真值表 R1–R5):勾了哪类就发哪类请求,前端去重并集
      const jobs: Promise<GanttRow[]>[] = [];
      if (scope.board) {
        jobs.push(
          api<{ rows: GanttRow[] }>(`/api/projects/${key}/gantt`).then(
            (d) => d.rows,
          ),
        );
      }
      if (scope.sprintIds.length > 0) {
        jobs.push(
          api<{ rows: GanttRow[] }>(
            `/api/projects/${key}/gantt?scope=group&scopeIds=${scope.sprintIds.join(",")}`,
          ).then((d) => d.rows),
        );
      }
      const [ganttLists, proj, sprintsRaw, members, msRaw, relRaw] =
        await Promise.all([
          Promise.all(jobs),
          api<{
            statuses: {
              name: string;
              statusType: string;
              position: number;
            }[];
            weekStartDay: number;
            workMode: string;
            estimateScales?: EstimateScale[];
            estimateRequired?: boolean;
            workdayStart: string;
            workdayEnd: string;
            workdayBreakStart: string | null;
            workdayBreakEnd: string | null;
          }>(`/api/projects/${key}`),
          // 选项类失败不阻塞主数据(选择器留空,静默)
          // YPJ-413:listSprints 全字段(start/end 供带底色;选项映射保持 FilterBar 契约)
          listSprints(key)
            .then((all) =>
              all.map((s) => ({
                sprintId: s.sprintId,
                name: s.name,
                startDate: s.startDate,
                endDate: s.endDate,
              })),
            )
            .catch(() => []),
          api<{ memberId: string; displayName: string }[]>(
            `/api/projects/${key}/members`,
          ).catch(() => []),
          // YPJ-413:旗标数据(甘特同款端点);失败静默(纯展示层,不挡主数据)
          api<MilestoneMarker[]>(`/api/projects/${key}/milestones`).catch(
            () => [],
          ),
          api<ReleaseMarker[]>(`/api/projects/${key}/releases`).catch(() => []),
        ]);
      if (seq !== seqRef.current) return; // 后发响应优先
      const seen = new Set<string>();
      const merged: GanttRow[] = [];
      for (const list of ganttLists) {
        for (const r of list) {
          if (!seen.has(r.itemId)) {
            seen.add(r.itemId);
            merged.push(r);
          }
        }
      }
      setAllRows(merged.map(toRow));
      setStatuses(proj.statuses ?? []);
      setProj({
        weekStartDay: proj.weekStartDay,
        workMode: proj.workMode,
        workdayStart: proj.workdayStart,
        workdayEnd: proj.workdayEnd,
        workdayBreakStart: proj.workdayBreakStart ?? null,
        workdayBreakEnd: proj.workdayBreakEnd ?? null,
      });
      setEstScales(proj.estimateScales ?? []);
      setEstRequired(proj.estimateRequired ?? false);
      setSprints(Array.isArray(sprintsRaw) ? sprintsRaw : []);
      setSprintOpts(
        (Array.isArray(sprintsRaw) ? sprintsRaw : []).map((s) => ({
          groupId: s.sprintId,
          name: s.name,
        })),
      );
      setMs(Array.isArray(msRaw) ? msRaw : []);
      setRel(Array.isArray(relRaw) ? relRaw : []);
      setAssigneeOpts(members);
    } catch {
      if (seq !== seqRef.current) return;
      setAllRows(null); // 失败不得伪装成「本月无任务」(spec 0295 §0)
      setProj(null);
      setError("load");
    }
    // scopeKey 是 scope 的字符串摘要,代表 scope 参与 deps
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, scopeKey]);

  useEffect(() => {
    setAllRows(null);
    load().catch(() => {});
  }, [load]);

  const tiers = useMemo(() => {
    const act = statuses.filter((s) => s.statusType === "ACTIVE");
    return { map: activeTierMap(act), count: act.length };
  }, [statuses]);

  const rows = useMemo(() => (allRows ? leafRows(allRows) : null), [allRows]);
  const unscheduled = useMemo(
    () => (allRows ? unscheduledOf(allRows) : []),
    [allRows],
  );
  // YPJ-413:旗标归一(ms/rel 变化才重算;纯前端,项目级,不随筛选)
  const markers = useMemo(() => buildDayMarkers(ms, rel), [ms, rel]);
  // YPJ-517:due-only 历史坏数据入抽屉尾部
  const dueOnly = useMemo(() => (allRows ? dueOnlyOf(allRows) : []), [allRows]);

  return {
    rows,
    unscheduled,
    dueOnly,
    tiers,
    statuses,
    sprintOpts,
    sprints,
    markers,
    assigneeOpts,
    proj,
    estScales,
    estRequired,
    loading: rows === null && error === null,
    error,
    reload: load,
    mutateRowLocal: (itemId, dates) =>
      setAllRows((all) =>
        all
          ? all.map((r) => (r.itemId === itemId ? { ...r, ...dates } : r))
          : all,
      ),
  };
}
