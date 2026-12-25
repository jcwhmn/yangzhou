package yangzhou.api.business.time

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-661(spec 0423):阶段历时纯函数(相邻迁移差/开放段/重入/回落/聚合)。 */
class PhaseDurationMathTest {
    private val sTodo: UUID = UUID(0, 1)
    private val sDev: UUID = UUID(0, 2)
    private val sQa: UUID = UUID(0, 3)
    private val sDone: UUID = UUID(0, 4)
    private val statuses =
        listOf(
            Status(objectId = sTodo, projectObjectId = UUID(0, 100), name = "To Do", statusType = StatusType.START, position = 0),
            Status(objectId = sDev, projectObjectId = UUID(0, 100), name = "Dev", statusType = StatusType.ACTIVE, position = 1),
            Status(objectId = sQa, projectObjectId = UUID(0, 100), name = "QA", statusType = StatusType.ACTIVE, position = 2),
            Status(objectId = sDone, projectObjectId = UUID(0, 100), name = "Done", statusType = StatusType.FINAL, position = 3),
        )
    private val t0: Instant = Instant.parse("2026-12-20T09:00:00Z")

    private fun h(from: UUID?, to: UUID, at: Instant): ItemStatusHistory = ItemStatusHistory(itemObjectId = UUID(0, 9), fromStatusObjectId = from, toStatusObjectId = to, source = "manual", createdAt = at)

    private fun at(minutes: Long): Instant = t0.plusSeconds(minutes * 60)

    @Nested
    inner class segments {
        @Test
        fun `逐段取相邻迁移时刻差 - 开放段截至 now`() {
            val rows =
                listOf(
                    h(null, sTodo, at(0)),
                    h(sTodo, sDev, at(10)),
                    h(sDev, sQa, at(40)),
                )
            val now = at(70) // QA 开放 30 分钟
            val segs = PhaseDurationMath.segments(rows, sQa, t0)
            assertEquals(3, segs.size)
            assertEquals(sTodo, segs[0].statusId)
            assertEquals(600L, PhaseDurationMath.seconds(segs[0], now))
            assertEquals(sDev, segs[1].statusId)
            assertEquals(1800L, PhaseDurationMath.seconds(segs[1], now))
            assertEquals(sQa, segs[2].statusId)
            assertTrue(segs[2].ongoing)
            assertEquals(1800L, PhaseDurationMath.seconds(segs[2], now))
        }

        @Test
        fun `状态重入按次累加`() {
            val rows =
                listOf(
                    h(null, sTodo, at(0)),
                    h(sTodo, sDev, at(10)),
                    h(sDev, sQa, at(20)),
                    h(sQa, sDev, at(30)),
                    h(sDev, sQa, at(50)),
                )
            val now = at(60)
            val agg = PhaseDurationMath.aggregate(PhaseDurationMath.segments(rows, sQa, t0), now).associateBy { it.statusId }
            assertEquals(2, agg.getValue(sDev).visitCount)
            assertEquals(30 * 60L, agg.getValue(sDev).totalSeconds)
            assertEquals(2, agg.getValue(sQa).visitCount)
            assertEquals(20 * 60L, agg.getValue(sQa).totalSeconds) // 10 + 10
            assertEquals(1, agg.getValue(sQa).openCount)
            assertEquals(10 * 60L, agg.getValue(sQa).avgSeconds)
        }

        @Test
        fun `反向时间戳归零 - 同秒迁移零秒`() {
            val rows = listOf(h(null, sTodo, at(10)), h(sTodo, sDev, at(5)), h(sDev, sQa, at(5)))
            val segs = PhaseDurationMath.segments(rows, sQa, t0)
            assertEquals(0L, PhaseDurationMath.seconds(segs[0], at(10)))
            assertEquals(0L, PhaseDurationMath.seconds(segs[1], at(10)))
        }

        @Test
        fun `无历史行回落当前状态开放段`() {
            val segs = PhaseDurationMath.segments(emptyList(), sDev, t0)
            assertEquals(1, segs.size)
            assertEquals(sDev, segs.single().statusId)
            assertEquals(t0, segs.single().enteredAt)
            assertNull(segs.single().exitedAt)
            assertTrue(segs.single().ongoing)
            assertEquals(600L, PhaseDurationMath.seconds(segs.single(), at(10)))
        }

        @Test
        fun `单票响应 - 段与按状态聚合一致并按 position 排序`() {
            val rows = listOf(h(null, sQa, at(0)), h(sQa, sDev, at(10)))
            val resp = PhaseDurationMath.itemResponse(UUID(0, 9), rows, sDev, t0, statuses, at(20))
            assertEquals(1200L, resp.totalSeconds)
            assertEquals(2, resp.phases.size)
            assertFalse(resp.phases[0].ongoing)
            assertTrue(resp.phases[1].ongoing)
            assertEquals("Dev", resp.byStatus[0].statusName)
            assertEquals("QA", resp.byStatus[1].statusName)
            assertEquals(600L, resp.byStatus[0].totalSeconds)
            assertEquals(600L, resp.byStatus[1].totalSeconds)
            assertEquals(resp.totalSeconds, resp.byStatus.sumOf { it.totalSeconds })
        }
    }
}
