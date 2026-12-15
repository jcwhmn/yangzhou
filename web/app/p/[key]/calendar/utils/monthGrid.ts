// YPJ-410(spec 0295 §2.1):月视图纯函数——网格、条占位、格内溢出。零 React、零 IO。
// 日期一律按本地日历日归一(不用 UTC 切片):startDate 形如 "2026-12-15T09:00",时区错位会把条挪一天。

export type DayCell = {
  /** 本地日期(只用到年月日) */
  date: Date;
  /** 是否属于当前月(残日 = false,SRS §5.2 置灰) */
  inMonth: boolean;
};

export type CalendarRow = {
  itemId: string;
  /** 父 id:渲染只用叶,但未排期判定(叶/借锚)需要全量行(spec 0298 §2.1) */
  parentItemId: string | null;
  number: string;
  title: string;
  startDate: string | null;
  dueDate: string | null;
  // YPJ-412(spec 0298):三色/首字母/未排期判定所需
  statusName: string;
  statusType: string | null;
  assigneeName: string | null;
  anchorDate: string | null;
  actualStart: string | null;
  actualEnd: string | null;
  /** YPJ-413(spec 0303):后端已算(now>due 且非 FINAL);红边框+⚠ 前缀 */
  overdue: boolean;
  // YPJ-517(spec 0302 §1.1):抽屉拖入判定「有无预估」;null/缺 = 无预估
  estimateValue?: number | null;
  estimateUnit?: string | null;
};
};

/** 格内最多平铺的条数;超出才出「+N」(spec 0295 §2.3) */
export const MAX_BARS = 3;

const DAY_MS = 24 * 60 * 60 * 1000;

/** 本地日历日 0 点(夏令时安全:倒退 24h 再取整会漂,按日期构造) */
export function dayStart(d: Date): Date {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate());
}

/** "YYYY-MM-DD" 键(本地日历日) */
export function dayKey(d: Date): string {
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${d.getFullYear()}-${m}-${day}`;
}

/** ISO datetime → 本地日历日;坏值 → null */
export function parseDay(iso: string | null): Date | null {
  if (!iso) return null;
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? null : dayStart(d);
}

/** 周起始日归一:ISO 1=周一…7=周日;非法(契约 CHECK 已挡,防御)回周一 */
export function normalizeWeekStartDay(n: number | null | undefined): number {
  return n !== null && n !== undefined && n >= 1 && n <= 7 ? n : 1;
}

/**
 * 月历 6 行 × 7 列(SRS §4.2):列序按项目周起始日(YPJ-411 落地后消费,缺省周一)。
 * 首格 = 该月 1 日所在周的周起始日。
 */
export function buildMonthGrid(
  year: number,
  month: number,
  weekStartDay: number = 1,
): DayCell[] {
  const first = new Date(year, month, 1);
  const offset = (first.getDay() - normalizeWeekStartDay(weekStartDay) + 7) % 7;
  const start = new Date(year, month, 1 - offset);
  return Array.from({ length: 42 }, (_, i) => {
    const date = new Date(
      start.getFullYear(),
      start.getMonth(),
      start.getDate() + i,
    );
    return {
      date,
      inMonth: date.getMonth() === month && date.getFullYear() === year,
    };
  });
}

/**
 * 把条摊到「它覆盖的每个日历日」上(SRS §5.1):
 * start+due → 闭区间逐日;start-only → 只占 start 日;due-only / 无日期 → 不占。
 */
export function placeRows(rows: CalendarRow[]): Map<string, CalendarRow[]> {
  const out = new Map<string, CalendarRow[]>();
  for (const row of rows) {
    const start = parseDay(row.startDate);
    if (!start) continue; // due-only / 无日期:本票不渲染(§3 真值表 #4/#5)
    const due = parseDay(row.dueDate);
    // start-only 单格占位(SRS §3.7);due < start 的坏数据按单格处理,不画反向条
    const last = due && due.getTime() >= start.getTime() ? due : start;
    for (let t = start.getTime(); t <= last.getTime(); t += DAY_MS) {
      const d = new Date(t);
      const key = dayKey(new Date(d.getFullYear(), d.getMonth(), d.getDate()));
      const list = out.get(key) ?? [];
      list.push(row);
      out.set(key, list);
    }
  }
  return out;
}

/** 格内排序(按 startDate 升序;同起点保持输入序) */
function sortByStart(rows: CalendarRow[]): CalendarRow[] {
  return [...rows].sort((a, b) =>
    (a.startDate ?? "").localeCompare(b.startDate ?? ""),
  );
}

/** 格内分栏:前 MAX_BARS 条平铺,其余进溢出列表 */
export function cellLayout(
  dayRows: CalendarRow[],
  maxBars: number = MAX_BARS,
): { visible: CalendarRow[]; overflow: CalendarRow[] } {
  const sorted = sortByStart(dayRows);
  return { visible: sorted.slice(0, maxBars), overflow: sorted.slice(maxBars) };
}
