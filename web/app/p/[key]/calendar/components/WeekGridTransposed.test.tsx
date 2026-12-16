import { render } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { WeekGridTransposed } from "./WeekGridTransposed";
import { buildWeekColumns, buildWeekRows } from "../utils/weekGrid";
import type { CalendarRow } from "../utils/monthGrid";

const proj = {
  weekStartDay: 1,
  workMode: "work",
  workdayStart: "09:00",
  workdayEnd: "18:00",
  workdayBreakStart: "12:00",
  workdayBreakEnd: "13:00",
};

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  number: "YPJ-7",
  title: "示例",
  startDate: "2026-12-08T10:00", // 2026-12-08 = 周二
  dueDate: "2026-12-08T12:00",
  parentItemId: null,
  statusName: "Todo",
  statusType: null,
  assigneeName: null,
  anchorDate: null,
  actualStart: null,
  actualEnd: null,
  overdue: false,
  ...over,
});

/** spec 0309 §5:转置周视图渲染分支(结构断言,不出像素/样式断言)。 */
describe("WeekGridTransposed", () => {
  it("T1 结构:时间区 + 7 日行;压缩列(窗前/休息/窗后)无文字标签,title 提供区间", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
      />,
    );
    expect(container.querySelectorAll("[data-week-row]")).toHaveLength(7);
    // 压缩区间进 title(24px 窄列不落文字)
    expect(container.querySelector('[title="12:00–13:00"]')).not.toBeNull();
    expect(container.textContent).not.toContain("窗前");
  });

  it("T4 今日行高亮 + 时刻竖线:本周恰一;今日不在列内则无", () => {
    const withToday = buildWeekColumns(new Date(), 1);
    const { container } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={withToday}
        weekRows={buildWeekRows(proj)}
        rows={[]}
      />,
    );
    expect(container.querySelectorAll('[data-today="1"]')).toHaveLength(1);
    expect(
      container.querySelectorAll('[data-testid="calendar-now-line"]'),
    ).toHaveLength(1);
    const noToday = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container: c2 } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={noToday}
        weekRows={buildWeekRows(proj)}
        rows={[]}
      />,
    );
    expect(c2.querySelectorAll('[data-today="1"]')).toHaveLength(0);
    expect(
      c2.querySelectorAll('[data-testid="calendar-now-line"]'),
    ).toHaveLength(0);
  });

  it("T2/T3 条占位:跨小时条落位其日行;跨日条两行各一段;重叠两车道", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const rows = [
      row(), // 周二 10–12
      row({
        itemId: "i2",
        number: "YPJ-8",
        startDate: "2026-12-08T11:00",
        dueDate: "2026-12-09T13:00",
      }), // 跨日
      row({
        itemId: "i3",
        number: "YPJ-9",
        startDate: "2026-12-08T10:30",
        dueDate: "2026-12-08T11:30",
      }), // 与 i1 重叠
    ];
    const { container } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={rows}
      />,
    );
    const segs = container.querySelectorAll("[data-seg]");
    expect(segs).toHaveLength(4); // 周二:i1+i3(重叠)+i2 段;周三:i2 段
    const tuesday = container.querySelector(
      '[data-week-row="2026-12-08"] [data-t-area]',
    )!;
    expect(tuesday.querySelectorAll("[data-seg]")).toHaveLength(3);
    expect(container.textContent).toContain("YPJ-7");
    expect(container.textContent).toContain("YPJ-9");
  });

  it("T6 拖拽落点 handler 存在(dragActive):日行时间区可接收 drop", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const onDropCell = vi.fn();
    const { container } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
        dragActive
        onDropCell={onDropCell}
      />,
    );
    const area = container.querySelector(
      '[data-week-row="2026-12-08"] [data-t-area]',
    )!;
    expect(area.getAttribute("data-drop-hover")).toBeNull(); // 未 hover 无高亮
    expect(onDropCell).not.toHaveBeenCalled();
  });

  it("T5 转置条是链接:?from=calendar,拖拽层保留(YPJ-531)", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGridTransposed
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[row()]}
        onDragStartRow={vi.fn()}
      />,
    );
    const seg = container.querySelector("[data-seg]");
    const a = seg?.querySelector("a");
    expect(a?.getAttribute("href")).toBe("/p/P/i/YPJ-7?from=calendar");
    expect(a?.getAttribute("draggable")).toBe("false");
    expect(seg?.querySelector("[draggable='true']")).not.toBeNull();
  });
});
