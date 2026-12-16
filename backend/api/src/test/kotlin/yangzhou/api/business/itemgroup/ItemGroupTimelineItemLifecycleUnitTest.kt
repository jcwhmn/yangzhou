package yangzhou.api.business.itemgroup

import io.mockk.every
import yangzhou.persistence.ItemGroupMemberHistory
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.StatusType
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0314(YPJ-539):组时间线第四源——item 级 started/completed 事件(真值表 4 条分支)。 */
class ItemGroupTimelineItemLifecycleUnitTest : ItemGroupServiceFixture() {
    private val toDo = UUID(0, 101)
    private val inProgress = UUID(0, 102)
    private val done = UUID(0, 103)
    private val itemId = UUID(0, 50)

    private fun history(
        to: UUID,
        at: Instant,
        from: UUID? = null,
    ) = ItemStatusHistory(
        itemObjectId = itemId,
        fromStatusObjectId = from,
        toStatusObjectId = to,
        source = "action",
        createdAt = at,
    )

    private fun arrange(histories: List<ItemStatusHistory>): List<yangzhou.api.business.itemgroup.ItemGroupService.GroupTimelineDto> {
        val g = group("S1")
        val gid = g.objectId!!
        every { projects.findByKey("CHE") } returns project
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groups.findAllByObjectIdIn(any()) } returns emptyList()
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(statusHistory(toStatusObjectId = UUID(0, 201), groupObjectId = gid, at = fixedInstant, source = "created"))
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START, objectId = UUID(0, 201)))
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = itemId, addedAt = fixedInstant))
        every { itemRepo.findAllByObjectIdIn(setOf(itemId)) } returns listOf(item(itemId, title = "票A"))
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns
            listOf(
                status("To Do", StatusType.START, objectId = toDo),
                status("In Progress", StatusType.ACTIVE, objectId = inProgress),
                status("Done", StatusType.FINAL, objectId = done),
            )
        every { itemStatusHistories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(setOf(itemId)) } returns histories
        return service.getGroupTimeline("CHE", gid)
    }

    @Test
    fun startOutOfStartStateProducesStarted() {
        val out = arrange(listOf(history(to = inProgress, at = fixedInstant.plusSeconds(10), from = toDo)))
        val started = out.filter { it.kind == "item" && it.action == "started" }
        assertEquals(1, started.size)
        assertEquals(fixedInstant.plusSeconds(10).toString(), started.single().createdAt)
        assertEquals(1, started.single().itemNumber)
        assertEquals("票A", started.single().itemTitle)
        assertTrue(out.none { it.action == "completed" })
    }

    @Test
    fun reachingFinalProducesCompleted() {
        val out = arrange(listOf(history(to = done, at = fixedInstant.plusSeconds(20), from = inProgress)))
        val completed = out.filter { it.kind == "item" && it.action == "completed" }
        assertEquals(1, completed.size)
        assertEquals(fixedInstant.plusSeconds(20).toString(), completed.single().createdAt)
        // 从 ACTIVE 迁入 FINAL:不产 started(起点判据是迁出 START/FINAL)
        assertTrue(out.none { it.kind == "item" && it.action == "started" })
    }

    @Test
    fun startToFinalDirectJumpProducesBothAtSameInstant() {
        val at = fixedInstant.plusSeconds(30)
        val out = arrange(listOf(history(to = done, at = at, from = toDo)))
        val itemRows = out.filter { it.kind == "item" }
        assertEquals(setOf("started", "completed"), itemRows.mapNotNull { it.action }.toSet())
        assertEquals(2, itemRows.size)
        assertTrue(itemRows.all { it.createdAt == at.toString() })
    }

    @Test
    fun reopeningDoesNotProduceStartedAndBackToStartProducesNothing() {
        // Done → To Do(迁入 START):不产事件
        val out = arrange(listOf(history(to = toDo, at = fixedInstant.plusSeconds(40), from = done)))
        assertTrue(out.none { it.kind == "item" })
    }

    @Test
    fun reopenThenFinishProducesStartedForNewRound() {
        val out =
            arrange(
                listOf(
                    history(to = inProgress, at = fixedInstant.plusSeconds(10), from = toDo),
                    history(to = done, at = fixedInstant.plusSeconds(20), from = inProgress),
                    history(to = inProgress, at = fixedInstant.plusSeconds(30), from = done), // 重开(FINAL 出边)
                    history(to = done, at = fixedInstant.plusSeconds(40), from = inProgress),
                ),
            )
        val itemRows = out.filter { it.kind == "item" }
        assertEquals(listOf("started", "completed", "started", "completed"), itemRows.sortedBy { it.createdAt }.mapNotNull { it.action })
        assertEquals(2, itemRows.count { it.action == "completed" })
    }
}
