// YPJ-411(spec 0299 §2.1):周视图纯函数——周列、纵轴行模型、条占位(向外取整/压缩格/重叠分列)。零 React、零 IO。
// 日期一律本地墙钟解释(同 monthGrid):startDate 形如 "2026-12-15T09:00",时区错位会把条挪一天。
// 语义真相源 = Calendar SRS §5.3/§5.4;break 行顶替被其完整覆盖的整点行(spec 0299 §1 断言)。

import { hmToMin } from "../../gantt/utils/timeCalculations";
import { dayKey, dayStart, type CalendarRow } from "./monthGrid";

export type CalendarProj = {
  weekStartDay: number;
  workMode: string;
  workdayStart: string;
  workdayEnd: string;
  workdayBreakStart: string | null;
  workdayBreakEnd: string | null;
};

export type WeekRowKind = "outside-start" | "hour" | "break" | "outside-end";

/** 纵轴一行:压缩行代表其原分钟区间(时刻线行内比例仍可用);hour 行 hour = 起点整点 */
export type WeekRow = {
  kind: WeekRowKind;
  hour: number | null;
  fromMin: number;
  toMin: number;
};

/** 一条 item 在某列上的落位:占行区间 [rowFrom, rowTo),lane = 簇内车道(重叠并排等宽) */
export type WeekSeg = {
  row: CalendarRow;
  rowFrom: number;
  rowTo: number;
  lane: number;
  lanes: number;
};

const DAY_MS = 24 * 60 * 60 * 1000;

/** 周起始日归一:ISO 1=周一…7=周日;非法(契约 CHECK 已挡,防御)回周一 */
export function normalizeWeekStartDay(n: number | null | undefined): number {
  return n !== null && n !== undefined && n >= 1 && n <= 7 ? n : 1;
}

/** 选中日期所在周的 7 列(横轴,列序按周起始日,SRS §4.3) */
export function buildWeekColumns(anchor: Date, weekStartDay: number): Date[] {
  const wsd = normalizeWeekStartDay(weekStartDay);
  const isoDow = ((anchor.getDay() + 6) % 7) + 1; // 1=周一 … 7=周日
  const offset = isoDow - wsd;
  const first = dayStart(anchor);
  first.setDate(first.getDate() - offset);
  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(first);
    d.setDate(d.getDate() + i);
    return d;
  });
}

function fullDayRows(): WeekRow[] {
  return Array.from({ length: 24 }, (_, h) => ({
    kind: "hour" as const,
    hour: h,
    fromMin: h * 60,
    toMin: (h + 1) * 60,
  }));
}

/**
 * 纵轴行模型(SRS §5.4):窗外前/后与 break 各压缩为一个小格;行数 = 窗内整点数 + 压缩格数。
 * break 完整覆盖 [h,h+1) 的整点行由 break 行顶替;非整点对齐时整点行保留、break 行按时间序插入。
 * 非 work 工作制 / 窗无效(起≥终)→ 整 24 行无压缩(防御,契约层 508 已挡破窗)。
 */
export function buildWeekRows(proj: CalendarProj): WeekRow[] {
  const ws = hmToMin(proj.workdayStart);
  const we = hmToMin(proj.workdayEnd);
  const bs = proj.workdayBreakStart ? hmToMin(proj.workdayBreakStart) : null;
  const be = proj.workdayBreakEnd ? hmToMin(proj.workdayBreakEnd) : null;
  if (proj.workMode !== "work" || (ws <= 0 && we >= 1440) || ws >= we) {
    return fullDayRows();
  }
  const rows: WeekRow[] = [];
  if (ws > 0) {
    rows.push({ kind: "outside-start", hour: null, fromMin: 0, toMin: ws });
  }
  const hasBreak = bs !== null && be !== null && bs >= ws && be <= we;
  const breakStartHour = hasBreak ? Math.floor((bs as number) / 60) : null;
  let breakPlaced = false;
  for (let h = Math.floor(ws / 60); h < Math.ceil(we / 60); h++) {
    if (breakStartHour !== null && h === breakStartHour && !breakPlaced) {
      rows.push({
        kind: "break",
        hour: null,
        fromMin: bs as number,
        toMin: be as number,
      });
      breakPlaced = true;
    }
    if (
      hasBreak &&
      (bs as number) <= h * 60 &&
      (be as number) >= (h + 1) * 60
    ) {
      continue; // 整点被 break 完整覆盖 → 顶替(spec 0299 §1)
    }
    rows.push({ kind: "hour", hour: h, fromMin: h * 60, toMin: (h + 1) * 60 });
  }
  if (we < 1440) {
    rows.push({ kind: "outside-end", hour: null, fromMin: we, toMin: 1440 });
  }
  return rows;
}

/** 分钟 → 行下标(行含该分钟;压缩行按其原区间);越界钳到首/末行 */
function rowIndexOfFloor(rows: WeekRow[], m: number): number {
  const min = Math.max(0, Math.min(1439, Math.floor(m)));
  const idx = rows.findIndex((r) => r.fromMin <= min && min < r.toMin);
  return idx === -1 ? rows.length - 1 : idx; // 行模型恒连续,兜底钳末行
}

/**
 * 周视图条占位(SRS §5.3/§5.4.4):跨日条按日拆段;每段行区间 = [floor(start), ceil(due)),
 * 恰在整点/日界的端点不占下一格;触及窗外/break 的段画进压缩行;重叠簇内等宽并排(SRS §5.3.4)。
 */
export function placeWeekBars(
  rows: CalendarRow[],
  weekRows: WeekRow[],
  columns: Date[],
): Map<string, WeekSeg[]> {
  const out = new Map<string, WeekSeg[]>();
  for (const col of columns) {
    const key = dayKey(col);
    const dayStartMs = dayStart(col).getTime();
    const dayEndMs = dayStartMs + DAY_MS;
    const raw: { row: CalendarRow; rowFrom: number; rowTo: number }[] = [];
    for (const r of rows) {
      const s = r.startDate ? new Date(r.startDate) : null;
      if (!s || Number.isNaN(s.getTime())) continue; // due-only / 无日期不渲染(SRS §5.1)
      const e0 = r.dueDate ? new Date(r.dueDate) : null;
      // start-only / due<start → 单格占位(SRS §3.7,与月视图同口径)
      const e =
        e0 && !Number.isNaN(e0.getTime()) && e0.getTime() > s.getTime()
          ? e0
          : new Date(s.getTime() + 1);
      if (s.getTime() >= dayEndMs || e.getTime() <= dayStartMs) continue;
      const segStart =
        s.getTime() > dayStartMs
          ? Math.round((s.getTime() - dayStartMs) / 60000)
          : 0;
      const segEnd =
        e.getTime() <= dayEndMs
          ? Math.max(
              segStart + 1,
              Math.round((e.getTime() - dayStartMs) / 60000),
            )
          : 1440;
      const rowFrom = rowIndexOfFloor(weekRows, segStart);
      const rowTo = Math.max(
        rowIndexOfFloor(weekRows, segEnd - 1) + 1,
        rowFrom + 1,
      );
      raw.push({ row: r, rowFrom, rowTo });
    }
    // 簇序 = 最早 start,同值按 number(与月视图排序同族,SRS §5.3.4)
    raw.sort(
      (a, b) =>
        (a.row.startDate ?? "").localeCompare(b.row.startDate ?? "") ||
        a.row.number.localeCompare(b.row.number),
    );
    // 簇划分(行区间不相交即断簇)+ 簇内贪心车道,簇车道总数 = 最大并行数
    const segs: WeekSeg[] = [];
    let cluster: { row: CalendarRow; rowFrom: number; rowTo: number }[] = [];
    let clusterMaxTo = -1;
    const flush = () => {
      if (cluster.length === 0) return;
      const laneEnds: number[] = [];
      for (const seg of cluster) {
        let lane = laneEnds.findIndex((end) => seg.rowFrom >= end);
        if (lane === -1) {
          lane = laneEnds.length;
          laneEnds.push(0);
        }
        laneEnds[lane] = seg.rowTo;
        segs.push({ ...seg, lane, lanes: laneEnds.length });
      }
      for (let i = segs.length - cluster.length; i < segs.length; i++) {
        segs[i] = { ...segs[i], lanes: laneEnds.length };
      }
      cluster = [];
      clusterMaxTo = -1;
    };
    for (const seg of raw) {
      if (cluster.length > 0 && seg.rowFrom >= clusterMaxTo) flush();
      cluster.push(seg);
      clusterMaxTo = Math.max(clusterMaxTo, seg.rowTo);
    }
    flush();
    out.set(key, segs);
  }
  return out;
}
