package yangzhou.api.business.project

import io.mockk.Ordering
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.ItemGroupTypeRepository
import yangzhou.persistence.repository.ProjectDeletionRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.ProjectWorkflowRuleRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-87 单测补齐:ProjectService(建项种子/组装/删除, groupWorkflow)。规则种子细节见 DefaultRuleSeedsUnitTest,不重复。 */
class ProjectServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val workflowRules = mockk<ProjectWorkflowRuleRepository>(relaxed = true)
    private val lookupCache = mockk<yangzhou.api.cache.LookupCache>(relaxed = true)

    init {
        // YPJ-574:可见性读经 LookupCache——委托到仓库 mock,既有 stub 继续生效
        every { lookupCache.memberRolesByMember(any()) } answers { memberRoles.findByMemberId(firstArg()) }
    }
    private val items = mockk<yangzhou.persistence.repository.ItemRepository>(relaxed = true)
    private val workspaceService = mockk<WorkspaceService>(relaxed = true)
    private val deletions = mockk<ProjectDeletionRepository>(relaxed = true)
    private val members = mockk<MemberService>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberRepository>(relaxed = true)
    private val memberRoles = mockk<yangzhou.persistence.repository.MemberRoleRepository>(relaxed = true)
    private val groupTypes = mockk<ItemGroupTypeRepository>(relaxed = true)
    private val itemTypes = mockk<yangzhou.persistence.repository.ItemTypeRepository>(relaxed = true)
    private val groupWorkflow = mockk<yangzhou.api.business.itemgroup.GroupWorkflowService>(relaxed = true)
    private val itemGroupService = mockk<yangzhou.api.business.itemgroup.ItemGroupService>(relaxed = true)
    private val milestones = mockk<yangzhou.persistence.repository.MilestoneRepository>(relaxed = true)
    private val milestoneItems = mockk<yangzhou.persistence.repository.MilestoneItemRepository>(relaxed = true)
    private val releases = mockk<yangzhou.persistence.repository.ReleaseRepository>(relaxed = true)
    private val releaseItems = mockk<yangzhou.persistence.repository.ReleaseItemRepository>(relaxed = true)
    private val dependencyService = mockk<yangzhou.api.business.dependency.DependencyService>(relaxed = true)
    private val historyRepo = mockk<yangzhou.persistence.repository.ItemStatusHistoryRepository>(relaxed = true)
    private val checklists = mockk<yangzhou.persistence.repository.ChecklistItemRepository>(relaxed = true)
    private val memberRepo = mockk<yangzhou.persistence.repository.MemberRepository>(relaxed = true)
    private val timeEntries = mockk<yangzhou.persistence.repository.TimeEntryRepository>(relaxed = true)
    private val itemDependencies = mockk<yangzhou.persistence.repository.ItemDependencyRepository>(relaxed = true)
    private val baselines = mockk<yangzhou.persistence.repository.ItemGroupBaselineRepository>(relaxed = true)
    private val boardOrders = mockk<yangzhou.persistence.repository.BoardItemOrderRepository>(relaxed = true)
    private val adminGuard = mockk<yangzhou.api.guard.AdminGuard>(relaxed = true)
    private val service =
        ProjectService(
            adminGuard,
            projects,
            statuses,
            workflowRules,
            items,
            workspaceService,
            deletions,
            members,
            projectMembers,
            memberRoles,
            groupTypes,
            itemTypes,
            groupWorkflow,
            itemGroupService,
            milestones,
            milestoneItems,
            releases,
            releaseItems,
            dependencyService,
            historyRepo,
            checklists,
            memberRepo,
            timeEntries,
            itemDependencies,
            baselines,
            boardOrders,
            ObjectMapper(),
            lookupCache,
        )

    private val wsId = UUID(0, 9)
    private val me =
        Member(id = 5L, objectId = UUID(0, 5), workspaceObjectId = wsId, username = "me", passwordHash = "h", displayName = "me")
    private val che = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = wsId, key = "CHE", name = "CHE")

    @BeforeEach
    fun setup() {
        clearMocks(projects, statuses, workflowRules, items, workspaceService, deletions, members, projectMembers, groupTypes, itemTypes, historyRepo, checklists, memberRepo, timeEntries)
        every { workspaceService.required() } returns Workspace(id = 1L, objectId = wsId)
        every { members.current() } returns me
        every { projects.findByKey("CHE") } returns che
        every { itemTypes.save(any<yangzhou.persistence.ItemType>()) } answers { firstArg() }
    }

    @Nested
    inner class Create {
        @Test
        fun duplicateKeyRejected() {
            every { projects.existsByKey("CHE") } returns true
            assertFailsWith<ConflictException> { service.create("CHE", "CHE") }
        }

        @Test
        fun seedsStatusesRulesGroupTypesAndCreatorPool() {
            val fresh = che.copy(id = null)
            every { projects.existsByKey("CHE") } returns false
            every { projects.save(any()) } returns fresh.copy(id = 1L, objectId = UUID(0, 1))
            every { statuses.save(any<Status>()) } answers { firstArg<Status>().copy(id = (firstArg<Status>().position + 1).toLong()) }
            every { workflowRules.save(any<yangzhou.persistence.ProjectWorkflowRule>()) } answers
                { firstArg<yangzhou.persistence.ProjectWorkflowRule>() }
            every { projectMembers.save(any<yangzhou.persistence.ProjectMember>()) } answers { firstArg() }
            every { memberRoles.save(any<yangzhou.persistence.MemberRole>()) } answers { firstArg() }
            every { groupTypes.save(any<yangzhou.persistence.ItemGroupType>()) } answers { firstArg() }
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns defaultStatuses(UUID(0, 1))
            val saved = service.create("CHE", "CHE")
            assertEquals("CHE", saved.key)
            verify(exactly = 5) { statuses.save(any()) } // V7 五列
            verify(exactly = 0) { groupTypes.save(any()) } // YPJ-165:不再种 release,组类型全由用户自配
            verify(exactly = 4) { itemTypes.save(any()) } // YPJ-177:item type 四值全种 builtin
            verify { projectMembers.save(any()) } // 0047 创建者入池
            verify {
                memberRoles.save(
                    match<yangzhou.persistence.MemberRole> {
                        it.memberId == 5L && it.role == yangzhou.persistence.Role.LEAD.value && it.projectId == 1L
                    },
                )
            } // YPJ-300 创建即管 (creator, editor, project)
        }
    }

    @Nested
    inner class GetAndList {
        @Test
        fun missingProjectRejected() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.get("NOPE") }
        }

        @Test
        fun statusDtosMapped() {
            val s = Status(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 1), name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 4)
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns listOf(s)
            val dto = service.get("CHE")
            assertEquals(1, dto.statuses.size)
            assertEquals(yangzhou.persistence.StatusType.FINAL, dto.statuses[0].statusType)
            assertEquals("Done", dto.statuses[0].name)
        }

        @Test
        fun listSkipsBrokenProjects() {
            every { adminGuard.isAdmin() } returns true
            every { projects.findAll() } returns listOf(che)
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } throws RuntimeException("boom")
            assertEquals(emptyList(), service.list()) // 组装失败跳过,不炸整列表
        }

        @Test
        fun listAdminSeesAllNonAdminFilteredToPoolAndRoles() {
            val other = che.copy(id = 2L, objectId = UUID(0, 2), key = "OTH")
            every { statuses.findByProjectObjectIdOrderByPosition(any()) } returns emptyList()
            every { projects.findByKey("OTH") } returns other

            // admin 全量(行 6)
            every { adminGuard.isAdmin() } returns true
            every { projects.findAll() } returns listOf(che, other)
            assertEquals(listOf("CHE", "OTH"), service.list().map { it.key })

            // 非 admin:池行∪角色行过滤(workspace admin 行 projectId=null 不计入可见性)
            every { adminGuard.isAdmin() } returns false
            every { projectMembers.findByMemberObjectId(UUID(0, 5)) } returns
                listOf(yangzhou.persistence.ProjectMember(projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5)))
            every { memberRoles.findByMemberId(5L) } returns
                listOf(
                    yangzhou.persistence.MemberRole(memberId = 5L, role = "admin", projectId = null),
                    yangzhou.persistence.MemberRole(memberId = 5L, role = yangzhou.persistence.Role.LEAD.value, projectId = 2L),
                )
            every { projects.findAllById(listOf(2L)) } returns listOf(other)
            every { projects.findAllByObjectIdIn(setOf(UUID(0, 1), UUID(0, 2))) } returns listOf(che, other)
            assertEquals(listOf("CHE", "OTH"), service.list().map { it.key })

            // 角色行交集剔除:OTH lead 行改无(仅池行 CHE)
            every { memberRoles.findByMemberId(5L) } returns
                listOf(yangzhou.persistence.MemberRole(memberId = 5L, role = "admin", projectId = null))
            every { projects.findAllById(emptyList()) } returns emptyList()
            every { projects.findAllByObjectIdIn(setOf(UUID(0, 1))) } returns listOf(che)
            assertEquals(listOf("CHE"), service.list().map { it.key })
        }

        @Test
        fun estimateScalesDefaultWhenNullAndStoredAfterPatch() {
            val s = Status(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 1), name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 4)
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns listOf(s)
            // 未配置 → 默认五档 + isDefault
            val dto = service.get("CHE")
            assertEquals(EstimateScales.DEFAULT, dto.estimateScales)
            assertEquals(true, dto.estimateScalesIsDefault)
            // PATCH 整体替换 + required 落库(save 回读模拟持久化)
            val custom = listOf(EstimateScaleDto("h8", "标准日", 8.0, "hour"))
            var saved = che
            every { projects.save(any<Project>()) } answers {
                saved = firstArg()
                saved
            }
            every { projects.findByKey("CHE") } answers { saved }
            val after =
                service.updateSettings(
                    "CHE",
                    UpdateProjectSettingsRequest(estimateScales = custom, estimateRequired = true),
                )
            assertEquals(custom, after.estimateScales)
            assertEquals(true, after.estimateRequired)
            assertEquals(false, after.estimateScalesIsDefault)
            // null=不改(save 回读后,空请求再存一次仍保 custom)
            val untouched = service.updateSettings("CHE", UpdateProjectSettingsRequest())
            assertEquals(custom, untouched.estimateScales)
            assertEquals(true, untouched.estimateRequired)
        }
    }

    @Nested
    inner class DeleteProject {
        @Test
        fun missingProjectRejected() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.delete("NOPE") }
        }

        @Test
        fun purgesInFkOrder() {
            service.delete("CHE")
            verify(ordering = Ordering.ORDERED) {
                deletions.purgeRequirements(UUID(0, 1))
                deletions.purgeItemGroupMembers(UUID(0, 1))
                deletions.purgeItems(UUID(0, 1))
                deletions.purgeItemGroups(UUID(0, 1))
                deletions.purgeItemGroupTypes(UUID(0, 1))
                deletions.purgeMilestones(UUID(0, 1))
                deletions.purgeReleaseItems(UUID(0, 1)) // YPJ-461:先子后父
                deletions.purgeReleases(UUID(0, 1))
                deletions.deleteProject(UUID(0, 1))
            }
        }
    }

    // ---------- 甘特与范围解析(YPJ-233/245/255) ----------

    @Nested
    inner class Gantt {
        private val pid = UUID(0, 1)

        private val start = Status(id = 1, objectId = UUID(0, 11), projectObjectId = pid, name = "To Do", statusType = yangzhou.persistence.StatusType.START, position = 0)
        private val active = Status(id = 2, objectId = UUID(0, 12), projectObjectId = pid, name = "In Progress", statusType = yangzhou.persistence.StatusType.ACTIVE, position = 1)
        private val done = Status(id = 3, objectId = UUID(0, 13), projectObjectId = pid, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 4)

        private fun item(
            id: Long,
            number: Int,
            parent: UUID? = null,
            status: Status = start,
            startDate: LocalDateTime? = null,
            dueDate: LocalDateTime? = null,
            assignee: UUID? = null,
        ) = yangzhou.persistence.Item(
            id = id,
            objectId = UUID(0, id),
            projectObjectId = pid,
            number = number,
            title = "item-$number",
            statusObjectId = status.objectId!!,
            parentObjectId = parent,
            startDate = startDate,
            dueDate = dueDate,
            assigneeObjectId = assignee,
        )

        private fun stubItems(vararg all: yangzhou.persistence.Item) {
            every { statuses.findByProjectObjectIdOrderByPosition(pid) } returns listOf(start, active, done)
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(pid) } returns all.toList()
            every { historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns emptyList()
            every { checklists.countByProject(pid) } returns emptyList()
            every { memberRepo.findAllByObjectIdIn(any()) } returns emptyList()
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns emptyList()
            every { dependencyService.snapshot(any(), any(), any(), any()) } returns
                yangzhou.api.business.dependency.DependencyService.DependencySnapshot(emptySet(), emptyMap())
        }

        @Test
        fun `全量树——借锚深度、实际完成、负责人、清单工时`() {
            val root = item(1, 1, startDate = LocalDateTime.parse("2026-01-02T00:00"))
            val childA = item(2, 2, parent = root.objectId, startDate = LocalDateTime.parse("2026-01-10T00:00"), assignee = me.objectId)
            val grand = item(4, 4, parent = childA.objectId)
            val childB = item(3, 3, parent = root.objectId, status = done, dueDate = LocalDateTime.parse("2026-01-20T00:00"))
            stubItems(root, childA, childB, grand)
            every { dependencyService.snapshot(any(), any(), any(), any()) } returns
                yangzhou.api.business.dependency.DependencyService.DependencySnapshot(
                    setOf(childB.objectId!!),
                    mapOf(grand.objectId!! to LocalDateTime.parse("2026-01-02T00:00")),
                )
            every { historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns
                listOf(
                    yangzhou.persistence.ItemStatusHistory(
                        itemObjectId = childB.objectId!!,
                        toStatusObjectId = done.objectId!!,
                        source = "manual",
                        createdAt = Instant.parse("2026-01-21T00:00:00Z"),
                    ),
                )
            every { checklists.countByProject(pid) } returns
                listOf(yangzhou.persistence.repository.ChecklistCount(childB.objectId!!, 4, 3))
            every { timeEntries.sumMinutesByItemIn(any(), any()) } returns
                listOf(yangzhou.persistence.repository.TimeMinutesByItem(childB.objectId!!, 90L))
            every { memberRepo.findAllByObjectIdIn(any()) } returns listOf(me)

            val rows = service.gantt("CHE", "all", null).rows

            assertEquals(4, rows.size)
            val byId = rows.associateBy { it.itemId }
            assertEquals(0, byId[root.objectId]!!.depth)
            assertEquals(2, byId[grand.objectId]!!.depth)
            assertEquals("2026-01-02T00:00", byId[grand.objectId]!!.anchorDate) // 父链上溯取 startDate
            assertTrue(byId[childB.objectId]!!.blocked)
            assertEquals(3, byId[childB.objectId]!!.checklistDone)
            assertEquals(4, byId[childB.objectId]!!.checklistTotal)
            assertEquals(90L, byId[childB.objectId]!!.totalMinutes)
            assertEquals("me", byId[childA.objectId]!!.assigneeName)
            assertEquals("Done", byId[childB.objectId]!!.statusName)
            assertEquals("2026-01-21T00:00:00Z", byId[childB.objectId]!!.actualEnd)
        }

        @Test
        fun `基线——每 item 取最近一次快照并填充行字段`() {
            val root = item(1, 1, startDate = LocalDateTime.parse("2026-12-08T00:00"))
            stubItems(root)
            val older =
                yangzhou.persistence.ItemGroupBaseline(
                    groupObjectId = UUID(0, 71),
                    itemObjectId = root.objectId!!,
                    startDate = LocalDateTime.parse("2026-12-01T00:00"),
                    dueDate = LocalDateTime.parse("2026-12-02T23:59:59"),
                    createdAt = Instant.parse("2026-12-01T00:00:00Z"),
                )
            val newer =
                older.copy(
                    startDate = LocalDateTime.parse("2026-12-03T00:00"),
                    dueDate = LocalDateTime.parse("2026-12-04T23:59:59"),
                    createdAt = Instant.parse("2026-12-02T00:00:00Z"),
                )
            every { baselines.findAllByItemObjectIdIn(any()) } returns listOf(older, newer)

            val row = service.gantt("CHE", "all", null).rows.single()

            assertEquals("2026-12-03T00:00", row.baselineStartDate)
            assertEquals("2026-12-04T23:59:59", row.baselineDueDate)
        }

        @Test
        fun `逾期判定——期满未完才标逾期,终态与无期限不标`() {
            val overdueOpen = item(1, 1, status = active, dueDate = LocalDateTime.parse("2020-01-01T00:00"))
            val overdueDone = item(2, 2, status = done, dueDate = LocalDateTime.parse("2020-01-01T00:00"))
            val noDue = item(3, 3, status = active)
            val future = item(4, 4, status = active, dueDate = LocalDateTime.parse("2099-01-01T00:00"))
            stubItems(overdueOpen, overdueDone, noDue, future)

            val rows = service.gantt("CHE", "all", null).rows.associateBy { it.itemId }

            assertTrue(rows[overdueOpen.objectId]!!.overdue)
            assertFalse(rows[overdueDone.objectId]!!.overdue)
            assertFalse(rows[noDue.objectId]!!.overdue)
            assertFalse(rows[future.objectId]!!.overdue)
        }

        @Test
        fun `看板范围——祖先不在范围时补祖先链,父缺失按 null`() {
            val parent = item(10, 10)
            val child = item(11, 11, parent = parent.objectId)
            val orphan = item(12, 12, parent = UUID(0, 77)) // 父已硬删:byId 查不到
            stubItems(parent, child, orphan)
            every { itemGroupService.boardItemObjectIds("CHE") } returns setOf(child.objectId!!, orphan.objectId!!)

            val rows = service.gantt("CHE", "board", null).rows.associateBy { it.itemId }

            // keep = 命中 ∪ 祖先链:父入队(366-367 补链分支)
            assertTrue(parent.objectId in rows)
            // 孤児兜底:父已硬删 → effectiveParent 归 null,归根不消失(YPJ-218)
            assertNull(rows[orphan.objectId]!!.anchorDate)
            assertEquals(0, rows[orphan.objectId]!!.depth)
        }

        @Test
        fun `范围解析——board group milestone release all 与非法值`() {
            stubItems()
            every { itemGroupService.boardItemObjectIds("CHE") } returns emptySet()
            every { itemGroupService.groupMemberItemObjectIds("CHE", any()) } returns emptySet()
            assertTrue(service.gantt("CHE", "board", null).rows.isEmpty())

            val g1 = UUID(0, 51)
            val g2 = UUID(0, 52)
            assertTrue(service.gantt("CHE", "group", "$g1,$g2").rows.isEmpty())
            assertFailsWith<BadRequestException> { service.gantt("CHE", "group", null) }
            assertFailsWith<BadRequestException> { service.gantt("CHE", "group", "not-a-uuid") }

            val m = yangzhou.persistence.Milestone(objectId = UUID(0, 61), projectObjectId = pid, name = "M1")
            every { milestones.findByProjectObjectIdAndObjectId(pid, m.objectId!!) } returns m
            every { milestoneItems.findByMilestoneObjectId(m.objectId!!) } returns emptyList()
            assertTrue(service.gantt("CHE", "milestone", m.objectId.toString()).rows.isEmpty())
            assertFailsWith<BadRequestException> { service.gantt("CHE", "milestone", null) }
            every { milestones.findByProjectObjectIdAndObjectId(pid, m.objectId!!) } returns null
            assertFailsWith<NotFoundException> { service.gantt("CHE", "milestone", m.objectId.toString()) }

            val r = yangzhou.persistence.Release(objectId = UUID(0, 62), projectObjectId = pid, name = "R1")
            every { releases.findByProjectObjectIdAndObjectId(pid, r.objectId!!) } returns r
            every { releaseItems.findByReleaseObjectId(r.objectId!!) } returns emptyList()
            assertTrue(service.gantt("CHE", "release", r.objectId.toString()).rows.isEmpty())
            assertFailsWith<BadRequestException> { service.gantt("CHE", "release", "$g1,$g2") }

            assertTrue(service.gantt("CHE", "all", null).rows.isEmpty())
            assertFailsWith<BadRequestException> { service.gantt("CHE", "nope", null) }
        }

        @Test
        fun `未排期叶——无任何可渲染元素时仍返回行`() {
            val leaf = item(9, 9)
            stubItems(leaf)
            val rows = service.gantt("CHE", "all", null).rows
            assertEquals(1, rows.size)
            assertEquals(null, rows.single().anchorDate)
        }

        @Test
        fun `YPJ-227 扩展范围——assignee open 与 blocked 上溯闭包`() {
            val mineOpen = item(1, 1, status = active, assignee = me.objectId)
            val mineDone = item(2, 2, status = done, assignee = me.objectId)
            val otherOpen = item(3, 3)
            val blocked = item(4, 4)
            stubItems(mineOpen, mineDone, otherOpen, blocked)

            // assigned:含 FINAL 的本人票;open:排除 FINAL 的全项目票
            assertEquals(
                setOf(mineOpen.objectId, mineDone.objectId),
                service.gantt("CHE", "assigned", null).rows.map { it.itemId }.toSet(),
            )
            assertEquals(
                setOf(mineOpen.objectId, otherOpen.objectId, blocked.objectId),
                service.gantt("CHE", "open", null).rows.map { it.itemId }.toSet(),
            )

            // blocked:启动集 blocked;上溯闭包菱形汇合(重复访问 continue)+ 指向不在 all 的脏前置被过滤
            val deps =
                listOf(
                    yangzhou.persistence.ItemDependency(itemObjectId = blocked.objectId!!, dependsOnItemObjectId = mineOpen.objectId!!),
                    yangzhou.persistence.ItemDependency(itemObjectId = blocked.objectId!!, dependsOnItemObjectId = otherOpen.objectId!!),
                    yangzhou.persistence.ItemDependency(itemObjectId = mineOpen.objectId!!, dependsOnItemObjectId = otherOpen.objectId!!),
                    yangzhou.persistence.ItemDependency(itemObjectId = otherOpen.objectId!!, dependsOnItemObjectId = UUID(0, 99)),
                )
            every { itemDependencies.findByItemObjectIdIn(any()) } returns deps
            every { dependencyService.blockedSnapshot("CHE", any(), any(), any()) } returns
                yangzhou.api.business.dependency.DependencyService.BlockedSnapshot(setOf(blocked.objectId!!), emptyMap())
            assertEquals(
                setOf(mineOpen.objectId, otherOpen.objectId, blocked.objectId),
                service.gantt("CHE", "blocked", null).rows.map { it.itemId }.toSet(),
            )
        }
    }

    // ---------- 删除预览 / 设置校验缺口 ----------

    @Nested
    inner class DeletionPreviewAndSettings {
        @Test
        fun `删除预览——对账项目 key 与各表数量`() {
            every { deletions.deletionPreview(UUID(0, 1)) } returns yangzhou.persistence.repository.DeletionPreviewRow(7, 3, 2, 1, 5, 4)
            val dto = service.deletionPreview("CHE")
            assertEquals("CHE", dto.key)
            assertEquals(7L, dto.itemCount)
            assertEquals(4L, dto.memberCount)
        }

        @Test
        fun `设置校验——工时窗、制式、拉入缺省非法均 400`() {
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayStart = "9点")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayEnd = "xx")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayStart = "18:00", workdayEnd = "09:00")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(workMode = "clock")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(defaultEstimateValue = "-1")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(defaultEstimateUnit = "month")) }
            assertFailsWith<BadRequestException> { service.updateSettings("CHE", UpdateProjectSettingsRequest(defaultStartOffsetMinutes = -1L)) }
        }

        @Test
        fun `设置校验——午休 YPJ-399 不成对 倒挂 越窗 全天窗禁配均 400 合法落库`() {
            // 缺省全天窗(00:00-24:00)禁配午休
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "12:00", workdayBreakEnd = "13:00"))
            }
            // 非全天窗基准
            val win = che.copy(workdayStart = "08:00", workdayEnd = "18:00")
            every { projects.findByKey("CHE") } returns win
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "12:00"))
            }
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "14:00", workdayBreakEnd = "12:00"))
            }
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "07:00", workdayBreakEnd = "09:00"))
            }
            // 格式非法(两条 getOrElse 分支)
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "12点", workdayBreakEnd = "14:00"))
            }
            assertFailsWith<BadRequestException> {
                service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "12:00", workdayBreakEnd = "14点"))
            }
            // 合法:落库 + 回读
            var saved = win
            every { projects.save(any<Project>()) } answers {
                saved = firstArg()
                saved
            }
            every { projects.findByKey("CHE") } answers { saved }
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns emptyList()
            val dto = service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayBreakStart = "12:00", workdayBreakEnd = "14:00"))
            assertEquals("12:00", dto.workdayBreakStart)
            assertEquals("14:00", dto.workdayBreakEnd)
        }

        @Test
        fun `设置成功——24=00 全天窗与拉入缺省落库`() {
            var saved = che
            every { projects.save(any<Project>()) } answers {
                saved = firstArg()
                saved
            }
            every { projects.findByKey("CHE") } answers { saved }
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns emptyList()

            val dto =
                service.updateSettings(
                    "CHE",
                    UpdateProjectSettingsRequest(workdayStart = "00:00", workdayEnd = "24:00", workMode = "work", defaultEstimateValue = "3", defaultEstimateUnit = "day", defaultStartOffsetMinutes = 0L),
                )

            assertEquals("3", dto.defaultEstimateValue)
            assertEquals("day", dto.defaultEstimateUnit)
            assertEquals("work", dto.workMode)
        }

        @Test
        fun `YPJ-266 甘特已完成默认收起可写可留（不传不改）`() {
            var saved = che
            every { projects.save(any<Project>()) } answers {
                saved = firstArg()
                saved
            }
            every { projects.findByKey("CHE") } answers { saved }
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns emptyList()

            // 默认 = false(默认展开)
            assertEquals(false, saved.ganttCollapseCompleted)
            val on = service.updateSettings("CHE", UpdateProjectSettingsRequest(ganttCollapseCompleted = true))
            assertEquals(true, on.ganttCollapseCompleted)
            // 不传字段 → 保持 true(null=不改,不被抹回 false)
            val keep = service.updateSettings("CHE", UpdateProjectSettingsRequest(releaseEnabled = true))
            assertEquals(true, keep.ganttCollapseCompleted)
            // 显式 false → 切回默认展开
            val off = service.updateSettings("CHE", UpdateProjectSettingsRequest(ganttCollapseCompleted = false))
            assertEquals(false, off.ganttCollapseCompleted)
        }

        @Test
        fun `起点零点而终点普通——非全天窗仍合法`() {
            // YPJ-382:fullDay 判定的 T/F 组合——起点 00:00 命中但终点非 24:00 → 走 start<end 校验(00:00<09:00 合法)
            var saved = che
            every { projects.save(any<Project>()) } answers {
                saved = firstArg()
                saved
            }
            every { projects.findByKey("CHE") } answers { saved }
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns emptyList()

            val dto = service.updateSettings("CHE", UpdateProjectSettingsRequest(workdayStart = "00:00", workdayEnd = "09:00"))

            assertEquals("00:00", dto.workdayStart)
            assertEquals("09:00", dto.workdayEnd)
        }
    }

    /** 镜像 ProjectService.defaultStatuses(V7 五列)供 get 组装;种子内容已由 DefaultRuleSeedsUnitTest 守护。 */
    private fun defaultStatuses(projectObjectId: UUID): List<Status> = listOf(
        Status(projectObjectId = projectObjectId, name = "To Do", position = 0),
        Status(projectObjectId = projectObjectId, name = "In Progress", position = 1),
        Status(projectObjectId = projectObjectId, name = "In Review", position = 2),
        Status(projectObjectId = projectObjectId, name = "QA", position = 3),
        Status(projectObjectId = projectObjectId, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 4),
    )
}
