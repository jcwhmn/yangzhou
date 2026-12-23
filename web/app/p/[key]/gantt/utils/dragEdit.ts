import { DAY, type GanttRow } from "../types";
import { parseLocal } from "@/lib/dates";

/** YPJ-209(spec 0404):拖拽编辑纯函数——可拖性/日对齐/平移/拉伸,零 DOM,可单测。 */

export type DragEdge = "body" | "start" | "due";

/** 可拖性真值表(spec 0404 §3):叶、非 FINAL、start+due 双有才可拖。 */
export function canDrag(r: GanttRow, hasKid: boolean): boolean {
  return (
    !hasKid &&
    r.statusType !== "FINAL" &&
    r.startDate !== null &&
    r.dueDate !== null
  );
}

/** 像素位移 → 整数天(日对齐;四舍五入。skipWk 压缩模式下按平均日宽,手感误差可接受)。 */
export function offsetDays(dxPx: number, dayPx: number): number {
  if (!(dayPx > 0)) return 0;
  return Math.round(dxPx / dayPx);
}

function addDays(iso: string, days: number): string {
  const d = parseLocal(iso);
  d.setDate(d.getDate() + days);
  const p = (n: number) => String(n).padStart(2, "0");
  const date = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
  // datetime 原点保留时分(仅改日期会静默把 09:00 变 00:00,条位偏移 ≠ 拖拽量)
  return /^\d{4}-\d{2}-\d{2}$/.test(iso)
    ? date
    : `${date}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

/** 平移:start/due 同移(Estimate 不变,不发 estimate 字段)。 */
export function shiftDates(
  r: GanttRow,
  days: number,
): { startDate: string; dueDate: string } | null {
  if (r.startDate === null || r.dueDate === null) return null;
  return {
    startDate: addDays(r.startDate, days),
    dueDate: addDays(r.dueDate, days),
  };
}

/** 拉伸单端:start 钳 ≤ due,due 钳 ≥ start(同日合法,不越界抖动)。
 *  start 端必须**同时显式带 due 原值**:后端「start 显式 + due 未携带」会按 Estimate 重铺 due(果随因),
 *  那样拖左端会连带改 due,违背 spec 0404 §4「仅 start 改」。双显式 = 排期窗口,不触任何互算。 */
export function stretchDates(
  r: GanttRow,
  edge: "start" | "due",
  days: number,
): { startDate?: string; dueDate?: string } | null {
  if (r.startDate === null || r.dueDate === null) return null;
  if (edge === "start") {
    const next = addDays(r.startDate, days);
    return {
      startDate: next > r.dueDate ? r.dueDate : next,
      dueDate: r.dueDate,
    };
  }
  const next = addDays(r.dueDate, days);
  return { dueDate: next < r.startDate ? r.startDate : next };
}

/** 拖拽期间的乐观几何:按天偏移放大回像素(条身平移两端同移;拉伸只移一端)。 */
export function previewOffsets(
  edge: DragEdge,
  days: number,
  dayPx: number,
): { left: number; width: number } {
  const dx = days * dayPx;
  if (edge === "body") return { left: dx, width: 0 };
  if (edge === "start") return { left: dx, width: -dx };
  return { left: 0, width: dx };
}

/** 拖拽落点日期文案(浮显):平移 → start ~ due;拉伸 → 只显改动的端。 */
export function previewLabel(
  r: GanttRow,
  edge: DragEdge,
  days: number,
): string | null {
  if (edge === "body") {
    const s = shiftDates(r, days);
    return s ? `${s.startDate} ~ ${s.dueDate}` : null;
  }
  const s = stretchDates(r, edge, days);
  if (!s) return null;
  return edge === "start" ? `start ${s.startDate}` : `due ${s.dueDate}`;
}
