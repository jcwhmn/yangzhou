import type { Signal } from "@/components/Verdict";

export type Status = {
  statusId: string;
  name: string;
  icon: string | null;
  statusType: string;
  position: number;
  requireCloseReason: boolean; // YPJ-275:迁出到终态时前端须弹窗问关闭理由
};
export type Item = {
  itemId: string;
  parentItemId?: string | null;
  parentNumber?: string | null;
  number: string;
  title: string;
  status: string;
  assignee: string | null;
  assigneeColor: string | null;
  /** YPJ-311(spec 0191):负责人为停用成员 */
  assigneeDisabled?: boolean;
  requirements: { attribute: string; minLevel: number | null }[];
  labels?: string[]; // YPJ-320(spec 0197):标签名,字典序;不进引擎
  feasSignal: Signal | null;
  dueDate: string | null;
  overdue: boolean;
  dueSoon: boolean;
  estimateValue: number | null; // YPJ-186 预估快照
  boardOrder: number | null; // YPJ-238(spec 0166):看板排序记忆(null=未排过,沉底按编号)
  estimateUnit: string | null;
  blocked: boolean;
  blockedBy?: string[]; // YPJ-472(spec 0290 §2.2):未完成前置编号(卡片「等 YPJ-XX」);旧响应缺省 undefined
  sprintName: string | null;
  closeReason: string | null; // YPJ-275:终态票恒非空(后端回填 done);非终态 null
  closeNote: string | null;
  /** YPJ-649(spec 0396):后端派生的纯父票标记(有未删子票);旧响应缺省 undefined */
  container?: boolean;
};

// YPJ-277(spec 0204):[]=全部;["unassigned"]/"blocked" 单元素;否则成员名子集(与 special 互斥);持久化/解析见 filter.ts
export type Filter = string[];
export type SprintLite = {
  sprintId: string;
  name: string;
  status: string;
  parentGroupId: string | null;
};
