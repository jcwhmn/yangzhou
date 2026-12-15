// YPJ-516(spec 0302 §2.1):拖拽纯函数。零 React、零 IO。
// 日期串口径 = 详情页同款本地串 YYYY-MM-DDTHH:mm(0302 §2.2:不 toISOString,UTC 骗人)。
import type { CalendarRow } from "./monthGrid";

/** 本地 datetime 串(详情页 `${startDate}T${startTime}` 同口径,分钟精度) */
export function localStamp(d: Date): string {
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

/**
 * 落点时刻(0302 §1.3 ①):月格 = 当天 workdayStart;小时格 = 所点整点 HH:00。
 * day = "YYYY-MM-DD";workdayStart = "HH:mm"(wall 项目即 "00:00")。
 */
export function dropDateTime(
  day: string,
  hour: number | null,
  workdayStart: string,
): Date {
  const hm =
    hour !== null
      ? `${String(hour).padStart(2, "0")}:00`
      : (workdayStart || "00:00").slice(0, 5);
  return new Date(`${day}T${hm}`);
}

/** 拖入/平移的落点决策(YPJ-518,0302 §2.2):无载荷返回 null;无预估的抽屉拖入 → prompt(弹窗收预估)。 */
export type DropPlan =
  | { kind: "patch"; patch: { startDate: string; dueDate?: string } }
  | { kind: "prompt"; startDate: string }
  | null;

export function planDrop(
  source: "move" | "unscheduled",
  row: Pick<
    CalendarRow,
    "startDate" | "dueDate" | "estimateValue" | "estimateUnit"
  >,
  day: string,
  hour: number | null,
  workdayStart: string,
): DropPlan {
  const dropDt = dropDateTime(day, hour, workdayStart);
  if (source === "unscheduled") {
    const startDate = localStamp(dropDt);
    // 有预估 → 只发 start(后端果随因铺 due);无预估 → 弹窗,拒绝则不落位
    return row.estimateValue != null && row.estimateUnit != null
      ? { kind: "patch", patch: { startDate } }
      : { kind: "prompt", startDate };
  }
  const patch = buildMovePatch(row, dropDt);
  return patch ? { kind: "patch", patch } : null;
}

/**
 * 平移载荷(0302 §1.3 ②):Δ = dropDt - 原开始,双日期同发(两值都生效,不互算);
 * start-only 只发 startDate(恒发 due 会撞双显式 400)。start 缺失/坏值 → null(不产生载荷)。
 */
export function buildMovePatch(
  row: Pick<CalendarRow, "startDate" | "dueDate">,
  dropDt: Date,
): { startDate: string; dueDate?: string } | null {
  const start = row.startDate ? new Date(row.startDate) : null;
  if (!start || Number.isNaN(start.getTime())) return null;
  const delta = dropDt.getTime() - start.getTime();
  const patch: { startDate: string; dueDate?: string } = {
    startDate: localStamp(dropDt),
  };
  const due = row.dueDate ? new Date(row.dueDate) : null;
  if (due && !Number.isNaN(due.getTime())) {
    patch.dueDate = localStamp(new Date(due.getTime() + delta));
  }
  return patch;
}
