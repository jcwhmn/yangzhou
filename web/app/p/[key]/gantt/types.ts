// 甘特页共享类型与常量(YPJ-249 自 page.tsx 原样搬出,零语义变化)

/** YPJ-260(spec 0408):FS 依赖边(from=前置 dependsOn,to=后继);仅含两端都在本次 rows 内 */
export type GanttDependency = { fromItemId: string; toItemId: string };

export type GanttRow = {
  itemId: string;
  parentItemId: string | null;
  number: string;
  title: string;
  startDate: string | null;
  dueDate: string | null;
  statusName: string;
  statusType: string | null;
  overdue: boolean;
  blocked: boolean;
  estimateValue: number | null;
  estimateUnit: string | null;
  depth: number;
  actualStart: string | null;
  actualEnd: string | null;
  anchorDate: string | null; // YPJ-244(spec 0151):依赖锚点=多前置最晚 due(无 due 退 start);null=无可用前置时间
  /** YPJ-324(spec 0411):看板序排序输入——列序(状态 position)与列内序(boardOrder;null=未排过) */
  statusPosition: number;
  boardOrder: number | null;
  assigneeName: string | null;
  checklistDone: number | null;
  checklistTotal: number | null;
  totalMinutes: number; // YPJ-255(spec 0159):覆盖进度兜底分母用
  baselineStartDate: string | null; // YPJ-210(spec 0412):sprint 开始时的基线起止(无快照 null)
  baselineDueDate: string | null;
  prevSegments?: { startedAt: string; endedAt: string }[]; // 0262(YPJ-377):已闭合轮次(Hover 用,不参与几何)
};

export const DAY = 24 * 60 * 60 * 1000;

// YPJ-219 v2(spec 0140):轴 = 数据锚定(首日 00:00 → 末日 24:00),连续缩放,无语义档位
export const TITLE_W_DEFAULT = 280; // 标题列默认宽(=236 出厂值;237 双击重置回落此值)
export const TITLE_W_MIN = 120;
export const TITLE_W_LS = "yz-gantt-title-w"; // 237:标题列宽 localStorage 记忆键
export const PPD_LS = "yz-gantt-ppd"; // 0165:缩放密度(ppd)跨会话记忆键(YPJ-267 起只作旧键回退)
export const TITLE_W_LS_LEGACY = TITLE_W_LS; // 同上

/** YPJ-267(spec 0414):甘特视图状态按**项目 key** 持久(对齐表格 YPJ-127 的 yz-table-*:<key> 模式)。
 *  集中此处构造,禁止散写字符串。旧单例键(PPD_LS/TITLE_W_LS/session gantt.view)只作一次性回退。 */
export const ganttLs = (key: string) => ({
  view: `yz-gantt-view:${key}`,
  ppd: `yz-gantt-ppd:${key}`,
  titleW: `yz-gantt-title-w:${key}`,
});

/** 旧会话键(YPJ-267 前):只读一次作迁移回退,不再写。 */
export const GANTT_VIEW_LS_LEGACY = "gantt.view";
/** YPJ-267(spec 0414 D2/D4):旧键只迁移一次——已消费标记(旧键不回删,留作考古)。 */
export const GANTT_LEGACY_CONSUMED_LS = "yz-gantt-legacy-consumed";
export const GANTT_VIEW_LEGACY_CONSUMED_SS = "gantt.view.consumed";

/** YPJ-267(spec 0414):甘特视图状态形状(按项目持久于 `yz-gantt-view:<key>`)。
 *  `showCompleted` = 用户手动开合覆盖值(undefined/缺省 = 跟随项目设置 spec 0409)。 */
export type GanttViewState = {
  zoom?: number;
  center?: string;
  scroll?: number;
  scope?: string;
  scopeIds?: string[];
  chain?: boolean;
  showCompleted?: boolean;
};
export const MAX_PPD = 4800; // 缩放上限:YPJ-226 切片3(spec 0163)由 2400 放宽至亚日窗(4800ppd 时 30min=100px);YPJ-230 承诺收窄为缺省态(fit/GANTT_MIN_PPD 约束不变),显式缩放放行
export const GANTT_MIN_PPD = 3; // 缺省视窗 pxPerDay 下限(YPJ-234 拍板案 B 修订:宽区间不把条压没;1 天 ≈ 3px、1 月 ≈ 91px 可读;只约束缺省态,显式缩放仍可压破至 fit)
export const MIN_LABEL_PX = 44; // 刻度标签最小间距
export const ZOOM_STEP = 1.5; // ± 按钮步进系数

export type Tick = { x: number; label: string; key: string };
export type HeaderRow = {
  gran: "year" | "month" | "week" | "day" | "hour";
  ticks: Tick[];
};

// YPJ-221(spec 0158 r2):milestone/release 列表 DTO 前端窄型(泳道/竖线旗标用;列表 API 返回超集,只声明所需字段)
export type MilestoneMarker = {
  milestoneId: string;
  name: string;
  status: string; // planned/in_progress/completed/cancelled
  targetDate: string | null;
  overdue: boolean;
  gateDone: number | null; // 双 null = 零 gate 站
  gateTotal: number | null;
  daysToTarget: number | null; // 负=已超
};
export type ReleaseMarker = {
  releaseId: string;
  name: string;
  version: string | null;
  stage: string | null;
  status: string; // planned/released
  targetDate: string | null;
  releasedDate: string | null;
  overdue: boolean;
};

// estimateUnit 封闭枚举(hour/day/week)的短标(YPJ-204)
export const EST_UNIT_SHORT: Record<string, string> = {
  hour: "h",
  day: "d",
  week: "w",
};
