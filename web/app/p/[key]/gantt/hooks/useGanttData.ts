"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api } from "@/lib/api";
import {
  type GanttDependency,
  type GanttRow,
  type MilestoneMarker,
  type ReleaseMarker,
} from "../types";
import { hmToMin } from "../utils/timeCalculations";
import { activeTierMap } from "../statusTint";

/** 甘特数据获取与借锚(YPJ-249 自 page.tsx 原样搬出,零语义变化)。
 * as-built 偏差(spec 0153 §状态拍板):rows/wd/二级选项的 useState 随 fetch 收进 hook(load/序号守卫/两个 effect 是其专属机制),入口经返回值持有;scope 状态仍留入口。 */
export function useGanttData(key: string, scope: string, scopeIds: string[]) {
  const [rows, setRows] = useState<GanttRow[] | null>(null);
  // YPJ-260(spec 0408):FS 依赖边(后端已按 scope 过滤;行过滤/折叠后缺端点由渲染层跳过)
  const [dependencies, setDependencies] = useState<GanttDependency[]>([]);
  // YPJ-211(spec 0415):关键路径 itemId(首→末;后端已按 scope 算好)
  const [criticalPath, setCriticalPath] = useState<string[]>([]);
  const [wd, setWd] = useState<[number, number, boolean] | null>(null); // 五:工作日历窗(分钟;默认 09:00-18:00)+ 工作制跳周末(YPJ-226 spec 0163)
  const [pullDefault, setPullDefault] = useState<{
    estV: number;
    estU: string;
    offMin: number;
  } | null>(null); // YPJ-216:甘特缺省画图输入
  const loadSeqRef = useRef(0); // 响应序号守卫:切范围后慢响应晚到不覆盖新状态
  // spec 0165 SRS §3.2:ACTIVE 状态名→浓淡档序号(0..n-1,n=ACTIVE 状态数)
  const [tiers, setTiers] = useState<{
    map: Map<string, number>;
    count: number;
  }>({ map: new Map(), count: 0 });
  /** YPJ-266(spec 0409):甘特「已完成组」默认收起(项目级;null = 项目设置尚未到达) */
  const [collapseCompleted, setCollapseCompleted] = useState<boolean | null>(
    null,
  );

  // 范围二级选项(group/milestone/release;列表 API 均返回裸数组)。ms/rel 取全 DTO(YPJ-221 竖线旗标复用同一响应)
  const [groupOpts, setGroupOpts] = useState<
    { groupId: string; name: string }[]
  >([]);
  const [msOpts, setMsOpts] = useState<MilestoneMarker[]>([]);
  const [relOpts, setRelOpts] = useState<ReleaseMarker[]>([]);

  const load = useCallback(async () => {
    // 未选完不发请求:group 空多选 / milestone、release 未选中 → 直接空态
    if (
      scope === "group"
        ? scopeIds.length === 0
        : (scope === "milestone" || scope === "release") &&
          scopeIds.length !== 1
    ) {
      setRows([]);
      return;
    }
    const qs = new URLSearchParams();
    if (scope !== "board") qs.set("scope", scope);
    if (scopeIds.length > 0) qs.set("scopeIds", scopeIds.join(","));
    const seq = ++loadSeqRef.current;
    const q = qs.toString();
    const [data, proj] = await Promise.all([
      api<{
        rows: GanttRow[];
        dependencies?: GanttDependency[];
        criticalPathItemIds?: string[];
      }>(`/api/projects/${key}/gantt${q ? `?${q}` : ""}`),
      api<{
        workdayStart: string;
        workdayEnd: string;
        workMode: string;
        estimateScales: { key: string; value: number; unit: string }[];
        defaultEstimateValue: string | null;
        defaultEstimateUnit: string | null;
        defaultStartOffsetMinutes: number | null;
        /** spec 0165:底色浓淡档输入(响应已含,零后端改动) */
        statuses: { name: string; statusType: string; position: number }[];
        /** YPJ-266(spec 0409):已完成组默认收起(缺字段按展开) */
        ganttCollapseCompleted?: boolean;
      }>(`/api/projects/${key}`),
    ]);
    if (seq !== loadSeqRef.current) return; // 已有更新的范围请求,丢弃过期响应
    setRows(data.rows);
    setDependencies(data.dependencies ?? []);
    setCriticalPath(data.criticalPathItemIds ?? []);
    // YPJ-216(SRS 4.4):缺省预估 = 项目设置 → 刻度「m」档 → 内置默认 5day;偏移缺省 0
    const scales = proj.estimateScales ?? [];
    const m = scales.find((s) => s.key === "m");
    const estV = Number(proj.defaultEstimateValue ?? m?.value ?? 5);
    const estU = proj.defaultEstimateUnit ?? m?.unit ?? "day";
    setPullDefault({
      estV,
      estU,
      offMin: proj.defaultStartOffsetMinutes ?? 0,
    });
    setWd([
      hmToMin(proj.workdayStart),
      hmToMin(proj.workdayEnd),
      proj.workMode === "work",
    ]);
    const act = (proj.statuses ?? []).filter((s) => s.statusType === "ACTIVE");
    setTiers({ map: activeTierMap(act), count: act.length });
    setCollapseCompleted(proj.ganttCollapseCompleted ?? false);
  }, [key, scope, scopeIds]);

  useEffect(() => {
    load().catch(() => setRows([]));
  }, [load]);

  // 二级选项一次拉取(失败静默:选择器留空,不阻塞甘特)
  useEffect(() => {
    api<{ groupId: string; name: string }[]>(`/api/projects/${key}/groups`)
      .then(setGroupOpts)
      .catch(() => {});
    api<MilestoneMarker[]>(`/api/projects/${key}/milestones`)
      .then(setMsOpts)
      .catch(() => {});
    api<ReleaseMarker[]>(`/api/projects/${key}/releases`)
      .then(setRelOpts)
      .catch(() => {});
  }, [key]);

  // YPJ-244(spec 0151 五):group 开始锚=父链上溯最近祖先 startDate(全链无=null)
  const rowById = useMemo(
    () => new Map((rows ?? []).map((r) => [r.itemId, r] as const)),
    [rows],
  );
  const groupStartOf = useCallback(
    (r: GanttRow): string | null => {
      let p = r.parentItemId;
      while (p) {
        const parent = rowById.get(p);
        if (!parent) break;
        if (parent.startDate) return parent.startDate;
        p = parent.parentItemId;
      }
      return null;
    },
    [rowById],
  );

  // YPJ-323(spec 0406):借锚的**时刻**改用页面加载时刻(now),不再用父链 startDate。
  // 存在性仍是 groupStartOf 的判据(全链无父锚 → null → §5.4 未排期组不变)。
  // spec 0406 §6 D2:now 取页面加载一次,滚动/缩放不产生锚跳变。
  const [loadedAt] = useState(() => new Date().toISOString());
  const borrowAnchorOf = useCallback(
    (r: GanttRow): string | null => (groupStartOf(r) ? loadedAt : null),
    [groupStartOf, loadedAt],
  );

  return {
    rows,
    wd,
    pullDefault,
    groupOpts,
    msOpts,
    relOpts,
    groupStartOf,
    borrowAnchorOf,
    dependencies,
    criticalPath,
    tiers,
    /** YPJ-209:拖拽松手成功后重取(§5 零新增 API,PATCH 后走原加载路径) */
    reload: load,
    /** YPJ-266(spec 0409):甘特已完成组默认收起(项目级) */
    collapseCompleted,
  };
}
