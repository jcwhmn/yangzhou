package yangzhou.api.business.standup

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-89 单测补齐:StandupService(三组归类:昨日完成/今日名下/阻塞)。 */
class StandupServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val activities = mockk<ItemActivityRepository>(relaxed = true)
    private val dependencies = mockk<ItemDependencyRepository>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val adminGuard = mockk<AdminGuard>(relaxed = true)
    private val service = StandupService(projects, items, statuses, members, activities, dependencies, memberService, adminGuard)

    private val me =
        Member(id = 5L, objectId = UUID(0, 5), workspaceObjectId = UUID(0, 9), username = null, passwordHash = "h", displayName = "me")
    private val project = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    private val open = Status(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 1), name = "In Progress", position = 1)
    private val done = Status(id = 2L, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 2)

    private fun item(
        id: Long,
        number: Int,
        status: Status,
    ) = Item(
        id = id,
        objectId = UUID(0, id),
        projectObjectId = UUID(0, 1),
        number = number,
        title = "t$number",
        assigneeObjectId = me.objectId,
        statusObjectId = status.objectId,
    )

    @BeforeEach
    fun setup() {
        clearMocks(projects, items, statuses, members, activities, dependencies, memberService, adminGuard)
        every { memberService.current() } returns me
        every { projects.findAll() } returns listOf(project)
        every { statuses.findAllByObjectIdIn(any()) } returns listOf(open, done)
        every { dependencies.findByItemObjectIdIn(any()) } returns emptyList()
        every { items.findAllByObjectIdIn(any()) } returns emptyList()
        // 窗口桩:任一活动都算「昨日推进」
        every { activities.findByKindAndCreatedAtBetween(any(), any<Instant>(), any<Instant>()) } returns
            listOf(
                ItemActivity(
                    id = 1L,
                    objectId = UUID(0, 1),
                    itemObjectId = UUID(0, 1),
                    kind = "status_changed",
                    actorMemberObjectId = UUID(0, 5),
                ),
                ItemActivity(
                    id = 2L,
                    objectId = UUID(0, 2),
                    itemObjectId = UUID(0, 2),
                    kind = "status_changed",
                    actorMemberObjectId = UUID(0, 5),
                ),
            )
    }

    @Test
    fun threeBucketsByAssignee() {
        // item1:昨日推进且未终态 → done + today;item2:终态 → done only;item3:未推进未终态 → today
        every { items.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId!!) } returns
            listOf(
                item(1L, 1, open),
                item(2L, 2, done),
                item(3L, 3, open),
            )
        val dto = service.standup(null) // null = 我
        assertEquals(listOf("CHE-1", "CHE-2"), dto.doneYesterday.map { it.number })
        assertEquals(listOf("CHE-1", "CHE-3"), dto.today.map { it.number })
        assertEquals(emptyList(), dto.blocked)
    }

    @Test
    fun blockedIntersectsWithToday() {
        val blocker = item(4L, 4, open).copy(assigneeObjectId = UUID(0, 6))
        every { items.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId!!) } returns listOf(item(1L, 1, open))
        every { dependencies.findByItemObjectIdIn(any()) } returns
            listOf(ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = blocker.objectId!!))
        every { items.findAllByObjectIdIn(any()) } returns listOf(blocker)
        assertEquals(listOf("CHE-1"), service.standup(null).blocked.map { it.number })
    }

    @Test
    fun blockerFinishedOrDeletedNotBlocking() {
        val finished = item(4L, 4, done).copy(assigneeObjectId = UUID(0, 6))
        val deleted = item(5L, 5, open).copy(assigneeObjectId = UUID(0, 6), deletedAt = Instant.now())
        every { items.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId!!) } returns
            listOf(item(1L, 1, open), item(3L, 3, open))
        every { dependencies.findByItemObjectIdIn(any()) } returns
            listOf(
                ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = finished.objectId!!),
                ItemDependency(itemObjectId = UUID(0, 3), dependsOnItemObjectId = deleted.objectId!!),
            )
        every { items.findAllByObjectIdIn(any()) } returns listOf(finished, deleted)

        assertEquals(emptyList(), service.standup(null).blocked)
        assertEquals(emptyList(), service.standup(null).blocked)
    }

    @Test
    fun otherMembersItemsExcluded() {
        // YPJ-594(spec 0355):排除责任在仓库窄查询(assignee 条件),服务层不再内存筛
        every { items.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId!!) } returns emptyList()
        val dto = service.standup(null)
        assertEquals(emptyList(), dto.today)
        verify(exactly = 1) { items.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId!!) }
        verify(exactly = 0) { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(any()) }
    }

    @Test
    fun crossMemberReadForbidden() {
        every { adminGuard.isAdmin() } returns false
        assertFailsWith<ForbiddenException> { service.standup(UUID.randomUUID()) }
    }

    @Test
    fun unknownMemberRejectedWhenAdmin() {
        every { adminGuard.isAdmin() } returns true
        every { members.findByObjectId(any()) } returns null
        assertFailsWith<NotFoundException> { service.standup(UUID.randomUUID()) }
    }
}
