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
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Status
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
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**

 * YPJ-43 mockk 样板:ItemService 全方法单测(nested class 按方法分组)。

 * 直实例化 + 协作者 mockk(relaxed),不起 Spring 不碰 DB。

 * @BeforeEach clearMocks 后重铺公共 stub,用例间零残留;泛型 save 坑见 mockk 计划文档 P0 记录。

 */

class ItemServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)

    private val itemRepo = mockk<ItemRepository>(relaxed = true)

    private val statuses = mockk<StatusRepository>(relaxed = true)

    private val numbering = mockk<ItemNumberRepository>(relaxed = true)

    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)

    private val historyRepo = mockk<ItemStatusHistoryRepository>(relaxed = true)

    private val activityRepo = mockk<ItemActivityRepository>(relaxed = true)

    private val workflow = mockk<yangzhou.api.business.workflow.WorkflowService>(relaxed = true)

    private val projectMembers = mockk<yangzhou.api.business.projectmember.ProjectMemberService>(relaxed = true)

    private val notificationService = mockk<yangzhou.api.business.notification.NotificationService>(relaxed = true)

    private val feasibilityService = mockk<yangzhou.api.business.feasibility.FeasibilityService>(relaxed = true)

    private val itemTree = mockk<ItemTreeRepository>(relaxed = true)

    private val requirementRepo = mockk<RequirementRepository>(relaxed = true)

    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)

    private val itemAttributes = mockk<yangzhou.persistence.repository.ItemAttributeRepository>(relaxed = true)

    private val itemLabels = mockk<yangzhou.persistence.repository.ItemLabelRepository>(relaxed = true)

    private val membersRepo = mockk<MemberRepository>(relaxed = true)

    private val groups = mockk<ItemGroupRepository>(relaxed = true)

    private val memberships = mockk<ItemGroupMemberRepository>(relaxed = true)
    private val groupTypes = mockk<yangzhou.persistence.repository.ItemGroupTypeRepository>(relaxed = true)

    private val itemTypes = mockk<yangzhou.persistence.repository.ItemTypeRepository>(relaxed = true)

    // spec 0182:守卫为 relaxed mock(requireMember=Unit 直过);isEditor 需显式 stub(非空 Boolean,relaxed 默认 false)
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)

    private val itemGroups = mockk<yangzhou.api.business.itemgroup.ItemGroupService>(relaxed = true)

    private val allMocks =
        arrayOf(
            projects,
            itemRepo,
            statuses,
            numbering,
            memberService,
            historyRepo,
            activityRepo,
            workflow,
            projectMembers,
            notificationService,
            feasibilityService,
            itemTree,
            requirementRepo,
            definitions,
            membersRepo,
            itemAttributes,
            projectGuard,
            itemGroups,
        )

    // YPJ-238:排序行查询需显式 stub,提为字段
    private val boardOrders: yangzhou.persistence.repository.BoardItemOrderRepository = mockk(relaxed = true)

    private val service =
        ItemService(
            projects = projects,
            itemRepo = itemRepo,
            statuses = statuses,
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
            historyRepo = historyRepo,
            gitRefs = mockk(relaxed = true),
            feasibilityService = feasibilityService,
            dependencyService = mockk(relaxed = true),
            dependencies = mockk(relaxed = true),
            groups = groups,
            groupTypes = groupTypes,
            memberships = memberships,
            notificationService = notificationService,
            memberHistory = mockk(relaxed = true),
            milestoneItems = mockk(relaxed = true),
            itemFinalize = mockk(relaxed = true),
            timeEntries = mockk(relaxed = true),
            itemGroups = itemGroups,
            projectGuard = projectGuard,
            boardOrders = boardOrders,
            clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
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

        row = newItem()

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

            assertEquals("type 非法:epic", e.message)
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

            val dtos = service.list("CHE", backlogOnly = true)

            assertEquals(listOf("CHE-37", "CHE-39"), dtos.map { it.number }) // 终态 + in-sprint 均被滤
        }

        @Test
        fun `项目不存在——404`() {
            every { projects.findByKey("NOPE") } returns null

            assertFailsWith<NotFoundException> { service.list("NOPE") }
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
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("status_changed", act.captured.kind)
            assertEquals("Done", act.captured.newValue)
        }

        @Test
        fun `转终态带理由与备注——写入,活动 newValue 带理由和备注`() {
            stubTransition(startStatus, doneStatus)
            moveTo(doneStatus, reason = "superseded", note = "被 YPJ-1 取代")
            assertEquals("superseded", row.closeReason)
            assertEquals("被 YPJ-1 取代", row.closeNote)
            val act = slot<ItemActivity>()
            verify { activityRepo.save(capture(act)) }
            assertEquals("Done(被取代:被 YPJ-1 取代)", act.captured.newValue)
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
            assertEquals("closeReason 非法:nope", assertFailsWith<BadRequestException> { moveTo(doneStatus, reason = "nope") }.message)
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

            verify { notificationService.notifyStatusChange(any(), me.objectId, "To Do", "In Progress") }
        }

        @Test
        fun `开工须有主——未指派离开起点态 409`() {
            every { statuses.findByProjectObjectIdAndObjectId(projectObjectId, targetStatus.objectId) } returns targetStatus

            val e =
                assertFailsWith<ConflictException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = targetStatus.objectId,
                        parentItemId = null,
                    )
                }

            assertEquals("开工前请先指派负责人", e.message)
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

            assertEquals("type 非法:epic", e.message)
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

        // ---------- YPJ-245(spec 0152 §12.5):due-only 废除——due 有而 start 无 → 400 ----------

        @Test
        fun `due 显式且无 start——400 须先填开始日期(YPJ-245)`() {
            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = null,
                        parentItemId = null,
                        dueDateText = "2026-11-25",
                    )
                }

            assertEquals("须先填开始日期", e.message)
            assertNull(row.dueDate)
        }

        @Test
        fun `清 start 残留 due——400(YPJ-245 结果态判定)`() {
            row = row.copy(startDate = LocalDateTime.parse("2026-11-23T09:00"), dueDate = LocalDateTime.parse("2026-11-25T18:00"))

            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid,
                        title = null,
                        description = null,
                        type = null,
                        statusItemId = null,
                        parentItemId = null,
                        startDateText = "",
                    )
                }

            assertEquals("须先填开始日期", e.message)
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
        fun `due 后写——无 start 400(SRS 12-5,YPJ-245 推翻旧只警告语义)`() {
            row = row.copy(startDate = null)

            val e =
                assertFailsWith<BadRequestException> {
                    service.update(
                        itemOid, title = null, description = null, type = null, statusItemId = null, parentItemId = null,
                        dueDateText = "2026-11-23T14:00",
                    )
                }

            assertEquals("须先填开始日期", e.message)
            assertNull(row.estimateValue)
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

            verify { feasibilityService.recomputeProjectSignal(projectObjectId) }

            assertEquals("CHE-37", dto.number)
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

            assertEquals(1, dto.attributes.size)

            assertEquals("模块", dto.attributes[0].attribute)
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
            assertEquals(listOf("performance", "test"), dto.labels)
        }

        @Test
        fun `标签名不是 label 类词表——400`() { // spec 0197
            every { definitions.findByWorkspaceObjectId(workspaceObjectId) } returns listOf(customDef)

            val e =
                assertFailsWith<BadRequestException> { service.replaceLabels(itemOid, listOf("模块")) }

            assertTrue(e.message!!.startsWith("不是标签类词表"))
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

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("assigned", act.captured.kind)

            assertEquals("小王", act.captured.newValue)

            verify { notificationService.notifyAssigned(any(), me.objectId, UUID(0, 7), "小王") }
        }

        @Test
        fun `取消指派——unassigned 活动`() {
            row = row.copy(assigneeObjectId = assignee.objectId)

            every { membersRepo.findByObjectId(assignee.objectId) } returns assignee

            service.assign(itemOid, null)

            assertEquals(null, row.assigneeObjectId)

            val act = slot<ItemActivity>()

            verify { activityRepo.save(capture(act)) }

            assertEquals("unassigned", act.captured.kind)

            assertEquals("小王", act.captured.oldValue)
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
    }

    @Nested
    inner class Restore {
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
}
