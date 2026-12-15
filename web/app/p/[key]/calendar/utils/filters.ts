// YPJ-412(spec 0298 §2.2):日历筛选/未排期判定纯函数。零 React、零 IO。
// 负责人/状态多选语义与看板 filter.ts applyFilter 同款:空集 = 全部;跨类 AND。
import type { CalendarRow } from "./monthGrid";

export type CalendarFilter = {
  /** 项目成员 displayName 列表(看板 Filter 语义:空集=全部) */
  assignees: string[];
  /** workflow 状态名列表(空集=全部) */
  statuses: string[];
};

export function applyCalendarFilters(
  rows: CalendarRow[],
  f: CalendarFilter,
): CalendarRow[] {
  let out = rows;
  if (f.assignees.length > 0) {
    out = out.filter(
      (r) => r.assigneeName !== null && f.assignees.includes(r.assigneeName),
    );
  }
  if (f.statuses.length > 0) {
    out = out.filter((r) => f.statuses.includes(r.statusName));
  }
  return out;
}

/** 父链上溯最近祖先 startDate(全链无=null);实现同 gantt/useGanttData.ts(SRS §3.9 借锚判定) */
export function groupStartOf(
  row: CalendarRow,
  byId: Map<string, CalendarRow>,
): string | null {
  let p = row.parentItemId;
  while (p) {
    const parent = byId.get(p);
    if (!parent) break;
    if (parent.startDate) return parent.startDate;
    p = parent.parentItemId;
  }
  return null;
}

/**
 * 未排期口径(SRS §3.9;逐字对齐甘特 useEnvelope 未排期判定,验收 = 计数与甘特一致):
 * 无 start、无 due、叶(无子)、无依赖锚、无 actual 双值、父链无借锚。
 */
export function unscheduledOf(rows: CalendarRow[]): CalendarRow[] {
  const parents = new Set(
    rows.map((r) => r.parentItemId).filter((p): p is string => !!p),
  );
  const byId = new Map(rows.map((r) => [r.itemId, r] as const));
  return rows
    .filter(
      (r) =>
        !r.startDate &&
        !r.dueDate &&
        !parents.has(r.itemId) &&
        !r.anchorDate &&
        !r.actualStart &&
        !r.actualEnd &&
        !groupStartOf(r, byId),
    )
    .sort((a, b) =>
      a.number.localeCompare(b.number, undefined, { numeric: true }),
    ); // SRS §4.4:按 number 排序(自然序,同 useItemNav 惯例)
}

/** 负责人首字符(trim 后第一个字符;空安全) */
export function initialOf(name: string | null): string {
  const s = (name ?? "").trim();
  return s.length > 0 ? Array.from(s)[0]! : "";
}

/**
 * due-only 历史坏数据(SRS §12-D1,YPJ-517):有 due 无 start 的叶行 → 抽屉尾部,不可拖、不计入 N。
 * 父 item 恒不入抽屉(SRS §3.6)。
 */
export function dueOnlyOf(rows: CalendarRow[]): CalendarRow[] {
  const parents = new Set(
    rows.map((r) => r.parentItemId).filter((p): p is string => !!p),
  );
  return rows
    .filter((r) => !r.startDate && !!r.dueDate && !parents.has(r.itemId))
    .sort((a, b) =>
      a.number.localeCompare(b.number, undefined, { numeric: true }),
    );
}

/** 有预估(拖入需预估,SRS §6.4;517 仅放开有预估条,无预估归 518) */
export function hasEstimate(row: CalendarRow): boolean {
  return row.estimateValue != null && row.estimateUnit != null;
}
