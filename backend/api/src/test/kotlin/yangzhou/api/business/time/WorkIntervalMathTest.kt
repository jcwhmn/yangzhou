package yangzhou.api.business.time

import org.junit.jupiter.api.Nested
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
    inner class subtractFullyContainedRest {

        // spec 0258 真值表:工作窗 08-12 / 14-18,午休 12-14(用户拍板三例)
        private val ws = LocalTime.parse("08:00")
        private val we = LocalTime.parse("18:00")

        private fun restOf(
            startIso: String,
            endIso: String,
            breakStart: LocalTime? = LocalTime.parse("12:00"),
            breakEnd: LocalTime? = LocalTime.parse("14:00"),
        ): List<WorkInterval> = restWindowsFor(WorkInterval(at(startIso), at(endIso)), ws, we, skipWeekends = false, breakStart, breakEnd)

        @Test
        fun `should subtract fully contained lunch break from segment`() {
            // 用户例 1:11:00→14:10 全包午休 12-14 → 1h10
            val out = subtractFullyContainedRest(
                WorkInterval(at("2026-12-07T11:00:00Z"), at("2026-12-07T14:10:00Z")),
                restOf("2026-12-07T11:00:00Z", "2026-12-07T14:10:00Z"),
            )

            // 总时长 1h10(封顶前)= 两片;capPieces 按总时长封顶
            assertEquals(
                listOf(
                    WorkInterval(at("2026-12-07T11:00:00Z"), at("2026-12-07T12:00:00Z")),
                    WorkInterval(at("2026-12-07T14:00:00Z"), at("2026-12-07T14:10:00Z")),
                ),
                out,
            )
        }

        @Test
        fun `should not subtract partially overlapped rest`() {
            // 用户例 3:11:00→12:30 只擦到午休开始 → 原样 1h30(部分重叠=加班照算)
            val out = subtractFullyContainedRest(
                WorkInterval(at("2026-12-07T11:00:00Z"), at("2026-12-07T12:30:00Z")),
                restOf("2026-12-07T11:00:00Z", "2026-12-07T12:30:00Z"),
            )

            assertEquals(listOf(WorkInterval(at("2026-12-07T11:00:00Z"), at("2026-12-07T12:30:00Z"))), out)
        }

        @Test
        fun `should subtract full night rest across midnight`() {
            // 17:00→次日 08:30 全包夜间 18-08 → 17-18 + 08-08:30
            val out = subtractFullyContainedRest(
                WorkInterval(at("2026-12-07T17:00:00Z"), at("2026-12-08T08:30:00Z")),
                restOf("2026-12-07T17:00:00Z", "2026-12-08T08:30:00Z", breakStart = null, breakEnd = null),
            )

            assertEquals(
                listOf(
                    WorkInterval(at("2026-12-07T17:00:00Z"), at("2026-12-07T18:00:00Z")),
                    WorkInterval(at("2026-12-08T08:00:00Z"), at("2026-12-08T08:30:00Z")),
                ),
                out,
            )
        }

        @Test
        fun `should keep segment intact when no rest window fits inside`() {
            // 23:00→次日 01:00:无全包窗(旧 trimToWorkday 倒挂点)→ 原样
            val seg = WorkInterval(at("2026-12-07T23:00:00Z"), at("2026-12-08T01:00:00Z"))

            val out = subtractFullyContainedRest(seg, restOf("2026-12-07T23:00:00Z", "2026-12-08T01:00:00Z", breakStart = null, breakEnd = null))

            assertEquals(listOf(seg), out)
        }

        @Test
        fun `rest windows should cover night lunch and weekend candidates`() {
            // 周五 2026-12-04→周一 2026-12-07(work 跳周末):候选含两夜+周六日全日+工作日午休
            val out = restWindowsFor(
                WorkInterval(at("2026-12-04T17:00:00Z"), at("2026-12-07T09:30:00Z")),
                ws,
                we,
                skipWeekends = true,
                LocalTime.parse("12:00"),
                LocalTime.parse("13:00"),
            )

            assertTrue(out.contains(WorkInterval(at("2026-12-05T00:00:00Z"), at("2026-12-06T00:00:00Z"))))
            assertTrue(out.contains(WorkInterval(at("2026-12-06T00:00:00Z"), at("2026-12-07T00:00:00Z"))))
            assertTrue(out.contains(WorkInterval(at("2026-12-04T18:00:00Z"), at("2026-12-05T00:00:00Z"))))
            assertTrue(out.contains(WorkInterval(at("2026-12-04T12:00:00Z"), at("2026-12-04T13:00:00Z"))))
        }

        @Test
        fun `should list no night windows for full day and keep lunch when configured`() {
            // 全天窗(00:00-24:00):无夜间窗,只列午休
            val out = restWindowsFor(
                WorkInterval(at("2026-12-07T11:00:00Z"), at("2026-12-07T15:00:00Z")),
                LocalTime.MIDNIGHT,
                LocalTime.MIDNIGHT,
                skipWeekends = false,
                LocalTime.parse("12:00"),
                LocalTime.parse("13:00"),
            )

            assertEquals(listOf(WorkInterval(at("2026-12-07T12:00:00Z"), at("2026-12-07T13:00:00Z"))), out)
        }

        @Test
        fun `should list only night windows when lunch is not configured`() {
            val out = restWindowsFor(
                WorkInterval(at("2026-12-07T17:00:00Z"), at("2026-12-07T20:00:00Z")),
                ws,
                we,
                skipWeekends = false,
                breakStart = null,
                breakEnd = null,
            )

            assertEquals(
                listOf(
                    WorkInterval(at("2026-12-07T00:00:00Z"), at("2026-12-07T08:00:00Z")),
                    WorkInterval(at("2026-12-07T18:00:00Z"), at("2026-12-08T00:00:00Z")),
                ),
                out,
            )
        }
    }

    @Nested
    inner class capPieces {
        @Test
        fun `should cap total across ordered pieces`() {
            val out = capPieces(listOf(iv("09:00", "10:30"), iv("11:00", "12:30")), Duration.ofHours(2))

            assertEquals(listOf(iv("09:00", "10:30"), iv("11:00", "11:30")), out)
        }

        @Test
        fun `should keep pieces when total under cap`() {
            val out = capPieces(listOf(iv("11:00", "12:00")), Duration.ofHours(2))

            assertEquals(listOf(iv("11:00", "12:00")), out)
        }

        @Test
        fun `should not cap when disabled`() {
            val pieces = listOf(iv("09:00", "15:00"))

            assertEquals(pieces, capPieces(pieces, Duration.ZERO))
            assertEquals(pieces, capPieces(pieces, Duration.ofHours(-1)))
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
