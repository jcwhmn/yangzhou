import { describe, expect, it } from "vitest";
import type { GanttRow } from "../../p/[key]/gantt/types";
import { laneEnvelope } from "./laneEnvelope";

const row = (over: Partial<GanttRow>): GanttRow => ({
  itemId: "i",
  parentItemId: null,
  number: "R-1",
  title: "t",
  startDate: null,
  dueDate: null,
  statusName: "To Do",
  statusType: "START",
  overdue: false,
  blocked: false,
  estimateValue: null,
  estimateUnit: null,
  depth: 0,
  actualStart: null,
  actualEnd: null,
  anchorDate: null,
  statusPosition: 0,
  boardOrder: null,
  assigneeName: null,
  checklistDone: null,
  checklistTotal: null,
  totalMinutes: 0,
  baselineStartDate: null,
  baselineDueDate: null,
  ...over,
});

describe("laneEnvelope", () => {
  it("取多行最早起始与最晚结束", () => {
    expect(
      laneEnvelope([
        row({ startDate: "2026-09-01T00:00", dueDate: "2026-09-10T23:59:59" }),
        row({ startDate: "2026-09-11T00:00", dueDate: "2026-09-12T23:59:59" }),
      ]),
    ).toEqual({ start: "2026-09-01T00:00", due: "2026-09-12T23:59:59" });
  });

  it("空行集返回 null", () => {
    expect(laneEnvelope([])).toBeNull();
  });

  it("只有 start 时 start=due", () => {
    expect(laneEnvelope([row({ startDate: "2026-09-05T00:00" })])).toEqual({
      start: "2026-09-05T00:00",
      due: "2026-09-05T00:00",
    });
  });

  it("只有 due 时 start=due", () => {
    expect(laneEnvelope([row({ dueDate: "2026-09-07T23:59:59" })])).toEqual({
      start: "2026-09-07T23:59:59",
      due: "2026-09-07T23:59:59",
    });
  });

  it("无显式 start 用 anchorDate", () => {
    expect(
      laneEnvelope([
        row({
          anchorDate: "2026-09-03T00:00",
          dueDate: "2026-09-04T23:59:59",
        }),
      ]),
    ).toEqual({ start: "2026-09-03T00:00", due: "2026-09-04T23:59:59" });
  });

  it("actual 起止超出计划区间时纳入包络", () => {
    expect(
      laneEnvelope([
        row({
          startDate: "2026-09-05T00:00",
          dueDate: "2026-09-07T23:59:59",
          actualStart: "2026-09-02T08:30",
          actualEnd: "2026-09-10T09:00",
        }),
      ]),
    ).toEqual({ start: "2026-09-02T08:30", due: "2026-09-10T09:00" });
  });

  it("无日期行被忽略", () => {
    expect(
      laneEnvelope([
        row({ startDate: "2026-09-01T00:00", dueDate: "2026-09-02T23:59:59" }),
        row({}),
      ]),
    ).toEqual({ start: "2026-09-01T00:00", due: "2026-09-02T23:59:59" });
  });

  it("按时间戳比较时分", () => {
    expect(
      laneEnvelope([
        row({
          startDate: "2026-09-01T08:30",
          dueDate: "2026-09-01T09:00",
        }),
        row({
          startDate: "2026-09-01T08:00",
          dueDate: "2026-09-01T18:00",
        }),
      ]),
    ).toEqual({ start: "2026-09-01T08:00", due: "2026-09-01T18:00" });
  });
});
