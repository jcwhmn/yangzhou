import type { GanttRow } from "../types";
import { planSpanOf } from "./timeCalculations";

/** YPJ-213(spec 0414):甘特「按负责人分组」纯函数(会话态,不持久化)。 */
export type AssigneeLane = {
  assignee: string | null;
  rows: GanttRow[];
  /** 该组重叠时段(毫秒时间戳,升序);页面按渲染同口径算入 */
  overloads?: [number, number][];
};
/** 按 assigneeName 分组:组内保持输入行序;有名字按 localeCompare 升序;null/"" 归未指派置尾;空组不产出。 */
export function groupRowsByAssignee(rows: GanttRow[]): AssigneeLane[] {
  const byName = new Map<string, GanttRow[]>();
  const unassigned: GanttRow[] = [];
  for (const r of rows) {
    if (r.assigneeName === null || r.assigneeName === "") {
      unassigned.push(r);
      continue;
    }
    const list = byName.get(r.assigneeName);
    if (list) list.push(r);
    else byName.set(r.assigneeName, [r]);
  }
  const lanes: AssigneeLane[] = [...byName.keys()]
    .sort((a, b) => a.localeCompare(b))
    .map((assignee) => ({ assignee, rows: byName.get(assignee)! }));
  if (unassigned.length > 0) lanes.push({ assignee: null, rows: unassigned });
  return lanes;
}

/** sweep-line:同组计划条重叠时段(覆盖数 ≥2 的最大连续段;正长度区间;端点相接不算重叠;结果按起点升序)。
 * YPJ-213(spec 0414 D3)。 */
export function overloadIntervals(
  spans: [number, number][],
): [number, number][] {
  const pts: [number, number, number][] = []; // [t, +1 起点/-1 终点, 序]
  for (const [s, e] of spans) {
    if (e <= s) continue; // 零/负长度不参与
    pts.push([s, 1, 0], [e, -1, 0]);
  }
  // 同时刻先终点后起点(端点相接不重叠);同类按时间
  pts.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  const raw: [number, number][] = [];
  let cov = 0;
  let open: number | null = null;
  for (const [t, d] of pts) {
    const prev = cov;
    cov += d;
    if (prev < 2 && cov >= 2) open = t;
    else if (prev >= 2 && cov < 2 && open !== null) {
      raw.push([open, t]);
      open = null;
    }
  }
  // 叠靠/包含段合并为最大连续区间(三区间首尾相接 → 一段)
  const merged: [number, number][] = [];
  for (const [s, e] of raw) {
    const last = merged[merged.length - 1];
    if (last && s <= last[1]) last[1] = Math.max(last[1], e);
    else merged.push([s, e]);
  }
  return merged;
}

/** 页面层:对单组成员算超载时段(仅未完成叶行的计划条;渲染同口径 planSpanOf)。 */
export function laneOverloads(
  rows: GanttRow[],
  hasKid: (r: GanttRow) => boolean,
  ctx: Parameters<typeof planSpanOf>[1],
): [number, number][] {
  const spans = rows
    .filter((r) => !hasKid(r))
    .map((r) => planSpanOf(r, ctx))
    .filter(
      (s): s is NonNullable<typeof s> =>
        s !== null && s.isBar && s.endT > s.startT,
    )
    .map((s) => [s.startT, s.endT] as [number, number]);
  return overloadIntervals(spans);
}
