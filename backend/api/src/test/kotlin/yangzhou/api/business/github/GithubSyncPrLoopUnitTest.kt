package yangzhou.api.business.github

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.notification.NotificationService
import yangzhou.api.business.projectmember.ProjectMemberService
import yangzhou.api.business.time.WorkActivityEventService
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.CommentRepository
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.ProjectWorkflowRuleRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * YPJ-333(spec 0207):syncRepo 的 PR 扇出段——新行落库/既有行状态扇出/head 键回退/作者自动指派。
 * 分支段与 applyEvent 规则已由 GithubSyncServiceUnitTest 覆盖;此处只补 PR 循环。
 */
class GithubSyncPrLoopUnitTest {
    private val workspaceService = mockk<WorkspaceService>()
    private val projectRepos = mockk<ProjectRepoRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val rules = mockk<ProjectWorkflowRuleRepository>(relaxed = true)
    private val gitRefs = mockk<ItemGitRefRepository>(relaxed = true)
    private val activityRepo = mockk<ItemActivityRepository>(relaxed = true)
    private val commentRepo = mockk<CommentRepository>(relaxed = true)
    private val historyRepo = mockk<ItemStatusHistoryRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberService>(relaxed = true)
    private val notificationService = mockk<NotificationService>(relaxed = true)
    private val itemService = mockk<ItemService>(relaxed = true)
    private val gateway = mockk<VcsGateway>(relaxed = true)
    private val activityEvents = mockk<WorkActivityEventService>(relaxed = true)

    private val service =
        GithubSyncService(
            workspaceService,
            projectRepos,
            projects,
            items,
            statuses,
            rules,
            gitRefs,
            commentRepo,
            activityRepo,
            historyRepo,
            members,
            projectMembers,
            notificationService,
            itemService,
            mockk<yangzhou.api.business.participant.ParticipantService>(relaxed = true),
            gateway,
            activityEvents,
        )

    private val projectObjectId = UUID(0, 100)
    private val project =
        Project(id = 100L, objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
    private val item =
        Item(id = 9L, objectId = UUID(0, 9), projectObjectId = projectObjectId, number = 7, title = "任务", statusObjectId = UUID(0, 10))

    @BeforeEach
    fun setUp() {
        every { workspaceService.plainToken() } returns "tok"
        every { projectRepos.findAll() } returns listOf(ProjectRepo(projectObjectId = projectObjectId, repo = "octo/r"))
        every { projects.findByObjectId(projectObjectId) } returns project
        every { gateway.listBranches("octo/r", "tok") } returns emptyList()
        every { rules.findByProjectObjectIdAndEventType(any(), any()) } returns null // 事件规则缺省,只看 gitRef 与事件名
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns
            listOf(
                Status(id = 1L, projectObjectId = projectObjectId, name = "To Do", position = 0, statusType = StatusType.START, objectId = UUID(0, 10)),
                Status(id = 3L, projectObjectId = projectObjectId, name = "Done", position = 2, statusType = StatusType.FINAL, objectId = UUID(0, 30)),
            )
        every { gitRefs.save(any()) } answers { firstArg<ItemGitRef>() }
        every { items.save(any()) } answers { firstArg<Item>() }
        every { activityRepo.save(any()) } answers { firstArg<ItemActivity>() }
        every { historyRepo.save(any()) } answers { firstArg<ItemStatusHistory>() }
    }

    private fun pr(
        number: Int = 42,
        headRef: String = "YPJ-7-feat",
        state: String = "open",
        author: String? = null,
    ) = RepoPr(number = number, headRef = headRef, state = state, url = "https://gh/pr/$number", authorLogin = author)

    private fun row(
        itemId: UUID,
        state: String? = null,
        kind: String = "pr",
    ) = ItemGitRef(itemObjectId = itemId, kind = kind, repo = "octo/r", ref = "42", state = state)

    private fun captureRefs(): MutableList<ItemGitRef> {
        val saved = mutableListOf<ItemGitRef>()
        every { gitRefs.save(any()) } answers {
            val arg: ItemGitRef = firstArg()
            saved.add(arg)
            arg
        }
        return saved
    }

    @Test
    fun `已有 PR 行状态变化 - 扇出更新并按状态应用事件`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(state = "merged"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns
            listOf(row(UUID(0, 1), state = "open"), row(UUID(0, 2), state = "open"))
        val saved = captureRefs()

        service.syncAll()

        assertEquals(listOf("merged", "merged"), saved.map { it.state })
        assertEquals(listOf(UUID(0, 1), UUID(0, 2)), saved.map { it.itemObjectId })
        verify(exactly = 2) { rules.findByProjectObjectIdAndEventType(projectObjectId, VcsEvent.PR_MERGED.wire) }
    }

    @Test
    fun `已有 PR 行状态相同 - 不重复落行`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(state = "open"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns listOf(row(UUID(0, 1), state = "open"))

        service.syncAll()

        verify(exactly = 0) { gitRefs.save(any()) }
    }

    @Test
    fun `新 PR - head 分支挂多票各落一行_按 closed 应用事件`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(state = "closed"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "branch", "YPJ-7-feat") } returns
            listOf(
                row(UUID(0, 1), kind = "branch"),
                row(UUID(0, 2), kind = "branch"),
                row(UUID(0, 1), kind = "branch"),
            )
        every { items.findByObjectId(UUID(0, 1)) } returns item.copy(objectId = UUID(0, 1), assigneeObjectId = UUID(0, 5))
        every { items.findByObjectId(UUID(0, 2)) } returns item.copy(objectId = UUID(0, 2), assigneeObjectId = UUID(0, 5))
        val saved = captureRefs()

        service.syncAll()

        // 同票在 head 分支上多行 → distinctBy 去重,只落一条 PR 行
        assertEquals(listOf(UUID(0, 1), UUID(0, 2)), saved.map { it.itemObjectId })
        assertEquals(listOf("pr", "pr"), saved.map { it.kind })
        assertEquals("https://gh/pr/42", saved.first().url)
        verify(exactly = 2) { rules.findByProjectObjectIdAndEventType(projectObjectId, VcsEvent.PR_CLOSED_UNMERGED.wire) }
    }

    @Test
    fun `新 PR 无 branch 行 - 回退 head 内嵌键`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(state = "open"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "branch", "YPJ-7-feat") } returns emptyList()
        every { items.findByProjectObjectIdAndNumber(projectObjectId, 7) } returns item
        val saved = captureRefs()

        service.syncAll()

        assertEquals(UUID(0, 9), saved.single().itemObjectId)
        verify(exactly = 1) { rules.findByProjectObjectIdAndEventType(projectObjectId, VcsEvent.PR_OPENED.wire) }
    }

    @Test
    fun `head 解析不出 item - 不落行`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(headRef = "no-key-here"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { items.findByProjectObjectIdAndNumber(projectObjectId, 7) } returns null

        service.syncAll()

        verify(exactly = 0) { gitRefs.save(any()) }
    }

    @Test
    fun `PR 作者匹配成员且未指派 - 自动指派`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(author = "octocat"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { items.findByProjectObjectIdAndNumber(projectObjectId, 7) } returns item.copy(assigneeObjectId = null)
        every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "octocat") } returns
            Member(objectId = UUID(0, 77), workspaceObjectId = UUID(0, 1), username = "octocat", passwordHash = "x", displayName = "Octo")
        every { projectMembers.assertAssignable(projectObjectId, UUID(0, 77)) } returns Unit
        val savedItems = mutableListOf<Item>()
        every { items.save(any()) } answers {
            val arg: Item = firstArg()
            savedItems.add(arg)
            arg
        }
        captureRefs()

        service.syncAll()

        assertEquals(UUID(0, 77), savedItems.single().assigneeObjectId)
    }

    @Test
    fun `作者不在指派池 - 指派跳过但 PR 行照落`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(author = "outsider"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { items.findByProjectObjectIdAndNumber(projectObjectId, 7) } returns item.copy(assigneeObjectId = null)
        every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "outsider") } returns
            Member(objectId = UUID(0, 88), workspaceObjectId = UUID(0, 1), username = "outsider", passwordHash = "x", displayName = "Out")
        every { projectMembers.assertAssignable(projectObjectId, UUID(0, 88)) } throws BadRequestException("不在池")
        val saved = captureRefs()

        service.syncAll()

        verify(exactly = 0) { items.save(any()) }
        assertEquals(1, saved.size)
    }

    @Test
    fun `作者无对应成员或已指派 - 不查指派池`() {
        every { gateway.listPullRequests("octo/r", "tok") } returns listOf(pr(author = "ghost"))
        every { gitRefs.findByRepoAndKindAndRef("octo/r", "pr", "42") } returns emptyList()
        every { items.findByProjectObjectIdAndNumber(projectObjectId, 7) } returns item.copy(assigneeObjectId = UUID(0, 5))
        every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "ghost") } returns null
        captureRefs()

        service.syncAll()

        verify(exactly = 0) { items.save(any()) }
        verify(exactly = 0) { projectMembers.assertAssignable(any(), any()) }
    }

    @Test
    fun `挂载项目不存在 - 跳过该仓库`() {
        every { projects.findByObjectId(projectObjectId) } returns null

        service.syncAll()

        verify(exactly = 0) { gateway.listBranches(any(), any()) }
    }

    @Test
    fun `401 与未知异常 - 只 WARN 不抛`() {
        every { gateway.listBranches(any(), any()) } throws VcsApiException(401, "unauthorized")
        service.syncAll()

        every { gateway.listBranches(any(), any()) } throws IllegalStateException("boom")
        service.syncAll()
    }
}
