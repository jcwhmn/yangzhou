import { parseLocal } from "@/lib/dates";
import { DAY, type GanttRow } from "../types";

/** YPJ-210(spec 0412):基线灰框几何;非叶行/开关关/任一端空 → null。口径同计划条(due 仅日期补 DAY)。 */
export function baselineGeometry(
  r: GanttRow,
  showBaseline: boolean,
  drawOwn: boolean,
  xOfT: (t: number) => number,
): { left: number; width: number } | null {
  if (
    !showBaseline ||
    !drawOwn ||
    r.baselineStartDate === null ||
    r.baselineDueDate === null
  ) {
    return null;
  }
  const left = xOfT(+parseLocal(r.baselineStartDate));
  const end =
    +parseLocal(r.baselineDueDate) +
    (/^\d{4}-\d{2}-\d{2}$/.test(r.baselineDueDate) ? DAY : 0);
  return { left, width: Math.max(xOfT(end) - left, 3) };
}
