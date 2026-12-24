import type { GanttRow } from "./types";

/** 甘特单测夹具:GanttRow 22 字段,逐个手写太吵;只覆盖用例关心的字段。 */
export const ganttRow = (p: Partial<GanttRow>): GanttRow => ({
  itemId: "i",
  parentItemId: null,
  number: "YPJ-1",
  title: "t",
  startDate: null,
  dueDate: null,
  statusName: "进行中",
  statusType: "ACTIVE",
  overdue: false,
  blocked: false,
  estimateValue: null,
  estimateUnit: null,
  depth: 0,
  actualStart: null,
  actualEnd: null,
  anchorDate: null,
  assigneeName: null,
  checklistDone: null,
  checklistTotal: null,
  totalMinutes: 0,
  baselineStartDate: null,
  baselineDueDate: null,
  ...p,
});
