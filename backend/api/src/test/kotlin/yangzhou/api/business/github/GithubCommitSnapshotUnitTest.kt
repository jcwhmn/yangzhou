package yangzhou.api.business.github

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.time.WorkActivityEventService
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Item
import yangzhou.persistence.ItemCommitSnapshot
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.ItemCommitSnapshotRepository
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepoRepository
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** YPJ-333(spec 0207):快照钩子、PR 回溯降级链、since 兜底过滤与 finalize 锚保留。 */
class GithubCommitSnapshotUnitTest {
    private val items = mockk<ItemRepository>()
    private val projectRepos = mockk<ProjectRepoRepository>()
    private val gitRefs = mockk<ItemGitRefRepository>(relaxed = true)
    private val snapshots = mockk<ItemCommitSnapshotRepository>(relaxed = true)
    private val workspaceService = mockk<WorkspaceService>()
    private val gateway = mockk<VcsGateway>()
    private val activityEvents = mockk<WorkActivityEventService>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val objectMapper = ObjectMapper()
    private val clock = Clock.fixed(Instant.parse("2026-11-14T12:00:00Z"), ZoneOffset.UTC)

    private val service =
        GithubCommitService(items, projectRepos, gitRefs, snapshots, workspaceService, gateway, objectMapper, clock, activityEvents, projectGuard)

    private val projectObjectId = UUID(0, 100)
    private val itemObjectId = UUID(0, 7)
    private val item = Item(id = 1L, objectId = itemObjectId, projectObjectId = projectObjectId, number = 7, title = "x", statusObjectId = UUID(0, 200))
    private val branchRef =
        ItemGitRef(
            id = 2L,
            objectId = UUID(0, 8),
            itemObjectId = itemObjectId,
            kind = "branch",
            repo = "octo/r",
            ref = "YPJ-7-x",
            createdAt = Instant.parse("2026-11-01T00:00:00Z"),
        )

    private fun commit(
        sha: String,
        date: String? = "2026-11-10T00:00:00Z",
    ) = RepoCommit(sha = sha, message = "m$sha", author = "me", date = date, url = null)

    @BeforeEach
    fun setUp() {
        every { items.findByObjectId(itemObjectId) } returns item
        every { projectRepos.findByProjectObjectId(projectObjectId) } returns
            listOf(ProjectRepo(objectId = UUID(0, 9), projectObjectId = projectObjectId, repo = "octo/r"))
        every { workspaceService.required() } returns Workspace(objectId = UUID(0, 10), githubToken = "tok")
        every { gitRefs.findByItemObjectId(itemObjectId) } returns listOf(branchRef)
        every { snapshots.findByItemObjectIdAndRepoAndRef(any(), any(), any()) } returns null
        every { snapshots.save(any()) } answers { firstArg<ItemCommitSnapshot>() }
    }

    // ---------- snapshotForItem ----------

    @Test
    fun `快照 item 不存在或无挂载或无 PAT 均返回 0-0`() {
        every { items.findByObjectId(itemObjectId) } returns null
        assertEquals(0 to 0, service.snapshotForItem(itemObjectId, "finalize"))

        every { items.findByObjectId(itemObjectId) } returns item
        every { projectRepos.findByProjectObjectId(projectObjectId) } returns emptyList()
        assertEquals(0 to 0, service.snapshotForItem(itemObjectId, "finalize"))

        every { projectRepos.findByProjectObjectId(projectObjectId) } returns
            listOf(ProjectRepo(objectId = UUID(0, 9), projectObjectId = projectObjectId, repo = "octo/r"))
        every { workspaceService.required() } returns Workspace(objectId = UUID(0, 10), githubToken = null)
        assertEquals(0 to 0, service.snapshotForItem(itemObjectId, "finalize"))
    }

    @Test
    fun `快照成功写 finalize 行并返回 1-0`() {
        every { gateway.listCommits("octo/r", "YPJ-7-x", branchRef.createdAt, "tok") } returns listOf(commit("a"))
        val saved = slot<ItemCommitSnapshot>()
        every { snapshots.save(capture(saved)) } answers { firstArg<ItemCommitSnapshot>() }

        assertEquals(1 to 0, service.snapshotForItem(itemObjectId, "finalize"))
        assertEquals("finalize", saved.captured.capturedBy)
        assertEquals("branch", saved.captured.via)
        assertEquals(1, saved.captured.commitCount)
    }

    @Test
    fun `单 ref 失败不中断整轮_返回成功失败计数`() {
        val second =
            ItemGitRef(
                objectId = UUID(0, 11),
                itemObjectId = itemObjectId,
                kind = "branch",
                repo = "octo/r",
                ref = "other",
                createdAt = Instant.parse("2026-11-01T00:00:00Z"),
            )
        every { gitRefs.findByItemObjectId(itemObjectId) } returns listOf(branchRef, second)
        every { gateway.listCommits("octo/r", "YPJ-7-x", any(), "tok") } returns listOf(commit("a"))
        every { gateway.listCommits("octo/r", "other", any(), "tok") } throws IOException("reset")

        assertEquals(1 to 1, service.snapshotForItem(itemObjectId, "finalize"))
    }

    @Test
    fun `快照空 commits 不写库`() {
        every { gateway.listCommits(any(), any(), any(), any()) } returns emptyList()
        every { gateway.findPrByHead(any(), any(), any()) } returns null

        assertEquals(0 to 0, service.snapshotForItem(itemObjectId, "finalize"))
        verify(exactly = 0) { snapshots.save(any()) }
    }

    // ---------- PR 回溯 ----------

    @Test
    fun `分支空则回溯 PR 并标记 viaPr`() {
        every { gateway.listCommits(any(), any(), any(), any()) } returns emptyList()
        every { gateway.findPrByHead("octo/r", "YPJ-7-x", "tok") } returns RepoPr(42, "YPJ-7-x", "merged")
        every { gateway.listPullRequestCommits("octo/r", 42, "tok") } returns listOf(commit("p1"))

        val out = service.commitsForItem(itemObjectId)

        assertEquals(true, out.single().viaPr)
        assertEquals(42, out.single().prNumber)
        assertEquals("p1", out.single().commits.single().sha)
    }

    @Test
    fun `无 PR 命中时保留分支路空结果`() {
        every { gateway.listCommits(any(), any(), any(), any()) } returns emptyList()
        every { gateway.findPrByHead(any(), any(), any()) } returns null

        val out = service.commitsForItem(itemObjectId)

        assertEquals(false, out.single().viaPr)
        assertNull(out.single().prNumber)
        assertEquals(emptyList(), out.single().commits)
        verify(exactly = 0) { snapshots.save(any()) }
    }

    @Test
    fun `PR 提交全被 since 过滤则视为未命中`() {
        every { gateway.listCommits(any(), any(), any(), any()) } returns emptyList()
        every { gateway.findPrByHead(any(), any(), any()) } returns RepoPr(42, "YPJ-7-x", "open")
        every { gateway.listPullRequestCommits("octo/r", 42, "tok") } returns
            listOf(commit("old", date = "2026-10-01T00:00:00Z")) // 早于 createdAt

        val out = service.commitsForItem(itemObjectId)

        assertEquals(false, out.single().viaPr)
        assertEquals(emptyList(), out.single().commits)
    }

    // ---------- since 兜底 ----------

    @Test
    fun `提交早于分支创建被过滤_无日期保留`() {
        every { gateway.listCommits(any(), any(), any(), any()) } returns
            listOf(
                commit("old", date = "2026-10-01T00:00:00Z"),
                commit("new", date = "2026-11-10T00:00:00Z"),
                commit("nodate", date = null),
            )

        val out = service.commitsForItem(itemObjectId)

        assertEquals(listOf("new", "nodate"), out.single().commits.map { it.sha })
    }

    // ---------- 快照锚与错误翻译 ----------

    @Test
    fun `finalize 锚不被读时缓存冲掉`() {
        val anchor =
            ItemCommitSnapshot(
                itemObjectId = itemObjectId,
                repo = "octo/r",
                ref = "YPJ-7-x",
                via = "branch",
                commitsJson = "[]",
                commitCount = 0,
                capturedAt = Instant.parse("2026-11-05T00:00:00Z"),
                capturedBy = "finalize",
            )
        every { snapshots.findByItemObjectIdAndRepoAndRef(itemObjectId, "octo/r", "YPJ-7-x") } returns anchor
        every { gateway.listCommits(any(), any(), any(), any()) } returns listOf(commit("a"))
        val saved = slot<ItemCommitSnapshot>()
        every { snapshots.save(capture(saved)) } answers { firstArg<ItemCommitSnapshot>() }

        service.commitsForItem(itemObjectId)

        assertEquals("finalize", saved.captured.capturedBy)
        assertEquals(Instant.parse("2026-11-05T00:00:00Z"), saved.captured.capturedAt)
        assertEquals(1, saved.captured.commitCount)
    }

    @Test
    fun `既有非 finalize 行被刷新为最新捕获时刻`() {
        val row =
            ItemCommitSnapshot(
                itemObjectId = itemObjectId,
                repo = "octo/r",
                ref = "YPJ-7-x",
                via = "branch",
                commitsJson = "[]",
                commitCount = 0,
                capturedAt = Instant.parse("2026-11-05T00:00:00Z"),
                capturedBy = "read",
            )
        every { snapshots.findByItemObjectIdAndRepoAndRef(any(), any(), any()) } returns row
        every { gateway.listCommits(any(), any(), any(), any()) } returns listOf(commit("a"))
        val saved = slot<ItemCommitSnapshot>()
        every { snapshots.save(capture(saved)) } answers { firstArg<ItemCommitSnapshot>() }

        service.commitsForItem(itemObjectId)

        assertEquals(Instant.parse("2026-11-14T12:00:00Z"), saved.captured.capturedAt)
        assertEquals("read", saved.captured.capturedBy)
    }

    @Test
    fun `VcsApiException 与 IOException 翻译为可操作 400`() {
        every { gateway.listCommits(any(), any(), any(), any()) } throws VcsApiException(403, "forbidden")
        assertFailsWith<BadRequestException> { service.commitsForItem(itemObjectId) }

        every { gateway.listCommits(any(), any(), any(), any()) } throws IOException("reset")
        assertFailsWith<BadRequestException> { service.commitsForItem(itemObjectId) }
    }

    @Test
    fun `读路径无挂载或无 PAT 或 item 缺失时 400-404`() {
        every { items.findByObjectId(UUID(0, 99)) } returns null
        assertFailsWith<yangzhou.api.error.NotFoundException> { service.commitsForItem(UUID(0, 99)) }

        every { projectRepos.findByProjectObjectId(projectObjectId) } returns emptyList()
        assertFailsWith<BadRequestException> { service.commitsForItem(itemObjectId) }

        every { projectRepos.findByProjectObjectId(projectObjectId) } returns
            listOf(ProjectRepo(objectId = UUID(0, 9), projectObjectId = projectObjectId, repo = "octo/r"))
        every { workspaceService.required() } returns Workspace(objectId = UUID(0, 10), githubToken = null)
        assertFailsWith<BadRequestException> { service.commitsForItem(itemObjectId) }
    }

    @Test
    fun `非网络类运行时异常原样抛出`() {
        every { gateway.listCommits(any(), any(), any(), any()) } throws IllegalStateException("boom")
        assertFailsWith<IllegalStateException> { service.commitsForItem(itemObjectId) }
    }
}
