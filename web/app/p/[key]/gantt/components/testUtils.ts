import type {
  GanttRow,
  HeaderRow,
  MilestoneMarker,
  ReleaseMarker,
} from "../types";

/** spec 0223:甘特组件 fixture。 */
export function row(over: Partial<GanttRow> = {}): GanttRow {
  return {
    itemId: "i1",
    parentItemId: null,
    number: "YPJ-7",
    title: "示例票",
    startDate: "2026-12-01",
    dueDate: "2026-12-05",
    statusName: "Doing",
    statusType: "ACTIVE",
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
  };
}

export function ms(over: Partial<MilestoneMarker> = {}): MilestoneMarker {
  return {
    milestoneId: "m1",
    name: "M1",
    status: "planned",
    targetDate: "2026-12-03",
    overdue: false,
    gateDone: 1,
    gateTotal: 2,
    daysToTarget: 0,
    ...over,
  };
}

export function rel(over: Partial<ReleaseMarker> = {}): ReleaseMarker {
  return {
    releaseId: "r1",
    name: "v1",
    version: null,
    stage: null,
    status: "planned",
    targetDate: "2026-12-04",
    releasedDate: null,
    overdue: false,
    ...over,
  };
}

export const DAY_ROW: HeaderRow = {
  gran: "day",
  ticks: [
    { x: 10, label: "12-01", key: "d1" },
    { x: 20, label: "12-02", key: "d2" },
  ],
};

export const WEEK_ROW: HeaderRow = {
  gran: "week",
  ticks: [{ x: 20, label: "W48", key: "w1" }],
};

/** 日期 → 确定性 x(日号 × 10),未知/空 → null。 */
export const xOf = (d: string | null) =>
  d ? Number(d.slice(8, 10)) * 10 : null;
