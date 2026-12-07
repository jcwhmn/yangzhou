package yangzhou.api.business.workday

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * YPJ-208(spec 0138 切片 b):按工作日历做时长换算的纯函数。
 * dueFrom(start, hours):从 start 起把 hours 铺进工作时段(每日 workdayStart→workdayEnd);
 * start 早于开工按开工起算,在收工后则顺延次日开工;当日剩余不足顺延次日;
 * 恰好铺满当日收工时返回当日收工时刻。周六日照算(节假日/双休日历另票)。
 * 非正时长返回 start。
 * SRS v4 §3.2(2026-11-21 拍板):工作制缺省 24h——两端均为 00:00 视为全天窗
 * (workdayEnd 24:00 解析为 MIDNIGHT),此时 dueFrom=钟表加法、hoursBetween=钟表差。
 * spec 0259(YPJ-400):午休/休息窗为不可做事时间——一天拆成 [开工, 休息起) + [休息止, 收工)
 * 两段可用区间;dueFrom 不把小时铺进休息窗,hoursBetween 反向同样不计(保往返自洽)。
 * 全天窗禁配休息窗(Project 侧先拦,此处 require 兜底)。
 */
class WorkdayCalculator(
    val workdayStart: LocalTime,
    val workdayEnd: LocalTime,
    /** YPJ-226(spec 0163):工作制(work mode)= 跳周末(窗口正交:全天窗+跳周末 = 只折周末);墙钟制(wall)= 周六日照算(原行为)。 */
    val skipWeekends: Boolean = false,
    val breakStart: LocalTime? = null,
    val breakEnd: LocalTime? = null,
) {
    /** 全天窗判定:两端均为 00:00(“24:00”存值解析为 MIDNIGHT)。 */
    val isFullDay: Boolean = workdayStart == LocalTime.MIDNIGHT && workdayEnd == LocalTime.MIDNIGHT

    init {
        require((breakStart == null) == (breakEnd == null)) { "breakStart/breakEnd 必须成对" }
        require(isFullDay || workdayStart < workdayEnd) { "workdayStart 必须早于 workdayEnd(全天窗除外)" }
        if (breakStart != null && breakEnd != null) {
            require(!isFullDay) { "全天窗(00:00-24:00)不可配置休息窗" }
            require(breakStart < breakEnd) { "breakStart 必须早于 breakEnd($breakStart >= $breakEnd)" }
            require(breakStart >= workdayStart && breakEnd <= workdayEnd) { "休息窗须落在工作窗内" }
        }
    }

    /** 当日窗终点:全天窗 = 次日零点,否则当日 workdayEnd。 */
    private fun dayEndOf(day: LocalDate): LocalDateTime = if (isFullDay) day.plusDays(1).atStartOfDay() else day.atTime(workdayEnd)

    /** 当日可用段:无休息窗 = 整窗一段;有休息窗 = 午休前后两段。 */
    private fun segmentsOf(day: LocalDate): List<Pair<LocalDateTime, LocalDateTime>> {
        val bs = breakStart
        val be = breakEnd
        return if (bs == null || be == null) {
            listOf(day.atTime(workdayStart) to dayEndOf(day))
        } else {
            listOf(day.atTime(workdayStart) to day.atTime(bs), day.atTime(be) to dayEndOf(day))
        }
    }

    fun dueFrom(
        start: LocalDateTime,
        hours: Double,
    ): LocalDateTime {
        if (hours <= 0.0) return start
        var day = start.toLocalDate()
        var remainingMin = Math.round(hours * 60)
        while (true) {
            if (!(skipWeekends && day.dayOfWeek.value >= 6)) {
                for ((segStart, segEnd) in segmentsOf(day)) {
                    val cursor = maxOf(start, segStart)
                    if (cursor >= segEnd) continue
                    val available = Duration.between(cursor, segEnd).toMinutes()
                    if (remainingMin >= available) {
                        remainingMin -= available
                        if (remainingMin == 0L) return segEnd
                    } else {
                        return cursor.plusMinutes(remainingMin)
                    }
                }
            }
            day = day.plusDays(1)
        }
    }

    /** YPJ-243(spec 0150):dueFrom 的逆——[start, due] 落在可用段内的时长(逐日逐段 [max(start,段始), min(due,段末)] 累加);due<=start 返回 0;周六日照算同 dueFrom。 */
    fun hoursBetween(
        start: LocalDateTime,
        due: LocalDateTime,
    ): Double {
        if (!due.isAfter(start)) return 0.0
        var day = start.toLocalDate()
        var totalMin = 0L
        while (day <= due.toLocalDate()) {
            if (!(skipWeekends && day.dayOfWeek.value >= 6)) {
                for ((segStart, segEnd) in segmentsOf(day)) {
                    val s = maxOf(start, segStart)
                    val e = minOf(due, segEnd)
                    if (e.isAfter(s)) totalMin += Duration.between(s, e).toMinutes()
                }
            }
            day = day.plusDays(1)
        }
        return totalMin / 60.0
    }
}
