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
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-87 单测补齐:ProjectService(建项种子/组装/删除, groupWorkflow)。规则种子细节见 DefaultRuleSeedsUnitTest,不重复。 */
class ProjectServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val workflowRules = mockk<ProjectWorkflowRuleRepository>(relaxed = true)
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
            ObjectMapper(),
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
                deletions.deleteProject(UUID(0, 1))
            }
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
