package yangzhou.api.business.time

import org.junit.jupiter.api.Nested
import yangzhou.api.business.workday.WorkdayCalculator
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** spec 0254 v2:区间数学纯函数(spec 0223 惯例:@Nested 方法级 + fixture 函数 + kotlin.test)。 */
class WorkIntervalMathTest {
    @Nested
    inner class mergeIntervals {
        @Test
        fun `should merge overlapping intervals`() {
            val merged = mergeIntervals(listOf(iv("10:00", "12:00"), iv("11:00", "13:00")))

            assertEquals(listOf(iv("10:00", "13:00")), merged)
        }

        @Test
        fun `should merge back to back intervals`() {
            val merged = mergeIntervals(listOf(iv("10:00", "12:00"), iv("12:00", "14:00")))

            assertEquals(listOf(iv("10:00", "14:00")), merged)
        }

        @Test
        fun `should sort and keep disjoint intervals separate`() {
            val merged = mergeIntervals(listOf(iv("15:00", "16:00"), iv("10:00", "11:00")))

            assertEquals(listOf(iv("10:00", "11:00"), iv("15:00", "16:00")), merged)
        }

        @Test
        fun `should drop empty intervals`() {
            val merged = mergeIntervals(listOf(iv("10:00", "10:00"), iv("11:00", "12:00")))

            assertEquals(listOf(iv("11:00", "12:00")), merged)
        }

        @Test
        fun `should return empty for empty input`() {
            assertTrue(mergeIntervals(emptyList()).isEmpty())
        }
    }

    @Nested
    inner class subtractIntervals {
        @Test
        fun `should cut hole in the middle into two pieces`() {
            val left = subtractIntervals(listOf(iv("09:00", "15:00")), listOf(iv("11:00", "12:00")))

            assertEquals(listOf(iv("09:00", "11:00"), iv("12:00", "15:00")), left)
        }

        @Test
        fun `should keep base untouched when disjoint`() {
            val left = subtractIntervals(listOf(iv("09:00", "10:00")), listOf(iv("20:00", "21:00")))

            assertEquals(listOf(iv("09:00", "10:00")), left)
        }

        @Test
        fun `should drop piece fully covered`() {
            val left = subtractIntervals(listOf(iv("09:00", "10:00")), listOf(iv("08:00", "11:00")))

            assertTrue(left.isEmpty())
        }

        @Test
        fun `should handle hole extending past the end`() {
            val left = subtractIntervals(listOf(iv("09:00", "12:00")), listOf(iv("11:00", "20:00")))

            assertEquals(listOf(iv("09:00", "11:00")), left)
        }

        @Test
        fun `should trim edges by multiple holes`() {
            val left =
                subtractIntervals(
                    listOf(iv("09:00", "18:00")),
                    listOf(iv("08:00", "10:00"), iv("12:00", "13:00"), iv("17:00", "20:00")),
                )

            assertEquals(listOf(iv("10:00", "12:00"), iv("13:00", "17:00")), left)
        }
    }

    @Nested
    inner class leadStart {
        @Test
        fun `should use branch createdAt when no commit yet`() {
            val start = leadStart(at("2026-12-07T09:00:00Z"), null, Duration.ofHours(2))

            assertEquals(at("2026-12-07T09:00:00Z"), start)
        }

        @Test
        fun `should keep createdAt when branch made in UI well before first commit`() {
            val start = leadStart(at("2026-12-07T09:00:00Z"), at("2026-12-07T15:00:00Z"), Duration.ofHours(2))

            assertEquals(at("2026-12-07T09:00:00Z"), start)
        }

        @Test
        fun `should fall back to first commit minus lead when createdAt is later than push`() {
            // 系统外建分支:同步落行时间晚于首 commit
            val start = leadStart(at("2026-12-07T12:05:00Z"), at("2026-12-07T12:00:00Z"), Duration.ofHours(2))

            assertEquals(at("2026-12-07T10:00:00Z"), start)
        }

        @Test
        fun `should use commit time when lead is zero`() {
            val start = leadStart(at("2026-12-07T12:05:00Z"), at("2026-12-07T12:00:00Z"), Duration.ZERO)

            assertEquals(at("2026-12-07T12:00:00Z"), start)
        }
    }

    @Nested
    inner class idleEnd {
        private val start = at("2026-12-07T09:00:00Z")
        private val idle = Duration.ofHours(2)

        @Test
        fun `should stop at last commit plus idle`() {
            val end = idleEnd(start, at("2026-12-07T15:00:00Z"), at("2026-12-09T09:00:00Z"), idle)

            assertEquals(at("2026-12-07T17:00:00Z"), end)
        }

        @Test
        fun `should stop at now when now is earlier than idle bound`() {
            val end = idleEnd(start, at("2026-12-07T15:00:00Z"), at("2026-12-07T16:00:00Z"), idle)

            assertEquals(at("2026-12-07T16:00:00Z"), end)
        }

        @Test
        fun `should anchor on start when no activity recorded`() {
            val end = idleEnd(start, null, at("2026-12-09T09:00:00Z"), idle)

            assertEquals(at("2026-12-07T11:00:00Z"), end)
        }

        @Test
        fun `should collapse to start when now is before start`() {
            val end = idleEnd(start, null, at("2026-12-07T08:00:00Z"), idle)

            assertEquals(start, end)
        }
    }

    @Nested
    inner class trimToWorkday {
        @Test
        fun `should keep one piece for full day window`() {
            val pieces = trimToWorkday(iv("09:00", "15:00"), dayWindow())

            assertEquals(listOf(iv("09:00", "15:00")), pieces)
        }

        @Test
        fun `should split across days for a 9 to 18 window`() {
            val pieces = trimToWorkday(WorkInterval(at("2026-12-07T17:00:00Z"), at("2026-12-08T19:00:00Z")), dayWindow("09:00", "18:00"))

            assertEquals(
                listOf(
                    WorkInterval(at("2026-12-07T17:00:00Z"), at("2026-12-07T18:00:00Z")),
                    WorkInterval(at("2026-12-08T09:00:00Z"), at("2026-12-08T18:00:00Z")),
                ),
                pieces,
            )
        }

        @Test
        fun `should skip weekend days in work mode`() {
            // 2026-12-05 周六,06 周日
            val pieces = trimToWorkday(iv("2026-12-05T09:00:00Z", "2026-12-06T12:00:00Z"), dayWindow(skipWeekends = true))

            assertTrue(pieces.isEmpty())
        }

        @Test
        fun `should drop pieces shorter than one minute`() {
            val pieces =
                trimToWorkday(
                    WorkInterval(at("2026-12-07T18:00:00Z"), at("2026-12-07T18:00:30Z")),
                    dayWindow("09:00", "18:00"),
                )

            assertTrue(pieces.isEmpty())
        }

        @Test
        fun `should return empty for empty interval`() {
            val pieces = trimToWorkday(iv("10:00", "10:00"), dayWindow())

            assertTrue(pieces.isEmpty())
        }
    }

    @Nested
    inner class unionMinutes {
        @Test
        fun `should count overlap once`() {
            // 分支 9-15,手工 14-17 → 并集 9-17 = 480 分钟
            val total = unionMinutes(listOf(iv("09:00", "15:00"), iv("14:00", "17:00")))

            assertEquals(480L, total)
        }

        @Test
        fun `should sum disjoint intervals`() {
            val total = unionMinutes(listOf(iv("09:00", "10:00"), iv("14:00", "15:30")))

            assertEquals(150L, total)
        }

        @Test
        fun `should be zero for empty input`() {
            assertEquals(0L, unionMinutes(emptyList()))
        }
    }

    @Nested
    inner class WorkIntervalInit {
        @Test
        fun `should reject end before start`() {
            assertFailsWith<IllegalArgumentException> { WorkInterval(at("2026-12-07T10:00:00Z"), at("2026-12-07T09:00:00Z")) }
        }
    }
}

private fun at(iso: String): Instant = Instant.parse(iso)

/** 同一 UTC 日内的区间:`04:xx` 形式取 2026-12-07 当天;`yyyy-…` 形式直接解析；`+ 1` 表示次日。 */
private fun iv(time: String): WorkInterval = WorkInterval(instantOf(time), instantOf(time))

private fun iv(
    start: String,
    end: String,
): WorkInterval = WorkInterval(instantOf(start), instantOf(end))

private fun instantOf(text: String): Instant = if (text.contains("-")) at(text) else at("2026-12-07T$text:00Z")

private fun dayWindow(
    start: String? = null,
    end: String? = null,
    skipWeekends: Boolean = false,
): WorkdayCalculator = WorkdayCalculator(start?.let { LocalTime.parse(it) } ?: LocalTime.MIDNIGHT, end?.let { LocalTime.parse(it) } ?: LocalTime.MIDNIGHT, skipWeekends)
