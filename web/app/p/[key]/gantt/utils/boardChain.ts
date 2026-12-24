import { type GanttRow } from "../types";
import { parseLocal } from "@/lib/dates";
import { dueFromJs, estimateHoursOf } from "./timeCalculations";

/** YPJ-324(spec 0411):「按看板顺序串联」纯函数——看板序排序 + 计划结束 + 虚拟依赖锚。
 * 只在渲染层生效:不写 item 依赖边,不改任何 item 数据。 */

/** 看板序:列序(状态 position)升序 → 列内 boardOrder 升序(未排过沉底)→ 编号兜底。
 *  boardOrder 是**列内稀疏值**,跨列不可比,所以必须带列序复合。 */
export function boardChainOrder(rows: GanttRow[]): GanttRow[] {
  return [...rows].sort(
    (a, b) =>
      a.statusPosition - b.statusPosition ||
      (a.boardOrder ?? Number.MAX_SAFE_INTEGER) -
        (b.boardOrder ?? Number.MAX_SAFE_INTEGER) ||
      a.number.localeCompare(b.number),
  );
}

const isoLocal = (t: number): string => {
  const d = new Date(t);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
};

/** 计划结束:due 优先 → 否则 start + Estimate 工作制铺算 → 否则 start 本身 → 都没有 = null。 */
export function planEndOf(
  r: GanttRow,
  wd: [number, number, boolean] | null,
): string | null {
  if (r.dueDate !== null) return r.dueDate;
  if (r.startDate === null) return null;
  const ws = wd?.[0] ?? 0;
  const we = wd?.[1] ?? 1440;
  const estH = estimateHoursOf(r.estimateValue, r.estimateUnit, ws, we);
  if (estH === null || estH <= 0) return r.startDate;
  return isoLocal(
    dueFromJs(+parseLocal(r.startDate), estH, ws, we, wd?.[2] ?? false),
  );
}

/** 线性虚拟链:按看板序,当前行锚 = 前一行的计划结束。
 *  无计划结束的行不推进链(下一个仍接在上一个有效结束之后)。 */
export function virtualAnchors(
  rows: GanttRow[],
  wd: [number, number, boolean] | null,
): Map<string, string> {
  const out = new Map<string, string>();
  let prevEnd: string | null = null;
  for (const r of boardChainOrder(rows)) {
    if (prevEnd !== null) out.set(r.itemId, prevEnd);
    const end = planEndOf(r, wd);
    if (end !== null) prevEnd = end;
  }
  return out;
}

/** 注入:虚拟锚**只补 anchorDate 为 null 的行**(spec 0411 D1 甲:显式依赖优先)。
 *  显式 start 仍压过锚(SRS §6.2 `锚 = startDate ?? 依赖锚`),渲染层不需要额外判断。 */
export function withChainAnchors(
  rows: GanttRow[],
  wd: [number, number, boolean] | null,
): GanttRow[] {
  const anchors = virtualAnchors(rows, wd);
  return rows.map((r) => {
    if (r.anchorDate !== null) return r;
    const v = anchors.get(r.itemId);
    return v === undefined ? r : { ...r, anchorDate: v };
  });
}
