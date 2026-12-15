import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { WeekGrid } from "./WeekGrid";
import { buildWeekColumns, buildWeekRows } from "../utils/weekGrid";
import type { CalendarRow } from "../utils/monthGrid";

const addDays = (d: Date, n: number) => {
  const x = new Date(d);
  x.setDate(x.getDate() + n);
  return x;
};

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
  ...over,
});

/** spec 0299 §4:周视图渲染分支(结构断言,不出像素/样式断言)。 */
describe("WeekGrid", () => {
  it("C1 压缩格标签:窗前/休息/窗后;12 点整点行被顶替;24h 项目无压缩标签", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid columns={cols} weekRows={buildWeekRows(proj)} rows={[]} />,
    );
    expect(container.textContent).toContain("窗前");
    expect(container.textContent).toContain("休息");
    expect(container.textContent).toContain("窗后");
    expect(container.querySelector('[data-row-hour="12"]')).toBeNull();
    expect(container.querySelectorAll('[data-row-kind="hour"]')).toHaveLength(
      8,
    );

    const { container: c2 } = render(
      <WeekGrid
        columns={cols}
        weekRows={buildWeekRows({ ...proj, workMode: "clock" })}
        rows={[]}
      />,
    );
    expect(c2.textContent).not.toContain("窗前");
    expect(c2.querySelectorAll('[data-row-kind="hour"]')).toHaveLength(24);
  });

  it("C2 今日列高亮与时刻线:本周恰有一列 data-today;今日不在列内则无", () => {
    const withToday = buildWeekColumns(new Date(), 1);
    const { container } = render(
      <WeekGrid columns={withToday} weekRows={buildWeekRows(proj)} rows={[]} />,
    );
    expect(container.querySelectorAll('[data-today="1"]')).toHaveLength(1);
    expect(
      container.querySelectorAll('[data-testid="calendar-now-line"]'),
    ).toHaveLength(1);

    const noToday = buildWeekColumns(addDays(new Date(), -14), 1);
    const { container: c2 } = render(
      <WeekGrid columns={noToday} weekRows={buildWeekRows(proj)} rows={[]} />,
    );
    expect(c2.querySelectorAll('[data-today="1"]')).toHaveLength(0);
    expect(
      c2.querySelectorAll('[data-testid="calendar-now-line"]'),
    ).toHaveLength(0);
  });

  it("C3 跨日条两列各一段;第三列无", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[
          row({ startDate: "2026-12-08T10:00", dueDate: "2026-12-09T11:00" }),
        ]}
      />,
    );
    for (const day of ["2026-12-08", "2026-12-09"]) {
      expect(
        container.querySelectorAll(`[data-day="${day}"] [data-seg]`),
      ).toHaveLength(1);
    }
    expect(
      container.querySelectorAll('[data-day="2026-12-10"] [data-seg]'),
    ).toHaveLength(0);
  });

  it("C4 start-only:所在整点格单段短条", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[row({ startDate: "2026-12-08T14:00", dueDate: null })]}
      />,
    );
    expect(
      container.querySelectorAll('[data-day="2026-12-08"] [data-seg]'),
    ).toHaveLength(1);
    expect(container.querySelector('[data-row-hour="14"]')).not.toBeNull();
  });
});
