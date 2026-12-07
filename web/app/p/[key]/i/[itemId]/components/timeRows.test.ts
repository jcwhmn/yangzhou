import { describe, expect, it } from "vitest";

import type { TimeEntry } from "../types";
import { disputedIds } from "./timeRows";

const e = (over: Partial<TimeEntry> & { timeEntryId: string }): TimeEntry => ({
  member: "甲",
  startedAt: "2026-12-07T10:00:00",
  endedAt: "2026-12-07T11:00:00",
  minutes: 60,
  note: null,
  source: "auto",
  ...over,
});

/** spec 0255 §3:auto×同成员 manual 半开重叠 → 标;成员/相接/running/manual×manual → 不标 */
describe("disputedIds", () => {
  it("auto 与同成员 manual 重叠 → 标 auto 行", () => {
    const r = disputedIds([
      e({ timeEntryId: "a" }),
      e({
        timeEntryId: "m",
        source: "manual",
        startedAt: "2026-12-07T10:30:00",
      }),
    ]);
    expect(r).toEqual(new Set(["a"]));
  });

  it("不同成员重叠 → 不标", () => {
    const r = disputedIds([
      e({ timeEntryId: "a" }),
      e({
        timeEntryId: "m",
        member: "乙",
        source: "manual",
        startedAt: "2026-12-07T10:30:00",
      }),
    ]);
    expect(r.size).toBe(0);
  });

  it("手动×手动重叠 → 不标", () => {
    const r = disputedIds([
      e({ timeEntryId: "m1", source: "manual" }),
      e({
        timeEntryId: "m2",
        source: "manual",
        startedAt: "2026-12-07T10:30:00",
      }),
    ]);
    expect(r.size).toBe(0);
  });

  it("首尾相接 → 不标(半开区间)", () => {
    const r = disputedIds([
      e({ timeEntryId: "a" }),
      e({
        timeEntryId: "m",
        source: "manual",
        startedAt: "2026-12-07T11:00:00",
        endedAt: "2026-12-07T12:00:00",
      }),
    ]);
    expect(r.size).toBe(0);
  });

  it("running 行(endedAt=null)不参与", () => {
    const r = disputedIds([
      e({ timeEntryId: "a" }),
      e({ timeEntryId: "m", source: "manual", endedAt: null }),
    ]);
    expect(r.size).toBe(0);
  });

  it("争议 auto 行自己也 running → 不标", () => {
    const r = disputedIds([
      e({ timeEntryId: "a", endedAt: null }),
      e({ timeEntryId: "m", source: "manual" }),
    ]);
    expect(r.size).toBe(0);
  });
});
