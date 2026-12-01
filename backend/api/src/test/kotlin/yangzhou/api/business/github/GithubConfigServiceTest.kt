package yangzhou.api.business.github

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.ProjectWorkflowRule
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.ProjectWorkflowRuleRepository
import yangzhou.persistence.repository.StatusRepository
import yangzhou.persistence.repository.WorkspaceRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-333(spec 0207):配置面——PAT 尾 4 位、仓库挂载校验、事件→状态槽位。 */
class GithubConfigServiceTest {
    private val guard = mockk<ProjectGuard>(relaxed = true)
    private val workspaces = mockk<WorkspaceRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>()
    private val repos = mockk<ProjectRepoRepository>(relaxed = true)
    private val rules = mockk<ProjectWorkflowRuleRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>()
    private val workspaceService = mockk<WorkspaceService>()

    private val service = GithubConfigService(guard, workspaces, projects, repos, rules, statuses, workspaceService)

    private val projectObjectId = UUID(0, 100)
    private val project =
        Project(objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
    private val workspace = Workspace(objectId = UUID(0, 1), name = "ws")
    private val todo = Status(objectId = UUID(0, 10), projectObjectId = projectObjectId, name = "To Do", statusType = StatusType.START, position = 1)
    private val done = Status(objectId = UUID(0, 30), projectObjectId = projectObjectId, name = "Done", statusType = StatusType.FINAL, position = 3)

    @BeforeEach
    fun setUp() {
        every { projects.findByKey("YPJ") } returns project
        every { workspaceService.required() } returns workspace
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(todo, done)
    }

    // ---------- PAT ----------

    @Test
    fun `tokenStatus 未配置返回 null hint`() {
        val res = service.tokenStatus()
        assertEquals(false, res.configured)
        assertNull(res.tokenHint)
    }

    @Test
    fun `tokenStatus 已配置只回尾 4 位`() {
        every { workspaceService.required() } returns workspace.copy(githubToken = "ghp_abcdefgh1234")

        val res = service.tokenStatus()

        assertEquals(true, res.configured)
        assertEquals("…1234", res.tokenHint)
    }

    @Test
    fun `setToken 去空格后落库并回 hint_空 token 400`() {
        val saved = slot<Workspace>()
        every { workspaces.save(capture(saved)) } answers { firstArg() }

        val res = service.setToken("  ghp_token9999  ")

        assertEquals("…9999", res.tokenHint)
        assertEquals("ghp_token9999", saved.captured.githubToken)
        assertFailsWith<BadRequestException> { service.setToken("   ") }
    }

    @Test
    fun `clearToken 置空`() {
        val saved = slot<Workspace>()
        every { workspaces.save(capture(saved)) } answers { firstArg() }

        service.clearToken()

        assertNull(saved.captured.githubToken)
    }

    // ---------- 仓库挂载 ----------

    @Test
    fun `listRepos 映射 objectId 与 repo`() {
        every { repos.findByProjectObjectId(projectObjectId) } returns
            listOf(ProjectRepo(objectId = UUID(0, 900), projectObjectId = projectObjectId, repo = "o/r"))

        assertEquals(listOf(GithubConfigService.RepoDto(UUID(0, 900), "o/r")), service.listRepos("YPJ"))
    }

    @Test
    fun `addRepo 校验格式与重复`() {
        val saved = slot<ProjectRepo>()
        every { repos.existsByProjectObjectIdAndRepo(projectObjectId, any()) } returns false
        every { repos.save(capture(saved)) } answers { firstArg() }

        val res = service.addRepo("YPJ", " owner/name ")

        assertEquals("owner/name", saved.captured.repo)
        assertEquals("owner/name", res.repo)

        assertFailsWith<BadRequestException> { service.addRepo("YPJ", "no-slash") }
        every { repos.existsByProjectObjectIdAndRepo(projectObjectId, "owner/name") } returns true
        assertFailsWith<ConflictException> { service.addRepo("YPJ", "owner/name") }
    }

    @Test
    fun `deleteRepo 只删本项目行`() {
        every { repos.findByObjectId(UUID(0, 901)) } returns
            ProjectRepo(objectId = UUID(0, 901), projectObjectId = UUID(0, 999), repo = "other/r")

        assertFailsWith<NotFoundException> { service.deleteRepo("YPJ", UUID(0, 901)) }
        every { repos.findByObjectId(UUID(0, 902)) } returns null
        assertFailsWith<NotFoundException> { service.deleteRepo("YPJ", UUID(0, 902)) }

        val mine = ProjectRepo(objectId = UUID(0, 903), projectObjectId = projectObjectId, repo = "o/r")
        every { repos.findByObjectId(UUID(0, 903)) } returns mine
        service.deleteRepo("YPJ", UUID(0, 903))
        verify { repos.delete(mine) }
    }

    // ---------- 事件→状态映射 ----------

    @Test
    fun `listRules 四槽位补齐_无映射为 null`() {
        every { rules.findByProjectObjectId(projectObjectId) } returns
            listOf(ProjectWorkflowRule(projectObjectId = projectObjectId, eventType = "pr_merged", statusObjectId = done.objectId!!))

        val res = service.listRules("YPJ")

        assertEquals(GITHUB_EVENT_TYPES, res.map { it.eventType })
        val merged = res.single { it.eventType == "pr_merged" }
        assertEquals(done.objectId, merged.statusId)
        assertEquals("Done", merged.statusName)
        val branch = res.single { it.eventType == "branch_created" }
        assertNull(branch.statusId)
        assertNull(branch.statusName)
    }

    @Test
    fun `replaceRules 先删后写并回填列表`() {
        every { rules.findByProjectObjectId(projectObjectId) } returns emptyList()
        every { rules.save(any()) } answers { firstArg<ProjectWorkflowRule>() }

        service.replaceRules("YPJ", listOf(RuleInput("pr_merged", done.objectId)))

        verify { rules.deleteByProjectObjectId(projectObjectId) }
        verify { rules.save(match { it.eventType == "pr_merged" && it.statusObjectId == done.objectId }) }
    }

    @Test
    fun `replaceRules 未知事件_null 状态_跨项目状态 均 400`() {
        assertFailsWith<BadRequestException> { service.replaceRules("YPJ", listOf(RuleInput("push", done.objectId))) }
        assertFailsWith<BadRequestException> { service.replaceRules("YPJ", listOf(RuleInput("pr_opened", null))) }
        assertFailsWith<BadRequestException> {
            service.replaceRules("YPJ", listOf(RuleInput("pr_opened", UUID(0, 777))))
        }
        verify(exactly = 0) { rules.deleteByProjectObjectId(any()) }
    }

    @Test
    fun `未知项目 404`() {
        every { projects.findByKey("NOPE") } returns null
        assertFailsWith<NotFoundException> { service.listRepos("NOPE") }
        assertFailsWith<NotFoundException> { service.listRules("NOPE") }
    }

    @Test
    fun `事件类型集合来自 VcsEvent`() {
        assertEquals(listOf("branch_created", "pr_opened", "pr_merged", "pr_closed_unmerged"), GITHUB_EVENT_TYPES)
        assertTrue(GITHUB_EVENT_TYPES.isNotEmpty())
    }
}
