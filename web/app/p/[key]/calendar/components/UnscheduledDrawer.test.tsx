import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { UnscheduledDrawer } from "./UnscheduledDrawer";
import type { CalendarRow } from "../utils/monthGrid";

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-1",
  title: "示例",
  startDate: null,
  dueDate: null,
  statusName: "To Do",
  statusType: "START",
  assigneeName: null,
  anchorDate: null,
  actualStart: null,
  actualEnd: null,
  overdue: false,
  ...over,
});

/** spec 0298 §4:抽屉分支(只读列表;拖入归 415) */
describe("UnscheduledDrawer", () => {
  it("D1 open=true:标题含 N;列表按传入序(排序在 unscheduledOf)", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        onClose={vi.fn()}
        rows={[
          row({
            itemId: "a",
            number: "YPJ-9",
            title: "甲",
            assigneeName: "老大",
          }),
          row({ itemId: "b", number: "YPJ-2", title: "乙" }),
        ]}
      />,
    );
    expect(
      screen.getByTestId("calendar-unscheduled-title").textContent,
    ).toContain("未排期 (2)");
    const rowsEl = screen.getAllByTestId("calendar-unscheduled-row");
    expect(rowsEl).toHaveLength(2);
    expect(rowsEl[0].textContent).toContain("YPJ-9");
  });

  it("D2 关闭钮触发 onClose", () => {
    const onClose = vi.fn();
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row()]}
        onClose={onClose}
      />,
    );
    fireEvent.click(screen.getByTestId("calendar-unscheduled-close"));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("D3 空抽屉给空文案;无负责人不渲染首字母", () => {
    render(
      <UnscheduledDrawer projectKey="P" open rows={[]} onClose={vi.fn()} />,
    );
    expect(screen.getByText("没有未排期的条目")).toBeTruthy();
  });

  it("D4 负责人首字母渲染", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row({ assigneeName: "老大" })]}
        onClose={vi.fn()}
      />,
    );
    expect(screen.getByText("老")).toBeTruthy();
  });

  // YPJ-517(spec 0302 §2.1):抽屉行拖入 + due-only 尾条
  it("D5 抽屉行全可拖(有/无预估都上报,无预估由 page 弹窗收预估,518)", () => {
    const seen: string[] = [];
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        onClose={vi.fn()}
        rows={[
          row({ itemId: "est", estimateValue: 3, estimateUnit: "hour" }),
          row({ itemId: "noest" }),
        ]}
        onDragStartRow={(r) => seen.push(r.itemId)}
      />,
    );
    const rows = screen.getAllByTestId("calendar-unscheduled-row");
    expect(rows[0].getAttribute("draggable")).toBe("true");
    expect(rows[1].getAttribute("draggable")).toBe("true");
    fireEvent.dragStart(rows[0]);
    fireEvent.dragStart(rows[1]);
    expect(seen).toEqual(["est", "noest"]);
  });

  it("D6 未传 onDragStartRow:一律不可拖", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row({ estimateValue: 3, estimateUnit: "hour" })]}
        onClose={vi.fn()}
      />,
    );
    expect(
      screen.getByTestId("calendar-unscheduled-row").getAttribute("draggable"),
    ).toBe("false");
  });

  it("D7 due-only 尾条:灰显分组 + 「缺开始日期」标签 + 不可拖,不进 N", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row({ itemId: "a", number: "YPJ-1" })]}
        dueOnly={[row({ itemId: "d", number: "YPJ-9", startDate: null })]}
        onClose={vi.fn()}
        onDragStartRow={vi.fn()}
      />,
    );
    expect(
      screen.getByTestId("calendar-unscheduled-title").textContent,
    ).toContain("未排期 (1)");
    const tail = screen.getByTestId("calendar-dueonly-row");
    expect(tail.textContent).toContain("YPJ-9");
    expect(tail.textContent).toContain("缺开始日期");
    expect(tail.getAttribute("draggable")).toBeNull(); // 尾条不挂 draggable
  });

  it("D8 无 due-only:不渲染尾部分组", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row()]}
        onClose={vi.fn()}
      />,
    );
    expect(screen.queryByTestId("calendar-dueonly-row")).toBeNull();
  });

  it("D9 打开时不得渲染 Modal 根(否则全屏拦事件,网格收不到 drop)", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row()]}
        onClose={vi.fn()}
      />,
    );
    // temporary 抽屉会渲染 .MuiModal-root(position:fixed;inset:0;无 pointer-events:none)
    expect(document.querySelector(".MuiModal-root")).toBeNull();
    expect(screen.getByTestId("calendar-unscheduled-row")).toBeTruthy();
  });

  it("D10 dragEnd 上报(拖完不清状态 → 后续拖拽卡住)", () => {
    const onDragEnd = vi.fn();
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        onClose={vi.fn()}
        rows={[row({ estimateValue: 3, estimateUnit: "hour" })]}
        onDragStartRow={vi.fn()}
        onDragEnd={onDragEnd}
      />,
    );
    fireEvent.dragEnd(screen.getByTestId("calendar-unscheduled-row"));
    expect(onDragEnd).toHaveBeenCalledTimes(1);
  });

  it("D11 抓手标识：可拖行都有(有/无预估;518 起无预估也可拖)", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        onClose={vi.fn()}
        rows={[
          row({ itemId: "est", estimateValue: 3, estimateUnit: "hour" }),
          row({ itemId: "noest" }),
        ]}
        onDragStartRow={vi.fn()}
      />,
    );
    const rows = screen.getAllByTestId("calendar-unscheduled-row");
    expect(
      rows[0].querySelector('[data-testid="calendar-drag-handle"]'),
    ).toBeTruthy();
    expect(
      rows[1].querySelector('[data-testid="calendar-drag-handle"]'),
    ).toBeTruthy();
  });

  it("D10 行是链接:?from=calendar 进详情,拖拽属性保留(YPJ-531)", () => {
    render(
      <UnscheduledDrawer
        projectKey="P"
        open
        rows={[row()]}
        onClose={vi.fn()}
        onDragStartRow={vi.fn()}
      />,
    );
    const a = screen
      .getAllByTestId("calendar-unscheduled-row")[0]
      .querySelector("a");
    expect(a?.getAttribute("href")).toBe("/p/P/i/YPJ-1?from=calendar");
    expect(a?.getAttribute("draggable")).toBe("false");
    expect(
      screen
        .getAllByTestId("calendar-unscheduled-row")[0]
        .getAttribute("draggable"),
    ).toBe("true");
  });
});
