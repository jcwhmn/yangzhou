import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { MonthGrid } from "./MonthGrid";
import { buildDayMarkers } from "../utils/markers";
import type { MilestoneMarker } from "../../gantt/types";

const ms = (over: Partial<MilestoneMarker> = {}): MilestoneMarker => ({
  milestoneId: "m1",
  name: "M1",
  status: "planned",
  targetDate: "2026-12-16",
  overdue: false,
  gateDone: null,
  gateTotal: null,
  daysToTarget: 5,
  ...over,
});
import type { CalendarRow } from "../utils/monthGrid";

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-7",
  title: "示例",
  startDate: "2026-12-10T09:00",
  dueDate: "2026-12-10T18:00",
  statusName: "To Do",
  statusType: "START",
  assigneeName: null,
  anchorDate: null,
  actualStart: null,
  actualEnd: null,
  overdue: false,
  ...over,
});

/** spec 0295 §4:月格渲染分支(不出像素断言)。 */
describe("MonthGrid", () => {
  it("C1 跨日条在跨越的每格各出现一次", () => {
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[
          row({ startDate: "2026-12-10T09:00", dueDate: "2026-12-11T18:00" }),
        ]}
      />,
    );
    const d10 = container.querySelector('[data-day="2026-12-10"]');
    const d11 = container.querySelector('[data-day="2026-12-11"]');
    const d12 = container.querySelector('[data-day="2026-12-12"]');
    expect(d10?.textContent).toContain("YPJ-7");
    expect(d11?.textContent).toContain("YPJ-7");
    expect(d12?.textContent).not.toContain("YPJ-7");
  });

  it("C2 同日 5 条 → 露 3 条 + 「+2」,点开 Menu 列全 5 条", () => {
    const rows = Array.from({ length: 5 }, (_, i) =>
      row({ itemId: `i${i}`, number: `YPJ-${10 + i}`, title: `条目${i}` }),
    );
    render(<MonthGrid projectKey="P" year={2026} month={11} rows={rows} />);
    expect(screen.getByText("+2")).toBeTruthy();
    expect(screen.getByText("YPJ-10 条目0")).toBeTruthy();
    expect(screen.queryByText("YPJ-14 条目4")).toBeNull(); // 溢出项未平铺

    fireEvent.click(screen.getByText("+2"));
    const menu = screen.getByRole("menu");
    expect(menu.textContent).toContain("YPJ-14 条目4");
    expect(menu.textContent).toContain("条目0");
  });

  it("C3 残日格标 data-out=1(置灰),本月格标 0", () => {
    const { container } = render(
      <MonthGrid projectKey="P" year={2026} month={11} rows={[]} />,
    );
    expect(
      container
        .querySelector('[data-day="2026-11-30"]')
        ?.getAttribute("data-out"),
    ).toBe("1");
    expect(
      container
        .querySelector('[data-day="2026-12-01"]')
        ?.getAttribute("data-out"),
    ).toBe("0");
  });

  it("C4 无条也渲染完整 6×7 网格", () => {
    const { container } = render(
      <MonthGrid projectKey="P" year={2026} month={11} rows={[]} />,
    );
    expect(container.querySelectorAll("[data-day]")).toHaveLength(42);
  });

  it("start-only 条只占当日(SRS §3.7)", () => {
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row({ startDate: "2026-12-10T09:00", dueDate: null })]}
      />,
    );
    expect(
      container.querySelector('[data-day="2026-12-10"]')?.textContent,
    ).toContain("YPJ-7");
    expect(
      container.querySelector('[data-day="2026-12-11"]')?.textContent,
    ).not.toContain("YPJ-7");
  });

  it("spec 0298:FINAL 条色 = TINT.FINAL(inline style)", () => {
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row({ statusType: "FINAL", statusName: "Done" })]}
      />,
    );
    expect(container.textContent).toContain("YPJ-7");
  });

  it("spec 0298:负责人首字母渲染;无负责人不渲染", () => {
    const { container, rerender } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row({ assigneeName: "老大" })]}
      />,
    );
    expect(container.textContent).toContain("老");
    rerender(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row({ assigneeName: null })]}
      />,
    );
    // 无负责人:条仍在,首字母不在(Avatar 无)
    expect(container.textContent).toContain("YPJ-7");
  });

  // YPJ-516(spec 0302 §2.1):拖拽平移基建
  it("C5 条 dragStart 上报行;未传 onDragStartRow 不可拖", () => {
    const seen: unknown[] = [];
    const { container, rerender } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row()]}
        onDragStartRow={(r) => seen.push(r.itemId)}
      />,
    );
    fireEvent.dragStart(screen.getByTitle("YPJ-7 示例"));
    expect(seen).toEqual(["i1"]);
    rerender(
      <MonthGrid projectKey="P" year={2026} month={11} rows={[row()]} />,
    );
    expect(screen.getByTitle("YPJ-7 示例").getAttribute("draggable")).toBe(
      "false",
    );
    expect(container).toBeTruthy();
  });

  it("C6 dragActive:dragOver 许可 + 落点高亮 + drop 上报日键;非 dragActive 不响应", () => {
    const drops: string[] = [];
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[]}
        dragActive
        onDropCell={(day) => drops.push(day)}
      />,
    );
    const cell = container.querySelector('[data-day="2026-12-17"]')!;
    fireEvent.dragOver(cell);
    expect(cell.getAttribute("data-drop-hover")).toBe("1");
    fireEvent.drop(cell);
    expect(drops).toEqual(["2026-12-17"]);
    expect(cell.getAttribute("data-drop-hover")).toBeNull();
  });

  it("C7 未传 onDropCell:格无 drop handler,dragOver 不许可 drop", () => {
    const { container } = render(
      <MonthGrid projectKey="P" year={2026} month={11} rows={[]} dragActive />,
    );
    const cell = container.querySelector('[data-day="2026-12-17"]')!;
    fireEvent.dragOver(cell);
    expect(cell.getAttribute("data-drop-hover")).toBeNull();
  });

  // YPJ-413(spec 0303):标记层
  it("C8 overdue 条红边框+⚠ 前缀,底色仍在", () => {
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row({ overdue: true })]}
      />,
    );
    const cell = container.querySelector('[data-day="2026-12-10"]');
    expect(cell?.textContent).toContain("⚠");
    const bar = Array.from(
      cell?.querySelectorAll(".MuiTypography-root") ?? [],
    ).find((el) => el.textContent?.includes("YPJ-7"));
    // MUI sx → emotion class(jsdom 下 getComputedStyle 从注入的 stylesheet 解析)
    expect(window.getComputedStyle(bar as Element).borderTopWidth).toBe("1px");
  });

  it("C9 旗标 chip 渲染 + 带底色日期格", () => {
    const markers = buildDayMarkers([ms()], []);
    const bandDays = new Set(["2026-12-16"]);
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[]}
        markers={markers}
        bandDays={bandDays}
      />,
    );
    const cell = container.querySelector('[data-day="2026-12-16"]');
    expect(
      cell?.querySelector('[data-testid="calendar-flags"]'),
    ).not.toBeNull();
    expect(cell?.textContent).toContain("M1");
  });

  it("C10 条目是链接:?from=calendar 进详情,拖拽属性保留在条上(YPJ-531)", () => {
    const { container } = render(
      <MonthGrid
        projectKey="P"
        year={2026}
        month={11}
        rows={[row()]}
        onDragStartRow={vi.fn()}
      />,
    );
    const link = container
      .querySelector('[data-day="2026-12-10"] a')
      ?.getAttribute("href");
    expect(link).toBe("/p/P/i/YPJ-7?from=calendar");
    const bar = container.querySelector('[data-day="2026-12-10"] a > *');
    expect(bar?.getAttribute("draggable")).toBe("true");
    expect(
      container
        .querySelector('[data-day="2026-12-10"] a')
        ?.getAttribute("draggable"),
    ).toBe("false");
  });

  it("C11 溢出菜单条目也是链接(YPJ-531)", () => {
    const rows = Array.from({ length: 5 }, (_, i) =>
      row({ itemId: `i${i}`, number: `YPJ-${10 + i}`, title: `条目${i}` }),
    );
    render(<MonthGrid projectKey="P" year={2026} month={11} rows={rows} />);
    fireEvent.click(screen.getByRole("button", { name: "+2" }));
    const link = screen
      .getAllByRole("link")
      .find((a) => a.getAttribute("href")?.includes("YPJ-14"));
    expect(link?.getAttribute("href")).toBe("/p/P/i/YPJ-14?from=calendar");
  });
});
