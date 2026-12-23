import type { GanttDependency } from "../types";

/** 行内条/点的水平端点与其行中心 y(spec 0408 §6 D2:坐标推算,不做 DOM 上报)。 */
export type RowEnd = { left: number; right: number; y: number };

export type DepArrow = {
  key: string;
  /** 折线 path(net: M/L) */
  path: string;
  /** 箭头三角形 polygon points */
  head: string;
};

/** 端点留白(条端 → 线端的视觉间隙,吸收推算偏差;spec 0408 §6 D2) */
export const DEP_GAP = 8;
const HEAD = 5;

/** FS 箭头几何(spec 0408 §4 真值表 1/2/3/5/6)。
 *  两端缺一 → 不画(过滤/折叠/未排期);自环 → 不画(数据异常防御)。
 *  目标在右 → L 形;目标在左(回折)→ S 形。纯函数,可直测。 */
export function buildArrows(
  deps: GanttDependency[],
  ends: Record<string, RowEnd | undefined>,
): DepArrow[] {
  const out: DepArrow[] = [];
  for (const d of deps) {
    if (d.fromItemId === d.toItemId) continue; // 自环
    const a = ends[d.fromItemId];
    const b = ends[d.toItemId];
    if (!a || !b) continue; // 端点缺失(被过滤/折叠/无可见条)
    const x1 = a.right;
    const x2 = b.left;
    const y1 = a.y;
    const y2 = b.y;
    const path =
      x2 >= x1 + DEP_GAP
        ? // 顺向:横 → 竖 → 横
          `M ${x1} ${y1} L ${x2 - DEP_GAP} ${y1} L ${x2 - DEP_GAP} ${y2} L ${x2} ${y2}`
        : // 回折:右出 → 竖 → 左回 → 竖入
          `M ${x1} ${y1} L ${x1 + DEP_GAP} ${y1} L ${x1 + DEP_GAP} ${(y1 + y2) / 2} L ${x2 - DEP_GAP} ${(y1 + y2) / 2} L ${x2 - DEP_GAP} ${y2} L ${x2} ${y2}`;
    const head = `${x2},${y2} ${x2 - HEAD},${y2 - HEAD + 1} ${x2 - HEAD},${y2 + HEAD - 1}`;
    out.push({ key: `${d.fromItemId}->${d.toItemId}`, path, head });
  }
  return out;
}
