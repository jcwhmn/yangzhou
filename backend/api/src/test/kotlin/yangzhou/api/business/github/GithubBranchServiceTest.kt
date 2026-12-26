package yangzhou.api.business.github

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-333(spec 0207):建分支(校验→gateway→链接→留痕→applyEvent)与既有分支补挂。 */
class GithubBranchServiceTest {
    private val items = mockk<ItemRepository>()
    private val projects = mockk<ProjectRepository>()
    private val projectRepos = mockk<ProjectRepoRepository>()
    private val gitRefs = mockk<ItemGitRefRepository>(relaxed = true)
    private val activityRepo = mockk<ItemActivityRepository>(relaxed = true)
    private val workspaceService = mockk<WorkspaceService>()
    private val syncService = mockk<GithubSyncService>(relaxed = true)
    private val gateway = mockk<VcsGateway>()
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)

    private val service =
        GithubBranchService(items, projects, projectRepos, gitRefs, activityRepo, workspaceService, syncService, gateway, projectGuard)

    private val projectObjectId = UUID(0, 100)
    private val itemObjectId = UUID(0, 7)
    private val repoId = UUID(0, 800)
    private val item =
        Item(objectId = itemObjectId, projectObjectId = projectObjectId, number = 7, title = "x", statusObjectId = UUID(0, 10))
    private val project = Project(objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
    private val mount = ProjectRepo(objectId = repoId, projectObjectId = projectObjectId, repo = "o/r")

    @BeforeEach
    fun setUp() {
        every { items.findByObjectId(itemObjectId) } returns item
        every { projects.findByObjectId(projectObjectId) } returns project
        every { projectRepos.findByObjectId(repoId) } returns mount
        every { workspaceService.plainToken() } returns "tok"
        every { gitRefs.save(any()) } answers { firstArg<ItemGitRef>().copy(id = 1L) }
        every { activityRepo.save(any()) } answers { firstArg<ItemActivity>() }
        every { gateway.createBranch(any(), any(), any(), any()) } just Runs
        // spec 0425:幂等查询默认无命中(relaxed mock 会给非空默认值,导致全走幂等路径)
        every { gitRefs.findByItemObjectIdAndRepoAndKindAndRef(any(), any(), any(), any()) } returns null
    }

    // ---------- createBranch ----------

    @Test
    fun `建分支成功_写链接_留痕_应用事件`() {
        val ref = slot<ItemGitRef>()
        val act = slot<ItemActivity>()
        every { gitRefs.save(capture(ref)) } answers { firstArg<ItemGitRef>().copy(id = 1L) }
        every { activityRepo.save(capture(act)) } answers { firstArg<ItemActivity>() }

        val res = service.createBranch(itemObjectId, repoId, "main", "feat/x")

        assertEquals("o/r", res.repo)
        assertEquals("feat/x", res.branch)
        assertEquals("https://github.com/o/r/tree/feat/x", res.url)
        assertEquals("feat/x", ref.captured.ref)
        assertEquals("branch", ref.captured.kind)
        assertEquals("github_branch_created", act.captured.kind)
        verify { gateway.createBranch("o/r", "feat/x", "main", "tok") }
        verify { syncService.applyEvent(project, itemObjectId, "branch_created", "branch feat/x") }
    }

    @Test
    fun `幂等命中——同 ref 已挂返回既有行不走 gateway 不留痕`() {
        every { gitRefs.findByItemObjectIdAndRepoAndKindAndRef(itemObjectId, "o/r", "branch", "feat/x") } returns
            ItemGitRef(itemObjectId = itemObjectId, kind = "branch", repo = "o/r", ref = "feat/x", url = "https://github.com/o/r/tree/feat/x")

        val res = service.createBranch(itemObjectId, repoId, "main", "feat/x")

        assertEquals(false, res.created)
        assertEquals("feat/x", res.branch)
        verify(exactly = 0) { gateway.createBranch(any(), any(), any(), any()) }
        verify(exactly = 0) { activityRepo.save(any()) }
        verify(exactly = 0) { gitRefs.save(any()) }
    }

    @Test
    fun `分支名与基线名去空格并校验`() {
        service.createBranch(itemObjectId, repoId, " main ", " feat/x ")

        verify { gateway.createBranch("o/r", "feat/x", "main", "tok") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "  ") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "a..b") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "/lead") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "tail/") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "x.lock") }
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "含中文") }
    }

    @Test
    fun `gateway 422-404-其他 分别映射 409-400-400`() {
        every { gateway.createBranch(any(), any(), any(), any()) } throws VcsApiException(422, "exists")
        assertFailsWith<ConflictException> { service.createBranch(itemObjectId, repoId, "main", "dup") }

        every { gateway.createBranch(any(), any(), any(), any()) } throws VcsApiException(404, "no base")
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "x") }

        every { gateway.createBranch(any(), any(), any(), any()) } throws VcsApiException(500, "boom")
        val e = assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "x") }
        assertEquals(true, e.message!!.contains("500"))
    }

    @Test
    fun `未配置 PAT 或仓库不属本项目 400_不存在 404`() {
        every { workspaceService.plainToken() } returns null
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "x") }

        every { workspaceService.plainToken() } returns "tok"
        every { items.findByObjectId(UUID(0, 99)) } returns null
        assertFailsWith<NotFoundException> { service.createBranch(UUID(0, 99), repoId, "main", "x") }

        every { projects.findByObjectId(projectObjectId) } returns null
        assertFailsWith<NotFoundException> { service.createBranch(itemObjectId, repoId, "main", "x") }

        every { projects.findByObjectId(projectObjectId) } returns project
        every { projectRepos.findByObjectId(repoId) } returns null
        assertFailsWith<NotFoundException> { service.createBranch(itemObjectId, repoId, "main", "x") }

        every { projectRepos.findByObjectId(repoId) } returns
            ProjectRepo(objectId = repoId, projectObjectId = UUID(0, 555), repo = "o/r")
        assertFailsWith<BadRequestException> { service.createBranch(itemObjectId, repoId, "main", "x") }
    }

    // ---------- attach ----------

    private fun anchorRef(
        itemId: Long = 7,
        kind: String = "branch",
    ) = ItemGitRef(
        id = 5L,
        objectId = UUID(0, 50),
        itemObjectId = UUID(0, itemId),
        kind = kind,
        repo = "o/r",
        ref = "feat/x",
        url = "https://github.com/o/r/tree/feat/x",
        state = "open",
        createdAt = Instant.parse("2026-02-01T00:00:00Z"),
    )

    @Test
    fun `attach 复制锚点行并校正 createdAt`() {
        every { projectRepos.existsByProjectObjectIdAndRepo(projectObjectId, "o/r") } returns true
        every { gitRefs.findByRepoAndKindAndRef("o/r", "branch", "feat/x") } returns listOf(anchorRef(itemId = 1))
        val saved = slot<ItemGitRef>()
        every { gitRefs.save(capture(saved)) } answers { firstArg<ItemGitRef>().copy(id = 9L) }

        val res = service.attach(itemObjectId, "o/r", " feat/x ")

        assertEquals("https://github.com/o/r/tree/feat/x", res.url)
        assertEquals(itemObjectId, saved.captured.itemObjectId)
        assertEquals("open", saved.captured.state)
        verify { gitRefs.updateCreatedAt(9L, Instant.parse("2026-02-01T00:00:00Z")) }
    }

    @Test
    fun `attach 五种拒绝路径`() {
        every { items.findByObjectId(UUID(0, 99)) } returns null
        assertFailsWith<NotFoundException> { service.attach(UUID(0, 99), "o/r", "feat/x") }

        every { projectRepos.existsByProjectObjectIdAndRepo(projectObjectId, "o/r") } returns false
        assertFailsWith<BadRequestException> { service.attach(itemObjectId, "o/r", "feat/x") }

        every { projectRepos.existsByProjectObjectIdAndRepo(projectObjectId, "o/r") } returns true
        assertFailsWith<BadRequestException> { service.attach(itemObjectId, "o/r", "bad name") }

        // 无 branch 行但有同名 PR 行
        every { gitRefs.findByRepoAndKindAndRef("o/r", "branch", "feat/x") } returns emptyList()
        every { gitRefs.findByRepoAndKindAndRef("o/r", "pr", "feat/x") } returns listOf(anchorRef(kind = "pr"))
        assertFailsWith<ConflictException> { service.attach(itemObjectId, "o/r", "feat/x") }

        // 无任何行
        every { gitRefs.findByRepoAndKindAndRef("o/r", "pr", "feat/x") } returns emptyList()
        assertFailsWith<NotFoundException> { service.attach(itemObjectId, "o/r", "feat/x") }

        // 已挂此分支
        every { gitRefs.findByRepoAndKindAndRef("o/r", "branch", "feat/x") } returns listOf(anchorRef(itemId = 7))
        assertFailsWith<ConflictException> { service.attach(itemObjectId, "o/r", "feat/x") }
    }
}
