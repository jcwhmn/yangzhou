import type { Item, Status } from "../types";

/** spec 0223:详情组件 fixture(只列断言用到的字段,其余给稳定默认)。 */
export function makeItem(over: Partial<Item> = {}): Item {
  return {
    itemId: "i1",
    number: "YPJ-7",
    title: "示例票",
    description: null,
    type: "task",
    status: "To Do",
    assignee: null,
    assigneeDisabled: false,
    parentItemId: null,
    parentNumber: null,
    externalRef: null,
    requirements: [],
    labels: [],
    boardOrder: null,
    attributes: null,
    startDate: null,
    dueDate: null,
    startedAt: null,
    completedAt: null,
    gitRefs: [],
    priority: null,
    estimateValue: null,
    estimateUnit: null,
    sprintId: null,
    sprintName: null,
    milestoneIds: [],
    overdue: false,
    dueSoon: false,
    blocked: false,
    closeReason: null,
    closeNote: null,
    createdAt: "2026-11-01T09:00:00Z",
    ...over,
  };
}

export const STATUSES: Status[] = [
  {
    statusId: "s1",
    name: "To Do",
    statusType: "START",
    position: 1,
    requireCloseReason: false,
  },
  {
    statusId: "s2",
    name: "Doing",
    statusType: "ACTIVE",
    position: 2,
    requireCloseReason: false,
  },
  {
    statusId: "s3",
    name: "Done",
    statusType: "FINAL",
    position: 3,
    requireCloseReason: true,
  },
];
