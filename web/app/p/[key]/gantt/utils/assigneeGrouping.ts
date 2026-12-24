import type { GanttRow } from "../types";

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
