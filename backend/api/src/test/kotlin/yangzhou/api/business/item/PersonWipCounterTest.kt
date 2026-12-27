package yangzhou.api.business.item

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Nested
import yangzhou.persistence.Item
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** spec 0427(YPJ-659):人 WIP 计数共享口径(开工闸与提名候选同源)。 */
class PersonWipCounterTest {
    private val items = mockk<ItemRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val counter = PersonWipCounter(items, statuses)

    private val projectId = UUID(0, 1)
    private val otherProjectId = UUID(0, 2)
    private val memberId = UUID(0, 10)

    private val active = Status(id = 1, objectId = UUID(0, 100), projectObjectId = projectId, name = "In Progress", statusType = StatusType.ACTIVE)
    private val inReview = Status(id = 2, objectId = UUID(0, 101), projectObjectId = projectId, name = "In Review", statusType = StatusType.ACTIVE)
    private val start = Status(id = 3, objectId = UUID(0, 102), projectObjectId = projectId, name = "To Do", statusType = StatusType.START)

    private fun item(
        id: Long,
        statusId: UUID = active.objectId,
        project: UUID = projectId,
    ) = Item(
        id = id,
        objectId = UUID(0, id),
        projectObjectId = project,
        number = id.toInt(),
        title = "票$id",
        assigneeObjectId = memberId,
        statusObjectId = statusId,
    )

    @Nested
    inner class countActive {
        @Test
        fun `counts only active non-umbrella items of same project, excluding In Review and START`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectId) } returns listOf(start, active, inReview)
            val active1 = item(1)
            val active2 = item(2)
            val umbrella = item(3)
            val review = item(4, inReview.objectId)
            val todo = item(5, start.objectId)
            val cross = item(6, project = otherProjectId)
            every { items.findByAssigneeObjectIdAndDeletedAtIsNull(memberId) } returns listOf(active1, active2, umbrella, review, todo, cross)
            every { items.existsByParentObjectIdAndDeletedAtIsNull(any()) } returns false
            every { items.existsByParentObjectIdAndDeletedAtIsNull(umbrella.objectId!!) } returns true

            assertEquals(2, counter.countActive(projectId, memberId))
        }

        @Test
        fun `excludes current item when requested (start gate behavior)`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectId) } returns listOf(start, active, inReview)
            val current = item(1)
            val other = item(2)
            every { items.findByAssigneeObjectIdAndDeletedAtIsNull(memberId) } returns listOf(current, other)
            every { items.existsByParentObjectIdAndDeletedAtIsNull(any()) } returns false

            assertEquals(1, counter.countActive(projectId, memberId, excludeItemObjectId = current.objectId))
            assertEquals(2, counter.countActive(projectId, memberId))
        }

        @Test
        fun `no active status means zero without scanning items`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectId) } returns listOf(start, inReview)

            assertEquals(0, counter.countActive(projectId, memberId))
        }
    }
}
