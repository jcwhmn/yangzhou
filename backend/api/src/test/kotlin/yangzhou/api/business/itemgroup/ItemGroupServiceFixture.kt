package yangzhou.api.business.itemgroup

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.item.ItemService
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.GroupStatus
import yangzhou.persistence.GroupStatusHistory
import yangzhou.persistence.Item
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.GroupActivityRepository
import yangzhou.persistence.repository.GroupStatusHistoryRepository
import yangzhou.persistence.repository.GroupStatusRepository
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemGroupTypeRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * spec 0208:ItemGroupService 单测共用夹具(4 个新测试类继承)。
 * 存量 ItemGroupServiceUnitTest 保持独立不动;本类只承载新增用例的 mock/工厂,避免每个文件重抄 14 个 mock。
 */
abstract class ItemGroupServiceFixture {
    protected val projectGuard = mockk<ProjectGuard>(relaxed = true)
    protected val projects = mockk<ProjectRepository>(relaxed = true)
    protected val types = mockk<ItemGroupTypeRepository>(relaxed = true)
    protected val workflow = mockk<GroupWorkflowService>(relaxed = true)
    protected val groups = mockk<ItemGroupRepository>(relaxed = true)
    protected val memberships = mockk<ItemGroupMemberRepository>(relaxed = true)
    protected val itemRepo = mockk<ItemRepository>(relaxed = true)
    protected val itemService = mockk<ItemService>(relaxed = true)
    protected val memberHistory = mockk<ItemGroupMemberHistoryRepository>(relaxed = true)
    protected val groupStatuses = mockk<GroupStatusRepository>(relaxed = true)
    protected val groupStatusHistories = mockk<GroupStatusHistoryRepository>(relaxed = true)
    protected val itemStatusHistories = mockk<ItemStatusHistoryRepository>(relaxed = true)
    protected val statuses = mockk<StatusRepository>(relaxed = true)
    protected val groupActivities = mockk<GroupActivityRepository>(relaxed = true)
    protected val members = mockk<yangzhou.persistence.repository.MemberRepository>(relaxed = true)
    protected val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)

    protected val fixedInstant: Instant = Instant.parse("2026-12-02T00:00:00Z")
    protected val clock: Clock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    // YPJ-574:类型读经 LookupCache——委托到仓库 mock,既有 stub 继续生效
    @Suppress("LeakingThis")
    protected val lookupCache: yangzhou.api.cache.LookupCache =
        mockk<yangzhou.api.cache.LookupCache>(relaxed = true).also {
            every { it.groupTypesByProject(any()) } answers { types.findByProjectObjectIdOrderByCreatedAt(firstArg()) }
            every { it.groupTypeByKey(any(), any()) } answers { types.findByProjectObjectIdAndTypeKey(firstArg(), secondArg()) }
            every { it.groupTypeAtLevel(any(), any()) } answers { types.findByProjectObjectIdAndLevel(firstArg(), secondArg()) }
        }

    protected val baselines: yangzhou.persistence.repository.ItemGroupBaselineRepository =
        mockk(relaxed = true)

    protected val service =
        ItemGroupService(
            projectGuard,
            projects,
            types,
            workflow,
            groups,
            memberships,
            baselines,
            itemRepo,
            itemService,
            memberHistory,
            groupStatuses,
            groupStatusHistories,
            itemStatusHistories,
            statuses,
            groupActivities,
            members,
            memberService,
            mockk<yangzhou.api.business.dependency.DependencyService>(relaxed = true), // YPJ-472 拉入门禁(单测不涉依赖场景)
            clock,
            lookupCache,
        )

    protected val projectObjectId = UUID(0, 1)
    protected val project = Project(id = 1L, objectId = projectObjectId, workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    protected val sprintType = ItemGroupType(id = 1L, objectId = UUID(0, 2), projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1, timed = true)
    protected val phaseType = ItemGroupType(id = 2L, objectId = UUID(0, 3), projectObjectId = projectObjectId, typeKey = "phase", name = "阶段", level = 2)
    protected val releaseType = ItemGroupType(id = 3L, objectId = UUID(0, 4), projectObjectId = projectObjectId, typeKey = "release", name = "发布", builtin = true)

    private var groupSeq = 10L

    protected fun group(
        name: String,
        type: String = "sprint",
        status: String = "planned",
        parentObjectId: UUID? = null,
    ): ItemGroup {
        groupSeq += 1
        return ItemGroup(
            id = groupSeq,
            objectId = UUID(0, groupSeq),
            projectObjectId = projectObjectId,
            type = type,
            name = name,
            status = status,
            parentObjectId = parentObjectId,
        )
    }

    protected fun item(
        objectId: UUID = UUID(0, 50),
        title: String = "票",
        statusObjectId: UUID = UUID(0, 60),
        onBoard: Boolean = false,
    ) = Item(
        objectId = objectId,
        projectObjectId = projectObjectId,
        number = 1,
        title = title,
        statusObjectId = statusObjectId,
        onBoard = onBoard,
    )

    /** 轻量 item DTO:端点派生只读 id/显示字段,完整构造无业务价值。 */
    protected fun itemDto(
        itemId: UUID,
        number: String = "YPJ-1",
        title: String = "票",
        status: String = "todo",
        assignee: String? = null,
        estimateValue: Double? = null,
        estimateUnit: String? = null,
    ): ItemService.ItemDto {
        val dto = mockk<ItemService.ItemDto>(relaxed = true)
        every { dto.itemId } returns itemId
        every { dto.number } returns number
        every { dto.title } returns title
        every { dto.status } returns status
        every { dto.assignee } returns assignee
        every { dto.estimateValue } returns estimateValue
        every { dto.estimateUnit } returns estimateUnit
        return dto
    }

    protected fun groupStatus(
        name: String,
        statusType: StatusType,
        transitions: String = "[]",
        id: Long = name.length.toLong(),
        objectId: UUID = UUID(0, 100 + id),
    ) = GroupStatus(id = id, objectId = objectId, groupTypeId = 1L, name = name, statusType = statusType, transitions = transitions)

    protected fun status(
        name: String,
        statusType: StatusType,
        objectId: UUID = UUID(0, 200 + name.length.toLong()),
    ) = Status(id = name.length.toLong(), objectId = objectId, projectObjectId = projectObjectId, name = name, statusType = statusType)

    protected fun statusHistory(
        toStatusObjectId: UUID,
        groupObjectId: UUID = UUID(0, 11),
        at: Instant = fixedInstant,
        source: String = "action",
        from: UUID? = null,
    ) = GroupStatusHistory(
        groupObjectId = groupObjectId,
        fromGroupStatusObjectId = from,
        toGroupStatusObjectId = toStatusObjectId,
        source = source,
        createdAt = at,
    )

    @BeforeEach
    fun resetMocks() {
        clearMocks(
            projectGuard,
            projects,
            types,
            workflow,
            groups,
            memberships,
            itemRepo,
            itemService,
            memberHistory,
            groupStatuses,
            groupStatusHistories,
            itemStatusHistories,
            statuses,
            groupActivities,
            members,
            memberService,
        )
        every { projects.findByKey(any()) } returns null
        every { projects.findByObjectId(any()) } returns null
        every { types.findByProjectObjectIdAndLevel(any(), any()) } returns null
        every { types.findByProjectObjectIdAndTypeKey(any(), any()) } returns null
        every { groups.findByProjectObjectIdAndObjectId(any(), any()) } returns null
        every { itemRepo.findByObjectId(any()) } returns null
        every { workflow.statusType(any(), any()) } returns null
        every { workflow.statusNameByType(any(), any()) } returns null
        every { groupStatuses.findByGroupTypeIdOrderByPosition(any()) } returns emptyList()
        every { groupStatuses.findByGroupTypeIdAndName(any(), any()) } returns null
        every { statuses.findByProjectObjectIdOrderByPosition(any()) } returns emptyList()
        every { itemStatusHistories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns emptyList()
        // YPJ-387:组级事件 save 与 actor —— 泛型 save relaxed 返回 Object 会 CCE,显式回传 firstArg
        every { groupActivities.save(any()) } answers { firstArg() }
        every { memberService.current().objectId } returns UUID(0, 99)
        every { groups.findAllByProjectObjectIdAndParentObjectId(any(), any()) } returns emptyList()
        every { projects.findByKey("CHE") } returns project
        every { projects.findByObjectId(projectObjectId) } returns project
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns sprintType
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "phase") } returns phaseType
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "release") } returns releaseType
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(any()) } returns emptyList()
        every { groupStatusHistories.save(any()) } answers { firstArg() }
        every { itemRepo.save(any()) } answers { firstArg() }
        every { memberships.save(any()) } answers { firstArg() }
        every { memberHistory.findByGroupObjectId(any()) } returns emptyList()
        every { memberships.findByGroupObjectId(any()) } returns emptyList()
        every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns emptyList()
        every { groups.findAllByObjectIdIn(any()) } returns emptyList()
        every { itemRepo.findAllByObjectIdIn(any()) } returns emptyList()
        every { itemRepo.findActiveObjectIdsIn(any()) } returns emptyList() // YPJ-571(spec 0336)
        every { itemService.list("CHE") } returns emptyList()
    }
}
