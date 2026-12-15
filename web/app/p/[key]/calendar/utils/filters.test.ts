import { describe, expect, it } from "vitest";
import {
  applyCalendarFilters,
  dueOnlyOf,
  groupStartOf,
  hasEstimate,
  initialOf,
  unscheduledOf,
  type CalendarFilter,
} from "./filters";
import type { CalendarRow } from "./monthGrid";

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-1",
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

const NONE: CalendarFilter = { assignees: [], statuses: [] };

describe("applyCalendarFilters", () => {
  it("F1 负责人 OR:任一命中皆留", () => {
    const rows = [
      row({ itemId: "a", assigneeName: "老大" }),
      row({ itemId: "b", assigneeName: "老二" }),
      row({ itemId: "c", assigneeName: null }),
    ];
    const out = applyCalendarFilters(rows, {
      assignees: ["老大", "老二"],
      statuses: [],
    });
    expect(out.map((r) => r.itemId)).toEqual(["a", "b"]);
  });

  it("F2 空集 = 全部(负责人/状态同语义)", () => {
    const rows = [row({ itemId: "a" }), row({ itemId: "b" })];
    expect(applyCalendarFilters(rows, NONE)).toHaveLength(2);
    expect(
      applyCalendarFilters(rows, { assignees: [], statuses: ["不存在"] }),
    ).toHaveLength(0);
  });

  it("F3 跨类 AND:负责人∩状态都满足才留(SRS §5.8)", () => {
    const rows = [
      row({ itemId: "a", assigneeName: "老大", statusName: "Done" }),
      row({ itemId: "b", assigneeName: "老大", statusName: "To Do" }),
      row({ itemId: "c", assigneeName: "老二", statusName: "Done" }),
    ];
    const out = applyCalendarFilters(rows, {
      assignees: ["老大"],
      statuses: ["Done"],
    });
    expect(out.map((r) => r.itemId)).toEqual(["a"]);
  });

  it("F4 无负责人行只被负责人筛选排除,不受状态筛选误伤", () => {
    const rows = [row({ itemId: "a", assigneeName: null, statusName: "Done" })];
    expect(
      applyCalendarFilters(rows, { assignees: ["老大"], statuses: [] }),
    ).toHaveLength(0);
    expect(
      applyCalendarFilters(rows, { assignees: [], statuses: ["Done"] }),
    ).toHaveLength(1);
  });
});

describe("unscheduledOf(SRS §3.9;= 甘特 useEnvelope 同款)", () => {
  it("F5-U1 全无时间元素叶行入抽屉", () => {
    const rows = [
      row({ itemId: "u", startDate: null, dueDate: null, number: "YPJ-2" }),
      row({ itemId: "s", number: "YPJ-1" }),
    ];
    expect(unscheduledOf(rows).map((r) => r.itemId)).toEqual(["u"]);
  });

  it("F6-U3 依赖锚行排除", () => {
    const rows = [
      row({
        itemId: "u",
        startDate: null,
        dueDate: null,
        anchorDate: "2026-12-05",
      }),
    ];
    expect(unscheduledOf(rows)).toHaveLength(0);
  });

  it("F7-U4 actualStart/actualEnd 任一有值排除", () => {
    expect(
      unscheduledOf([
        row({
          itemId: "a",
          startDate: null,
          dueDate: null,
          actualStart: "2026-12-01T00:00",
        }),
      ]),
    ).toHaveLength(0);
    expect(
      unscheduledOf([
        row({
          itemId: "b",
          startDate: null,
          dueDate: null,
          actualEnd: "2026-12-02T00:00",
        }),
      ]),
    ).toHaveLength(0);
  });

  it("F8-U5 父链借锚(祖先有 startDate)排除;U6 父 item 恒不入", () => {
    const rows = [
      row({
        itemId: "kid",
        parentItemId: "par",
        startDate: null,
        dueDate: null,
        number: "YPJ-3",
      }),
      row({
        itemId: "par",
        startDate: "2026-12-01T09:00",
        dueDate: null,
        number: "YPJ-4",
      }),
      row({
        itemId: "kidNoAnchor",
        parentItemId: "parentNoDate",
        startDate: null,
        dueDate: null,
        number: "YPJ-1",
      }),
      row({
        itemId: "parentNoDate",
        parentItemId: null,
        startDate: null,
        dueDate: null,
        number: "YPJ-8",
      }),
    ];
    // kid 借 par 锚排除;parentNoDate 有子 → 恒不入(§3.6);kidNoAnchor 无锚无日期叶 → 入
    expect(unscheduledOf(rows).map((r) => r.itemId)).toEqual(["kidNoAnchor"]);
  });

  it("F9 按 number 字典序升序(SRS §4.4)", () => {
    const rows = [
      row({ itemId: "c", startDate: null, dueDate: null, number: "YPJ-10" }),
      row({ itemId: "a", startDate: null, dueDate: null, number: "YPJ-2" }),
      row({ itemId: "b", startDate: null, dueDate: null, number: "YPJ-9" }),
    ];
    expect(unscheduledOf(rows).map((r) => r.number)).toEqual([
      "YPJ-2",
      "YPJ-9",
      "YPJ-10",
    ]);
  });
});

describe("groupStartOf / initialOf", () => {
  it("F10 父链上溯最近祖先 startDate;全链无 = null", () => {
    const byId = new Map([
      [
        "par",
        row({ itemId: "par", startDate: "2026-12-01T09:00", dueDate: null }),
      ],
      [
        "mid",
        row({
          itemId: "mid",
          parentItemId: "par",
          startDate: null,
          dueDate: null,
        }),
      ],
      [
        "kid",
        row({
          itemId: "kid",
          parentItemId: "mid",
          startDate: null,
          dueDate: null,
        }),
      ],
      ["solo", row({ itemId: "solo", startDate: null, dueDate: null })],
    ]);
    expect(groupStartOf(byId.get("kid")!, byId)).toBe("2026-12-01T09:00");
    expect(groupStartOf(byId.get("solo")!, byId)).toBeNull();
  });

  it("F11 initialOf 首字符;空安全", () => {
    expect(initialOf("老大")).toBe("老");
    expect(initialOf("  Bob ")).toBe("B");
    expect(initialOf(null)).toBe("");
    expect(initialOf("  ")).toBe("");
  });

  // YPJ-517(spec 0302 §1.1 / SRS §12-D1)
  it("F12 dueOnlyOf:有 due 无 start 的叶行入尾条;父行/无日期/正常条不入", () => {
    const rows = [
      row({ itemId: "dirty", number: "YPJ-2", startDate: null }),
      row({ itemId: "ok" }),
      row({ itemId: "none", startDate: null, dueDate: null }),
      row({ itemId: "parent", startDate: null }),
      row({ itemId: "kid", parentItemId: "parent" }),
    ];
    expect(dueOnlyOf(rows).map((r) => r.itemId)).toEqual(["dirty"]);
  });

  it("F13 dueOnlyOf 按 number 自然序;与 unscheduledOf 互斥(N 不变)", () => {
    const rows = [
      row({ itemId: "a", number: "YPJ-10", startDate: null }),
      row({ itemId: "b", number: "YPJ-9", startDate: null }),
      row({ itemId: "c", number: "YPJ-1", startDate: null, dueDate: null }),
    ];
    expect(dueOnlyOf(rows).map((r) => r.number)).toEqual(["YPJ-9", "YPJ-10"]);
    expect(unscheduledOf(rows).map((r) => r.itemId)).toEqual(["c"]);
  });

  it("F14 hasEstimate:值与单位都齐才算(517 可拖条件)", () => {
    expect(hasEstimate(row({ estimateValue: 3, estimateUnit: "hour" }))).toBe(
      true,
    );
    expect(hasEstimate(row({ estimateValue: null }))).toBe(false);
    expect(hasEstimate(row({ estimateValue: 3, estimateUnit: null }))).toBe(
      false,
    );
    expect(hasEstimate(row())).toBe(false); // 字段缺省 = 无预估
  });
});
