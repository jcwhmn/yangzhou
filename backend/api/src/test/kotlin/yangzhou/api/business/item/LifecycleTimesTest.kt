package yangzhou.api.business.item

import yangzhou.persistence.ItemStatusHistory
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 0262(YPJ-377):item 生命周期公式单测——当前轮起点 + 前导轮段;与 GroupLifecycleTimesTest 同构。 */
class LifecycleTimesTest {
    private val s1 = UUID.randomUUID() // To Do(START)
    private val s2 = UUID.randomUUID() // In Progress(ACTIVE)
    private val s3 = UUID.randomUUID() // Done(FINAL)
    private val startIds = setOf(s1)
    private val finalIds = setOf(s3)

    private val base = Instant.ofEpochSecond(1_700_000_000L)

    private fun row(
        from: UUID?,
        to: UUID,
        offsetMinutes: Long,
    ): ItemStatusHistory = ItemStatusHistory(
        itemObjectId = UUID.randomUUID(),
        fromStatusObjectId = from,
        toStatusObjectId = to,
        source = "move",
        createdAt = base.plusSeconds(offsetMinutes * 60),
    )

    /** 逐条迁移:第 i 条 from = 前一条 to,第 i 条时刻 = (i+1)*10min。 */
    private fun rows(vararg targets: UUID): List<ItemStatusHistory> = targets.mapIndexed { i, t ->
        row(if (i == 0) null else targets[i - 1], t, (i + 1) * 10L)
    }

    private fun at(min: Long) = base.plusSeconds(min * 60)

    @Test
    fun `startedAt_当前轮起点_回退为null_再开始重新打戳`() {
        assertNull(LifecycleTimes.startedAt(rows(s1), startIds, finalIds))
        assertEquals(at(20), LifecycleTimes.startedAt(rows(s1, s2), startIds, finalIds))
        assertEquals(at(20), LifecycleTimes.startedAt(rows(s1, s2, s3), startIds, finalIds))
        // 回退待办:当前轮未开
        assertNull(LifecycleTimes.startedAt(rows(s1, s2, s1), startIds, finalIds))
        // 再开始:取第二次迁出,不是首次
        assertEquals(at(40), LifecycleTimes.startedAt(rows(s1, s2, s1, s2, s3), startIds, finalIds))
    }

    @Test
    fun `startedAt_FINAL出边算新一轮_重开不回退到上一轮`() {
        // completed → active(reopen):起点 = 重开时刻
        assertEquals(at(40), LifecycleTimes.startedAt(rows(s1, s2, s3, s2), startIds, finalIds))
        // 完成后回退待办:当前轮未开
        assertNull(LifecycleTimes.startedAt(rows(s1, s2, s3, s1), startIds, finalIds))
    }

    @Test
    fun `prevSegments_只列已闭合轮次_当前轮不计`() {
        assertEquals(emptyList(), LifecycleTimes.prevSegments(rows(s1), startIds, finalIds))
        assertEquals(emptyList(), LifecycleTimes.prevSegments(rows(s1, s2), startIds, finalIds))
        assertEquals(
            listOf(at(20) to at(30)),
            LifecycleTimes.prevSegments(rows(s1, s2, s1), startIds, finalIds),
        )
        // 完成也算闭合
        assertEquals(
            listOf(at(20) to at(30)),
            LifecycleTimes.prevSegments(rows(s1, s2, s3), startIds, finalIds),
        )
        // 两轮闭合 + 当前轮开:只列前两段
        assertEquals(
            listOf(at(20) to at(30), at(40) to at(50)),
            LifecycleTimes.prevSegments(rows(s1, s2, s1, s2, s1, s2), startIds, finalIds),
        )
    }

    @Test
    fun `completedAt_口径不变_最近迁入FINAL`() {
        assertNull(LifecycleTimes.completedAt(rows(s1, s2), finalIds))
        assertEquals(at(30), LifecycleTimes.completedAt(rows(s1, s2, s3), finalIds))
        assertEquals(at(50), LifecycleTimes.completedAt(rows(s1, s2, s3, s2, s3), finalIds))
    }
}
