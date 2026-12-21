package yangzhou.api.business.itemgroup

import yangzhou.persistence.GroupStatusHistory
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-269(spec 0174):组生命周期公式单测——与 item 侧 LifecycleTimes 同构(当前轮起点/最近迁入 FINAL;0262 修订)。 */
class GroupLifecycleTimesTest {
    private val s1 = UUID.randomUUID() // planned(START)
    private val s2 = UUID.randomUUID() // active
    private val s3 = UUID.randomUUID() // completed(FINAL)
    private val startIds = setOf(s1)
    private val finalIds = setOf(s3)

    private val base = Instant.ofEpochSecond(1_700_000_000L)

    private fun row(
        from: UUID?,
        to: UUID,
        offsetMinutes: Long,
    ): GroupStatusHistory = GroupStatusHistory(
        groupObjectId = UUID.randomUUID(),
        fromGroupStatusObjectId = from,
        toGroupStatusObjectId = to,
        source = "action",
        createdAt = base.plusSeconds(offsetMinutes * 60),
    )

    private fun rows(vararg targets: UUID): List<GroupStatusHistory> = targets.mapIndexed { i, t ->
        row(if (i == 0) null else targets[i - 1], t, (i + 1) * 10L)
    }

    private fun at(min: Long) = base.plusSeconds(min * 60)

    @Test
    fun `startedAt_当前轮起点_回退为null_再开始重新打戳`() {
        assertNull(GroupLifecycleTimes.startedAt(rows(s1), startIds, finalIds)) // 仅初始进入
        assertEquals(at(20), GroupLifecycleTimes.startedAt(rows(s1, s2, s3), startIds, finalIds))
        // backward 回 START(尾部 planned)→ 当前轮未开
        assertNull(GroupLifecycleTimes.startedAt(rows(s1, s2, s1), startIds, finalIds))
        // 再 start:取第二次迁出(不是首次)
        assertEquals(at(40), GroupLifecycleTimes.startedAt(rows(s1, s2, s1, s2, s3), startIds, finalIds))
        // FINAL 出边算新一轮(reopen)
        assertEquals(at(40), GroupLifecycleTimes.startedAt(rows(s1, s2, s3, s2), startIds, finalIds))
    }

    /** 0377(YPJ-635):当前轮口径,与 item 侧同改。 */
    @Test
    fun `completedAt_当前轮口径_reopen未再完成null_再完成取新轮`() {
        assertNull(GroupLifecycleTimes.completedAt(rows(s1, s2), finalIds))
        assertEquals(at(30), GroupLifecycleTimes.completedAt(rows(s1, s2, s3), finalIds))
        // completed→reopen→active:上一轮完成时刻不再保留
        assertNull(GroupLifecycleTimes.completedAt(rows(s1, s2, s3, s2), finalIds))
        // 再次完成:新一轮时刻
        assertEquals(at(50), GroupLifecycleTimes.completedAt(rows(s1, s2, s3, s2, s3), finalIds))
    }
}
