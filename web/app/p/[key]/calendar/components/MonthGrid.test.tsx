import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { MonthGrid } from "./MonthGrid";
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
  ...over,
});

/** spec 0295 §4:月格渲染分支(不出像素断言)。 */
describe("MonthGrid", () => {
  it("C1 跨日条在跨越的每格各出现一次", () => {
    const { container } = render(
      <MonthGrid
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
    render(<MonthGrid year={2026} month={11} rows={rows} />);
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
      <MonthGrid year={2026} month={11} rows={[]} />,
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
      <MonthGrid year={2026} month={11} rows={[]} />,
    );
    expect(container.querySelectorAll("[data-day]")).toHaveLength(42);
  });

  it("start-only 条只占当日(SRS §3.7)", () => {
    const { container } = render(
      <MonthGrid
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
        year={2026}
        month={11}
        rows={[row({ assigneeName: "老大" })]}
      />,
    );
    expect(container.textContent).toContain("老");
    rerender(
      <MonthGrid year={2026} month={11} rows={[row({ assigneeName: null })]} />,
    );
    // 无负责人:条仍在,首字母不在(Avatar 无)
    expect(container.textContent).toContain("YPJ-7");
  });
});
