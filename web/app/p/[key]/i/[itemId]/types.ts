import { type Signal, type Verdict } from "@/components/Verdict";

export type Status = {
  statusId: string;
  name: string;
  statusType: string;
  position: number;
  requireCloseReason: boolean; // YPJ-275:迁出到终态时前端须弹窗问关闭理由
};

/** YPJ-177(spec 0123):item type 定义(动态下拉)。 */
export type ItemTypeLite = {
  typeKey: string;
  name: string;
  builtin: boolean;
};

export type Item = {
  itemId: string;

  number: string;

  title: string;

  description: string | null;

  type: string;

  status: string;

  assignee: string | null;
  /** YPJ-311(spec 0191):负责人为停用成员 */
  assigneeDisabled?: boolean;
  /** spec 0290(YPJ-470):报告人显示名(null = 未记录) */
  reporter?: string | null;
  reporterColor?: string | null;

  parentItemId: string | null;

  parentNumber?: string | null;

  externalRef: string | null;

  requirements: { attribute: string; minLevel: number | null }[];
  labels?: string[]; // YPJ-320(spec 0197):标签名,字典序;不进引擎

  boardOrder?: number | null; // YPJ-257:看板桶排序键(同看板页口径,spec 0168)

  attributes: { attribute: string; value: string }[] | null;

  startDate: string | null;

  dueDate: string | null;

  startedAt?: string | null; // YPJ-132 派生:首次迁出 START(Instant ISO)

  completedAt?: string | null; // YPJ-132 派生:最近迁入 FINAL(Instant ISO)

  gitRefs: {
    kind: string;
    repo: string;
    ref: string;
    url: string | null;
    state: string | null;
  }[];

  priority: string | null;

  estimateValue: number | null; // YPJ-186 预估快照

  estimateUnit: string | null;

  container: boolean; // spec 0276(YPJ-421):有未删子票的父票(派生,不落库)

  sprintId: string | null;

  sprintName: string | null;

  /** 票 2(US-M7):gate 多归属回显。 */

  milestoneIds: string[];

  overdue: boolean;

  dueSoon: boolean;

  blocked: boolean;

  closeReason: string | null; // YPJ-275:终态票恒非空(后端回填 done);非终态 null

  closeNote: string | null;

  createdAt: string | null;
};

export type SprintLite = { sprintId: string; name: string; status: string };

export type MilestoneLite = {
  milestoneId: string;
  name: string;
  status: string;
};

export type Repo = { repoId: string; repo: string };

export type Attribute = {
  attributeId: string;
  name: string;
  kind: string;
  leveled: boolean;
};

export type Feasibility = {
  itemId: string;

  number: string;

  title: string;

  signal: Signal;

  missingCount: number;

  totalDelta: number;

  verdicts: Verdict[];
};

export type CommitBlock = {
  repo: string;

  ref: string;

  viaPr?: boolean;

  prNumber?: number;

  commits: {
    sha: string;
    message: string;
    author: string | null;
    date: string | null;
    url: string | null;
  }[];
};

export type Activity = {
  objectId: string;

  kind: string;

  oldValue: string | null;

  newValue: string | null;

  reason?: string | null; // spec 0275(YPJ-417):升顶层/挂摘原因(activityReason 渲染尾缀),存量行 null

  /** 操作人公共 UUID(成员 objectId;null = GitHub 动作)。YPJ-189:实值是 UUID,JCW-113 起注解误标 number */
  actorMemberId: string | null;

  createdAt: string;
};

export type ReqRow = { attribute: string; minLevel: number | null };

export type AttrRow = { attribute: string; value: string };

export type CommentDto = {
  commentId: string;
  body: string;
  author: string;
  createdAt: string;
  /** 0399(YPJ-618):最后编辑时刻与「已编辑」标记(后端显式 edited_at 列) */
  updatedAt?: string;
  edited?: boolean;
  /** YPJ-500(spec 0301):评论携带的附件引用(缩略图/下载)。 */
  attachments: AttachmentDto[];
};

export type Dep = {
  dependencyItemId: string;
  itemId: string;
  number: string;
  title: string;
  statusName: string;
  final: boolean;
};

export type ChecklistEntry = {
  checklistItemId: string;
  text: string;
  done: boolean;
};

export type Checklist = {
  entries: ChecklistEntry[];
  doneCount: number;
  totalCount: number;
};

export type TimeEntry = {
  timeEntryId: string;

  member: string;

  startedAt: string;

  endedAt: string | null;

  minutes: number;

  note: string | null;

  /** YPJ-272:manual = 手写/已冻结;auto = 分支区间派生(重算可重建) */
  source: "manual" | "auto";
};

export type SuggestedEntry = {
  repo: string;

  ref: string;

  commitCount: number;

  startedAt: string;

  endedAt: string;

  note: string;
};

/** YPJ-661(spec 0423):工时三口径(分支跨度/人时/阶段历时)。 */
export type TimeLog = {
  entries: TimeEntry[];
  totalMinutes: number;
  humanMinutes: number;
  branchSpanMinutes: number;
};

export type PhaseSegment = {
  statusId: string;
  statusName: string;
  statusType: string;
  enteredAt: string;
  exitedAt: string | null;
  durationSeconds: number;
  ongoing: boolean;
};

export type StatusDuration = {
  statusId: string;
  statusName: string;
  statusType: string;
  totalSeconds: number;
  visitCount: number;
  openCount: number;
  avgSeconds: number;
};

export type ItemPhaseDurations = {
  itemId: string;
  asOf: string;
  totalSeconds: number;
  phases: PhaseSegment[];
  byStatus: StatusDuration[];
};

export type ProjectPhaseDurations = {
  projectKey: string;
  asOf: string;
  statuses: StatusDuration[];
};

export const activityLabel: Record<string, string> = {
  created: "创建",

  status_changed: "状态变更",

  title_changed: "标题变更",

  description_changed: "描述变更",

  assigned: "指派",

  unassigned: "取消指派",

  // spec 0290(YPJ-470):报告人变更(old → new;同值不写,见 ItemService.setReporter)
  reported: "报告人变更",
  requirement_changed: "需求变更",

  github_status_changed: "GitHub 流转",

  ci_failed: "CI 失败", // spec 0294(YPJ-484)

  github_branch_created: "GitHub 分支",

  dates_changed: "日期变更",

  attribute_changed: "属性变更",

  label_changed: "标签变更",

  membership_changed: "归属变更", // YPJ-330(spec 0202):old=来源组/Backlog,new=去向组/Backlog(处置尾缀理由),ActivityTab 通用 old→new 渲染
  // spec 0247(YPJ-161):完成父 item 时子树升为顶层
  children_promoted: "子条目升为顶层", // 父侧:new = 被升编号清单

  parent_promoted: "脱离原父", // 子条目侧:old = 原父编号;spec 0275 起标签中性,原因看 reason 尾缀(存量行文案在 newValue 天然兼容)

  parent_attached: "子条目挂入", // spec 0275 父侧:new = 子编号

  parent_detached: "子条目移出", // spec 0275 父侧:old = 子编号

  parent_changed: "父条目变更", // spec 0247 D5:old = 原父编号(null=原本无父),new = 新父编号

  // spec 0271(YPJ-388):删除/恢复在子树根条目一行;new = 「含 N 个子条目」,叶子 null
  deleted: "删除",

  restored: "恢复",

  type_changed: "类型变更",

  priority_changed: "优先级变更", // old/new = P0–P3 或「无」

  // spec 0273(YPJ-418):清单/依赖留痕(勾选与改文本不记)
  checklist_added: "清单新增", // new = 条目文本

  checklist_removed: "清单删除", // old = 条目文本

  dependency_added: "依赖新增", // new = 对方编号 YPJ-N

  auto_rescheduled: "依赖联动平移", // YPJ-212(spec 0416):old/new = 平移前后日期区间

  // spec 0424(YPJ-657):参与者增删(old/new = 成员显示名(roleKey))
  participant_added: "参与者新增",

  participant_removed: "参与者移出",

  dependency_removed: "依赖移除", // old = 对方编号 YPJ-N

  // spec 0274(YPJ-419):里程碑/发布挂摘,old/new = 名称
  milestone_changed: "里程碑变更", // new = 里程碑名(加入);old = 里程碑名(移出)

  release_changed: "发布变更", // new = 发布名(挂上);old = 发布名(摘除)

  // spec 0278(YPJ-389):关联留痕,old/new = 对方编号 YPJ-N
  relation_added: "关联新增",

  relation_removed: "关联移除",

  // spec 0281(YPJ-423):工时手动动作留痕(原则:用户可达操作全留痕)
  time_logged: "工时补录", // new = 「N 分钟」或起止 ISO
  time_started: "开始计时", // new = 开始时刻
  time_stopped: "停止计时", // old = 开始时刻,new = 结束时刻(含开新自动停旧)
  time_edited: "工时修改", // old = 原分钟,new = 新分钟(备注更新缀注)
  time_deleted: "工时删除", // old = 被删区间·分钟

  // spec 0422 / 0428(YPJ-658 / YPJ-660):提名链路留痕
  nominated: "提名发起",
  nomination_accepted: "提名接受",
  nomination_declined: "提名拒绝",
  nomination_cancelled: "提名作废", // reason 尾缀区分 claimed/reassigned/superseded/item_closed/item_deleted/nominee_disabled/nominator_removed
  nomination_expired: "提名过期",
  nomination_reminder: "待提名提醒", // 兜底提醒留痕兼去重(spec 0428 §4)
};

// spec 0275(YPJ-417):reason 尾缀文案(存量行 reason=null 不渲染)
export const activityReason: Record<string, string> = {
  detach_manual: "手动移出",
  promote_auto: "原父已完成",
  promote_restore: "恢复时原父已完成",
  attach_manual: "手动挂入",
  // spec 0422 / 0428(YPJ-658 / YPJ-660):提名作废原因
  claimed: "已被认领",
  reassigned: "已被改派",
  superseded: "已被其它提名取代",
  item_closed: "票已完结",
  item_deleted: "票已删除",
  nominee_disabled: "被提名者已停用",
  nominator_removed: "提名者已离开项目",
};

// 编号直达(YPJ-63):uuid 直通;编号经现有 /api/search 精确解析,地址栏保持编号

export const UUID_RE =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export type SearchHit = { itemId: string; number: string; projectKey: string };

/** YPJ-500 S1:item 附件(元数据;字节在 S3 presign 直传直取) */
export type AttachmentDto = {
  attachmentId: string;
  filename: string;
  contentType: string;
  sizeBytes: number;
};

export type AttachmentUploaded = AttachmentDto & { uploadUrl: string };

/** YPJ-580 S3(spec 0344):详情页首屏聚合响应(`include` 未请求的段缺省不出现) */
export type Participant = {
  participantId: string;
  memberId: string;
  memberName: string;
  roleId: string;
  roleKey: string;
  source: string;
  addedAt: string;
};

export type RoleLite = {
  roleId: string;
  key: string;
};

/** spec 0427(YPJ-659):提名候选行(排序与 /candidates 同源 + WIP/已提名上下文)。 */
export type NomineeRow = {
  rank: number;
  memberId: string;
  displayName: string;
  virtual: boolean;
  signal: string;
  missingCount: number;
  totalDelta: number;
  wipCount: number;
  wipWarning: boolean;
  alreadyNominated: boolean;
};

export type ItemDetail = {
  item: Item;
  comments?: CommentDto[];
  attachments?: AttachmentDto[];
  checklist?: Checklist;
  dependencies?: { dependencies: Dep[]; blocked: boolean };
  time?: TimeLog;
  release?: {
    releaseId: string | null;
    releases: { releaseId: string; name: string; status: string }[];
  };
  subitems?: SubitemIndex[];
  nav?: {
    source: "board" | "backlog" | "group" | "none";
    items: Item[];
    groupId?: string | null;
  };
  participants?: Participant[];
};

/** YPJ-580 S3(spec 0344):聚合里的子条目段 = 项目全量票的 6 字段投影(客户端筛直接子/编号直达/子树处置) */
export type SubitemIndex = {
  itemId: string;
  number: string;
  title: string;
  parentItemId: string | null;
  status: string;
  overdue: boolean;
};
