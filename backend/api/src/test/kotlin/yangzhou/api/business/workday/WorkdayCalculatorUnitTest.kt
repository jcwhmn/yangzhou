package yangzhou.api.business.workday

import org.junit.jupiter.api.Nested
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** YPJ-208(spec 0138 切片 b):时长铺排纯函数(09:00–18:00 即 8h 工作日)。 */
class WorkdayCalculatorUnitTest {
    private val calc = WorkdayCalculator(LocalTime.of(9, 0), LocalTime.of(18, 0))

    // ---------- SRS v4 §3.2(2026-11-21 拍板):24h 全天窗(两端 00:00)----------

    private val fullDay = WorkdayCalculator(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT)

    // ---------- YPJ-226(spec 0163):工作制 skipWeekends=true(2026-11-20 周五/周一为 11-23/11-25... 用 2026-11 例:11-20=周五,11-21=周六,11-22=周日,11-23=周一) ----------

    private val workMode = WorkdayCalculator(LocalTime.of(9, 0), LocalTime.of(18, 0), skipWeekends = true)

    @Nested
    inner class dueFrom {
        @Test
        fun `全天窗 dueFrom 等于钟表加法——跨零点不折断`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 18, 0, 30),
                fullDay.dueFrom(LocalDateTime.of(2026, 11, 17, 14, 30), 10.0),
            )
        }

        @Test
        fun `全天窗恰好整日——返回次日零点`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 18, 0, 0),
                fullDay.dueFrom(LocalDateTime.of(2026, 11, 17, 0, 0), 24.0),
            )
        }

        @Test
        fun `工作制周五尾量不足——跳周末落到周一`() {
            // 周五 11-20 16:00 剩 2h,当日只余 2h?——用 17:00 起 1h:当日余 1h 恰铺满收工?改为 4h 跨周末
            assertEquals(
                LocalDateTime.of(2026, 11, 23, 12, 0),
                workMode.dueFrom(LocalDateTime.of(2026, 11, 20, 17, 0), 4.0),
            )
        }

        @Test
        fun `工作制 start 落周六——钳到周一开工`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 23, 13, 0),
                workMode.dueFrom(LocalDateTime.of(2026, 11, 21, 10, 0), 4.0),
            )
        }

        @Test
        fun `全天窗加跳周末——铺算跨周末顺延周一,窗口正交 spec 0163`() {
            val fullDaySkip = WorkdayCalculator(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, skipWeekends = true)
            assertEquals(
                LocalDateTime.of(2026, 11, 24, 10, 0),
                fullDaySkip.dueFrom(LocalDateTime.of(2026, 11, 20, 10, 0), 48.0),
            )
        }

        @Test
        fun `当日装得下——从开工起算`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 17, 13, 0),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 9, 0), 4.0),
            )
        }

        @Test
        fun `start 晚于开工——从 start 起算`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 17, 17, 30),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 14, 30), 3.0),
            )
        }

        @Test
        fun `跨日铺排——剩余顺延次日开工`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 18, 15, 30),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 14, 30), 10.0),
            )
        }

        @Test
        fun `恰好铺满前收工——8h 得当日 17 点(9 点开工)`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 17, 17, 0),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 9, 0), 8.0),
            )
        }

        @Test
        fun `start 在收工后或工前——顺延开工起算`() {
            assertEquals(
                LocalDateTime.of(2026, 11, 18, 10, 0),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 20, 0), 1.0),
            )
            assertEquals(
                LocalDateTime.of(2026, 11, 17, 10, 0),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 7, 0), 1.0),
            )
        }

        @Test
        fun `非正时长返回 start`() {
            val t = LocalDateTime.of(2026, 11, 17, 12, 0)
            assertEquals(t, calc.dueFrom(t, 0.0))
            assertEquals(t, calc.dueFrom(t, -1.0))
        }

        @Test
        fun `不足半分钟的时长按 0 分钟铺——返回开工钳制点而非 start`() {
            // YPJ-379:hours=0.004 → round(0.24)=0 分钟,while 不进入;已越过 hours<=0 早退,故得开工 09:00(L40 false 分支)
            assertEquals(
                LocalDateTime.of(2026, 11, 17, 9, 0),
                calc.dueFrom(LocalDateTime.of(2026, 11, 17, 7, 0), 0.004),
            )
        }
    }

    @Nested
    inner class hoursBetween {
        @Test
        fun `全天窗 hoursBetween 等于钟表差`() {
            assertEquals(
                10.0,
                fullDay.hoursBetween(LocalDateTime.of(2026, 11, 17, 14, 30), LocalDateTime.of(2026, 11, 18, 0, 30)),
            )
        }

        @Test
        fun `工作制 hoursBetween 不计周末`() {
            // 周五 18:00 后到周一 09:00:0;周五 16:00→周一 13:00 = 2h + 4h
            assertEquals(
                0.0,
                workMode.hoursBetween(LocalDateTime.of(2026, 11, 20, 18, 0), LocalDateTime.of(2026, 11, 23, 9, 0)),
            )
            assertEquals(
                6.0,
                workMode.hoursBetween(LocalDateTime.of(2026, 11, 20, 16, 0), LocalDateTime.of(2026, 11, 23, 13, 0)),
            )
        }

        // ---------- YPJ-243(spec 0150):hoursBetween(dueFrom 的逆) ----------

        @Test
        fun `当日部分区间`() {
            assertEquals(
                5.0,
                calc.hoursBetween(LocalDateTime.of(2026, 11, 17, 9, 0), LocalDateTime.of(2026, 11, 17, 14, 0)),
            )
        }

        @Test
        fun `跨日累加`() {
            assertEquals(
                13.0, // 周二 9h(09-18)+ 周三 4h(09-13)
                calc.hoursBetween(LocalDateTime.of(2026, 11, 17, 9, 0), LocalDateTime.of(2026, 11, 18, 13, 0)),
            )
        }

        @Test
        fun `同刻与倒挂为 0`() {
            val t = LocalDateTime.of(2026, 11, 17, 12, 0)
            assertEquals(0.0, calc.hoursBetween(t, t))
            assertEquals(0.0, calc.hoursBetween(LocalDateTime.of(2026, 11, 17, 14, 0), t))
        }

        @Test
        fun `收工后起点顺延次日起算`() {
            assertEquals(
                1.0, // 周二 19:00 → 周三 10:00:仅周三 09-10 计 1h
                calc.hoursBetween(LocalDateTime.of(2026, 11, 17, 19, 0), LocalDateTime.of(2026, 11, 18, 10, 0)),
            )
        }

        @Test
        fun `跨周末照算(周六日不跳,同 dueFrom)`() {
            assertEquals(
                20.0, // 周五 17-18=1h + 周六 9h + 周日 9h + 周一 09-10=1h
                calc.hoursBetween(LocalDateTime.of(2026, 11, 20, 17, 0), LocalDateTime.of(2026, 11, 23, 10, 0)),
            )
        }
    }

    @Nested
    inner class isFullDay {
        @Test
        fun `start 零点而 end 非零点——非全天窗,按普通窗折算`() {
            // YPJ-379:补 isFullDay 组合(start==MIDNIGHT && end!=MIDNIGHT);00:00<18:00 合法构造
            val halfWindow = WorkdayCalculator(LocalTime.MIDNIGHT, LocalTime.of(18, 0))
            assertFalse(halfWindow.isFullDay)
            // 17:30 起 1h:当日余 30min,次日 00:00 开工续 30min → 次日 00:30
            assertEquals(
                LocalDateTime.of(2026, 11, 18, 0, 30),
                halfWindow.dueFrom(LocalDateTime.of(2026, 11, 17, 17, 30), 1.0),
            )
        }
    }

    // ---------- spec 0259(YPJ-400):项目午休(休息窗)计入排期换算(工作窗 09:00-18:00,午休 12:00-13:00 → 日净 8h)----------

    private val breakCalc =
        WorkdayCalculator(
            LocalTime.of(9, 0),
            LocalTime.of(18, 0),
            breakStart = LocalTime.of(12, 0),
            breakEnd = LocalTime.of(13, 0),
        )

    private fun dt(
        day: Int,
        hour: Int,
        minute: Int,
    ) = LocalDateTime.of(2026, 11, day, hour, minute)

    @Nested
    inner class 午休铺算 {
        @Test
        fun `T1 铺满上午段 —— 09点00 起 3h 到 12点00`() {
            assertEquals(dt(17, 12, 0), breakCalc.dueFrom(dt(17, 9, 0), 3.0))
        }

        @Test
        fun `T2 跨午休不铺入 —— 09点00 起 5h 到 15点00`() {
            assertEquals(dt(17, 15, 0), breakCalc.dueFrom(dt(17, 9, 0), 5.0))
        }

        @Test
        fun `T3 一天净 8h —— 09点00 起 8h 到 18点00`() {
            assertEquals(dt(17, 18, 0), breakCalc.dueFrom(dt(17, 9, 0), 8.0))
        }

        @Test
        fun `T4 溢出顺延次日 —— 09点00 起 9h 到次日 10点00`() {
            assertEquals(dt(18, 10, 0), breakCalc.dueFrom(dt(17, 9, 0), 9.0))
        }

        @Test
        fun `T5 上午尾段 —— 11点30 起 半小时 到 12点00`() {
            assertEquals(dt(17, 12, 0), breakCalc.dueFrom(dt(17, 11, 30), 0.5))
        }

        @Test
        fun `T6 跨午休接续 —— 11点30 起 2h 到 14点30`() {
            assertEquals(dt(17, 14, 30), breakCalc.dueFrom(dt(17, 11, 30), 2.0))
        }

        @Test
        fun `T7 起点落在午休内 —— 12点30 起 1h 到 14点00`() {
            assertEquals(dt(17, 14, 0), breakCalc.dueFrom(dt(17, 12, 30), 1.0))
        }

        @Test
        fun `T8 收工后顺延 —— 18点00 起 1h 到次日 10点00`() {
            assertEquals(dt(18, 10, 0), breakCalc.dueFrom(dt(17, 18, 0), 1.0))
        }

        @Test
        fun `T9 反向扣午休 —— 11点00~14点00 得 2h`() {
            assertEquals(2.0, breakCalc.hoursBetween(dt(17, 11, 0), dt(17, 14, 0)))
        }

        @Test
        fun `T10 起点在午休内反向 —— 12点30~14点00 得 1h`() {
            assertEquals(1.0, breakCalc.hoursBetween(dt(17, 12, 30), dt(17, 14, 0)))
        }

        @Test
        fun `T11 尾段裁到收工 —— 09点00~19点00 得 8h`() {
            assertEquals(8.0, breakCalc.hoursBetween(dt(17, 9, 0), dt(17, 19, 0)))
        }

        @Test
        fun `T12 往返自洽 —— 铺 8h 再量回 8h`() {
            val start = dt(17, 9, 0)
            assertEquals(8.0, breakCalc.hoursBetween(start, breakCalc.dueFrom(start, 8.0)))
        }

        @Test
        fun `T13 工作制跨周末 —— 周五 17点00 起 2h 到周一 10点00`() {
            val calc =
                WorkdayCalculator(
                    LocalTime.of(9, 0),
                    LocalTime.of(18, 0),
                    skipWeekends = true,
                    breakStart = LocalTime.of(12, 0),
                    breakEnd = LocalTime.of(13, 0),
                )
            assertEquals(dt(23, 10, 0), calc.dueFrom(dt(20, 17, 0), 2.0))
        }
    }

    @Nested
    inner class Init {
        @Test
        fun `非法日历拒绝——收工早于开工`() {
            assertFailsWith<IllegalArgumentException> {
                WorkdayCalculator(LocalTime.of(18, 0), LocalTime.of(9, 0))
            }
        }

        @Test
        fun `午休必须成对`() {
            assertFailsWith<IllegalArgumentException> {
                WorkdayCalculator(LocalTime.of(9, 0), LocalTime.of(18, 0), breakStart = LocalTime.of(12, 0))
            }
        }

        @Test
        fun `午休起止倒挂拒绝`() {
            assertFailsWith<IllegalArgumentException> {
                WorkdayCalculator(
                    LocalTime.of(9, 0),
                    LocalTime.of(18, 0),
                    breakStart = LocalTime.of(13, 0),
                    breakEnd = LocalTime.of(12, 0),
                )
            }
        }

        @Test
        fun `午休超出工作窗拒绝`() {
            assertFailsWith<IllegalArgumentException> {
                WorkdayCalculator(
                    LocalTime.of(9, 0),
                    LocalTime.of(18, 0),
                    breakStart = LocalTime.of(8, 0),
                    breakEnd = LocalTime.of(12, 0),
                )
            }
        }

        @Test
        fun `全天窗禁配午休 —— spec 0259 T16`() {
            assertFailsWith<IllegalArgumentException> {
                WorkdayCalculator(
                    LocalTime.MIDNIGHT,
                    LocalTime.MIDNIGHT,
                    breakStart = LocalTime.of(12, 0),
                    breakEnd = LocalTime.of(13, 0),
                )
            }
        }
    }
}
