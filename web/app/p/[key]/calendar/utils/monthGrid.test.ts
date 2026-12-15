import { describe, expect, it } from "vitest";
import {
  buildMonthGrid,
  cellLayout,
  dayKey,
  parseDay,
  placeRows,
  type CalendarRow,
} from "./monthGrid";

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-7",
  title: "示例",
  startDate: "2026-12-01T09:00",
  dueDate: "2026-12-01T18:00",
  statusName: "To Do",
  statusType: "START",
  assigneeName: null,
  anchorDate: null,
  actualStart: null,
  actualEnd: null,
  overdue: false,
  ...over,
});

describe("buildMonthGrid", () => {
  it("U1 2026-12:42 格,首格 = 11-30(周一),本月 31 格", () => {
    const grid = buildMonthGrid(2026, 11);
    expect(grid).toHaveLength(42);
    expect(dayKey(grid[0].date)).toBe("2026-11-30");
    expect(grid[0].date.getDay()).toBe(1); // 周一
    expect(grid.filter((c) => c.inMonth)).toHaveLength(31);
  });

  it("U2 2026-02(28 天):42 格,残日 14", () => {
    const grid = buildMonthGrid(2026, 1);
    expect(grid).toHaveLength(42);
    expect(grid.filter((c) => !c.inMonth)).toHaveLength(14);
  });

  it("首格恒为周一(跨年/各月份)", () => {
    for (let m = 0; m < 12; m++) {
      expect(buildMonthGrid(2026, m)[0].date.getDay()).toBe(1);
    }
  });

  it("周起始日=周二:首格为 1 日所在周的周二(YPJ-411,SRS §4.2 落地后消费)", () => {
    const grid = buildMonthGrid(2026, 11, 2); // 2026-12-01 = 周二
    expect(grid[0].date.getDay()).toBe(2);
    expect(dayKey(grid[0].date)).toBe("2026-12-01");
    expect(grid.filter((c) => c.inMonth)).toHaveLength(31);
  });
});

describe("placeRows", () => {
  it("U3 跨 3 天条:每天各占一次", () => {
    const placed = placeRows([
      row({ startDate: "2026-12-10T09:00", dueDate: "2026-12-12T18:00" }),
    ]);
    expect([...placed.keys()].sort()).toEqual([
      "2026-12-10",
      "2026-12-11",
      "2026-12-12",
    ]);
    for (const list of placed.values()) expect(list).toHaveLength(1);
  });

  it("U4 start-only 只占 start 当日(SRS §3.7)", () => {
    const placed = placeRows([
      row({ startDate: "2026-12-10T09:00", dueDate: null }),
    ]);
    expect([...placed.keys()]).toEqual(["2026-12-10"]);
  });

  it("U5 due-only / 无日期 / 坏值 均不占格", () => {
    const placed = placeRows([
      row({ startDate: null, dueDate: "2026-12-10T18:00" }),
      row({ startDate: null, dueDate: null }),
      row({ startDate: "not-a-date", dueDate: null }),
    ]);
    expect(placed.size).toBe(0);
  });

  it("due < start 的坏数据按单格处理,不画反向条", () => {
    const placed = placeRows([
      row({ startDate: "2026-12-10T09:00", dueDate: "2026-12-08T18:00" }),
    ]);
    expect([...placed.keys()]).toEqual(["2026-12-10"]);
  });

  it("U8 本地日历日:23:30 落当日,不跨到次日", () => {
    const placed = placeRows([
      row({ startDate: "2026-12-31T23:30", dueDate: "2026-12-31T23:45" }),
    ]);
    expect([...placed.keys()]).toEqual(["2026-12-31"]);
  });

  it("U9 跨月条:月末与次月残日都有", () => {
    const placed = placeRows([
      row({ startDate: "2026-11-29T09:00", dueDate: "2026-12-02T18:00" }),
    ]);
    expect([...placed.keys()].sort()).toEqual([
      "2026-11-29",
      "2026-11-30",
      "2026-12-01",
      "2026-12-02",
    ]);
  });
});

describe("cellLayout", () => {
  it("U6 同日 5 条 → 露 3 溢 2", () => {
    const rows = Array.from({ length: 5 }, (_, i) =>
      row({ itemId: `i${i}`, number: `YPJ-${i}` }),
    );
    const { visible, overflow } = cellLayout(rows, 3);
    expect(visible).toHaveLength(3);
    expect(overflow).toHaveLength(2);
  });

  it("U7 同日 3 条 → 全露不溢出", () => {
    const rows = Array.from({ length: 3 }, (_, i) => row({ itemId: `i${i}` }));
    const { visible, overflow } = cellLayout(rows, 3);
    expect(visible).toHaveLength(3);
    expect(overflow).toHaveLength(0);
  });

  it("按 startDate 升序排(格内稳定)", () => {
    const { visible } = cellLayout(
      [
        row({ itemId: "b", startDate: "2026-12-05T09:00" }),
        row({ itemId: "a", startDate: "2026-12-02T09:00" }),
      ],
      3,
    );
    expect(visible.map((r) => r.itemId)).toEqual(["a", "b"]);
  });
});

describe("parseDay", () => {
  it("空值/坏值 → null", () => {
    expect(parseDay(null)).toBeNull();
    expect(parseDay("")).toBeNull();
    expect(parseDay("xx")).toBeNull();
  });
});
