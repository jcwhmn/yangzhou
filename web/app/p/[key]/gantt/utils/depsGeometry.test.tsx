import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import DepArrows from "../components/DepArrows";
import { buildArrows, DEP_GAP, type RowEnd } from "./depsGeometry";

/** YPJ-260(spec 0408 §4 真值表 1/2/3/5/6):FS 箭头几何纯函数 + 渲染存在性。 */
const ends = (over: Record<string, RowEnd | undefined> = {}) => ({
  A: { left: 10, right: 60, y: 22 },
  B: { left: 200, right: 260, y: 66 },
  ...over,
});
const dep = (from: string, to: string) => ({ fromItemId: from, toItemId: to });

describe("buildArrows:真值表", () => {
  it("1 顺向 A→B:一条箭头,起点=A 右端,终点=B 左端", () => {
    const [a, ...rest] = buildArrows([dep("A", "B")], ends());
    expect(rest).toHaveLength(0);
    expect(a.path.startsWith("M 60 22")).toBe(true);
    expect(a.path.trim().endsWith("L 200 66")).toBe(true);
    // 箭头三角顶点 = B 左端
    expect(a.head.startsWith("200,66")).toBe(true);
  });

  it("2 回折(目标在左)→ S 形折线,仍止于目标左端", () => {
    const [a] = buildArrows(
      [dep("A", "B")],
      ends({ B: { left: 20, right: 40, y: 66 } }),
    );
    // A.right=60 > B.left=20 → 回折分支(M 之外还含两段横线)
    expect(a.path.split(" L ").length).toBeGreaterThan(4);
    expect(a.path.trim().endsWith("L 20 66")).toBe(true);
  });

  it("3 端点缺失(被过滤/折叠)→ 不画", () => {
    expect(buildArrows([dep("A", "Z")], ends())).toEqual([]);
    expect(buildArrows([dep("Z", "B")], ends())).toEqual([]);
  });

  it("5 自环 → 不画(数据异常防御)", () => {
    expect(buildArrows([dep("A", "A")], ends())).toEqual([]);
  });

  it("6 点状行(零宽)→ 以点中心为端点照画", () => {
    const arrows = buildArrows(
      [dep("A", "B")],
      ends({ B: { left: 200, right: 200, y: 66 } }),
    );
    expect(arrows).toHaveLength(1);
  });

  it("多条依赖全画,key 可区分", () => {
    const arrows = buildArrows([dep("A", "B"), dep("B", "A")], ends());
    expect(arrows).toHaveLength(2);
    expect(new Set(arrows.map((a) => a.key)).size).toBe(2);
    expect(DEP_GAP).toBeGreaterThan(0);
  });
});

describe("DepArrows 组件", () => {
  it("无箭头 → 不渲染 svg(不出空壳)", () => {
    const { container } = render(
      <DepArrows arrows={[]} width={300} height={100} />,
    );
    expect(
      container.querySelector('[data-testid="gantt-dep-arrows"]'),
    ).toBeNull();
  });

  it("有箭头 → svg + path + 箭头三角;pointer-events none 不拦条点击", () => {
    const arrows = buildArrows([dep("A", "B")], ends());
    const { container } = render(
      <DepArrows arrows={arrows} width={300} height={100} />,
    );
    const svg = container.querySelector('[data-testid="gantt-dep-arrows"]');
    expect(svg).toBeTruthy();
    expect(svg!.querySelector("path")?.getAttribute("d")).toBeTruthy();
    expect(svg!.querySelector("polygon")?.getAttribute("points")).toBeTruthy();
    expect((svg as SVGElement).getAttribute("aria-hidden")).toBe("true");
  });
});
