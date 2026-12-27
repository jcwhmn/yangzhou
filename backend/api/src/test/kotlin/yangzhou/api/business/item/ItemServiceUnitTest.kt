package yangzhou.api.business.item

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.BoardItemOrder
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemNumberRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.ItemTreeRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.RequirementRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**

 * YPJ-43 mockk 样板:ItemService 全方法单测(nested class 按方法分组)。

 * 直实例化 + 协作者 mockk(relaxed),不起 Spring 不碰 DB。

 * @BeforeEach clearMocks 后重铺公共 stub,用例间零残留;泛型 save 坑见 mockk 计划文档 P0 记录。

 */

class ItemServiceUnitTest {

/** YPJ-612:校验器用仓库策略的真实实例(纯函数,无需 mock)。 */
    private fun realContentValidator() = yangzhou.markdown.MarkdownContentValidator(yangzhou.markdown.ContentPolicy.load())

    private val projects = mockk<ProjectRepository>(relaxed = true)

    private val itemRepo = mockk<ItemRepository>(relaxed = true)

    private val statuses = mockk<StatusRepository>(relaxed = true)

    /** YPJ-586:ItemService 的状态/组类型读已走 LookupCache;单测里让它委派给下面的 repository mock,存量 stub 全部照旧。 */
    private val lookupCache = mockk<yangzhou.api.cache.LookupCache>(relaxed = true)

    private val numbering = mockk<ItemNumberRepository>(relaxed = true)

    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)

    private val historyRepo = mockk<ItemStatusHistoryRepository>(relaxed = true)

    private val activityRepo = mockk<ItemActivityRepository>(relaxed = true)
    private val activityLogger = yangzhou.api.business.item.ItemActivityLogger(activityRepo)

    private val workflow = mockk<yangzhou.api.business.workflow.WorkflowService>(relaxed = true)

    private val projectMembers = mockk<yangzhou.api.business.projectmember.ProjectMemberService>(relaxed = true)

    private val notificationService = mockk<yangzhou.api.business.notification.NotificationService>(relaxed = true)

    // YPJ-595(spec 0356):assign/update 的通知与活动行走提交后副作用入口
    private val effects = mockk<yangzhou.api.general.event.PostCommitEffects>(relaxed = true)

    private val feasibilityService = mockk<yangzhou.api.business.feasibility.FeasibilityService>(relaxed = true)

    private val itemTree = mockk<ItemTreeRepository>(relaxed = true)

    private val requirementRepo = mockk<RequirementRepository>(relaxed = true)

    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)

    private val itemAttributes = mockk<yangzhou.persistence.repository.ItemAttributeRepository>(relaxed = true)

    private val itemLabels = mockk<yangzhou.persistence.repository.ItemLabelRepository>(relaxed = true)

    private val membersRepo = mockk<MemberRepository>(relaxed = true)

    private val groups = mockk<ItemGroupRepository>(relaxed = true)

    private val memberships = mockk<ItemGroupMemberRepository>(relaxed = true)
    private val memberHistory = mockk<yangzhou.persistence.repository.ItemGroupMemberHistoryRepository>(relaxed = true)
    private val groupTypes = mockk<yangzhou.persistence.repository.ItemGroupTypeRepository>(relaxed = true)
    private val gitRefs = mockk<yangzhou.persistence.repository.ItemGitRefRepository>(relaxed = true)
    private val milestoneItems = mockk<yangzhou.persistence.repository.MilestoneItemRepository>(relaxed = true)
    private val timeEntries = mockk<yangzhou.persistence.repository.TimeEntryRepository>(relaxed = true)
    private val dependencies = mockk<yangzhou.persistence.repository.ItemDependencyRepository>(relaxed = true)

    private val itemTypes = mockk<yangzhou.persistence.repository.ItemTypeRepository>(relaxed = true)

    // YPJ-380:具名 mock——进 FINAL 落档/同态迁移分支要 verify 调用与否
    private val itemFinalize = mockk<yangzhou.api.business.item.ItemFinalizeService>(relaxed = true)

    // YPJ-380:mock Clock——nextWorkMoment 周末/超窗分支需按用例钉时刻(服务仅用 instant())
    private val clock = mockk<Clock>()

    // spec 0182:守卫为 relaxed mock(requireMember=Unit 直过);isEditor 需显式 stub(非空 Boolean,relaxed 默认 false)
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)

    private val itemGroups = mockk<yangzhou.api.business.itemgroup.ItemGroupService>(relaxed = true)

    // YPJ-384(spec 0260):父组终态判定——statusType 需按用例显式 stub
    private val groupWorkflow = mockk<yangzhou.api.business.itemgroup.GroupWorkflowService>(relaxed = true)

    // YPJ-571(spec 0336):blockedSnapshot 显式 stub 空快照(relaxed mock 对 data class 属性返回不可控)
    private val dependencyService = mockk<yangzhou.api.business.dependency.DependencyService>(relaxed = true)

    private val allMocks =
        arrayOf(
            projects,
            itemRepo,
            statuses,
            lookupCache,
            numbering,
            memberService,
            historyRepo,
            activityRepo,
            workflow,
            projectMembers,
            notificationService,
            effects,
            feasibilityService,
            itemTree,
            requirementRepo,
            definitions,
            membersRepo,
            itemAttributes,
            projectGuard,
            itemGroups,
            gitRefs,
            milestoneItems,
            timeEntries,
            dependencies,
            itemFinalize,
            groupWorkflow,
            clock,
            dependencyService,
        )

    // YPJ-238:排序行查询需显式 stub,提为字段
    private val boardOrders: yangzhou.persistence.repository.BoardItemOrderRepository = mockk(relaxed = true)
    private val rescheduleService: yangzhou.api.business.dependency.RescheduleService = mockk(relaxed = true)

    private val service =
        ItemService(
            projects = projects,
            itemRepo = itemRepo,
            statuses = statuses,
            wipCounter = yangzhou.api.business.item.PersonWipCounter(itemRepo, statuses),
            requirementRepo = requirementRepo,
            definitions = definitions,
            itemAttributes = itemAttributes,
            itemLabels = itemLabels,
            numbering = numbering,
            itemTree = itemTree,
            itemTypes = itemTypes,
            workflow = workflow,
            members = membersRepo,
            memberService = memberService,
            projectMembers = projectMembers,
            activityRepo = activityRepo,
            activityLogger = activityLogger,
            historyRepo = historyRepo,
            gitRefs = gitRefs,
            feasibilityService = feasibilityService,
            dependencyService = dependencyService,
            dependencies = dependencies,
            groups = groups,
            groupTypes = groupTypes,
            lookupCache = lookupCache,
            memberships = memberships,
            notificationService = notificationService,
            nominationService = mockk(relaxed = true),
            effects = effects,
            memberHistory = memberHistory,
            milestoneItems = milestoneItems,
            itemFinalize = itemFinalize,
            timeEntries = timeEntries,
            itemGroups = itemGroups,
            groupWorkflow = groupWorkflow,
            projectGuard = projectGuard,
            rescheduleService = rescheduleService,
            participantService = mockk(relaxed = true),
            boardOrders = boardOrders,
            clock = clock,
            contentValidator = realContentValidator(),
        )

    private val projectObjectId = UUID(0, 1)

    private val workspaceObjectId = UUID(0, 10)

    private val project = Project(id = 1, objectId = projectObjectId, workspaceObjectId = workspaceObjectId, key = "CHE", name = "CHE 项目")

    private val startStatus = Status(id = 100, projectObjectId = projectObjectId, name = "To Do", statusType = yangzhou.persistence.StatusType.START)

    private val doneStatus = Status(id = 200, projectObjectId = projectObjectId, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 9)

    private val me =
        Member(
            id = 5,
            objectId = UUID(0, 5),
            workspaceObjectId = workspaceObjectId,
            username = "me",
            passwordHash = null,
            displayName = "me",
        )

    private val itemOid = UUID(0, 999)

    /** 单行「数据库」:save 原地更新,findByObjectId / 列表查询都读它 */

    private var row: Item = newItem()

    private fun newItem() = Item(
        id = 999,
        objectId = itemOid,
        projectObjectId = projectObjectId,
        number = 37,
        title = "新 item",
        type = "task",
        statusObjectId = startStatus.objectId,
        createdByObjectId = me.objectId,
    )

    private fun create(
        title: String = "新 item",
        type: String = "task",
        parentItemId: UUID? = null,
        statusItemId: UUID? = null,
        requirements: List<ItemService.RequirementDto> = emptyList(),
    ) = service.create("CHE", title, null, type, parentItemId, statusItemId, requirements)

    @BeforeEach
    fun reset() {
        allMocks.forEach { clearMocks(it, answers = true, recordedCalls = true, childMocks = true) }
        clearMocks(rescheduleService, answers = true, recordedCalls = true, childMocks = true)
        every { rescheduleService.propagate(any(), any(), any(), any()) } returns
            yangzhou.api.business.dependency.RescheduleService.RescheduleResult(emptyList())

        // YPJ-586:缓存门面委派给 repository mock(缓存命中语义由 574 的集成测守住)
        every { lookupCache.statusesByProject(any()) } answers { statuses.findByProjectObjectIdOrderByPosition(firstArg()) }
        every { lookupCache.groupTypeAtLevel(any(), any()) } answers { groupTypes.findByProjectObjectIdAndLevel(firstArg(), secondArg()) }

        // 与原 Clock.fixed 同刻:存量用例语义不变;周末/超窗用例自行重钉 instant
        every { clock.instant() } returns Instant.parse("2026-01-01T00:00:00Z")
        every { clock.getZone() } returns ZoneOffset.UTC // LocalDateTime.now(clock) 需要(与原 fixed UTC 同语义)

        row = newItem()

        // YPJ-571(spec 0336):blocked 快照默认空(list()/get() 无依赖场景)
        every { dependencyService.blockedSnapshot(any(), any(), any()) } returns
            yangzhou.api.business.dependency.DependencyService.BlockedSnapshot(emptySet(), emptyMap())

        // 公共 stub:单行「数据库」读写一致 + 项目/成员解析 + 泛型 save 回传实参并补 id(真库由 Spring Data 生成;坑见计划文档)

        every { itemRepo.save(any()) } answers {
            val arg: Item = firstArg()

            row = arg.copy(id = row.id ?: 999, objectId = row.objectId) // 保留行身份:objectId/id 由「库」持有,不随 save 实参变

            row
        }

        // YPJ-177(spec 0123):type 校验改查项目级定义——先全 null 兜底(relaxed 对可空返回也给实例,须显式),再种白名单四值
        every { itemTypes.findByProjectObjectIdAndTypeKey(any(), any()) } returns null
        listOf("task" to "Task", "bug" to "Bug", "story" to "Story", "goal" to "Goal").forEach { (k, n) ->
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, k) } returns
                yangzhou.persistence.ItemType(projectObjectId = projectObjectId, typeKey = k, name = n)
        }

        every { itemRepo.findByObjectId(itemOid) } answers { row }

        every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } answers {
            if (row.deletedAt == null) listOf(row) else emptyList()
        }

        every { projects.findByKey("CHE") } returns project

        every { projectGuard.isEditor(any()) } returns true // 存量用例均按 editor/admin 语境;viewer 分支专测显式 stub false

        every { projects.findByObjectId(projectObjectId) } returns (project) // D3:projectOf 直取(spec 0052)

        every { projects.findAll() } returns listOf(project)

        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, doneStatus)

        every { memberService.current() } returns me

        every { activityRepo.save(any()) } answers { firstArg() }

        every { historyRepo.save(any()) } answers { firstArg() }

        every { requirementRepo.save(any()) } answers { firstArg() }

        every { itemAttributes.save(any()) } answers { firstArg() }

        every { itemLabels.save(any()) } answers { firstArg() }

        every { requirementRepo.findByItemObjectIdIn(any()) } returns emptyList()

        every { itemAttributes.findByItemObjectIdIn(any()) } returns emptyList()

        every { itemAttributes.findByItemObjectId(any()) } returns emptyList()

        every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
    }

    // ---------- create ----------

    @Nested
    inner class PropagateActiveToAncestors {
        // YPJ-553(spec 0320):公共桩——项目三态(To Do / In Progress / Done);链由用例自搭
        private val activeStatus = Status(id = 300, projectObjectId = projectObjectId, name = "In Progress", statusType = StatusType.ACTIVE, position = 1)

        private fun aItem(oid: UUID, statusOid: UUID, parentOid: UUID? = null) = Item(id = oid.hashCode().toLong(), objectId = oid, projectObjectId = projectObjectId, number = 1, title = "t", statusObjectId = statusOid, parentObjectId = parentOid)

        private fun stubProject(vararg all: Status) {
            // relaxed 泛型返回会炸 ClassCast / 触发 save 判定,显式钉死
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
            every { boardOrders.findByItemObjectIdIn(any<Collection<UUID>>()) } returns emptyList()
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns all.toList()
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, any()) } answers {
                all.firstOrNull { it.objectId == secondArg<UUID>() }
            }
        }

        @Test
        fun `should move start parent to first active status with auto_child history`() {
            stubProject(startStatus, activeStatus, doneStatus)
            val parentOid = UUID(0, 22)
            every { itemRepo.findByObjectId(parentOid) } returns aItem(parentOid, startStatus.objectId)
            val child = aItem(UUID(0, 21), activeStatus.objectId, parentOid)

            service.propagateActiveToAncestors(child, projectObjectId, me.objectId)

            verify {
                itemRepo.save(match { it.objectId == parentOid && it.statusObjectId == activeStatus.objectId })
                historyRepo.save(match { it.source == "auto_child" })
            }
        }

        @Test
        fun `should walk up to grandparent`() {
            stubProject(startStatus, activeStatus, doneStatus)
            val child = aItem(UUID(0, 31), activeStatus.objectId, UUID(0, 32))
            val parent = aItem(UUID(0, 32), startStatus.objectId, UUID(0, 33))
            val grand = aItem(UUID(0, 33), startStatus.objectId, null)
            every { itemRepo.findByObjectId(parent.objectId) } returns parent
            every { itemRepo.findByObjectId(grand.objectId) } returns grand

            service.propagateActiveToAncestors(child, projectObjectId, me.objectId)

            verify {
                itemRepo.save(match { it.objectId == parent.objectId && it.statusObjectId == activeStatus.objectId })
                itemRepo.save(match { it.objectId == grand.objectId && it.statusObjectId == activeStatus.objectId })
            }
        }

        @Test
        fun `should not touch final parent`() {
            stubProject(startStatus, activeStatus, doneStatus)
            val parentOid = UUID(0, 41)
            every { itemRepo.findByObjectId(parentOid) } returns aItem(parentOid, doneStatus.objectId)

            every { itemRepo.save(any()) } throws AssertionError("终态父票不得被 save")
            service.propagateActiveToAncestors(aItem(UUID(0, 42), activeStatus.objectId, parentOid), projectObjectId, me.objectId)
        }

        @Test
        fun `should not touch already active parent`() {
            stubProject(startStatus, activeStatus, doneStatus)
            val parentOid = UUID(0, 51)
            every { itemRepo.findByObjectId(parentOid) } returns aItem(parentOid, activeStatus.objectId)

            every { itemRepo.save(any()) } throws AssertionError("已 ACTIVE 父票不得被 save")
            service.propagateActiveToAncestors(aItem(UUID(0, 52), activeStatus.objectId, parentOid), projectObjectId, me.objectId)
        }

        @Test
        fun `should stop silently when parent missing`() {
            stubProject(startStatus, activeStatus, doneStatus)
            val missing = UUID(0, 61)
            every { itemRepo.findByObjectId(missing) } returns null
            every { itemRepo.save(any()) } throws AssertionError("父缺失不得 save")

            service.propagateActiveToAncestors(aItem(UUID(0, 62), activeStatus.objectId, missing), projectObjectId, me.objectId)
        }

        @Test
        fun `should return early when project has no active status`() {
            stubProject(startStatus, doneStatus)
            every { itemRepo.findByObjectId(any()) } throws AssertionError("无 ACTIVE 态不得向上遍历")

            service.propagateActiveToAncestors(aItem(UUID(0, 71), activeStatus.objectId, UUID(0, 72)), projectObjectId, me.objectId)
        }

        @Test
        fun `should no-op for top level item`() {
            stubProject(startStatus, activeStatus, doneStatus)
            every { itemRepo.findByObjectId(any()) } throws AssertionError("顶层票无祖先,不得向上遍历")

            service.propagateActiveToAncestors(aItem(UUID(0, 81), activeStatus.objectId, null), projectObjectId, me.objectId)
        }
    }

    @Nested
    inner class Create {
        @Test
        fun `主路径——取号进起始态写状态历史 source=created`() {
            every { numbering.nextNumber(projectObjectId) } returns 37

            val dto = create()

            assertEquals("CHE-37", dto.number)

            assertEquals("To Do", dto.status)

            assertEquals("task", dto.type)

            val history = slot<ItemStatusHistory>()

            verify { historyRepo.save(capture(history)) }

            assertEquals("created", history.captured.source)

            assertEquals(startStatus.objectId, history.captured.toStatusObjectId)

            assertEquals(me.objectId, history.captured.actorMemberObjectId)
        }

        @Test
        fun `type 非法——400`() {
            val e = assertFailsWith<BadRequestException> { create(type = "epic") }

            assertEquals("type 取值非法", e.message)
        }

        @Test
        fun `项目不存在——404`() {
            every { projects.findByKey("NOPE") } returns null

            assertFailsWith<NotFoundException> { service.create("NOPE", "x", null, "task", null, null, emptyList()) }
        }

        @Test
        fun `statusItemId 不属于该项目——400`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, any()) } returns null

            val e = assertFailsWith<BadRequestException> { create(statusItemId = UUID.randomUUID()) }

            assertEquals("状态不属于该项目", e.message)
        }

        @Test
        fun `父 item 不属于该项目——400`() {
            val other = newItem().copy(objectId = UUID.randomUUID(), projectObjectId = UUID(0, 2))

            every { itemRepo.findByObjectId(other.objectId) } returns other

            val e = assertFailsWith<BadRequestException> { create(parentItemId = other.objectId) }

            assertEquals("父 item 不属于该项目", e.message)
        }

        @Test
        fun `父 item 不存在——400`() {
            every { itemRepo.findByObjectId(any()) } returns null

            val e = assertFailsWith<BadRequestException> { create(parentItemId = UUID.randomUUID()) }

            assertEquals("父 item 不存在", e.message)
        }

        @Test
        fun `需求属性不在词表——400`() {
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()

            val e =
                assertFailsWith<BadRequestException> {
                    create(requirements = listOf(ItemService.RequirementDto("Kotlin", 2)))
                }

            assertTrue(e.message!!.startsWith("词表中没有属性:Kotlin"))
        }

        @Test
        fun `项目要求预估——未填或只给单位都 400`() {
            every { projects.findByKey("CHE") } returns project.copy(estimateRequired = true)

            val missing =
                assertFailsWith<BadRequestException> {
                    service.create("CHE", "x", null, "task", null, null, emptyList())
                }
            assertEquals("本项目立票必须填预估(父票可声明 container 免填)", missing.message)

            // 只给单位、值解析失败 → estimate.first 为 null,同样拦
            assertFailsWith<BadRequestException> {
                service.create("CHE", "x", null, "task", null, null, emptyList(), estimateValue = null, estimateUnit = "hour")
            }

            // 给齐则放行(回归:要求填不代表写法改变)
            every { numbering.nextNumber(projectObjectId) } returns 37
            val ok = service.create("CHE", "x", null, "task", null, null, emptyList(), estimateValue = "2", estimateUnit = "day")
            assertEquals("CHE-37", ok.number)
        }

        // ---------- YPJ-380:L230 timed sprint 创建即拉排期守卫 ----------

        private fun stubSprint(timed: Boolean?): UUID {
            val sprintOid = UUID(0, 50)
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1, timed = true)
            every { groups.findByProjectObjectIdAndObjectId(projectObjectId, sprintOid) } returns
                yangzhou.persistence.ItemGroup(objectId = sprintOid, projectObjectId = projectObjectId, type = "sprint", name = "V35", status = "active")
            every { groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns
                timed?.let { yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1, timed = it) }
            every { memberships.save(any()) } answers { firstArg() } // 泛型 save 坑:relaxed 返回 Object 会 CCE
            return sprintOid
        }

        @Test
        fun `timed sprint 创建即拉排期——写入起止`() {
            val sprintOid = stubSprint(timed = true)
            service.create("CHE", "x", null, "task", null, null, emptyList(), sprintId = sprintOid, estimateValue = "2", estimateUnit = "hour")
            assertNotNull(row.startDate)
            assertNotNull(row.dueDate)
        }

        @Test
        fun `非 timed sprint 创建——不拉排期`() {
            val sprintOid = stubSprint(timed = false)
            service.create("CHE", "x", null, "task", null, null, emptyList(), sprintId = sprintOid, estimateValue = "2", estimateUnit = "hour")
            assertNull(row.startDate)
            assertNull(row.dueDate)
        }

        @Test
        fun `组类型定义缺失——不拉排期`() {
            val sprintOid = stubSprint(timed = null)
            service.create("CHE", "x", null, "task", null, null, emptyList(), sprintId = sprintOid, estimateValue = "2", estimateUnit = "hour")
            assertNull(row.startDate)
            assertNull(row.dueDate)
        }

        // ---------- YPJ-384(spec 0260):带父创建 → 组籍按父派生,请求 sprintId 忽略 ----------

        private val parentOid = UUID(0, 61)

        private fun stubParentSprint(status: String, timed: Boolean? = null): UUID {
            val sprintOid = UUID(0, 60)
            every { itemRepo.findByObjectId(parentOid) } returns newItem().copy(objectId = parentOid)
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1, timed = true)
            every { memberships.findByItemObjectIdIn(listOf(parentOid)) } returns
                listOf(ItemGroupMember(objectId = UUID(0, 62), groupObjectId = sprintOid, itemObjectId = parentOid))
            every { groups.findByProjectObjectIdAndObjectId(projectObjectId, sprintOid) } returns
                yangzhou.persistence.ItemGroup(objectId = sprintOid, projectObjectId = projectObjectId, type = "sprint", name = "V35", status = status)
            every { groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1, timed = timed ?: false)
            every { groupWorkflow.statusType(any(), status) } returns if (status == "completed") StatusType.FINAL else StatusType.ACTIVE
            every { memberships.save(any()) } answers { firstArg() } // 泛型 save 坑同上
            return sprintOid
        }

        @Test
        fun `带父创建——组籍随父且请求 sprintId 被忽略`() {
            val sprintOid = stubParentSprint("active", timed = true)
            every { numbering.nextNumber(projectObjectId) } returns 37
            val dto = service.create("CHE", "子", null, "task", parentOid, null, emptyList(), sprintId = UUID(0, 99), estimateValue = "2", estimateUnit = "hour")

            val saved = slot<ItemGroupMember>()
            verify { memberships.save(capture(saved)) }
            assertEquals(sprintOid, saved.captured.groupObjectId)
            assertNotNull(row.startDate) // timed 组照走拉排期
            assertEquals("CHE-37", dto.number)
        }

        @Test
        fun `member 带父创建——落父组且跳过直落看板`() {
            stubParentSprint("active")
            every { projectGuard.isEditor(any()) } returns false

            service.create("CHE", "子", null, "task", parentOid, null, emptyList())

            verify { memberships.save(any<ItemGroupMember>()) }
            verify(exactly = 0) { itemGroups.boardMembershipInternal(any(), any()) }
        }

        @Test
        fun `父组终态——409 不落库`() {
            stubParentSprint("completed")

            val e = assertFailsWith<ConflictException> { create(parentItemId = parentOid) }
            assertTrue(e.message!!.contains("不能加子条目"))
            verify(exactly = 0) { memberships.save(any<ItemGroupMember>()) }
        }

        @Test
        fun `父无组籍——不挂组且不直落看板`() {
            every { itemRepo.findByObjectId(parentOid) } returns newItem().copy(objectId = parentOid)
            every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
            every { projectGuard.isEditor(any()) } returns false

            service.create("CHE", "子", null, "task", parentOid, null, emptyList())

            verify(exactly = 0) { memberships.save(any<ItemGroupMember>()) }
            verify(exactly = 0) { itemGroups.boardMembershipInternal(any(), any()) }
        }
    }

    // ---------- list ----------

    @Nested
    inner class ListItems {
        private fun stubRows(vararg items: Item) {
            every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns items.toList()
        }

        @Test
        fun `全量——含终态,组装编号与状态名`() {
            val finalItem = newItem().copy(id = 998, objectId = UUID.randomUUID(), number = 36, statusObjectId = doneStatus.objectId)

            stubRows(row, finalItem)

            val dtos = service.list("CHE")

            assertEquals(2, dtos.size)

            assertEquals("CHE-37", dtos[0].number)

            assertEquals("To Do", dtos[0].status)

            assertEquals("Done", dtos[1].status)
        }

        @Test
        fun `backlogOnly——滤终态,滤已入 active sprint 的 item`() {
            val finalItem = newItem().copy(id = 998, objectId = UUID.randomUUID(), number = 36, statusObjectId = doneStatus.objectId)

            val inSprint = newItem().copy(id = 997, objectId = UUID(0, 997), number = 38)

            val freeItem = newItem().copy(id = 996, objectId = UUID.randomUUID(), number = 39, title = "空闲")

            stubRows(row, finalItem, inSprint, freeItem)

            val sprint =
                ItemGroup(
                    id = 7,
                    objectId = UUID(0, 7),
                    projectObjectId = projectObjectId,
                    name = "Sprint 42",
                    type = "sprint",
                    status = "active",
                )

            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = UUID(0, 997)))

            every { groups.findAllByObjectIdIn(setOf(UUID(0, 7))) } returns listOf(sprint)

            val sprintTypeRow = mockk<yangzhou.persistence.ItemGroupType> { every { typeKey } returns "sprint" }
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintTypeRow

            val dtos = service.list("CHE", scope = ItemService.ListScope.BACKLOG)

            assertEquals(listOf("CHE-37", "CHE-39"), dtos.map { it.number }) // 终态 + in-sprint 均被滤
        }

        @Test
        fun `level1Key——多条 membership 也只查一次(spec 0336)`() {
            val other = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36)
            stubRows(row, other)
            val sprint =
                ItemGroup(id = 7, objectId = UUID(0, 7), projectObjectId = projectObjectId, name = "S", type = "sprint", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = itemOid),
                    ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = UUID(0, 998)),
                )
            every { groups.findAllByObjectIdIn(any()) } returns listOf(sprint)
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(
                    id = 1,
                    objectId = UUID(0, 2),
                    projectObjectId = projectObjectId,
                    typeKey = "sprint",
                    name = "Sprint",
                    level = 1,
                    timed = true,
                )

            service.list("CHE")

            verify(exactly = 1) { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) }
        }

        @Test
        fun `YPJ-586 组批量查询只打一次(原 buildCtx 里重查两遍)`() {
            stubRows(row, newItem().copy(id = 998, objectId = UUID(0, 998), number = 36))
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = itemOid),
                    ItemGroupMember(groupObjectId = UUID(0, 8), itemObjectId = UUID(0, 998)),
                )
            every { groups.findAllByObjectIdIn(any()) } returns emptyList()

            service.list("CHE")

            verify(exactly = 1) { groups.findAllByObjectIdIn(any()) }
        }

        @Test
        fun `YPJ-586 状态与组类型读走 LookupCache(直查 repository 不再发生)`() {
            stubRows(row)
            // 有组归属才会走 level1Key(sprintMembership 的早退分支不查组类型)
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = itemOid))
            every { groups.findAllByObjectIdIn(any()) } returns emptyList()

            service.list("CHE")

            verify(exactly = 1) { lookupCache.statusesByProject(projectObjectId) }
            verify(exactly = 1) { lookupCache.groupTypeAtLevel(projectObjectId, 1) }
        }

        @Test
        fun `YPJ-586 看板排序只取 visible 的行(不再拉全项目)`() {
            val other = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36, onBoard = true)
            stubRows(row, other)
            every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
            every { boardOrders.findByItemObjectIdIn(any()) } returns emptyList()

            service.list("CHE", scope = ItemService.ListScope.NON_BACKLOG)

            verify(exactly = 1) { boardOrders.findByItemObjectIdIn(any()) }
            verify(exactly = 0) { boardOrders.findByProjectObjectId(any()) }
        }

        @Test
        fun `scope——BACKLOG 与 NON_BACKLOG 互补,合起来等于全量(spec 0336)`() {
            val finalItem = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36, statusObjectId = doneStatus.objectId)
            val onBoardItem = newItem().copy(id = 996, objectId = UUID(0, 996), number = 39, onBoard = true)
            val inSprint = newItem().copy(id = 997, objectId = UUID(0, 997), number = 38)
            stubRows(row, finalItem, onBoardItem, inSprint)
            val sprint =
                ItemGroup(id = 7, objectId = UUID(0, 7), projectObjectId = projectObjectId, name = "S", type = "sprint", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = UUID(0, 997)))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(sprint)
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(
                    id = 1,
                    objectId = UUID(0, 2),
                    projectObjectId = projectObjectId,
                    typeKey = "sprint",
                    name = "Sprint",
                    level = 1,
                    timed = true,
                )

            val backlog = service.list("CHE", scope = ItemService.ListScope.BACKLOG).map { it.number }
            val nonBacklog = service.list("CHE", scope = ItemService.ListScope.NON_BACKLOG).map { it.number }
            val all = service.list("CHE").map { it.number }

            assertEquals(listOf("CHE-37"), backlog) // 非终态 ∧ 不在 sprint ∧ 未 onBoard
            assertEquals(listOf("CHE-36", "CHE-39", "CHE-38"), nonBacklog) // 终态 ∪ onBoard ∪ in-sprint
            assertEquals(all.toSet(), (backlog + nonBacklog).toSet())
            assertTrue(backlog.none { it in nonBacklog })
        }

        @Test
        fun `onlyIds 只组装命中票且无命中早退不查明细 spec 0336`() {
            val other = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36)
            stubRows(row, other)

            val hit = service.list("CHE", onlyIds = setOf(itemOid))
            assertEquals(listOf("CHE-37"), hit.map { it.number })

            clearMocks(timeEntries, historyRepo, itemAttributes, boardOrders, recordedCalls = true)
            val none = service.list("CHE", onlyIds = setOf(UUID.randomUUID()))
            assertTrue(none.isEmpty())
            verify(exactly = 0) { timeEntries.sumMinutesByItemIn(any(), any()) }
            verify(exactly = 0) { historyRepo.startedAtByItemIn(any(), any(), any()) }
            verify(exactly = 0) { itemAttributes.findByItemObjectIdIn(any()) }
            verify(exactly = 0) { boardOrders.findByProjectObjectId(any()) }
        }

        @Test
        fun `requirements——按 item 归组不串票(spec 0336)`() {
            val other = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36)
            stubRows(row, other)
            val def =
                yangzhou.persistence.AttributeDefinition(
                    id = 55,
                    objectId = UUID(0, 55),
                    workspaceObjectId = workspaceObjectId,
                    name = "Kotlin",
                    kind = "skill",
                )
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(def)
            every { requirementRepo.findByItemObjectIdIn(any()) } returns
                listOf(
                    yangzhou.persistence.Requirement(itemObjectId = itemOid, attributeDefinitionObjectId = UUID(0, 55), minLevel = 2),
                    yangzhou.persistence.Requirement(itemObjectId = UUID(0, 998), attributeDefinitionObjectId = UUID(0, 55), minLevel = 1),
                )

            val dtos = service.list("CHE").associateBy { it.number }

            assertEquals(2, dtos.getValue("CHE-37").requirements.single().minLevel)
            assertEquals(1, dtos.getValue("CHE-36").requirements.single().minLevel)
        }

        @Test
        fun `项目不存在——404`() {
            every { projects.findByKey("NOPE") } returns null

            assertFailsWith<NotFoundException> { service.list("NOPE") }
        }

        @Test
        fun `时间合计——SQL SUM 投影回填 totalMinutes(YPJ-575 算术下沉 SQL)`() {
            stubRows(row)
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns
                listOf(yangzhou.persistence.repository.TimeMinutesByItem(row.objectId!!, 90))

            val dto = service.list("CHE").single()

            assertEquals(90L, dto.totalMinutes)
        }

        @Test
        fun `时间合计——投影 minutes 为 null(无行)记 0`() {
            stubRows(row)
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns emptyList()

            assertEquals(0L, service.list("CHE").single().totalMinutes)
        }

        @Test
        fun `属性名缺失——回填问号不炸`() {
            stubRows(row)
            every { itemAttributes.findByItemObjectIdIn(any()) } returns
                listOf(
                    yangzhou.persistence.ItemAttribute(
                        itemObjectId = row.objectId!!,
                        attributeDefinitionObjectId = UUID(0, 900),
                        value = "4",
                    ),
                )
            every { definitions.findAllByObjectIdIn(any()) } returns emptyList()

            val dto = service.list("CHE").single()

            assertEquals("?", dto.attributes.single().attribute)
            assertEquals("4", dto.attributes.single().value)
        }
    }

    // ---------- listBoardItems(YPJ-600 / spec 0359) ----------

    @Nested
    inner class ListBoardItems {
        @Test
        fun `空 id 集——早退不查库`() {
            assertTrue(service.listBoardItems("CHE", emptySet()).isEmpty())
            verify(exactly = 0) { itemRepo.findAllByObjectIdIn(any()) }
        }

        @Test
        fun `无命中行——仅软删命中时返回空,不建上下文`() {
            val deleted = row.copy(deletedAt = Instant.parse("2026-01-01T00:00:00Z"))
            every { itemRepo.findAllByObjectIdIn(any()) } returns listOf(deleted)

            assertTrue(service.listBoardItems("CHE", setOf(itemOid)).isEmpty())
            verify(exactly = 0) { dependencyService.dependencyRows(any()) }
            verify(exactly = 0) { dependencyService.blockedSnapshot(any(), any(), any()) }
        }

        @Test
        fun `项目不存在——抛 NotFound`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.listBoardItems("NOPE", setOf(itemOid)) }
        }

        @Test
        fun `无父票——不查父票表`() {
            every { itemRepo.findAllByObjectIdIn(setOf(itemOid)) } returns listOf(row)

            assertEquals("CHE-37", service.listBoardItems("CHE", setOf(itemOid)).single().number)
            // 仅一次按 id 取行,无父票补查
            verify(exactly = 1) { itemRepo.findAllByObjectIdIn(any()) }
        }

        @Test
        fun `按编号升序装配——前置不在看板也补查,父票编号解析`() {
            val parent = newItem().copy(id = 998, objectId = UUID(0, 1001), number = 1)
            val later = newItem().copy(id = 997, objectId = UUID(0, 1002), number = 40, parentObjectId = parent.objectId)
            val blocker = newItem().copy(id = 996, objectId = UUID(0, 1003), number = 3)
            every { itemRepo.findAllByObjectIdIn(setOf(row.objectId!!, later.objectId!!)) } returns listOf(later, row)
            every { itemRepo.findAllByObjectIdIn(setOf(blocker.objectId!!)) } returns listOf(blocker)
            every { itemRepo.findAllByObjectIdIn(setOf(parent.objectId!!)) } returns listOf(parent)
            every { itemRepo.findParentObjectIdsIn(any()) } returns listOf(row.objectId!!)
            // YPJ-604(spec 0365):依赖行一次取,blockerTargets 与 blockedSnapshot 复用同一份
            every { dependencyService.dependencyRows(listOf(row.objectId!!, later.objectId!!)) } returns
                listOf(yangzhou.persistence.ItemDependency(itemObjectId = row.objectId!!, dependsOnItemObjectId = blocker.objectId!!))
            every { dependencyService.blockedSnapshot(any(), any(), any(), any()) } returns
                yangzhou.api.business.dependency.DependencyService.BlockedSnapshot(
                    setOf(itemOid),
                    mapOf(itemOid to listOf("CHE-3")),
                )

            val dtos = service.listBoardItems("CHE", setOf(row.objectId!!, later.objectId!!))

            assertEquals(listOf("CHE-37", "CHE-40"), dtos.map { it.number }) // 入参无序 → 编号升序
            assertEquals("CHE-1", dtos[1].parentNumber)
            assertTrue(dtos[0].blocked)
            assertEquals(listOf("CHE-3"), dtos[0].blockedBy)
            // 卡片投影不含 container(前端不读);字段集由集成「字段集」用例守
            // 阻塞前置不在看板:以「看板行 + 前置票」建快照(591 重载,依赖行直传)
            verify(exactly = 1) { dependencyService.blockedSnapshot("CHE", match<List<Item>> { it.size == 3 }, any(), any()) }
        }
    }

    // ---------- nonBacklogObjectIds(YPJ-604 / spec 0365) ----------

    @Nested
    inner class NonBacklogObjectIds {
        @Test
        fun `项目不存在——抛 NotFound`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.nonBacklogObjectIds("NOPE") }
        }

        @Test
        fun `谓词与 list NON_BACKLOG 同口径——终态 ∪ 在sprint ∪ onBoard,空项目票不查 membership`() {
            val finalItem = newItem().copy(id = 998, objectId = UUID(0, 998), number = 36, statusObjectId = doneStatus.objectId)
            val onBoardItem = newItem().copy(id = 996, objectId = UUID(0, 996), number = 39, onBoard = true)
            val inSprint = newItem().copy(id = 997, objectId = UUID(0, 997), number = 38)
            val backlogItem = newItem().copy(id = 995, objectId = UUID(0, 995), number = 41)
            every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns
                listOf(row, finalItem, onBoardItem, inSprint, backlogItem)
            val sprint = ItemGroup(id = 7, objectId = UUID(0, 7), projectObjectId = projectObjectId, name = "S", type = "sprint", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(ItemGroupMember(groupObjectId = UUID(0, 7), itemObjectId = UUID(0, 997)))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(sprint)
            every { lookupCache.groupTypeAtLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(
                    id = 1,
                    objectId = UUID(0, 2),
                    projectObjectId = projectObjectId,
                    typeKey = "sprint",
                    name = "Sprint",
                    level = 1,
                    timed = true,
                )

            val ids = service.nonBacklogObjectIds("CHE")

            assertEquals(setOf(finalItem.objectId, onBoardItem.objectId, inSprint.objectId), ids)
            assertTrue(backlogItem.objectId !in ids) // 非 final ∧ 不在 sprint ∧ 未 onBoard → 不入选
        }

        @Test
        fun `无 membership——只按终态与 onBoard 判定,不查组表`() {
            row = row.copy(onBoard = true)
            every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns listOf(row)
            every { memberships.findByItemObjectIdIn(any()) } returns emptyList()

            assertEquals(setOf(itemOid), service.nonBacklogObjectIds("CHE"))
        }
    }

    // ---------- get ----------

    @Nested
    inner class Get {
        @Test
        fun `在册 item——走 list 组装,gitRefs 附加`() {
            val dto = service.get(itemOid)

            assertEquals("CHE-37", dto.number)

            assertEquals("To Do", dto.status)
        }

        @Test
        fun `软删 item——列表不可见,状态前缀「已删除」`() {
            row = row.copy(deletedAt = Instant.parse("2026-10-15T00:00:00Z"))

            val dto = service.get(itemOid)

            assertTrue(dto.status.startsWith("[已删除]"))

            assertEquals("CHE-37", dto.number)
        }

        @Test
        fun `不存在——404`() {
            every { itemRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> { service.get(UUID.randomUUID()) }
        }

        // YPJ-572(spec 0338):单票化分支覆盖——父票编号回填/缺父、成员按需取、blocked 单票口径
        @Test
        fun `父票编号回填,无父与父缺失为 null`() {
            val parentOid = UUID(0, 800)
            row = row.copy(parentObjectId = parentOid)
            every { itemRepo.findByObjectId(parentOid) } returns newItem().copy(objectId = parentOid, number = 5)
            assertEquals("CHE-5", service.get(itemOid).parentNumber)

            every { itemRepo.findByObjectId(parentOid) } returns null // 父行缺失:脏数据不炸
            assertNull(service.get(itemOid).parentNumber)

            row = row.copy(parentObjectId = null)
            assertNull(service.get(itemOid).parentNumber)
        }

        @Test
        fun `assignee 按需取成员——名字与色回填`() {
            row = row.copy(assigneeObjectId = me.objectId)
            every { membersRepo.findAllByObjectIdIn(any()) } returns listOf(me)

            val dto = service.get(itemOid)

            assertEquals("me", dto.assignee)
        }

        @Test
        fun `blocked 单票口径——unfinishedBlockerNumbers 非空即阻塞`() {
            every { dependencyService.unfinishedBlockerNumbers(row) } returns listOf("CHE-2", "CHE-10")

            val dto = service.get(itemOid)

            assertTrue(dto.blocked)
            assertEquals(listOf("CHE-2", "CHE-10"), dto.blockedBy)
        }

        @Test
        fun `sprint 归属——非 l1 跳过,未完成入 latest`() {
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val active =
                yangzhou.persistence.ItemGroup(
                    projectObjectId = projectObjectId,
                    type = "sprint",
                    name = "活组",
                    status = "active",
                    objectId = UUID(0, 401),
                )
            val epic = yangzhou.persistence.ItemGroup(projectObjectId = projectObjectId, type = "epic", name = "史诗", objectId = UUID(0, 402))
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(
                    yangzhou.persistence.ItemGroupMember(groupObjectId = epic.objectId, itemObjectId = itemOid),
                    yangzhou.persistence.ItemGroupMember(groupObjectId = active.objectId, itemObjectId = itemOid),
                )
            every { groups.findAllByObjectIdIn(any()) } returns listOf(active, epic)

            val dto = service.get(itemOid)

            assertEquals("活组", dto.sprintName)
            assertEquals(active.objectId, dto.sprintId)
        }

        @Test
        fun `sprint 归属——仅 completed 时取最近一次且仍回填`() {
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val old =
                yangzhou.persistence.ItemGroup(
                    projectObjectId = projectObjectId,
                    type = "sprint",
                    name = "旧冲刺",
                    status = "completed",
                    createdAt = Instant.parse("2026-01-01T00:00:00Z"),
                    objectId = UUID(0, 403),
                )
            val recent =
                yangzhou.persistence.ItemGroup(
                    projectObjectId = projectObjectId,
                    type = "sprint",
                    name = "新冲刺",
                    status = "completed",
                    createdAt = Instant.parse("2026-02-01T00:00:00Z"),
                    objectId = UUID(0, 404),
                )
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(
                    yangzhou.persistence.ItemGroupMember(groupObjectId = old.objectId, itemObjectId = itemOid),
                    yangzhou.persistence.ItemGroupMember(groupObjectId = recent.objectId, itemObjectId = itemOid),
                )
            every { groups.findAllByObjectIdIn(any()) } returns listOf(old, recent)

            assertEquals("新冲刺", service.get(itemOid).sprintName)
        }

        @Test
        fun `getSlim 不存在——404`() {
            every { itemRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> { service.getSlim(UUID.randomUUID()) }
        }
    }

    // ---------- update ----------

    @Nested
    inner class Update {
        private val targetStatus = Status(id = 150, projectObjectId = projectObjectId, name = "In Progress", position = 2)

        // YPJ-274(spec 0167):关闭理由分支
        private fun moveTo(status: Status, reason: String? = null, note: String? = null) = service.update(itemOid, title = null, description = null, type = null, statusItemId = status.objectId, parentItemId = null, closeReason = reason, closeNote = note)

        private fun stubTransition(vararg chain: Status) {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, any()) } answers { chain.firstOrNull { it.objectId == secondArg<UUID>() } }
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns chain.toList()
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
            row = row.copy(assigneeObjectId = me.objectId)
        }

        @Test
        fun `转终态不带理由——写 done,活动不带括号`() {
            stubTransition(startStatus, doneStatus)
            moveTo(doneStatus)
            assertEquals("done", row.closeReason)
            verify { effects.activity(any(), "status_changed", any(), "Done", any(), any()) }
        }

        @Test
        fun `转终态带理由与备注——写入,活动 newValue 带理由和备注`() {
            stubTransition(startStatus, doneStatus)
            moveTo(doneStatus, reason = "superseded", note = "被 YPJ-1 取代")
            assertEquals("superseded", row.closeReason)
            assertEquals("被 YPJ-1 取代", row.closeNote)
            verify { effects.activity(any(), "status_changed", any(), "Done(被取代:被 YPJ-1 取代)", any(), any()) }
        }

        @Test
        fun `转终态带理由无备注——活动 newValue 只带理由括号`() {
            stubTransition(startStatus, doneStatus)

            moveTo(doneStatus, reason = "superseded", note = "")

            verify { effects.activity(any(), "status_changed", any(), "Done(被取代)", any(), any()) }
        }

        @Test
        fun `reopen——清空理由与备注`() {
            stubTransition(startStatus, targetStatus, doneStatus)
            row = row.copy(statusObjectId = doneStatus.objectId, closeReason = "wontfix", closeNote = "x")
            moveTo(targetStatus)
            assertEquals(null, row.closeReason)
            assertEquals(null, row.closeNote)
        }

        @Test
        fun `终态票只改 note——落 note 但不记 close_reason_changed`() {
            row = row.copy(statusObjectId = doneStatus.objectId, closeReason = "done", closeNote = "旧备注")
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, doneStatus.objectId) } returns doneStatus
            service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, closeReason = "done", closeNote = "新备注")
            assertEquals("新备注", row.closeNote)
            // spec 0425:同一理由重复/只改 note = 已是目标状态,不留 close_reason_changed(完成→完成 噪音)
            verify(exactly = 0) { activityRepo.save(match { it.kind == "close_reason_changed" }) }
        }

        @Test
        fun `终态票只改理由——记 close_reason_changed 且改回 done 清 note`() {
            row = row.copy(statusObjectId = doneStatus.objectId, closeReason = "wontfix", closeNote = "x")
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, doneStatus.objectId) } returns doneStatus
            service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, closeReason = "done")
            assertEquals("done", row.closeReason)
            assertEquals(null, row.closeNote)
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("close_reason_changed", act.captured.kind)
            assertEquals("不做", act.captured.oldValue)
            assertEquals("完成", act.captured.newValue)
        }

        @Test
        fun `非终态带理由 400,非法枚举 400,非终态票只改理由 400`() {
            stubTransition(startStatus, targetStatus, doneStatus)
            assertEquals("仅转终态可填关闭理由", assertFailsWith<BadRequestException> { moveTo(targetStatus, reason = "wontfix") }.message)
            assertEquals("closeReason 取值非法", assertFailsWith<BadRequestException> { moveTo(doneStatus, reason = "nope") }.message)
            assertEquals("仅终态 item 可设置关闭理由", assertFailsWith<BadRequestException> { service.update(itemOid, null, null, null, null, null, closeReason = "wontfix") }.message)
        }

        @Test
        fun `改 title——save 新值并留 title_changed 活动`() {
            service.update(itemOid, title = "改名", description = null, type = null, statusItemId = null, parentItemId = null)

            assertEquals("改名", row.title)

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("title_changed", act.captured.kind)
        }

        @Test
        fun `状态迁移——过迁移守卫,写 manual 历史 + 通知`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus

            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, targetStatus, doneStatus)

            row = row.copy(assigneeObjectId = me.objectId) // 已有主,过开工守卫

            // YPJ-238:该 item 无排序行,迁移不动 board_item_order(relaxed mock 默认值不可信,显式 stub)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
            val dto =
                service.update(
                    itemOid,
                    title = null,
                    description = null,
                    type = null,
                    statusItemId = targetStatus.objectId,
                    parentItemId = null,
                )

            assertEquals("In Progress", dto.status)

            verify { workflow.assertTransitionAllowed(projectObjectId, startStatus.objectId, targetStatus.objectId) }

            val history = slot<ItemStatusHistory>()

            verify { historyRepo.save(capture(history)) }

            assertEquals("manual", history.captured.source)

            assertEquals(startStatus.objectId, history.captured.fromStatusObjectId)

            verify { effects.statusChanged(any(), me.objectId, "To Do", "In Progress") }
        }

        @Test
        fun `隐式认领——未指派离开起点态自动认领给操作人（spec 0291）`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, targetStatus)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null

            val dto =
                service.update(
                    itemOid,
                    title = null,
                    description = null,
                    type = null,
                    statusItemId = targetStatus.objectId,
                    parentItemId = null,
                )

            assertEquals(me.objectId, row.assigneeObjectId) // 隐式认领

            verify { effects.activity(any(), "claimed", null, "me", me.objectId, any()) }
            verify { effects.claimed(any(), me.objectId, "me") }
        }

        @Test
        fun `未指派离开起点态直迁终态——豁免开工门禁（2026-11-25 用户拍板：决定不做即可关）`() {
            // row 保持未指派；To Do(START)→ Done(FINAL) 不再 409，转终态写 done
            every {
                statuses.findByProjectObjectIdAndObjectId(projectObjectId, any())
            } answers { listOf(startStatus, doneStatus).firstOrNull { it.objectId == secondArg<UUID>() } }
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, doneStatus)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null

            val dto = moveTo(doneStatus)

            assertEquals("Done", dto.status)
            assertEquals("done", row.closeReason)
        }

        @Test
        fun `WIP 已满——409`() {
            val wipStatus = targetStatus.copy(wipLimit = 1)

            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, wipStatus.objectId) } returns wipStatus

            row = row.copy(assigneeObjectId = me.objectId)

            every { itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, wipStatus.objectId) } returns
                listOf(row, row.copy(id = 1)) // 已有 2 ≥ 1

            val e =
                assertFailsWith<ConflictException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = wipStatus.objectId,
                        parentItemId = null,
                    )
                }

            assertTrue(e.message!!.startsWith("该列 WIP 已满"))
        }

        @Test
        fun `closeNote 超长——400`() {
            stubTransition(startStatus, doneStatus)

            val e =
                assertFailsWith<BadRequestException> {
                    moveTo(doneStatus, reason = "superseded", note = "x".repeat(2001))
                }

            assertTrue(e.message!!.contains("closeNote 超长"))
        }

        @Test
        fun `旧状态不在状态表——历史行 from 为 null 仍落库`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus
            // 状态表里查不到当前状态 → oldStatus = null(数据破损/自定义流:不阻断迁移)
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(targetStatus, doneStatus)
            row = row.copy(assigneeObjectId = me.objectId)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null

            val dto =
                service.update(
                    itemOid,
                    title = null,
                    description = null,
                    type = null,
                    statusItemId = targetStatus.objectId,
                    parentItemId = null,
                )

            assertEquals("In Progress", dto.status)
            val history = slot<ItemStatusHistory>()
            verify { historyRepo.save(capture(history)) }
            assertNull(history.captured.fromStatusObjectId)
        }

        @Test
        fun `负责人已停用——启动到进行态 409`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, targetStatus)
            every { membersRepo.findByObjectId(me.objectId) } returns
                me.copy(status = yangzhou.persistence.MemberStatus.DISABLED)
            row = row.copy(assigneeObjectId = me.objectId)

            val e =
                assertFailsWith<ConflictException> {
                    service.update(itemOid, null, null, null, targetStatus.objectId, null)
                }

            assertTrue(e.message!!.contains("负责人已停用"))
        }

        @Test
        fun `离开起点自动挂 active sprint——并回显 sprint 名`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, targetStatus, doneStatus)
            row = row.copy(assigneeObjectId = me.objectId)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
            every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
            every { memberships.save(any()) } answers { firstArg() }
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(id = 1, objectId = UUID(0, 2), projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val sprint =
                ItemGroup(id = 1, objectId = UUID(0, 301), projectObjectId = projectObjectId, type = "sprint", name = "V33", status = "active")
            every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprint)

            val dto = service.update(itemOid, null, null, null, targetStatus.objectId, null)

            assertEquals("V33", dto.autoAssignedSprintName)
            verify {
                memberships.save(match { it.groupObjectId == sprint.objectId && it.itemObjectId == row.objectId })
                feasibilityService.recomputeProjectSignal(projectObjectId)
                effects.statusChanged(any(), me.objectId, "To Do", "In Progress")
            }
        }

        @Test
        fun `父 item 不属于该项目——400`() {
            val other = newItem().copy(objectId = UUID.randomUUID(), projectObjectId = UUID(0, 2))

            every { itemRepo.findByObjectId(other.objectId) } returns other

            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = null,
                        parentItemId = other.objectId,
                    )
                }

            assertEquals("父 item 不属于该项目", e.message)
        }

        @Test
        fun `type 非法——400`() {
            val e =
                assertFailsWith<BadRequestException> {
                    service.update(itemOid, title = null, description = null, type = "epic", statusItemId = null, parentItemId = null)
                }

            assertEquals("type 取值非法", e.message)
        }

        @Test
        fun `priority 非法——400`() {
            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = null,
                        parentItemId = null,
                        priorityText = "P9",
                    )
                }

            assertTrue(e.message!!.startsWith("priority 只能是 P0–P3"))
        }

        @Test
        fun `开始晚于截止——400`() {
            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = null,
                        parentItemId = null,
                        startDateText = "2026-11-01",
                        dueDateText = "2026-10-01",
                    )
                }

            assertEquals("开始日期不能晚于截止日期", e.message)
        }

        // ---------- YPJ-523(spec 0312):due-only 合法化(推翻 YPJ-245 §12.5;start/due 独立,唯一不变量双有时 start ≤ due) ----------

        @Test
        fun `due 显式且无 start——合法 due-only,警告不反推预估(YPJ-523)`() {
            val dto =
                service.update(
                    itemOid,
                    title = null,
                    description = null,
                    type = null,
                    statusItemId = null,
                    parentItemId = null,
                    dueDateText = "2026-11-25",
                )

            assertNull(row.startDate)
            assertEquals(LocalDateTime.parse("2026-11-25T23:59:59"), row.dueDate)
            assertTrue(dto.warnings.any { "无开始日期" in it })
        }

        @Test
        fun `清 start 残留 due——合法降为 due-only(YPJ-523 独立字段)`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-25T18:00"))

            service.update(
                itemOid,
                title = null,
                description = null,
                type = null,
                statusItemId = null,
                parentItemId = null,
                startDateText = "",
            )

            assertNull(row.startDate)
            assertEquals(LocalDateTime.parse("2026-11-25T18:00"), row.dueDate)
        }

        @Test
        fun `PATCH 只带 due——存量 start 保持不变(YPJ-245 探针回归,due-only PATCH 不再抹 start)`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"))

            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                dueDateText = "2026-11-25",
            )

            assertEquals(LocalDateTime.parse("2026-11-23T09:00"), row.startDate)
            assertEquals(LocalDateTime.parse("2026-11-25T23:59:59"), row.dueDate)
        }

        @Test
        fun `due 变更触发后继联动——warnings 追加(YPJ-212)`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T00:00"), dueDate = LocalDateTime.parse("2026-11-25T23:59:59"))
            every { rescheduleService.propagate(any(), any(), any(), any()) } returns
                yangzhou.api.business.dependency.RescheduleService.RescheduleResult(listOf("CHE-2", "CHE-3"))

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-27",
                )

            assertTrue(dto.warnings.any { "后继联动:已平移 2 项(CHE-2、CHE-3)" == it })
            verify(exactly = 1) { rescheduleService.propagate(any(), any(), any(), any()) }
        }

        @Test
        fun `start+due 同发——合法(排期窗口,YPJ-245)`() {
            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23", dueDateText = "2026-11-25",
            )

            assertEquals(LocalDateTime.parse("2026-11-23T00:00"), row.startDate)
            assertEquals(LocalDateTime.parse("2026-11-25T23:59:59"), row.dueDate)
        }

        // ---------- YPJ-235(spec 0146):due 缺省时按 estimate 工作日铺算 ----------

        @Test
        fun `due 缺省且 estimate 有值——全天窗下 date-only 起当日零点加 5h`() {
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour")

            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23", // 周一,date-only → 00:00(SRS v4 缺省 24h 全天窗)
            )

            assertEquals(LocalDateTime.parse("2026-11-23T05:00"), row.dueDate)
        }

        @Test
        fun `due 缺省——13h 全天窗当日零点起铺完(不再跨日)`() {
            row = row.copy(estimateValue = 13.0, estimateUnit = "hour")

            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23",
            )

            // 24h 全天窗:00:00 + 13h 当日完成(铺算=钟表加法)
            assertEquals(LocalDateTime.parse("2026-11-23T13:00"), row.dueDate)
        }

        @Test
        fun `due 缺省且已有 due——重算覆盖(due 是果)`() {
            row = row.copy(estimateValue = 13.0, estimateUnit = "hour", dueDate = LocalDateTime.parse("2026-11-23T18:00"))

            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23T09:00",
            )

            // 24h 全天窗:09:00 + 13h 当日 22:00
            assertEquals(LocalDateTime.parse("2026-11-23T22:00"), row.dueDate)
        }

        @Test
        fun `无 estimate——due 缺省时保持 null(旧行为)`() {
            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23",
            )

            assertNull(row.dueDate)
        }

        @Test
        fun `due 空串显式清除且预估有值——铺算回填(YPJ-243 推翻 0146 清除不回填)`() {
            row =
                row.copy(
                    estimateValue = 5.0,
                    estimateUnit = "hour",
                    startDate = LocalDateTime.parse("2026-11-23T09:00"),
                    dueDate = LocalDateTime.parse("2026-11-23T18:00"),
                )

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "",
                )

            assertEquals(LocalDateTime.parse("2026-11-23T14:00"), row.dueDate)
            assertTrue(dto.warnings.any { "回填" in it })
        }

        @Test
        fun `day 与 week 单位换算——24h 全天窗(SRS v4)`() {
            row = row.copy(estimateValue = 2.0, estimateUnit = "day")
            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23",
            )
            // 1 day = 24h:2 day = 48h → 11-25 00:00
            assertEquals(LocalDateTime.parse("2026-11-25T00:00"), row.dueDate)

            row = row.copy(estimateValue = 1.0, estimateUnit = "week")
            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23",
            )
            // 1 week = 7×24h = 168h(无 weekend 休息日)→ 11-30 00:00
            assertEquals(LocalDateTime.parse("2026-11-30T00:00"), row.dueDate)
        }

        @Test
        fun `item 不存在——404`() {
            every { itemRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> {
                service.update(UUID.randomUUID(), title = null, description = null, type = null, statusItemId = null, parentItemId = null)
            }
        }

        // ---------- YPJ-243(spec 0150):双向互算·后写者为准 ----------

        @Test
        fun `estimate 后写——显式改预估重算 due + 警告`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-25T18:00"))

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    estimateValueText = "5", estimateUnitText = "hour",
                )

            assertEquals(LocalDateTime.parse("2026-11-23T14:00"), row.dueDate)
            assertTrue(dto.warnings.any { "重算" in it })
        }

        @Test
        fun `estimate 后写——无 start 只警告不铺算`() {
            row = row.copy(startDate = null, dueDate = null)

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    estimateValueText = "5", estimateUnitText = "hour",
                )

            assertNull(row.dueDate)
            assertTrue(dto.warnings.any { "无开始日期" in it })
        }

        @Test
        fun `due 后写——显式改 due 反推 estimate(无预估填预估,YPJ-243)`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"), estimateValue = null, estimateUnit = null)

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-23T14:00",
                )

            assertEquals(5.0, row.estimateValue)
            assertEquals("hour", row.estimateUnit)
            assertTrue(dto.warnings.any { "预估已按起止重算" in it })
        }

        @Test
        fun `due 后写——无 start 仅警告不反推预估(YPJ-523 推翻 YPJ-245 400)`() {
            row = row.copy(startDate = null, estimateValue = 3.0, estimateUnit = "hour")

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-23T14:00",
                )

            assertTrue(dto.warnings.any { "无开始日期" in it })
            assertEquals(3.0, row.estimateValue)
        }

        @Test
        fun `双显式冲突——双存+冲突警告不互算`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"))

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-24T13:00", estimateValueText = "5", estimateUnitText = "hour",
                )

            // due 13h(当日 9h+次日 4h) vs estimate 5h → 双存,不互算
            assertEquals(LocalDateTime.parse("2026-11-24T13:00"), row.dueDate)
            assertEquals(5.0, row.estimateValue)
            assertTrue(dto.warnings.any { "不一致" in it })
        }

        @Test
        fun `双显式一致——无冲突警告`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"))

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-23T14:00", estimateValueText = "5", estimateUnitText = "hour",
                )

            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `start+due 同发=排期窗口——双存,estimate 不动(YPJ-243 收窄)`() {
            row = row.copy(estimateValue = 3.0, estimateUnit = "hour")

            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    startDateText = "2026-11-23", dueDateText = "2026-11-30T12:00",
                )

            assertEquals(3.0, row.estimateValue)
            assertEquals("hour", row.estimateUnit)
            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `date-only due——全天窗缺省当日日末秒精度 235959(防纳秒常量被 timestamp 六位微秒进位成次日零点)`() {
            service.update(
                itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                startDateText = "2026-11-23", // §12.5(YPJ-245):due-only 400,显式带 start
                dueDateText = "2026-11-23",
            )

            assertEquals(LocalDateTime.parse("2026-11-23T23:59:59"), row.dueDate)
        }

        @Test
        fun `仅改标题——互算不触发 warnings 空`() {
            val dto =
                service.update(
                    itemOid, title = "改名", description = null, type = null, statusItemId = null, parentItemId = null,
                )

            assertTrue(dto.warnings.isEmpty())
        }

        // ---------- YPJ-380:开工须有主 / 回退 / FINAL 落档分支补测 ----------

        @Test
        fun `未指派从进行态迁移——开工门禁不拦(旧状态非起点)`() {
            row = row.copy(statusObjectId = targetStatus.objectId)
            stubTransition(startStatus, targetStatus, doneStatus)
            row = row.copy(assigneeObjectId = null)
            moveTo(targetStatus) // ACTIVE→ACTIVE:oldStatus 非起点,即使未指派也不拦
            assertEquals(targetStatus.objectId, row.statusObjectId)
        }

        @Test
        fun `未指派留在起点态迁移——不拦(目标仍为起点)`() {
            stubTransition(startStatus)
            row = row.copy(assigneeObjectId = null)
            moveTo(startStatus) // START→START:目标仍起点,不构成开工
            assertEquals(startStatus.objectId, row.statusObjectId)
        }

        @Test
        fun `终态同态迁移不带理由——理由被 done 覆盖,不重复落档`() {
            row = row.copy(statusObjectId = doneStatus.objectId, closeReason = "superseded")
            stubTransition(startStatus, doneStatus)
            row = row.copy(assigneeObjectId = null)
            moveTo(doneStatus) // FINAL→FINAL 无理由:目标终态 → auto-done 覆盖(库存为 superseded→done);不重复触发落档
            assertEquals("done", row.closeReason)
            verify(exactly = 0) { itemFinalize.onFinalized(any()) }
        }

        @Test
        fun `旧状态不在状态表进终态——仍触发 FINAL 落档`() {
            row = row.copy(statusObjectId = UUID(0, 77))
            stubTransition(startStatus, doneStatus)
            row = row.copy(assigneeObjectId = null)
            moveTo(doneStatus)
            verify(exactly = 1) { itemFinalize.onFinalized(itemOid) }
        }

        // ---------- YPJ-380:日期互算真值表补测(spec 0150 后写者为准) ----------

        @Test
        fun `estimate 后写重算与存量 due 一致——不告警不改值`() {
            row = row.copy(estimateValue = 4.0, estimateUnit = "hour", startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-23T14:00"))
            val dto = service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, estimateValueText = "5", estimateUnitText = "hour")
            assertTrue(dto.warnings.isEmpty())
            assertEquals(LocalDateTime.parse("2026-11-23T14:00"), row.dueDate)
        }

        @Test
        fun `estimate 清空——不铺算不改 due`() {
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour", startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-23T14:00"))
            val dto = service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, estimateValueText = "", estimateUnitText = "")
            assertNull(row.estimateValue)
            assertEquals(LocalDateTime.parse("2026-11-23T14:00"), row.dueDate)
            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `due 清除且无预估——清空不回填`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-23T14:00"))
            service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, dueDateText = "")
            assertNull(row.dueDate)
        }

        @Test
        fun `due 清除且无 start——清空保留不回填`() {
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour")
            service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, dueDateText = "")
            assertNull(row.dueDate)
            assertNull(row.startDate)
        }

        @Test
        fun `改预估加显式 due 且无 start——双存不互算(YPJ-523 因无 start 跳过 H1)`() {
            row = row.copy(estimateValue = 3.0, estimateUnit = "hour")
            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-24T13:00", estimateValueText = "5", estimateUnitText = "hour",
                )
            assertEquals(5.0, row.estimateValue)
            assertEquals(LocalDateTime.parse("2026-11-24T13:00"), row.dueDate)
            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `清预估加显式 due——due 保留不互算`() {
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour", startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-23T18:00"))
            val dto =
                service.update(
                    itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                    dueDateText = "2026-11-24T13:00", estimateValueText = "", estimateUnitText = "",
                )
            assertNull(row.estimateValue)
            assertEquals(LocalDateTime.parse("2026-11-24T13:00"), row.dueDate)
            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `start 显式铺算与存量 due 一致——due 不变(果随因)`() {
            // YPJ-380:L756 false 口径——重算==存量 due 时不覆写
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour", startDate = LocalDateTime.parse("2026-11-22T10:00"), dueDate = LocalDateTime.parse("2026-11-23T05:00"))
            val dto = service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, startDateText = "2026-11-23")
            assertEquals(LocalDateTime.parse("2026-11-23T05:00"), row.dueDate)
            assertTrue(dto.warnings.isEmpty())
        }

        @Test
        fun `清预估不带 due——due 保持原值不互算`() {
            row = row.copy(estimateValue = 5.0, estimateUnit = "hour", startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-23T18:00"))
            service.update(itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null, estimateValueText = "", estimateUnitText = "")
            assertNull(row.estimateValue)
            assertEquals(LocalDateTime.parse("2026-11-23T18:00"), row.dueDate)
        }
    }

    // ---------- YPJ-474(spec 0291):人 WIP——进入 ACTIVE 的计数分支(单测覆盖边缘分支,主路径归集成) ----------

    @Nested
    inner class PersonWip {
        private val activeStatus = Status(id = 150, projectObjectId = projectObjectId, name = "In Progress", statusType = yangzhou.persistence.StatusType.ACTIVE, position = 2)
        private val inReviewStatus = Status(id = 151, projectObjectId = projectObjectId, name = "In Review", statusType = yangzhou.persistence.StatusType.ACTIVE, position = 4)

        private fun moveTo(status: Status) = service.update(
            itemOid,
            title = null,
            description = null,
            type = null,
            statusItemId = status.objectId,
            parentItemId = null,
        )

        private fun stubTransition(vararg chain: Status) {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, any()) } answers { chain.firstOrNull { it.objectId == secondArg<UUID>() } }
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns chain.toList()
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
            row = row.copy(assigneeObjectId = me.objectId)
        }

        @Test
        fun `项目内ACTIVE计数达上限即拒`() {
            stubTransition(startStatus, activeStatus)
            val other1 = newItem().copy(objectId = UUID(1, 1), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            val other2 = newItem().copy(objectId = UUID(1, 2), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row, other1, other2)

            val ex = assertFailsWith<ConflictException> { moveTo(activeStatus) }
            assertTrue(ex.message!!.contains("每人并行上限:2"))
        }

        @Test
        fun `跨项目票不计入——额度按项目独立`() {
            stubTransition(startStatus, activeStatus)
            val otherProject = UUID(9, 9)
            val cross = newItem().copy(objectId = UUID(1, 1), projectObjectId = otherProject, assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row, cross)

            moveTo(activeStatus) // 不抛
        }

        @Test
        fun `当前票自己已在ACTIVE——列间挪动不计自己`() {
            stubTransition(activeStatus, activeStatus)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row)

            moveTo(activeStatus) // 不抛
        }

        @Test
        fun `START旧态进入ACTIVE且额度内放行`() {
            stubTransition(startStatus, activeStatus)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row)

            moveTo(activeStatus) // 不抛
        }

        // ---------- YPJ-559(spec 0330):父票直进 + In Review 豁免 ----------

        @Test
        fun `目标票是伞票——满额仍直进`() {
            stubTransition(startStatus, activeStatus)
            val other1 = newItem().copy(objectId = UUID(1, 1), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            val other2 = newItem().copy(objectId = UUID(1, 2), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row, other1, other2)
            every { itemRepo.existsByParentObjectIdAndDeletedAtIsNull(row.objectId!!) } returns true

            moveTo(activeStatus) // 不抛:目标票是父票,跳过检查
        }

        @Test
        fun `InReview列的票不计入——额度内放行`() {
            stubTransition(startStatus, activeStatus, inReviewStatus)
            val inReview = newItem().copy(objectId = UUID(1, 1), assigneeObjectId = me.objectId, statusObjectId = inReviewStatus.objectId)
            val other = newItem().copy(objectId = UUID(1, 2), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row, inReview, other)

            moveTo(activeStatus) // 不抛:计数只算 1(only other)
        }

        @Test
        fun `满额时进入InReview——入列不占额度检查放行`() {
            stubTransition(startStatus, inReviewStatus, activeStatus)
            val other1 = newItem().copy(objectId = UUID(1, 1), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            val other2 = newItem().copy(objectId = UUID(1, 2), assigneeObjectId = me.objectId, statusObjectId = activeStatus.objectId)
            every { itemRepo.findByAssigneeObjectIdAndDeletedAtIsNull(me.objectId) } returns listOf(row, other1, other2)

            moveTo(inReviewStatus) // 不抛:进 In Review 本身不检查额度
        }
    }

    // ---------- YPJ-380:applySprintPullSchedule 的 nextWorkMoment 分支(拉入起点决策) ----------

    @Nested
    inner class ApplySprintPullSchedule {
        // 用 systemDefault 构造时刻:工作日/周末按本机时区日历成立,UTC CI 与 +08 本机同语义
        private fun at(ymd: String, hm: String): Instant = LocalDate.parse(ymd).atTime(LocalTime.parse(hm)).atZone(ZoneId.systemDefault()).toInstant()

        private fun stubProject(ws: String, we: String) {
            every { projects.findByObjectId(projectObjectId) } returns project.copy(workMode = "work", workdayStart = ws, workdayEnd = we)
        }

        private val timedItem: Item
            get() = row.copy(estimateValue = 5.0, estimateUnit = "hour", startDate = null, dueDate = null)

        @Test
        fun `fullDay 工作制周五晚拉入——不折窗,当日原时刻起算`() {
            every { clock.instant() } returns at("2026-11-20", "20:00") // 周五 20:00
            stubProject("00:00", "24:00")
            val saved = service.applySprintPullSchedule(timedItem)
            assertEquals(LocalDateTime.parse("2026-11-20T20:00"), saved.startDate)
        }

        @Test
        fun `零点起而 18 点止——非全天窗,超窗进位跨周末到周一零点`() {
            every { clock.instant() } returns at("2026-11-20", "20:00") // 周五 20:00
            stubProject("00:00", "18:00")
            val saved = service.applySprintPullSchedule(timedItem)
            assertEquals(LocalDateTime.parse("2026-11-23T00:00"), saved.startDate)
            assertEquals(LocalDateTime.parse("2026-11-23T05:00"), saved.dueDate)
        }

        @Test
        fun `周五日中在窗内——当日原时刻起算`() {
            every { clock.instant() } returns at("2026-11-20", "12:00") // 周五 12:00
            stubProject("09:00", "18:00")
            val saved = service.applySprintPullSchedule(timedItem)
            assertEquals(LocalDateTime.parse("2026-11-20T12:00"), saved.startDate)
            assertEquals(LocalDateTime.parse("2026-11-20T17:00"), saved.dueDate)
        }

        @Test
        fun `周五晚超窗——进位到下周一窗起`() {
            every { clock.instant() } returns at("2026-11-20", "20:00") // 周五 20:00
            stubProject("09:00", "18:00")
            val saved = service.applySprintPullSchedule(timedItem)
            assertEquals(LocalDateTime.parse("2026-11-23T09:00"), saved.startDate)
            assertEquals(LocalDateTime.parse("2026-11-23T14:00"), saved.dueDate)
        }
    }

    // ---------- replaceRequirements ----------

    @Nested
    inner class ReplaceRequirements {
        @Test
        fun `整表替换——先删后建,留 requirement_changed 活动,触发重算`() {
            val def =
                yangzhou.persistence.AttributeDefinition(
                    id = 55,
                    objectId = UUID(0, 55),
                    workspaceObjectId = workspaceObjectId,
                    name = "Kotlin",
                    kind = "skill",
                )

            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(def)

            val dto = service.replaceRequirements(itemOid, listOf(ItemService.RequirementDto("Kotlin", 2)))

            verify { requirementRepo.deleteByItemObjectId(UUID(0, 999)) }

            verify { requirementRepo.save(match { it.attributeDefinitionObjectId == UUID(0, 55) && it.minLevel == 2 }) }

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("requirement_changed", act.captured.kind)

            assertEquals("Kotlin>=2", act.captured.newValue)

            assertEquals("(清空)", act.captured.oldValue) // spec 0271:改前无需求

            verify { feasibilityService.recomputeProjectSignal(projectObjectId) }

            assertEquals("CHE-37", dto.number)
        }

        @Test
        fun `替换前快照——含无等级项与未知名属性`() {
            val def =
                yangzhou.persistence.AttributeDefinition(
                    id = 55,
                    objectId = UUID(0, 55),
                    workspaceObjectId = workspaceObjectId,
                    name = "Kotlin",
                    kind = "skill",
                )
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(def)
            every { requirementRepo.findByItemObjectId(itemOid) } returns
                listOf(
                    yangzhou.persistence.Requirement(itemObjectId = itemOid, attributeDefinitionObjectId = UUID(0, 55), minLevel = null),
                    yangzhou.persistence.Requirement(itemObjectId = itemOid, attributeDefinitionObjectId = UUID(0, 56), minLevel = 2),
                )
            every { definitions.findAllByObjectIdIn(any()) } returns listOf(def)

            service.replaceRequirements(itemOid, emptyList())

            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("Kotlin;?>=2", act.captured.oldValue)
        }

        @Test
        fun `清空——活动 newValue 为(清空)`() {
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()

            service.replaceRequirements(itemOid, emptyList())

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("(清空)", act.captured.newValue)
        }

        @Test
        fun `属性不在词表——400`() {
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()

            val e =
                assertFailsWith<BadRequestException> {
                    service.replaceRequirements(itemOid, listOf(ItemService.RequirementDto("Go", 1)))
                }

            assertTrue(e.message!!.startsWith("词表中没有属性:Go"))
        }

        @Test
        fun `label 类词表不得挂需求——400,引导走 labels 接口`() { // spec 0197
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns
                listOf(
                    yangzhou.persistence.AttributeDefinition(
                        id = 78,
                        objectId = UUID(0, 78),
                        workspaceObjectId = workspaceObjectId,
                        name = "performance",
                        kind = "label",
                    ),
                )

            val e =
                assertFailsWith<BadRequestException> {
                    service.replaceRequirements(itemOid, listOf(ItemService.RequirementDto("performance", null)))
                }

            assertTrue(e.message!!.startsWith("标签类词表请走"))
            verify(exactly = 0) { requirementRepo.save(any()) }
        }
    }

    @Nested
    inner class ReplaceAttributes {
        private val customDef =
            yangzhou.persistence.AttributeDefinition(
                id = 77,
                objectId = UUID(0, 77),
                workspaceObjectId = workspaceObjectId,
                name = "模块",
                kind = "custom",
            )

        @Test
        fun `整表替换——先删后建,留 attribute_changed 活动,DTO 回带`() {
            every { definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, "模块") } returns customDef

            every { itemAttributes.findByItemObjectId(UUID(0, 999)) } returns
                listOf(
                    yangzhou.persistence.ItemAttribute(
                        id = 1L,
                        objectId = UUID(0, 1),
                        itemObjectId = UUID(0, 999),
                        attributeDefinitionObjectId = UUID(0, 77),
                        value = "支付",
                    ),
                )

            every { definitions.findAllByObjectIdIn(any()) } returns listOf(customDef)

            val dto = service.replaceAttributes(itemOid, listOf(ItemService.ItemAttributeDto("模块", "支付")))

            verify { itemAttributes.deleteByItemObjectId(UUID(0, 999)) }

            verify { itemAttributes.save(match { it.attributeDefinitionObjectId == UUID(0, 77) && it.value == "支付" }) }

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("attribute_changed", act.captured.kind)

            assertEquals("模块=支付", act.captured.newValue)

            assertEquals("模块=支付", act.captured.oldValue) // spec 0271:old = 替换前快照

            // YPJ-572(spec 0338 方案 A):写响应为精简返回体,attributes 恒空;真值走 get()
            assertEquals(0, dto.attributes.size)
        }

        @Test
        fun `清空——活动 newValue 为(清空)`() {
            service.replaceAttributes(itemOid, emptyList())

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("(清空)", act.captured.newValue)
        }

        @Test
        fun `非 custom 词表——400`() {
            val labelDef =
                yangzhou.persistence.AttributeDefinition(
                    id = 78,
                    objectId = UUID.randomUUID(),
                    workspaceObjectId = workspaceObjectId,
                    name = "前端",
                    kind = "label",
                )

            every { definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, "前端") } returns labelDef

            val e =
                assertFailsWith<BadRequestException> {
                    service.replaceAttributes(itemOid, listOf(ItemService.ItemAttributeDto("前端", "web")))
                }

            assertTrue(e.message!!.startsWith("仅 custom 类词表"))
        }

        @Test
        fun `标签整表替换——去重、名序、label_changed 活动、不碰 requirement 表`() { // spec 0197
            val performance =
                yangzhou.persistence.AttributeDefinition(
                    id = 78,
                    objectId = UUID(0, 78),
                    workspaceObjectId = workspaceObjectId,
                    name = "performance",
                    kind = "label",
                )
            val test =
                yangzhou.persistence.AttributeDefinition(
                    id = 79,
                    objectId = UUID(0, 79),
                    workspaceObjectId = workspaceObjectId,
                    name = "test",
                    kind = "label",
                )
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(customDef, performance, test)
            every { itemLabels.findByItemObjectIdIn(any()) } returns
                listOf(
                    yangzhou.persistence.ItemLabel(itemObjectId = UUID(0, 999), attributeDefinitionObjectId = UUID(0, 78)),
                    yangzhou.persistence.ItemLabel(itemObjectId = UUID(0, 999), attributeDefinitionObjectId = UUID(0, 79)),
                )

            val dto =
                service.replaceLabels(itemOid, listOf("test", "performance", "test", " "))

            verify { itemLabels.deleteByItemObjectId(UUID(0, 999)) }
            verify(exactly = 2) { itemLabels.save(any()) }
            verify(exactly = 0) { requirementRepo.save(any()) }

            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("label_changed", act.captured.kind)
            assertEquals("performance;test", act.captured.newValue)
            assertEquals("performance;test", act.captured.oldValue) // spec 0271:old = 替换前快照
            // YPJ-572(spec 0338 方案 A):写响应为精简返回体,labels 恒空;真值走 get()
            assertEquals(0, dto.labels.size)
        }

        @Test
        fun `标签名不是 label 类词表——400`() { // spec 0197
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(customDef)

            val e =
                assertFailsWith<BadRequestException> { service.replaceLabels(itemOid, listOf("模块")) }

            assertEquals("该词表不是标签类", e.message)
        }

        @Test
        fun `标签名不在词表——400`() { // spec 0197
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()

            val e =
                assertFailsWith<BadRequestException> { service.replaceLabels(itemOid, listOf("nope")) }

            assertTrue(e.message!!.startsWith("词表中没有标签"))
        }

        @Test
        fun `词表不存在——404`() {
            every { definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, "不存在") } returns null

            assertFailsWith<NotFoundException> {
                service.replaceAttributes(itemOid, listOf(ItemService.ItemAttributeDto("不存在", "x")))
            }
        }

        @Test
        fun `同属性重复——400`() {
            every { definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, "模块") } returns customDef

            val e =
                assertFailsWith<BadRequestException> {
                    service.replaceAttributes(
                        itemOid,
                        listOf(
                            ItemService.ItemAttributeDto("模块", "a"),
                            ItemService.ItemAttributeDto("模块", "b"),
                        ),
                    )
                }

            assertTrue(e.message!!.startsWith("item 属性重复"))
        }

        @Test
        fun `空值与超长——400`() {
            every { definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, "模块") } returns customDef

            assertFailsWith<BadRequestException> {
                service.replaceAttributes(itemOid, listOf(ItemService.ItemAttributeDto("模块", "  ")))
            }

            assertFailsWith<BadRequestException> {
                service.replaceAttributes(itemOid, listOf(ItemService.ItemAttributeDto("模块", "x".repeat(501))))
            }
        }
    }

    // ---------- assign ----------

    @Nested
    inner class Assign {
        private val assignee =
            Member(
                id = 7,
                objectId = UUID(0, 7),
                workspaceObjectId = workspaceObjectId,
                username = null,
                passwordHash = null,
                displayName = "小王",
            )

        @Test
        fun `指派——写 assigned 活动并通知`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.assign(itemOid, assignee.objectId)

            assertEquals(assignee.objectId, row.assigneeObjectId)

            verify { effects.activity(any(), "assigned", null, "小王", me.objectId, any()) }

            verify { effects.assigned(any(), me.objectId, UUID(0, 7), "小王") }
        }

        @Test
        fun `取消指派——unassigned 活动`() {
            row = row.copy(assigneeObjectId = assignee.objectId)

            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.assign(itemOid, null)

            assertEquals(null, row.assigneeObjectId)

            verify { effects.activity(any(), "unassigned", "小王", null, me.objectId, any()) }
        }

        @Test
        fun `成员不存在——404`() {
            every { membersRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> { service.assign(itemOid, UUID.randomUUID()) }
        }

        @Test
        fun `池外指派——透传 409`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            every { projectMembers.assertAssignable(projectObjectId, UUID(0, 7)) } throws ConflictException("不在指派池")

            assertFailsWith<ConflictException> { service.assign(itemOid, assignee.objectId) }
        }

        // ---------- spec 0291(YPJ-473)真值表 ----------

        private fun stubOnDuty(onDuty: Boolean) {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee
            every { projectMembers.isInPool(projectObjectId, assignee.objectId!!) } returns onDuty
        }

        @Test
        fun `空票认领自己——claimed 活动并通知 actor`() {
            service.assign(itemOid, me.objectId)

            assertEquals(me.objectId, row.assigneeObjectId)
            verify { effects.activity(any(), "claimed", any(), "me", me.objectId, any()) }
            verify { effects.claimed(any(), me.objectId, "me") }
        }

        @Test
        fun `重复认领自己——幂等无活动`() {
            row = row.copy(assigneeObjectId = me.objectId)

            service.assign(itemOid, me.objectId)

            verify(exactly = 0) { activityRepo.save(any()) }
            verify(exactly = 0) { effects.claimed(any(), any(), any()) }
        }

        @Test
        fun `在岗他人已认领——认领 409`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            stubOnDuty(onDuty = true)

            val e = assertFailsWith<ConflictException> { service.assign(itemOid, me.objectId) }

            assertEquals("已被 小王 认领", e.message)
        }

        @Test
        fun `失效 assignee（离池）——认领接管放行`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            stubOnDuty(onDuty = false)

            service.assign(itemOid, me.objectId)

            assertEquals(me.objectId, row.assigneeObjectId)
            verify { effects.activity(any(), "claimed", "小王", any(), me.objectId, any()) }
        }

        @Test
        fun `失效 assignee（停用）——认领接管放行`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee.copy(status = yangzhou.persistence.MemberStatus.DISABLED)
            every { projectMembers.isInPool(projectObjectId, assignee.objectId!!) } returns true

            service.assign(itemOid, me.objectId)

            assertEquals(me.objectId, row.assigneeObjectId)
        }

        @Test
        fun `lead force 改派在岗票给自己——reassigned 活动 + 双通知`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            stubOnDuty(onDuty = true)

            service.assign(itemOid, me.objectId, force = true)

            assertEquals(me.objectId, row.assigneeObjectId)
            verify { effects.activity(any(), "reassigned", any(), "me", me.objectId, any()) }
            verify { effects.reassigned(any(), me.objectId, assignee.objectId!!, "小王", "me") }
            verify { effects.claimed(any(), me.objectId, "me") }
        }

        @Test
        fun `普通成员 force 无效——仍 409`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            stubOnDuty(onDuty = true)
            every { projectGuard.isEditor(any()) } returns false

            assertFailsWith<ConflictException> { service.assign(itemOid, me.objectId, force = true) }
        }

        @Test
        fun `普通成员指派他人——403`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee
            every { projectGuard.isEditor(any()) } returns false

            val e = assertFailsWith<ForbiddenException> { service.assign(itemOid, assignee.objectId) }

            assertEquals("仅 lead 可指派他人", e.message)
        }

        @Test
        fun `普通成员取消他人指派——403`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee
            every { projectGuard.isEditor(any()) } returns false

            assertFailsWith<ForbiddenException> { service.assign(itemOid, null) }
        }

        @Test
        fun `lead 改派在岗票给他人——reassigned 活动 + 原,assignee 通知`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            stubOnDuty(onDuty = true)
            val other = assignee.copy(id = 8, objectId = UUID(0, 8), displayName = "小李")
            every { membersRepo.findByObjectId(UUID(0, 8)) } returns other
            every { projectMembers.isInPool(projectObjectId, UUID(0, 8)) } returns true

            service.assign(itemOid, UUID(0, 8))

            assertEquals(UUID(0, 8), row.assigneeObjectId)
            verify { effects.activity(any(), "reassigned", "小王", "小李", me.objectId, any()) }
            verify { effects.reassigned(any(), me.objectId, assignee.objectId!!, "小王", "小李") }
        }

        @Test
        fun `指派他人已是现 assignee——幂等无活动`() {
            row = row.copy(assigneeObjectId = assignee.objectId)
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.assign(itemOid, assignee.objectId)

            verify(exactly = 0) { activityRepo.save(any()) }
        }

        @Test
        fun `空票取消——直接放行写 unassigned(无守卫分支)`() {
            service.assign(itemOid, null)

            verify { effects.activity(any(), "unassigned", any(), null, me.objectId, any()) }
            verify(exactly = 0) { effects.reassigned(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `负责人本人取消(非 lead)——守卫短路放行`() {
            row = row.copy(assigneeObjectId = me.objectId)
            every { projectGuard.isEditor(any()) } returns false

            service.assign(itemOid, null)

            assertEquals(null, row.assigneeObjectId)
            verify { effects.activity(any(), "unassigned", any(), null, me.objectId, any()) }
        }

        @Test
        fun `失效判定——现 assignee 成员不存在,认领接管`() {
            row = row.copy(assigneeObjectId = UUID(0, 77))
            every { membersRepo.findByObjectId(UUID(0, 77)) } returns null

            service.assign(itemOid, me.objectId)

            assertEquals(me.objectId, row.assigneeObjectId)
        }

        @Test
        fun `改派给他人而原 assignee 是操作人自己——不通知原 assignee`() {
            row = row.copy(assigneeObjectId = me.objectId)
            val other = assignee.copy(id = 8, objectId = UUID(0, 8), displayName = "小李")
            every { membersRepo.findByObjectId(UUID(0, 8)) } returns other

            service.assign(itemOid, UUID(0, 8))

            assertEquals(UUID(0, 8), row.assigneeObjectId)
            verify(exactly = 0) { effects.reassigned(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `分配他人成功——同时通知 actor（用户拍板）`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.assign(itemOid, assignee.objectId)

            verify { effects.actorNudge(any(), me.objectId, "me", "小王") }
        }
    }

    // ---------- 报告人(spec 0290/YPJ-470) ----------

    @Nested
    inner class Reporter {
        private val assignee =
            Member(
                id = 7,
                objectId = UUID(0, 7),
                workspaceObjectId = workspaceObjectId,
                username = null,
                passwordHash = null,
                displayName = "小王",
            )

        @Test
        fun `改报告人——reported 活动 + 落库回读`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.setReporter(itemOid, assignee.objectId)

            assertEquals(assignee.objectId, row.reporterObjectId)
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("reported", act.captured.kind)
            assertEquals("小王", act.captured.newValue)
        }

        @Test
        fun `同值改人——不留痕(200 回读)`() {
            row = row.copy(reporterObjectId = assignee.objectId)
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.setReporter(itemOid, assignee.objectId)

            verify(exactly = 0) { activityRepo.save(match { it.kind == "reported" }) }
            assertEquals(assignee.objectId, row.reporterObjectId)
        }

        @Test
        fun `改报告人传空——400(不可清空)`() {
            assertFailsWith<BadRequestException> { service.setReporter(itemOid, null) }
        }

        @Test
        fun `改报告人成员不存在——404`() {
            every { membersRepo.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.setReporter(itemOid, UUID.randomUUID()) }
        }

        @Test
        fun `改报告人池外——透传 409`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee
            every { projectMembers.assertAssignable(projectObjectId, UUID(0, 7)) } throws ConflictException("不在指派池")
            assertFailsWith<ConflictException> { service.setReporter(itemOid, assignee.objectId) }
        }

        @Test
        fun `建票带报告人——缺省不再取当前用户`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.create("CHE", "代录", null, "task", null, null, emptyList(), reporterItemId = assignee.objectId)

            // DTO 名回读由集成测试覆盖(此处 memberMap 为 relaxed 空表)
            assertEquals(assignee.objectId, row.reporterObjectId)
        }

        @Test
        fun `建票报告人池外——409`() {
            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee
            every { projectMembers.assertAssignable(projectObjectId, UUID(0, 7)) } throws ConflictException("不在指派池")
            assertFailsWith<ConflictException> {
                service.create("CHE", "代录", null, "task", null, null, emptyList(), reporterItemId = assignee.objectId)
            }
        }
    }

    // ---------- delete / restore / purge / recycleBin ----------

    @Nested
    inner class Delete {
        @Test
        fun `软删——子树 CTE 更新 + 信号重算`() {
            service.delete(itemOid)

            verify { feasibilityService.recomputeProjectSignal(projectObjectId) }

            val rootId = slot<Long>()

            val at = slot<Instant?>()

            verify { itemTree.updateSubtreeDeletedAt(capture(rootId), captureNullable(at)) }

            assertEquals(row.id, rootId.captured)

            assertEquals(Instant.parse("2026-01-01T00:00:00Z"), at.captured) // 固定 Clock
        }

        @Test
        fun `item 不存在——404`() {
            every { itemRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> { service.delete(UUID.randomUUID()) }
        }

        @Test
        fun `软删——子树成员按类型移出组留 deleted 痕(spec 0261 B2)`() {
            val kid = UUID(0, 31)
            val memberRow = yangzhou.persistence.ItemGroupMember(groupObjectId = UUID(0, 40), itemObjectId = kid)
            every { itemTree.subtreeObjectIds(row.id!!) } returns listOf(itemOid, kid)
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(memberRow)
            every { groups.findAllByObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroup(id = 4L, objectId = UUID(0, 40), projectObjectId = projectObjectId, type = "sprint", name = "S1", status = "active"))

            service.delete(itemOid)

            verify { itemGroups.replaceMembership(kid, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = null, groupType = "sprint"), "deleted") }
        }

        @Test
        fun `软删——根条目一行 deleted,new 带子条目数(spec 0271)`() {
            val kid = UUID(0, 31)
            every { itemTree.subtreeObjectIds(row.id!!) } returns listOf(itemOid, kid)

            service.delete(itemOid)

            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("deleted", act.captured.kind)
            assertNull(act.captured.oldValue)
            assertEquals("含 1 个子条目", act.captured.newValue)
        }

        @Test
        fun `软删——叶子 new 为 null(spec 0271)`() {
            every { itemTree.subtreeObjectIds(row.id!!) } returns listOf(itemOid)

            service.delete(itemOid)

            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertNull(act.captured.newValue)
        }
    }

    @Nested
    inner class Restore {
        @Test
        fun `恢复——最近一次 leave=deleted 的组回挂_组已终态留 Backlog(spec 0261 B2)`() {
            val deletedAt = Instant.parse("2026-10-15T00:00:00Z")
            row = row.copy(deletedAt = deletedAt)
            val live = UUID(0, 41)
            val closed = UUID(0, 42)
            val old = UUID(0, 43) // 早于本次删除时刻的 deleted 段(删→恢复→手工移出→再删)不回挂
            every { itemTree.subtreeObjectIds(row.id!!) } returns listOf(itemOid)
            fun ep(id: Long, group: UUID, reason: String?, at: Instant?) = yangzhou.persistence.ItemGroupMemberHistory(id = id, groupObjectId = group, itemObjectId = itemOid, addedAt = deletedAt.minusSeconds(100), removedAt = at, removedReason = reason)
            every { memberHistory.findByItemObjectIdIn(listOf(itemOid)) } returns
                listOf(
                    ep(1, live, "deleted", deletedAt.plusMillis(3)),
                    ep(2, closed, "deleted", deletedAt.plusMillis(3)),
                    ep(3, old, "deleted", deletedAt.minusSeconds(10)),
                    ep(4, old, "manual", deletedAt.minusSeconds(5)),
                )
            every { itemGroups.replaceMembership(itemOid, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = closed, groupType = null), "restore") } throws ConflictException("组已完成,不能指派")

            service.restore(itemOid)

            verify { itemGroups.replaceMembership(itemOid, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = live, groupType = null), "restore") }
            verify(exactly = 0) { itemGroups.replaceMembership(itemOid, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = old, groupType = null), any()) }
        }

        @Test
        fun `恢复——子树置 deleted_at 为 null`() {
            row = row.copy(deletedAt = Instant.parse("2026-10-15T00:00:00Z"))

            service.restore(itemOid)

            val rootId = slot<Long>()

            val at = slot<Instant?>()

            verify { itemTree.updateSubtreeDeletedAt(capture(rootId), captureNullable(at)) }

            assertEquals(row.id, rootId.captured)

            assertNull(at.captured)
        }

        @Test
        fun `恢复——根条目一行 restored,new 带子条目数(spec 0271)`() {
            row = row.copy(deletedAt = Instant.parse("2026-10-15T00:00:00Z"))
            every { itemTree.subtreeObjectIds(row.id!!) } returns listOf(itemOid, UUID(0, 31))

            service.restore(itemOid)

            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("restored", act.captured.kind)
            assertEquals("含 1 个子条目", act.captured.newValue)
        }

        @Test
        fun `不在回收站——409`() {
            val e = assertFailsWith<ConflictException> { service.restore(itemOid) }

            assertEquals("该 item 不在回收站", e.message)
        }
    }

    @Nested
    inner class Purge {
        @Test
        fun `物理删——需求与 item 子树两条 DELETE + 信号重算`() {
            row = row.copy(deletedAt = Instant.parse("2026-10-15T00:00:00Z"))

            service.purge(itemOid)

            verify(exactly = 1) { itemTree.purgeRequirementsInSubtree(row.id!!) }

            verify(exactly = 1) { itemTree.purgeItemsInSubtree(row.id!!) }

            verify { feasibilityService.recomputeProjectSignal(projectObjectId) }
        }

        @Test
        fun `不在回收站——409`() {
            val e = assertFailsWith<ConflictException> { service.purge(itemOid) }

            assertEquals("该 item 不在回收站", e.message)
        }
    }

    @Nested
    inner class RecycleBin {
        @Test
        fun `只列子树根——父已删的子条目不单列,组装项目名`() {
            val root = newItem().copy(deletedAt = Instant.parse("2026-10-15T00:00:00Z"))

            val child =
                newItem().copy(
                    id = 998,
                    objectId = UUID.randomUUID(),
                    number = 38,
                    parentObjectId = root.objectId,
                    deletedAt = root.deletedAt,
                )

            val orphan =
                newItem().copy(
                    id = 997,
                    objectId = UUID.randomUUID(),
                    number = 39,
                    parentObjectId = null,
                    deletedAt = root.deletedAt,
                )

            every { itemRepo.findByObjectId(itemOid) } returns root // child 的父(已删)

            every { itemRepo.findByDeletedAtIsNotNullOrderByDeletedAtDesc() } returns listOf(root, child, orphan)

            every { itemRepo.findByObjectIdIn(any()) } returns listOf(root) // Q4:批量取父(spec 0052)

            every { projectGuard.visibleProjectObjectIds() } returns null // YPJ-443:单测默认可见全量

            val dtos = service.recycleBin()

            // root(parent=null)与 orphan(parent=null)是根;child 父已删 → 随父不单列

            assertEquals(2, dtos.size)

            assertEquals("CHE-37", dtos[0].number)

            assertEquals("CHE-39", dtos[1].number)

            assertEquals("CHE 项目", dtos[0].projectName)
        }
    }

    // ---------- activity ----------

    @Nested
    inner class Activity {
        @Test
        fun `倒序返回活动`() {
            val acts =
                listOf(
                    ItemActivity(itemObjectId = UUID(0, 999), kind = "created", actorMemberObjectId = UUID(0, 5)),
                    ItemActivity(itemObjectId = UUID(0, 999), kind = "title_changed", actorMemberObjectId = UUID(0, 5)),
                )

            every { activityRepo.findByItemObjectIdOrderByCreatedAtDesc(UUID(0, 999)) } returns acts

            assertEquals(2, service.activity(itemOid).size)

            verify { activityRepo.findByItemObjectIdOrderByCreatedAtDesc(UUID(0, 999)) }
        }

        @Test
        fun `item 不存在——404`() {
            every { itemRepo.findByObjectId(any()) } returns null

            assertFailsWith<NotFoundException> { service.activity(UUID.randomUUID()) }
        }
    }

    // ---------- 创建去向强制(spec 0182,行 9/R7) ----------

    @Nested
    inner class CreateDestination {
        @Test
        fun `viewer 携带 sprintId——403 且不落库`() {
            every { projectGuard.isEditor(any()) } returns false

            assertFailsWith<ForbiddenException> {
                service.create("CHE", "v 票", null, "task", null, null, emptyList(), sprintId = UUID(0, 42))
            }

            verify(exactly = 0) { itemGroups.boardMembershipInternal(any(), any()) }
        }

        @Test
        fun `viewer 无归属——直落看板(拉入语义复用 boardMembershipInternal)`() {
            every { projectGuard.isEditor(any()) } returns false

            service.create("CHE", "v 票", null, "task", null, null, emptyList())

            verify(exactly = 1) {
                itemGroups.boardMembershipInternal(row.objectId!!, yangzhou.api.business.itemgroup.ItemGroupService.BoardMembershipRequest(onBoard = true))
            }
        }

        @Test
        fun `editor 携带 sprintId——任意去向,不触发直落`() {
            every { projectGuard.isEditor(any()) } returns true
            every { groups.findByProjectObjectIdAndObjectId(any(), any()) } returns null // sprint 归属校验:不存在 404,但不触发直落

            assertFailsWith<NotFoundException> {
                service.create("CHE", "e 票", null, "task", null, null, emptyList(), sprintId = UUID(0, 42))
            }

            verify(exactly = 0) { itemGroups.boardMembershipInternal(any(), any()) }
        }
    }

    /** spec 0202(YPJ-330):归属变更活动行格式——Backlog 兑字面、处置尾缀理由、manual 不显。一测一 save(slot 捕获约束)。 */
    @Nested
    inner class LogMembershipActivity {
        private fun captured(block: () -> Unit): ItemActivity {
            block()
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            return act.captured
        }

        @Test
        fun `看板拉入——null 侧兑 Backlog_无理由无尾缀_actor 为当前成员`() {
            val act = captured { service.logMembershipActivity(UUID(0, 50), null, "V33 修补与基建", null) }
            assertEquals("membership_changed", act.kind)
            assertEquals(UUID(0, 50), act.itemObjectId)
            assertEquals("Backlog", act.oldValue)
            assertEquals("V33 修补与基建", act.newValue)
            assertEquals(me.objectId, act.actorMemberObjectId)
        }

        @Test
        fun `处置转入——new 尾缀随组完成处置`() {
            val act = captured { service.logMembershipActivity(UUID(0, 50), "V32 修补与基建", "V33 修补与基建", "disposition") }
            assertEquals("V32 修补与基建", act.oldValue)
            assertEquals("V33 修补与基建(随组完成处置)", act.newValue)
        }

        @Test
        fun `处置回池——Backlog 也尾缀`() {
            val act = captured { service.logMembershipActivity(UUID(0, 50), "V32 修补与基建", null, "disposition") }
            assertEquals("Backlog(随组完成处置)", act.newValue)
        }

        @Test
        fun `手工挪——manual 不显尾缀`() {
            val act = captured { service.logMembershipActivity(UUID(0, 50), "V32", "V33", "manual") }
            assertEquals("V33", act.newValue)
        }

        @Test
        fun `手工退板——Backlog 无尾缀`() {
            val act = captured { service.logMembershipActivity(UUID(0, 50), "V33", null, "manual") }
            assertEquals("V33", act.oldValue)
            assertEquals("Backlog", act.newValue)
        }
    }

    // ---------- 看板排序(YPJ-238/279/285) ----------

    @Nested
    inner class BoardOrder {
        private val itemA =
            Item(id = 101, objectId = UUID(0, 101), projectObjectId = projectObjectId, number = 1, title = "A", statusObjectId = startStatus.objectId, onBoard = true)
        private val itemB =
            Item(id = 102, objectId = UUID(0, 102), projectObjectId = projectObjectId, number = 2, title = "B", statusObjectId = startStatus.objectId, onBoard = true)
        private val itemC =
            Item(id = 103, objectId = UUID(0, 103), projectObjectId = projectObjectId, number = 3, title = "C", statusObjectId = doneStatus.objectId, onBoard = true)

        /** YPJ-586:批量查询命中集合(用例里追加跨项目/未上板行)。 */
        private val knownItems = mutableListOf<Item>()

        private fun stubBoard(vararg column: Item) {
            // YPJ-586:applyBoardOrder 改为一次 findAllByObjectIdIn(原逐条 findByObjectId)
            knownItems.clear()
            knownItems.addAll(listOf(itemA, itemB, itemC))
            every { itemRepo.findAllByObjectIdIn(any()) } answers {
                val ids = firstArg<Set<java.util.UUID>>()
                knownItems.filter { it.objectId in ids }
            }
            listOf(itemA, itemB, itemC).forEach { every { itemRepo.findByObjectId(it.objectId) } returns it }
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, doneStatus)
            every { itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, startStatus.objectId) } returns column.toList()
            every { itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, doneStatus.objectId) } returns listOf(itemC)
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()
            every { membersRepo.findByWorkspaceObjectId(workspaceObjectId) } returns emptyList()
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns null
            every { itemLabels.findByItemObjectIdIn(any()) } returns emptyList()
            every { boardOrders.findByItemObjectIdIn(any()) } returns emptyList()
        }

        private fun boardRow(
            item: Item,
            position: Int,
        ) = BoardItemOrder(projectObjectId = projectObjectId, itemObjectId = item.objectId!!, position = position)

        @Test
        fun `方向非法——400 列举合法值`() {
            val e = assertFailsWith<BadRequestException> { service.moveBoardOrder("CHE", itemA.objectId!!, "sideways") }
            assertTrue(e.message!!.contains("up/down"))
        }

        @Test
        fun `项目不存在与 item 不存在——404`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.moveBoardOrder("NOPE", itemA.objectId!!, "up") }
            every { projects.findByKey("CHE") } returns project
            every { itemRepo.findByObjectId(itemA.objectId!!) } returns null
            assertFailsWith<NotFoundException> { service.moveBoardOrder("CHE", itemA.objectId!!, "up") }
        }

        @Test
        fun `item 不属于该项目——404`() {
            every { itemRepo.findByObjectId(itemA.objectId!!) } returns itemA.copy(projectObjectId = UUID(0, 2))
            assertFailsWith<NotFoundException> { service.moveBoardOrder("CHE", itemA.objectId!!, "up") }
        }

        @Test
        fun `边界——首位上移与末位下移零写入`() {
            stubBoard(itemA, itemB)
            val res = service.moveBoardOrder("CHE", itemA.objectId!!, "up")
            assertEquals("To Do", res.status)
            assertEquals(2, res.ordered.size)
            verify(exactly = 0) { boardOrders.save(any<BoardItemOrder>()) }
            service.moveBoardOrder("CHE", itemB.objectId!!, "down")
            verify(exactly = 0) { boardOrders.save(any<BoardItemOrder>()) }
        }

        @Test
        fun `已排序行——相邻交换两行位次`() {
            stubBoard(itemA, itemB)
            every { boardOrders.findByItemObjectIdIn(any()) } returns listOf(boardRow(itemA, 0), boardRow(itemB, 1))
            val saved = mutableListOf<BoardItemOrder>()
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg<BoardItemOrder>().also { saved += it } }

            service.moveBoardOrder("CHE", itemB.objectId!!, "up")

            assertEquals(listOf(itemB.objectId to 0, itemA.objectId to 1), saved.map { it.itemObjectId to it.position })
        }

        @Test
        fun `首次触碰未排序列——先按显示序物化再交换`() {
            stubBoard(itemA, itemB)
            val saved = mutableListOf<BoardItemOrder>()
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg<BoardItemOrder>().also { saved += it } }

            service.moveBoardOrder("CHE", itemB.objectId!!, "up")

            assertEquals(
                listOf(itemA.objectId to 0, itemB.objectId to 1, itemB.objectId to 0, itemA.objectId to 1),
                saved.map { it.itemObjectId to it.position },
            )
        }

        @Test
        fun `已排序行降序——max 比较走非增分支后照常交换`() {
            stubBoard(itemA, itemB)
            every { boardOrders.findByItemObjectIdIn(any()) } returns listOf(boardRow(itemA, 5), boardRow(itemB, 2))
            val saved = mutableListOf<BoardItemOrder>()
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg<BoardItemOrder>().also { saved += it } }

            val res = service.moveBoardOrder("CHE", itemA.objectId!!, "up")

            assertEquals(2, res.ordered.size)
            assertEquals(listOf(itemA.objectId to 2, itemB.objectId to 5), saved.map { it.itemObjectId to it.position })
        }

        @Test
        fun `可见性——未上板但在 active sprint 中可见,planned 或完成 sprint 不可见`() {
            val offA = itemA.copy(onBoard = false)
            val offB = itemB.copy(id = 104, objectId = UUID(0, 104), number = 4, onBoard = false)
            stubBoard(offA, offB)
            every { itemRepo.findByObjectId(offA.objectId!!) } returns offA
            val sprintActive =
                ItemGroup(id = 1, objectId = UUID(0, 301), projectObjectId = projectObjectId, type = "sprint", name = "S", status = "active")
            val sprintPlanned = sprintActive.copy(id = 2, objectId = UUID(0, 302), status = "planned")
            val sprintDone = sprintActive.copy(id = 3, objectId = UUID(0, 303), status = "completed")
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(id = 1, objectId = UUID(0, 2), projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemGroupMember(groupObjectId = sprintActive.objectId!!, itemObjectId = offA.objectId!!),
                    ItemGroupMember(groupObjectId = sprintPlanned.objectId!!, itemObjectId = offB.objectId!!),
                )
            every { groups.findAllByObjectIdIn(any()) } returns listOf(sprintActive, sprintPlanned, sprintDone)

            val res = service.moveBoardOrder("CHE", offA.objectId!!, "up")

            // 列内可见 = offA(active sprint);offB(planned) 隐去;单行无上移 → 只回全序不写
            assertEquals(listOf(offA.objectId), res.ordered.map { it.itemId })
            verify(exactly = 0) { boardOrders.save(any<BoardItemOrder>()) }
        }

        @Test
        fun `item 不在可见列——只回该列全序不写`() {
            stubBoard(itemA, itemB)
            every { itemRepo.findByObjectId(itemC.objectId) } returns itemC.copy(statusObjectId = startStatus.objectId, onBoard = false)
            val res = service.moveBoardOrder("CHE", itemC.objectId, "up")
            assertEquals(2, res.ordered.size)
            verify(exactly = 0) { boardOrders.save(any<BoardItemOrder>()) }
        }

        @Test
        fun `整列重排——按列表序写位次,同列相对序在前`() {
            stubBoard(itemA, itemB)
            val saved = mutableListOf<BoardItemOrder>()
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg<BoardItemOrder>().also { saved += it } }

            val res = service.applyBoardOrder("CHE", listOf(itemB.objectId!!, itemA.objectId!!))

            assertEquals("To Do", res.status)
            assertEquals(listOf(itemB.objectId to 0, itemA.objectId to 1), saved.map { it.itemObjectId to it.position })
            assertEquals(listOf("CHE-2", "CHE-1"), res.report.applied)
        }

        @Test
        fun `整列重排——项目不存在 404`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.applyBoardOrder("NOPE", listOf(itemA.objectId!!)) }
        }

        @Test
        fun `整列重排——去重报告里未知 id 回原串`() {
            stubBoard(itemA)
            val ghost = UUID(0, 777)
            every { itemRepo.findByObjectId(ghost) } returns null
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg() }

            val res = service.applyBoardOrder("CHE", listOf(itemA.objectId!!, itemA.objectId!!, ghost, itemA.objectId!!))

            // 被覆盖的早期 A 回编号;只出现一次的未知 id 不算去重项,而入忽略项(回原串)
            assertEquals(listOf("CHE-1", "CHE-1"), res.report.deduped)
            assertEquals(listOf(ghost.toString()), res.report.ignored)
        }

        @Test
        fun `整列重排——已有排序行直接改位次,无行则新建`() {
            stubBoard(itemA, itemB)
            every { boardOrders.findByItemObjectIdIn(any()) } returns listOf(boardRow(itemA, 7))
            val saved = mutableListOf<BoardItemOrder>()
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg<BoardItemOrder>().also { saved += it } }

            service.applyBoardOrder("CHE", listOf(itemB.objectId!!, itemA.objectId!!))

            // itemB 无行 → 新建;itemA 有行 → 改位次
            assertEquals(listOf(itemB.objectId to 0, itemA.objectId to 1), saved.map { it.itemObjectId to it.position })
            assertTrue(saved.any { it.itemObjectId == itemA.objectId && it.position == 1 })
        }

        @Test
        fun `整列重排——重复取末次并报告被覆盖项`() {
            stubBoard(itemA, itemB)
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg() }

            val res = service.applyBoardOrder("CHE", listOf(itemA.objectId!!, itemB.objectId!!, itemA.objectId!!))

            assertEquals(listOf("CHE-1"), res.report.deduped)
            assertEquals(listOf(itemB.objectId, itemA.objectId), res.ordered.map { it.itemId })
        }

        @Test
        fun `整列重排——不存在 id 忽略,无有效项 400`() {
            stubBoard(itemA, itemB)
            val missing = UUID(0, 555)
            every { itemRepo.findByObjectId(missing) } returns null
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg() }

            val res = service.applyBoardOrder("CHE", listOf(itemA.objectId!!, missing))
            assertEquals(listOf(missing.toString()), res.report.ignored)

            assertFailsWith<BadRequestException> { service.applyBoardOrder("CHE", listOf(missing)) }
        }

        @Test
        fun `整列重排——跨项目与未上板项计入忽略`() {
            stubBoard(itemA, itemB)
            val foreign = itemB.copy(objectId = UUID(0, 201), projectObjectId = UUID(0, 2))
            val offBoard = itemB.copy(objectId = UUID(0, 202), number = 9, onBoard = false)
            knownItems.add(foreign)
            knownItems.add(offBoard)
            every { itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, startStatus.objectId) } returns listOf(itemA, offBoard)
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg() }

            val res = service.applyBoardOrder("CHE", listOf(itemA.objectId!!, foreign.objectId, offBoard.objectId))

            assertEquals(listOf("CHE-1"), res.report.applied)
            assertTrue(res.report.ignored.contains("CHE-9"))
        }

        @Test
        fun `整列重排——多列各自从零起`() {
            stubBoard(itemA, itemB)
            every { boardOrders.save(any<BoardItemOrder>()) } answers { firstArg() }

            val res = service.applyBoardOrder("CHE", listOf(itemA.objectId!!, itemC.objectId!!))

            assertEquals(3, res.ordered.size)
            assertEquals(listOf(0, 1, 0), res.ordered.map { it.boardOrder })
        }

        @Test
        fun `退板删行——有行删,无行幂等`() {
            val rowA = boardRow(itemA, 0)
            every { boardOrders.findByItemObjectId(itemA.objectId!!) } returns rowA
            service.removeBoardOrder(itemA.objectId!!)
            verify { boardOrders.delete(rowA) }

            clearMocks(boardOrders)
            every { boardOrders.findByItemObjectId(itemB.objectId!!) } returns null
            service.removeBoardOrder(itemB.objectId!!)
            verify(exactly = 0) { boardOrders.delete(any()) }
        }

        @Test
        fun `状态迁移——已有排序列行重置到新列末尾`() {
            val target = Status(id = 150, projectObjectId = projectObjectId, name = "In Progress", statusType = StatusType.ACTIVE, position = 2)
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId) } returns target
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(startStatus, target, doneStatus)
            row = row.copy(assigneeObjectId = me.objectId)
            val existing = BoardItemOrder(projectObjectId = projectObjectId, itemObjectId = row.objectId!!, position = 3)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(projectObjectId, row.objectId!!) } returns existing
            every { itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, target.objectId) } returns listOf(itemA)
            every { boardOrders.findByItemObjectIdIn(setOf(itemA.objectId!!)) } returns listOf(boardRow(itemA, 5))
            val saved = slot<BoardItemOrder>()
            every { boardOrders.save(capture(saved)) } answers { firstArg() }

            service.update(row.objectId!!, null, null, null, target.objectId, null)

            assertEquals(6, saved.captured.position)
        }
    }

    // ---------- 组拉入排期(YPJ-216) ----------

    @Nested
    inner class SprintPullSchedule {
        private val scheduled = newItem().copy(objectId = UUID(0, 301), estimateValue = 3.0, estimateUnit = "hour")

        @Test
        fun `项目缺失——原样返回`() {
            every { projects.findByObjectId(projectObjectId) } returns null
            val plain = scheduled.copy(estimateValue = null, estimateUnit = null)
            assertEquals(plain, service.applySprintPullSchedule(plain))
        }

        @Test
        fun `无预估——必填项目 409,非必填原样返回`() {
            every { projects.findByObjectId(projectObjectId) } returns project.copy(estimateRequired = true)
            assertFailsWith<ConflictException> { service.applySprintPullSchedule(scheduled.copy(estimateValue = null, estimateUnit = null)) }

            every { projects.findByObjectId(projectObjectId) } returns project
            val plain = scheduled.copy(estimateValue = null, estimateUnit = null)
            assertEquals(plain, service.applySprintPullSchedule(plain))
            verify(exactly = 0) { itemRepo.save(any()) }
        }

        @Test
        fun `显式起止——落库并留 dates_changed`() {
            every { projects.findByObjectId(projectObjectId) } returns project
            val saved = slot<Item>()
            every { itemRepo.save(capture(saved)) } answers { firstArg<Item>().copy(objectId = scheduled.objectId) }

            service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null), LocalDateTime.parse("2026-01-05T09:00"), LocalDateTime.parse("2026-01-07T18:00"))

            assertEquals(LocalDateTime.parse("2026-01-05T09:00"), saved.captured.startDate)
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("dates_changed", act.captured.kind)
        }

        @Test
        fun `无前置——从今天工作时刻铺算`() {
            every { projects.findByObjectId(projectObjectId) } returns project.copy(workMode = "wall")
            every { dependencies.findByItemObjectId(any()) } returns emptyList()
            every { itemRepo.save(any()) } answers { firstArg() }

            val out = service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null))

            assertNotNull(out.startDate)
            assertNotNull(out.dueDate)
            assertTrue(!out.startDate!!.isAfter(out.dueDate!!))
        }

        @Test
        fun `有前置已排期——接最晚 due 的下一工作时刻`() {
            every { projects.findByObjectId(projectObjectId) } returns project.copy(workMode = "work", workdayStart = "09:00", workdayEnd = "17:00")
            val pred = scheduled.copy(objectId = UUID(0, 302), dueDate = LocalDateTime.parse("2026-01-01T18:00"))
            every { itemRepo.findByObjectId(pred.objectId) } returns pred
            every { dependencies.findByItemObjectId(any()) } returns listOf(ItemDependency(itemObjectId = scheduled.objectId, dependsOnItemObjectId = pred.objectId))
            every { itemRepo.save(any()) } answers { firstArg() }

            val out = service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null))

            assertEquals(LocalDateTime.parse("2026-01-02T09:00"), out.startDate)
        }

        @Test
        fun `有前置在周末——顺延到下周一窗起`() {
            every { projects.findByObjectId(projectObjectId) } returns project.copy(workMode = "work", workdayStart = "09:00", workdayEnd = "17:00")
            val pred = scheduled.copy(objectId = UUID(0, 303), dueDate = LocalDateTime.parse("2026-01-03T10:00"))
            every { itemRepo.findByObjectId(pred.objectId) } returns pred
            every { dependencies.findByItemObjectId(any()) } returns listOf(ItemDependency(itemObjectId = scheduled.objectId, dependsOnItemObjectId = pred.objectId))
            every { itemRepo.save(any()) } answers { firstArg() }

            val out = service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null))

            assertEquals(LocalDateTime.parse("2026-01-05T09:00"), out.startDate)
        }

        @Test
        fun `前置均未排期——409`() {
            every { projects.findByObjectId(projectObjectId) } returns project
            val pred = scheduled.copy(objectId = UUID(0, 304), dueDate = null)
            every { itemRepo.findByObjectId(pred.objectId) } returns pred
            every { dependencies.findByItemObjectId(any()) } returns listOf(ItemDependency(itemObjectId = scheduled.objectId, dependsOnItemObjectId = pred.objectId))

            val e = assertFailsWith<ConflictException> { service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null)) }
            assertTrue(e.message!!.startsWith("前置依赖"))
        }

        @Test
        fun `开始晚于截止——400`() {
            every { projects.findByObjectId(projectObjectId) } returns project
            assertFailsWith<BadRequestException> {
                service.applySprintPullSchedule(scheduled.copy(startDate = null, dueDate = null), LocalDateTime.parse("2026-01-07T09:00"), LocalDateTime.parse("2026-01-05T18:00"))
            }
        }

        @Test
        fun `起止未变——不落库`() {
            every { projects.findByObjectId(projectObjectId) } returns project
            val unchanged = scheduled.copy(startDate = LocalDateTime.parse("2026-01-05T09:00"), dueDate = LocalDateTime.parse("2026-01-07T18:00"))

            assertEquals(unchanged, service.applySprintPullSchedule(unchanged))
            verify(exactly = 0) { itemRepo.save(any()) }
        }
    }

    // ---------- update 未覆盖分支 ----------

    @Nested
    inner class UpdateExtras {
        private val targetStatus = Status(id = 150, projectObjectId = projectObjectId, name = "In Progress", statusType = StatusType.ACTIVE, position = 2)

        private fun stubActive(vararg chain: Status = arrayOf(startStatus, targetStatus, doneStatus)) {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, any()) } answers { chain.firstOrNull { it.objectId == secondArg<UUID>() } }
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns chain.toList()
            row = row.copy(assigneeObjectId = me.objectId)
            every { boardOrders.findByProjectObjectIdAndItemObjectId(any(), any()) } returns null
        }

        @Test
        fun `负责人已停用——转进行态 409`() {
            stubActive()
            row = row.copy(assigneeObjectId = UUID(0, 77))
            every { membersRepo.findByObjectId(UUID(0, 77)) } returns me.copy(objectId = UUID(0, 77), status = yangzhou.persistence.MemberStatus.DISABLED)

            val e = assertFailsWith<ConflictException> { service.update(itemOid, null, null, null, targetStatus.objectId, null) }
            assertEquals("负责人已停用,请先改派后再启动", e.message)
        }

        @Test
        fun `开始动作自动入 active sprint——无 live 归属时挂载并回名`() {
            stubActive()
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val releaseGroup = ItemGroup(objectId = UUID(0, 401), projectObjectId = projectObjectId, type = "release", name = "R1", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(ItemGroupMember(groupObjectId = releaseGroup.objectId!!, itemObjectId = itemOid))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(releaseGroup)
            val sprint = ItemGroup(objectId = UUID(0, 402), projectObjectId = projectObjectId, type = "sprint", name = "V33", status = "active")
            every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprint)
            val member = slot<ItemGroupMember>()
            every { memberships.save(capture(member)) } answers { firstArg() }

            val dto = service.update(itemOid, null, null, null, targetStatus.objectId, null)

            assertEquals(sprint.objectId, member.captured.groupObjectId)
            assertEquals("V33", dto.autoAssignedSprintName)
        }

        @Test
        fun `已有 live sprint——不重复挂载`() {
            stubActive()
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val sprint = ItemGroup(objectId = UUID(0, 402), projectObjectId = projectObjectId, type = "sprint", name = "V33", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(ItemGroupMember(groupObjectId = sprint.objectId!!, itemObjectId = itemOid))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(sprint)

            service.update(itemOid, null, null, null, targetStatus.objectId, null)

            verify(exactly = 0) { memberships.save(any()) }
        }

        @Test
        fun `改父——防环通过后落新父`() {
            val parent = newItem().copy(id = 2, objectId = UUID(0, 2), number = 2)
            every { itemRepo.findByObjectId(parent.objectId) } returns parent
            every { itemTree.findParentObjectId(parent.objectId) } returns null

            service.update(itemOid, null, null, null, null, parent.objectId)

            assertEquals(parent.objectId, row.parentObjectId)
        }

        @Test
        fun `挂到后代替——409 防环`() {
            val child = newItem().copy(id = 2, objectId = UUID(0, 2), number = 2)
            every { itemRepo.findByObjectId(child.objectId) } returns child
            every { itemTree.findParentObjectId(child.objectId) } returns itemOid

            val e = assertFailsWith<ConflictException> { service.update(itemOid, null, null, null, null, child.objectId) }
            assertEquals("不能把 item 挂到自己的后代下", e.message)
        }

        @Test
        fun `改 type、描述、优先级——逐项落库`() {
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "task") } returns
                yangzhou.persistence.ItemType(projectObjectId = projectObjectId, typeKey = "task", name = "Task")
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "bug") } returns
                yangzhou.persistence.ItemType(projectObjectId = projectObjectId, typeKey = "bug", name = "Bug")
            val acts = mutableListOf<ItemActivity>()
            every { activityRepo.save(any()) } answers { firstArg<ItemActivity>().also { acts += it } }

            service.update(itemOid, title = null, description = "新描述", type = "bug", statusItemId = null, parentItemId = null, priorityText = "P1")

            assertEquals("bug", row.type)
            assertEquals("新描述", row.description)
            assertEquals("P1", row.priority)
            // spec 0271(YPJ-388):type/priority 也各留一行(显示名;priority 以「无」表示原本为空)
            assertEquals(listOf("type_changed", "description_changed", "priority_changed"), acts.map { it.kind })
            val byKind = acts.associateBy { it.kind }
            assertEquals("Task", byKind["type_changed"]!!.oldValue)
            assertEquals("Bug", byKind["type_changed"]!!.newValue)
            assertEquals("无", byKind["priority_changed"]!!.oldValue)
            assertEquals("P1", byKind["priority_changed"]!!.newValue)
        }

        @Test
        fun `type 查不到定义回落 typeKey,清空优先级记「无」`() {
            row = row.copy(type = "legacy-type", priority = "P2")
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "legacy-type") } returns null
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "bug") } returns
                yangzhou.persistence.ItemType(projectObjectId = projectObjectId, typeKey = "bug", name = "Bug")
            val acts = mutableListOf<ItemActivity>()
            every { activityRepo.save(any()) } answers { firstArg<ItemActivity>().also { acts += it } }

            service.update(itemOid, title = null, description = null, type = "bug", statusItemId = null, parentItemId = null, priorityText = "")

            val byKind = acts.associateBy { it.kind }
            assertEquals("legacy-type", byKind["type_changed"]!!.oldValue)
            assertEquals("Bug", byKind["type_changed"]!!.newValue)
            assertEquals("P2", byKind["priority_changed"]!!.oldValue)
            assertEquals("无", byKind["priority_changed"]!!.newValue)
        }

        @Test
        fun `原本无类型——type_changed old 为 null`() {
            row = row.copy(type = "")
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "") } returns null
            every { itemTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "bug") } returns
                yangzhou.persistence.ItemType(projectObjectId = projectObjectId, typeKey = "bug", name = "Bug")
            val act = slot<ItemActivity>()
            every { activityRepo.save(capture(act)) } answers { firstArg<ItemActivity>() }

            service.update(itemOid, title = null, description = null, type = "bug", statusItemId = null, parentItemId = null)

            assertEquals("type_changed", act.captured.kind)
            assertNull(act.captured.oldValue)
        }

        @Test
        fun `due 反推超 999 小时——预估封顶并警告`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-01-01T00:00"), dueDate = null)

            val dto = service.update(itemOid, null, null, null, null, null, dueDateText = "2027-01-01")

            assertEquals(999.0, row.estimateValue)
            assertEquals("hour", row.estimateUnit)
            assertTrue(dto.warnings.isNotEmpty())
        }
    }

    // ---------- create 未覆盖分支 ----------

    @Nested
    inner class CreateExtras {
        @Test
        fun `必填预估项目未填——400`() {
            every { projects.findByKey("CHE") } returns project.copy(estimateRequired = true)
            assertEquals("本项目立票必须填预估(父票可声明 container 免填)", assertFailsWith<BadRequestException> { create() }.message)
        }

        @Test
        fun `项目无状态——409`() {
            every { numbering.nextNumber(projectObjectId) } returns 1
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns emptyList()
            assertEquals("项目无状态", assertFailsWith<ConflictException> { create() }.message)
        }

        @Test
        fun `父 item 不存在或跨项目——400`() {
            val missing = UUID(0, 601)
            every { itemRepo.findByObjectId(missing) } returns null
            assertEquals("父 item 不存在", assertFailsWith<BadRequestException> { create(parentItemId = missing) }.message)

            val foreign = newItem().copy(objectId = UUID(0, 602), projectObjectId = UUID(0, 2))
            every { itemRepo.findByObjectId(foreign.objectId) } returns foreign
            assertEquals("父 item 不属于该项目", assertFailsWith<BadRequestException> { create(parentItemId = foreign.objectId) }.message)
        }

        @Test
        fun `需求落库——解析词表属性`() {
            every { numbering.nextNumber(projectObjectId) } returns 1
            val def = yangzhou.persistence.AttributeDefinition(objectId = UUID(0, 603), workspaceObjectId = workspaceObjectId, name = "Kotlin", kind = "skill")
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(def)
            val saved = mutableListOf<yangzhou.persistence.Requirement>()
            every { requirementRepo.save(any()) } answers { firstArg<yangzhou.persistence.Requirement>().also { saved += it } }

            create(requirements = listOf(ItemService.RequirementDto("Kotlin", 3)))

            assertEquals(def.objectId, saved.single().attributeDefinitionObjectId)
            assertEquals(3, saved.single().minLevel)
        }

        @Test
        fun `需求重复或词表缺失或标签类——400`() {
            every { numbering.nextNumber(projectObjectId) } returns 1
            val def = yangzhou.persistence.AttributeDefinition(objectId = UUID(0, 603), workspaceObjectId = workspaceObjectId, name = "Kotlin", kind = "skill")
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(def)
            assertFailsWith<BadRequestException> {
                create(requirements = listOf(ItemService.RequirementDto("Kotlin", 1), ItemService.RequirementDto("Kotlin", 2)))
            }
            assertTrue(assertFailsWith<BadRequestException> { create(requirements = listOf(ItemService.RequirementDto("Go", null))) }.message!!.contains("没有属性"))

            val label = def.copy(objectId = UUID(0, 604), name = "标签", kind = "label")
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(label)
            assertFailsWith<BadRequestException> { create(requirements = listOf(ItemService.RequirementDto("标签", null))) }
        }

        @Test
        fun `sprint 不存在或已完成——404 与 409`() {
            every { numbering.nextNumber(projectObjectId) } returns 1
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            val sprintId = UUID(0, 605)
            every { groups.findByProjectObjectIdAndObjectId(projectObjectId, sprintId) } returns null
            assertFailsWith<NotFoundException> { service.create("CHE", "新 item", null, "task", null, null, emptyList(), sprintId = sprintId) }

            every { groups.findByProjectObjectIdAndObjectId(projectObjectId, sprintId) } returns
                ItemGroup(objectId = sprintId, projectObjectId = projectObjectId, type = "sprint", name = "V33", status = "completed")
            assertFailsWith<ConflictException> { service.create("CHE", "新 item", null, "task", null, null, emptyList(), sprintId = sprintId) }
        }

        @Test
        fun `挂 timed sprint——拉入即铺排期`() {
            every { numbering.nextNumber(projectObjectId) } returns 1
            every { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", level = 1)
            every { groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns
                yangzhou.persistence.ItemGroupType(projectObjectId = projectObjectId, typeKey = "sprint", name = "Sprint", timed = true)
            val sprint = ItemGroup(objectId = UUID(0, 605), projectObjectId = projectObjectId, type = "sprint", name = "V33", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(projectObjectId, sprint.objectId!!) } returns sprint
            every { projects.findByObjectId(projectObjectId) } returns project
            every { memberships.save(any()) } answers { firstArg() }

            service.create("CHE", "新 item", null, "task", null, null, emptyList(), sprintId = sprint.objectId, estimateValue = "3", estimateUnit = "hour")

            assertNotNull(row.startDate)
        }

        @Test
        fun `viewer 带 sprintId——403 拒绝,不带——直落看板`() {
            every { projectGuard.isEditor(any()) } returns false
            every { numbering.nextNumber(projectObjectId) } returns 1
            val sprintId = UUID(0, 606)
            assertFailsWith<ForbiddenException> { service.create("CHE", "新 item", null, "task", null, null, emptyList(), sprintId = sprintId) }

            service.create("CHE", "新 item", null, "task", null, null, emptyList())
            verify { itemGroups.boardMembershipInternal(any(), any()) }
        }
    }

    // ---------- list/get/activity 未覆盖分支 ----------

    @Nested
    inner class ListGetExtras {
        @Test
        fun `list——时间合计与生命周期时刻由 SQL 投影回填(YPJ-575)`() {
            every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns listOf(row)
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns
                listOf(yangzhou.persistence.repository.TimeMinutesByItem(itemOid, 30))
            every { historyRepo.startedAtByItemIn(any(), any(), any()) } returns
                listOf(yangzhou.persistence.repository.ItemStartedAtByItem(itemOid, Instant.parse("2026-01-01T00:00:00Z")))
            every { historyRepo.completedAtByItemIn(any(), any()) } returns
                listOf(yangzhou.persistence.repository.ItemCompletedAtByItem(itemOid, Instant.parse("2026-01-02T00:00:00Z")))

            val dto = service.list("CHE").single()

            assertEquals(30L, dto.totalMinutes)
            assertEquals("2026-01-01T00:00:00Z", dto.startedAt)
            assertEquals("2026-01-02T00:00:00Z", dto.completedAt)
        }

        @Test
        fun `list——生命周期投影无行(stoppedAt 为 null 等)不炸且字段为空`() {
            every { itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns listOf(row)
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns emptyList()
            every { historyRepo.startedAtByItemIn(any(), any(), any()) } returns
                listOf(yangzhou.persistence.repository.ItemStartedAtByItem(itemOid, null))

            val dto = service.list("CHE").single()

            assertEquals(0L, dto.totalMinutes)
            assertNull(dto.startedAt)
            assertNull(dto.completedAt)
        }

        @Test
        fun `get——回填 gitRefs 与 milestoneIds`() {
            every { gitRefs.findByItemObjectId(itemOid) } returns
                listOf(
                    yangzhou.persistence.ItemGitRef(itemObjectId = itemOid, kind = "branch", repo = "o/r", ref = "feat/x", state = "open"),
                )
            every { milestoneItems.findByItemObjectId(itemOid) } returns
                listOf(yangzhou.persistence.MilestoneItem(milestoneObjectId = UUID(0, 701), itemObjectId = itemOid))

            val dto = service.get(itemOid)

            assertEquals(1, dto.gitRefs.size)
            assertEquals("feat/x", dto.gitRefs.single().ref)
            assertEquals(listOf(UUID(0, 701)), dto.milestoneIds)
        }

        @Test
        fun `activity——item 不存在 404`() {
            every { itemRepo.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.activity(UUID.randomUUID()) }
        }
    }
}
