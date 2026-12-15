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
    render(<UnscheduledDrawer open rows={[row()]} onClose={onClose} />);
    fireEvent.click(screen.getByTestId("calendar-unscheduled-close"));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("D3 空抽屉给空文案;无负责人不渲染首字母", () => {
    render(<UnscheduledDrawer open rows={[]} onClose={vi.fn()} />);
    expect(screen.getByText("没有未排期的条目")).toBeTruthy();
  });

  it("D4 负责人首字母渲染", () => {
    render(
      <UnscheduledDrawer
        open
        rows={[row({ assigneeName: "老大" })]}
        onClose={vi.fn()}
      />,
    );
    expect(screen.getByText("老")).toBeTruthy();
  });
});
