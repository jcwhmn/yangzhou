// YPJ-413(spec 0303):日历标记归一(纯函数)。语义抄甘特 MilestoneLines(STATUS_ZH/daysText/
// cancelled 过滤/ms 虚线·rel 已发布实线·未发布虚线),落点改月视图日格/周视图列 ——
// 非 xOf 绝对定位,不复用其 x 分层:同日格内 chip 纵向排,>3 只画线(lineOnly)。
import type { MilestoneMarker, ReleaseMarker } from "../../gantt/types";
import { dayKey, parseDay } from "./monthGrid";

export type DayMarker = {
  kind: "ms" | "rel";
  id: string;
  name: string;
  /** 虚=计划时点,实=已发生(线样式;chip 共用色) */
  dashed: boolean;
  /** yyyy-MM-dd,与 dayKey 同形 */
  date: string;
  /** 同日 >3:只画线,chip 位显示「+N」(票面「超 3 层只画线」) */
  lineOnly: boolean;
  /** Link 目标:里程碑 /n、发布 /releases 管理页 */
  href: string;
  tooltipLines: string[];
};

const STATUS_ZH: Record<string, string> = {
  planned: "已规划",
  in_progress: "进行中",
  completed: "已完成",
  cancelled: "已取消",
  released: "已发布",
};

function daysText(days: number | null, overdue: boolean): string | null {
  if (overdue) return "已超期";
  if (days === null) return null;
  return days >= 0 ? `剩 ${days} 天` : `已超 ${-days} 天`;
}

/** 归一为按日分组的标记;date 键 = dayKey 同形(yyyy-MM-dd)。 */
export function buildDayMarkers(
  ms: MilestoneMarker[],
  rel: ReleaseMarker[],
): Map<string, DayMarker[]> {
  const raw: Omit<DayMarker, "lineOnly">[] = [];
  for (const m of ms) {
    if (m.status === "cancelled" || m.targetDate === null) continue;
    const t = daysText(m.daysToTarget, m.overdue);
    raw.push({
      kind: "ms",
      id: m.milestoneId,
      name: m.name,
      dashed: true,
      date: m.targetDate,
      href: "milestones",
      tooltipLines: [
        `类型:里程碑`,
        `状态:${STATUS_ZH[m.status] ?? m.status}`,
        `目标日期:${m.targetDate}`,
        ...(t ? [t] : []),
        ...(m.gateDone !== null && m.gateTotal !== null
          ? [`关口就绪度:${m.gateDone}/${m.gateTotal}`]
          : []),
      ],
    });
  }
  for (const r of rel) {
    if (r.status === "released") {
      // released 只画 releasedDate 实线(targetDate 属历史,不画;甘特 0158 r2 同口径)
      if (r.releasedDate === null) continue;
      raw.push({
        kind: "rel",
        id: r.releaseId,
        name: r.name,
        dashed: false,
        date: r.releasedDate,
        href: "releases",
        tooltipLines: [
          `类型:Release`,
          `状态:已发布`,
          ...(r.targetDate ? [`目标发布日:${r.targetDate}(历史)`] : []),
          `实际发布日:${r.releasedDate}`,
          ...(r.version ? [`版本:${r.version}`] : []),
        ],
      });
    } else {
      if (r.targetDate === null) continue;
      const t = daysText(null, r.overdue);
      raw.push({
        kind: "rel",
        id: r.releaseId,
        name: r.name,
        dashed: true,
        date: r.targetDate,
        href: "releases",
        tooltipLines: [
          `类型:Release`,
          `状态:已规划`,
          `目标发布日:${r.targetDate}`,
          ...(t ? [t] : []),
          ...(r.version ? [`版本:${r.version}`] : []),
        ],
      });
    }
  }
  const byDay = new Map<string, DayMarker[]>();
  for (const m of raw) {
    const list = byDay.get(m.date) ?? [];
    list.push({ ...m, lineOnly: false });
    byDay.set(m.date, list);
  }
  for (const list of byDay.values()) {
    if (list.length > 3) {
      // 同日 >3:全组只画线(chip 位显示「+N」由渲染层取 count)
      for (const m of list) m.lineOnly = true;
    }
  }
  return byDay;
}

/** 被选中 sprint 的 [start,end] 日期键并集(多选叠加;组无 start/end 不画)。 */
export function bandDaysOf(
  sprints: {
    sprintId: string;
    startDate: string | null;
    endDate: string | null;
  }[],
  selectedIds: string[],
  from: Date,
  to: Date,
): Set<string> {
  const sel = new Set(selectedIds);
  const days = new Set<string>();
  for (const sp of sprints) {
    if (!sel.has(sp.sprintId) || !sp.startDate || !sp.endDate) continue;
    const s = parseDay(sp.startDate);
    const e = parseDay(sp.endDate);
    if (!s || !e) continue;
    for (
      let d = new Date(Math.max(s.getTime(), from.getTime()));
      d <= e && d <= to;
      d.setDate(d.getDate() + 1)
    ) {
      days.add(dayKey(d));
    }
  }
  return days;
}
