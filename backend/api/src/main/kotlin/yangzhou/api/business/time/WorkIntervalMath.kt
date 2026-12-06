package yangzhou.api.business.time

import yangzhou.api.business.workday.WorkdayCalculator
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * spec 0254 v2(YPJ-271):工时区间数学——并集/差集/工作窗裁剪/起点与终点锚。
 * 纯函数、UTC 口径(与报表明细同口径);不碰 Spring/DB。
 */
private val UTC = ZoneOffset.UTC

/** 半开区间 [start, end)。 */
data class WorkInterval(val start: Instant, val end: Instant) {
    init {
        require(!end.isBefore(start)) { "end 不得早于 start" }
    }

    val empty: Boolean get() = !end.isAfter(start)

    /** 分钟(向下取整,与 `TimeEntryService.minutesOf` 同口径)。 */
    val minutes: Long get() = Duration.between(start, end).toMinutes()
}

/** 合并重叠与相接的区间(不相交的保持分离);空区间丢弃。 */
fun mergeIntervals(intervals: List<WorkInterval>): List<WorkInterval> {
    val sorted = intervals.filterNot { it.empty }.sortedBy { it.start }
    if (sorted.isEmpty()) return emptyList()
    val out = ArrayList<WorkInterval>()
    var cur = sorted.first()
    for (next in sorted.drop(1)) {
        cur = if (!next.start.isAfter(cur.end)) {
            WorkInterval(cur.start, maxOf(cur.end, next.end))
        } else {
            out += cur
            next
        }
    }
    out += cur
    return out
}

/** 并集总分钟(S1 分支区间 ∪ S2 手工计时 ∪ 起止补录,重合只算一次)。 */
fun unionMinutes(intervals: List<WorkInterval>): Long = mergeIntervals(intervals).sumOf { it.minutes }

/** 从 base 里挖掉 cut 覆盖的部分;结果规范化(有序、不重叠、无空段)。 */
fun subtractIntervals(
    base: List<WorkInterval>,
    cut: List<WorkInterval>,
): List<WorkInterval> {
    val holes = mergeIntervals(cut)
    val out = ArrayList<WorkInterval>()
    for (b in mergeIntervals(base)) {
        var cursor = b.start
        for (h in holes) {
            if (!h.start.isBefore(b.end) || !h.end.isAfter(b.start)) continue // 不相交
            if (h.start.isAfter(cursor)) out += WorkInterval(cursor, minOf(h.start, b.end))
            if (h.end.isAfter(cursor)) cursor = minOf(h.end, b.end)
            if (!cursor.isBefore(b.end)) break
        }
        if (cursor.isBefore(b.end)) out += WorkInterval(cursor, b.end)
    }
    return out.filterNot { it.empty }
}

/**
 * 起点冻结公式(spec 0254 v2-6):UI 建分支取 ref.createdAt;
 * 系统外建的分支(ref.createdAt 晚于 push)回退到「首 commit − lead」。
 */
fun leadStart(
    branchCreatedAt: Instant,
    firstCommitAt: Instant?,
    lead: Duration,
): Instant = firstCommitAt?.let { minOf(branchCreatedAt, it.minus(lead)) } ?: branchCreatedAt

/**
 * 未收口终点(spec 0254 v2-7):idle 兜底 = min(now, max(起点, 末活动) + idle);
 * Done / pr_merged 到达时锚点优先,不走这里。
 */
fun idleEnd(
    start: Instant,
    lastActivityAt: Instant?,
    now: Instant,
    idle: Duration,
): Instant = maxOf(start, minOf(now, maxOf(start, lastActivityAt ?: start).plus(idle)))

/** 裁到工作窗(spec 0254 v2-3):逐日切片,workMode=work 跳周末;成片无整分钟则丢。 */
fun trimToWorkday(
    interval: WorkInterval,
    calendar: WorkdayCalculator,
): List<WorkInterval> {
    if (interval.empty) return emptyList()
    val out = ArrayList<WorkInterval>()
    var day = interval.start.atZone(UTC).toLocalDate()
    val lastDay = interval.end.minusNanos(1).atZone(UTC).toLocalDate()
    while (!day.isAfter(lastDay)) {
        windowOf(day, calendar)?.let { (from, to) ->
            val piece = WorkInterval(maxOf(interval.start, from), minOf(interval.end, to))
            if (!piece.empty && piece.minutes > 0) out += piece
        }
        day = day.plusDays(1)
    }
    return out
}

private fun windowOf(
    day: LocalDate,
    calendar: WorkdayCalculator,
): Pair<Instant, Instant>? {
    if (calendar.skipWeekends && day.dayOfWeek.value >= 6) return null
    val from = day.atTime(calendar.workdayStart).toInstant(UTC)
    val to =
        if (calendar.isFullDay) {
            day.plusDays(1).atStartOfDay().toInstant(UTC)
        } else {
            day.atTime(calendar.workdayEnd).toInstant(UTC)
        }
    return from to to
}
