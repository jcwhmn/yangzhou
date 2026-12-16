import { fireEvent, render } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { WeekGrid } from "./WeekGrid";
import { buildWeekColumns, buildWeekRows } from "../utils/weekGrid";
import { buildDayMarkers } from "../utils/markers";
import type { ReleaseMarker } from "../../gantt/types";
import type { CalendarRow } from "../utils/monthGrid";

const rel = (over: Partial<ReleaseMarker> = {}): ReleaseMarker => ({
  releaseId: "r1",
  name: "R1",
  version: "1.0",
  stage: null,
  status: "planned",
  targetDate: "2026-12-20",
  releasedDate: null,
  overdue: false,
  ...over,
});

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
  overdue: false,
  ...over,
});

/** spec 0299 §4:周视图渲染分支(结构断言,不出像素/样式断言)。 */
describe("WeekGrid", () => {
  it("C1 压缩格标签:窗前/休息/窗后;12 点整点行被顶替;24h 项目无压缩标签", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
      />,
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
        projectKey="P"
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
      <WeekGrid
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

    const noToday = buildWeekColumns(addDays(new Date(), -14), 1);
    const { container: c2 } = render(
      <WeekGrid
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

  it("C3 跨日条两列各一段;第三列无", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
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
        projectKey="P"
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

  // YPJ-516(spec 0302 §2.1):拖拽平移基建(落点 y → 小时行;压缩格不响应)
  const colOf = (container: HTMLElement, day: string) =>
    // 表头列与主体列同键,主体在后(第二个)
    container.querySelectorAll(`[data-day="${day}"]`)[1] as HTMLElement;

  it("C5 条段 dragStart 上报行(取行数据非段);未传不可拖", () => {
    const seen: string[] = [];
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container, rerender } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[row()]}
        onDragStartRow={(r) => seen.push(r.itemId)}
      />,
    );
    const seg = container.querySelector("[data-seg]")!;
    fireEvent.dragStart(seg.firstElementChild!);
    expect(seen).toEqual(["i1"]);
    rerender(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[row()]}
      />,
    );
    expect(
      (
        container.querySelector("[data-seg]")!.firstElementChild as HTMLElement
      ).getAttribute("draggable"),
    ).toBe("false");
  });

  it("C6 dragActive drop:按 y 定位整点上报(day,hour);压缩格不响应", () => {
    const drops: { day: string; hour: number }[] = [];
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
        dragActive
        onDropCell={(day, hour) => drops.push({ day, hour })}
      />,
    );
    const col = colOf(container, "2026-12-08");
    vi.spyOn(col, "getBoundingClientRect").mockReturnValue({
      top: 0,
      bottom: 0,
      left: 0,
      right: 0,
      width: 0,
      height: 0,
      x: 0,
      y: 0,
      toJSON: () => ({}),
    });
    // jsdom 无 DragEvent,clientY 手工定义到事件上
    const dragEvt = (type: string, y: number) => {
      const ev = new Event(type, { bubbles: true });
      Object.defineProperty(ev, "clientY", { value: y });
      return ev;
    };
    // y=100 → 行 3 = hour 11(work 制:窗前/9/10/11…)
    fireEvent(col, dragEvt("dragover", 100));
    expect(col.getAttribute("data-drop-hover")).toBe("1");
    fireEvent(col, dragEvt("drop", 100));
    expect(drops).toEqual([{ day: "2026-12-08", hour: 11 }]);
    expect(col.getAttribute("data-drop-hover")).toBeNull();
    // 压缩格行(窗前 y=0)不触发
    fireEvent(col, dragEvt("drop", 0));
    expect(drops).toHaveLength(1);
  });

  it("C7 未传 onDropCell:列无 drop handler,dragOver 不许可 drop", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
        dragActive
      />,
    );
    const col = colOf(container, "2026-12-08");
    fireEvent.dragOver(col);
    expect(col.getAttribute("data-drop-hover")).toBeNull();
  });

  // YPJ-413(spec 0303):标记层
  it("C8 overdue 条红边框+⚠ 前缀", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[
          row({ startDate: "2026-12-08T14:00", dueDate: null, overdue: true }),
        ]}
      />,
    );
    const seg = container.querySelector('[data-day="2026-12-08"] [data-seg]');
    expect(seg?.textContent).toContain("⚠");
    const bar = seg?.querySelector(".MuiBox-root");
    // MUI sx → emotion class(jsdom 下 getComputedStyle 从注入的 stylesheet 解析)
    expect(window.getComputedStyle(bar as Element).borderTopWidth).toBe("1px");
  });

  it("C9 列旗标行 + 带底色列", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const markers = buildDayMarkers(
      [],
      [rel({ status: "released", releasedDate: "2026-12-09" })],
    );
    const bandDays = new Set(["2026-12-08"]);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[]}
        markers={markers}
        bandDays={bandDays}
      />,
    );
    const col = container.querySelector('[data-day="2026-12-09"]');
    expect(col?.querySelector('[data-testid="calendar-flags"]')).not.toBeNull();
    expect(col?.textContent).toContain("R1");
    expect(container.querySelector('[data-day="2026-12-08"]')).not.toBeNull();
  });

  it("C? 周条是链接:?from=calendar,外层 Box 保拖拽(YPJ-531)", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1);
    const { container } = render(
      <WeekGrid
        projectKey="P"
        columns={cols}
        weekRows={buildWeekRows(proj)}
        rows={[row()]}
        onDragStartRow={vi.fn()}
      />,
    );
    const seg = container.querySelector('[data-day="2026-12-08"] [data-seg]');
    const a = seg?.querySelector("a");
    expect(a?.getAttribute("href")).toBe("/p/P/i/YPJ-7?from=calendar");
    expect(a?.getAttribute("draggable")).toBe("false");
    expect(seg?.querySelector("[draggable='true']")).not.toBeNull();
  });
});
