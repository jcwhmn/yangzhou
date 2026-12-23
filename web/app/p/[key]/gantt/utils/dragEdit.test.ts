import { describe, expect, it } from "vitest";
import {
  canDrag,
  offsetDays,
  previewLabel,
  previewOffsets,
  shiftDates,
  stretchDates,
} from "./dragEdit";
import { row as makeRow } from "../components/testUtils";

/** spec 0404 TC-A1..A4:可拖性真值表 / 日对齐 / 平移 / 拉伸钳制。 */
const leaf = (over = {}) =>
  makeRow({
    statusType: "ACTIVE",
    startDate: "2026-12-01",
    dueDate: "2026-12-05",
    ...over,
  });

describe("dragEdit", () => {
  it("TC-A1 canDrag:叶 scheduled 非 FINAL 可拖;FINAL/父/due-only/无日不可拖", () => {
    expect(canDrag(leaf(), false)).toBe(true);
    expect(canDrag(leaf({ statusType: "FINAL" }), false)).toBe(false);
    expect(canDrag(leaf(), true)).toBe(false); // 父行
    expect(canDrag(leaf({ startDate: null }), false)).toBe(false); // due-only
    expect(canDrag(leaf({ dueDate: null }), false)).toBe(false);
  });

  it("TC-A2 offsetDays:按日宽四舍五入,半日进位,零宽保护", () => {
    expect(offsetDays(0, 40)).toBe(0);
    expect(offsetDays(39, 40)).toBe(1);
    expect(offsetDays(-39, 40)).toBe(-1);
    expect(offsetDays(80, 40)).toBe(2);
    expect(offsetDays(20, 0)).toBe(0);
  });

  it("TC-A3 shiftDates:两端同移,跨月正确;datetime 原点保留时分", () => {
    expect(shiftDates(leaf(), 3)).toEqual({
      startDate: "2026-12-04",
      dueDate: "2026-12-08",
    });
    expect(shiftDates(leaf(), -1)).toEqual({
      startDate: "2026-11-30",
      dueDate: "2026-12-04",
    });
    expect(shiftDates(leaf({ startDate: null }), 3)).toBeNull();
    expect(
      shiftDates(
        leaf({ startDate: "2026-12-01T09:00", dueDate: "2026-12-05T18:00" }),
        2,
      ),
    ).toEqual({ startDate: "2026-12-03T09:00", dueDate: "2026-12-07T18:00" });
  });

  it("TC-A4 stretchDates:左端钳 ≤ due,右端钳 ≥ start,只发改动字段", () => {
    // 右移左端 10 天 → 越过 due,钳到 due(due 同发原值,防后端按 Estimate 重铺)
    expect(stretchDates(leaf(), "start", 10)).toEqual({
      startDate: "2026-12-05",
      dueDate: "2026-12-05",
    });
    // 左移左端 2 天
    expect(stretchDates(leaf(), "start", -2)).toEqual({
      startDate: "2026-11-29",
      dueDate: "2026-12-05",
    });
    // 右端左移 10 天 → 越过 start,钳到 start
    expect(stretchDates(leaf(), "due", -10)).toEqual({
      dueDate: "2026-12-01",
    });
    expect(stretchDates(leaf(), "due", 2)).toEqual({ dueDate: "2026-12-07" });
  });

  it("TC-A5 preview:平移移 left、左端移 left 并反向加宽、右端只加宽;label 文案", () => {
    expect(previewOffsets("body", 2, 40)).toEqual({ left: 80, width: 0 });
    expect(previewOffsets("start", 2, 40)).toEqual({ left: 80, width: -80 });
    expect(previewOffsets("due", 2, 40)).toEqual({ left: 0, width: 80 });
    expect(previewLabel(leaf(), "body", 1)).toBe("2026-12-02 ~ 2026-12-06");
    expect(previewLabel(leaf(), "start", 1)).toBe("start 2026-12-02");
    expect(previewLabel(leaf(), "due", -1)).toBe("due 2026-12-04");
  });
});
