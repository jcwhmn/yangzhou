import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { SprintHeader } from "./SprintHeader";
import { type Item, type Sprint, type TypeWorkflow } from "../types";

// spec 0313(YPJ-538):header 规模计数。断言文案,不测 MUI 渲染细节
function makeSprint(over: Partial<Sprint> = {}): Sprint {
  return {
    sprintId: "s1",
    name: "V37 Calendar视图",
    status: "active",
    startDate: "2026-12-15",
    endDate: "2026-12-31",
    parentGroupId: null,
    typeKey: "sprint",
    createdAt: null,
    startedAt: null,
    completedAt: null,
    firstItemStartedAt: null,
    lastItemCompletedAt: null,
    theme: null,
    capacityValue: null,
    capacityUnit: null,
    ...over,
  };
}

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

const wf: TypeWorkflow[] = [
  { name: "To Do", statusType: "START", transitions: [] },
  { name: "In Progress", statusType: "ACTIVE", transitions: [] },
  { name: "Done", statusType: "FINAL", transitions: [] },
];

function renderHeader(items: Item[] | null) {
  return render(
    <SprintHeader
      sprint={makeSprint()}
      items={items}
      wf={wf}
      l1Key={null}
      parentSel={null}
      typeName={null}
      onReparent={vi.fn()}
      onAction={vi.fn()}
      onOpenAdd={vi.fn()}
    />,
  );
}

describe("SprintHeader 规模计数(spec 0313)", () => {
  it("显示总数与 FINAL 完成数", () => {
    renderHeader([
      makeItem({ itemId: "a", status: "To Do" }),
      makeItem({ itemId: "b", status: "In Progress" }),
      makeItem({ itemId: "c", status: "Done" }),
      makeItem({ itemId: "d", status: "Done" }),
    ]);
    expect(screen.getByText("4 个 item · 2 完成")).toBeTruthy();
  });

  it("items 未载时不渲染", () => {
    renderHeader(null);
    expect(screen.queryByText(/个 item/)).toBeNull();
  });

  it("items 为空时不渲染(无闪烁 0)", () => {
    renderHeader([]);
    expect(screen.queryByText(/个 item/)).toBeNull();
  });

  it("全未完成时显示 0 完成", () => {
    renderHeader([makeItem({ status: "To Do" })]);
    expect(screen.getByText("1 个 item · 0 完成")).toBeTruthy();
  });
  it("shows theme and capacity, dash when empty(spec 0315)", () => {
    const { rerender } = render(
      <SprintHeader
        sprint={makeSprint({
          theme: "安全收口",
          capacityValue: 120,
          capacityUnit: "hour",
        })}
        items={[makeItem()]}
        wf={wf}
        l1Key={null}
        parentSel={null}
        typeName={null}
        onReparent={vi.fn()}
        onAction={vi.fn()}
        onOpenAdd={vi.fn()}
      />,
    );
    expect(screen.getByText("主题:安全收口")).toBeTruthy();
    expect(screen.getByText("容量:120 小时")).toBeTruthy();

    rerender(
      <SprintHeader
        sprint={makeSprint({
          theme: null,
          capacityValue: null,
          capacityUnit: null,
        })}
        items={[makeItem()]}
        wf={wf}
        l1Key={null}
        parentSel={null}
        typeName={null}
        onReparent={vi.fn()}
        onAction={vi.fn()}
        onOpenAdd={vi.fn()}
      />,
    );
    expect(screen.getByText("主题:—")).toBeTruthy();
    expect(screen.getByText("容量:—")).toBeTruthy();
  });

  it("renders day unit capacity(spec 0315)", () => {
    render(
      <SprintHeader
        sprint={makeSprint({
          theme: null,
          capacityValue: 5,
          capacityUnit: "day",
        })}
        items={[makeItem()]}
        wf={wf}
        l1Key={null}
        parentSel={null}
        typeName={null}
        onReparent={vi.fn()}
        onAction={vi.fn()}
        onOpenAdd={vi.fn()}
      />,
    );
    expect(screen.getByText("容量:5 天")).toBeTruthy();
  });
});
