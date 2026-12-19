import { type Signal } from "@/components/Verdict";
import { type GroupDto } from "@/lib/sprints";

export type Sprint = {
  sprintId: string;
  name: string;
  status: string;
  startDate: string | null;
  endDate: string | null;
  parentGroupId: string | null;
  typeKey: string;
  /** YPJ-269(spec 0174):生命周期派生值,GET /groups/{id} 读时算;列表端点恒 null。 */
  createdAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  firstItemStartedAt: string | null;
  lastItemCompletedAt: string | null;
  /** spec 0315(YPJ-464):主题与容量。 */
  theme: string | null;
  capacityValue: number | null;
  capacityUnit: string | null;
};
export type Item = {
  itemId: string;
  number: string;
  parentNumber?: string | null;
  title: string;
  status: string;
  assignee: string | null;
  /** YPJ-311(spec 0191):负责人为停用成员 */
  assigneeDisabled?: boolean;
  priority: string | null;
  dueDate: string | null;
  feasSignal: Signal | null;
  estimateValue?: number | null; // YPJ-216:候选预估快照(已有预估的票不重录)
  estimateUnit?: string | null;
};
export type Status = {
  statusId: string;
  name: string;
  statusType: string;
  position: number;
};
// spec 0097 S3:类型 workflow(GET /group-types/{typeKey}/workflow),按钮按出边渲染;
// spec 0200:出边 +label/icon(0115 字段,后端 GroupTransitionDto 已返回,按钮文案优先取数)
export type TypeWorkflow = {
  name: string;
  statusType: string;
  transitions: {
    function: string;
    target: string;
    label?: string | null;
    icon?: string | null;
  }[];
};
export type Candidate = {
  itemId: string;
  number: string;
  title: string;
  status: string;
  assignee: string | null;
  estimateValue?: number | null; // YPJ-216:已有预估的票不重录(重录会触发互算改 due)
  estimateUnit?: string | null;
};
// spec 0203(YPJ-331):曾属本组候选(完成处置散落票,重开组拉回段);currentGroupName null=Backlog
export type FormerCandidate = Candidate & {
  currentGroupName: string | null;
};
// 0106:组完成后的非终态成员处置(rows 默认全转入目标组,逐行可覆写回 Backlog;D2/D3)
export type Disp = {
  // spec 0232(YPJ-362):行带 number——编号是首要识别信号,标题可重复/可改名
  rows: { itemId: string; number: string; title: string; toBacklog: boolean }[];
  actives: Sprint[];
  planned: Sprint[];
  typeName: string;
  pick: string;
  newName: string;
  // spec 0200:未知 fn(如 cancel)到 FINAL 的处置流按边自身 fn 发动作;缺省走 finalFnOf()
  fn?: string;
};

/** YPJ-582 S2(spec 0348):`GET /groups/{id}/page` 聚合响应(组页首屏一次拿全)。 */
export type SprintTimelineRow = {
  objectId: string;
  kind: string;
  createdAt: string;
  from?: string | null;
  to?: string | null;
  source?: string | null;
  itemTitle?: string | null;
  itemNumber?: number | null;
  action?: string | null;
  reason?: string | null;
  actor?: string | null;
};

/** 燃尽序列;组无起止日期时聚合端点返 null(不再让前端打 /metrics/burndown 拿 400)。 */
export type BurndownPoint = { date: string; remaining: number };

export type Burndown = {
  ideal: BurndownPoint[];
  actual: BurndownPoint[];
};

export type GroupPage = {
  /** 线型 = 统一组 DTO(`groupId`);Sprint 语义 sprintId 由 useSprintData 走 toSprint 映射(YPJ-582 返工:此前直接把 DTO 当 Sprint 用,sprintId 恒 undefined) */
  group: GroupDto;
  typeName: string | null;
  typeLevel: number | null;
  groups: GroupDto[];
  items: Item[];
  workflow: TypeWorkflow[];
  timeline: SprintTimelineRow[];
  burndown: Burndown | null;
  /** YPJ-582(spec 0348):上层类型显示名(null=顶层/平面项目,不渲染选择器)。 */
  parentTypeName: string | null;
  /** 上层组候选(原前端按类型自拉的两条请求,现随组页一条回)。 */
  parentCandidates: GroupDto[];
};
