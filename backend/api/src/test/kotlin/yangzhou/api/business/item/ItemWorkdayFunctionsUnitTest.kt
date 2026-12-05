package yangzhou.api.business.item

import org.junit.jupiter.api.Nested
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-208(spec 0138):workdayWindowMinutes 每日窗分钟数(与 WorkdayCalculator.isFullDay 同口径;YPJ-379 补单元)。 */
class ItemWorkdayFunctionsUnitTest {
    @Nested
    inner class workdayWindowMinutes {
        @Test
        fun `两端均为零点为全天窗——1440 分钟`() {
            assertEquals(1440L, workdayWindowMinutes(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT))
        }

        @Test
        fun `start 零点而 end 非零点——按窗端差计,不是 1440`() {
            // YPJ-379:补 L1321 组合(ws==MIDNIGHT && we!=MIDNIGHT),00:00–18:00 = 1080
            assertEquals(1080L, workdayWindowMinutes(LocalTime.MIDNIGHT, LocalTime.of(18, 0)))
        }
    }
}
