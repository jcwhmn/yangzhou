import { render, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ChartBy } from "./ChartBy";
import { type Item } from "../types";

// spec 0312(YPJ-537):断言 BarChart 的 props(数据/顺序/barLabel),不测 MUI 渲染结果
type BarProps = {
  yAxis: { data: string[] }[];
  series: { data: number[]; barLabel?: string }[];
};
const seen: BarProps[] = [];

vi.mock("@mui/x-charts/BarChart", () => ({
  BarChart: (props: BarProps) => {
    seen.push(props);
    return null;
  },
}));

function makeItem(over: Partial<Item> = {}): Item {
  return {
    itemId: "i1",
    number: "YPJ-1",
    title: "t",
    status: "To Do",
    assignee: null,
    priority: null,
    dueDate: null,
    feasSignal: null,
    ...over,
  };
}

// spec 0340(YPJ-577):BarChart 已改 next/dynamic 懒加载 → 等异步到位再取 props
async function renderChart(view: "byStatus" | "byAssignee", items: Item[]) {
  seen.length = 0;
  render(
    <ChartBy
      view={view}
      items={items}
      statusOrder={["To Do", "In Progress"]}
    />,
  );
  await waitFor(() => expect(seen.length).toBeGreaterThan(0));
  return seen[0];
}

describe("ChartBy(spec 0312)", () => {
  it("byStatus:计数正确并按 statusOrder 排序,未知状态追加在后", async () => {
    const p = await renderChart("byStatus", [
      makeItem({ itemId: "a", status: "In Progress" }),
      makeItem({ itemId: "b", status: "To Do" }),
      makeItem({ itemId: "c", status: "To Do" }),
      makeItem({ itemId: "d", status: "Done" }),
    ]);
    expect(p.yAxis[0].data).toEqual(["To Do", "In Progress", "Done"]);
    expect(p.series[0].data).toEqual([2, 1, 1]);
  });

  it("byAssignee:未指派落「未指派」,各成员计数正确", async () => {
    const p = await renderChart("byAssignee", [
      makeItem({ itemId: "a", assignee: "老二" }),
      makeItem({ itemId: "b", assignee: "老二" }),
      makeItem({ itemId: "c", assignee: "老大" }),
      makeItem({ itemId: "d", assignee: null }),
    ]);
    // 不断言成员排序(现有实现为码点 sort,排序语义不在本票范围)
    const pairs = Object.fromEntries(
      p.yAxis[0].data.map((n, idx) => [n, p.series[0].data[idx]]),
    );
    expect(pairs).toEqual({ 老大: 1, 老二: 2, 未指派: 1 });
  });

  it("两视图具条形数值标签(barLabel=value)", async () => {
    expect(
      (await renderChart("byStatus", [makeItem()])).series[0].barLabel,
    ).toBe("value");
    expect(
      (await renderChart("byAssignee", [makeItem()])).series[0].barLabel,
    ).toBe("value");
  });
});
