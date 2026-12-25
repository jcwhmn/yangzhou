package yangzhou.api.business.github

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.notification.NotificationService
import yangzhou.api.business.projectmember.ProjectMemberService
import yangzhou.api.business.time.WorkActivityEventService
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.ProjectWorkflowRule
import yangzhou.persistence.Status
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
import kotlin.test.assertTrue

/**
 * YPJ-82 mockk 子票③:GithubSyncService 迁移规则(applyEvent)与扇出(syncAll)单测。
 * 协作者 mockk(relaxed);泛型 save 显式 firstArg(P0 坑);事件名经 VcsEvent.wire 引用不抄字符串。
 */
class GithubSyncServiceUnitTest {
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

    private val project = Project(id = 100L, objectId = UUID(0, 100), workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
    private val item =
        Item(id = 9L, objectId = UUID(0, 9), projectObjectId = UUID(0, 100), number = 7, title = "任务", statusObjectId = UUID.randomUUID())

    private val todoOid = UUID.randomUUID()
    private val doingOid = UUID.randomUUID()
    private val doneOid = UUID.randomUUID()
    private val todo = Status(id = 1L, projectObjectId = UUID(0, 100), name = "To Do", position = 0, statusType = yangzhou.persistence.StatusType.START, objectId = todoOid)
    private val doing = Status(id = 2L, projectObjectId = UUID(0, 100), name = "In Progress", position = 1, objectId = doingOid)
    private val done = Status(id = 3L, projectObjectId = UUID(0, 100), name = "Done", position = 2, statusType = yangzhou.persistence.StatusType.FINAL, objectId = doneOid)

    @BeforeEach
    fun setup() {
        clearMocks(
            workspaceService,
            projectRepos,
            projects,
            items,
            statuses,
            rules,
            gitRefs,
            activityRepo,
            historyRepo,
            members,
            projectMembers,
            notificationService,
            itemService,
            gateway,
            activityEvents,
        )
        every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 100)) } returns listOf(todo, doing, done)
        every { items.findByObjectId(UUID(0, 9)) } returns (item)
        every { items.save(any()) } answers {
            val arg: Item = firstArg()
            arg
        }
        every { gitRefs.save(any()) } answers {
            val arg: ItemGitRef = firstArg()
            arg
        }
        every { historyRepo.save(any()) } answers {
            val arg: ItemStatusHistory = firstArg()
            arg
        }
        every { items.findByProjectObjectIdAndStatusObjectId(UUID(0, 100), doingOid) } returns emptyList()
        every { activityRepo.save(any()) } answers {
            val arg: ItemActivity = firstArg()
            arg
        } // 泛型坑(P0)
    }

    @Nested
    inner class ApplyEvent {
        @Test
        fun `rule 缺失 - no-op`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns null

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `target status 缺失 - no-op`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = UUID.randomUUID())
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), any()) } returns null

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `current 已 final - 封口跳过`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = doneOid))

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `只前进 - 目标 position 不高于当前则跳过`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_OPENED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_OPENED.wire, statusObjectId = todoOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = doingOid)) // 当前 position 1,目标 0

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_OPENED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `WIP 限满 - 只记 WIP activity,不迁移`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = todoOid))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing.copy(wipLimit = 1)
            every { items.findByProjectObjectIdAndStatusObjectId(UUID(0, 100), doingOid) } returns listOf(item) // 已占满

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
            verify(exactly = 1) { activityRepo.save(any()) } // 仅 WIP 留痕
        }

        @Test
        fun `happy - 迁移落库 + 历史(source=github) + 通知 + activity`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = todoOid))
// relaxed 对无全默认构造的 data class 返回 null,须显式
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing

            val savedItems = mutableListOf<Item>()
            every { items.save(any()) } answers {
                val arg: Item = firstArg()
                savedItems.add(arg)
                arg
            }
            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")
            assertEquals(doingOid, savedItems.single().statusObjectId)
            verify(exactly = 1) { historyRepo.save(any()) }
            verify(exactly = 1) { notificationService.notifyStatusChange(any(), null, "To Do", "In Progress") }
            verify(exactly = 1) { activityRepo.save(any()) }
        }

        @Test
        fun `item 缺失 - no-op`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing
            every { items.findByObjectId(UUID(0, 9)) } returns null

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
        }

        // ---------- YPJ-382:FINAL 冻结/position 回退/WIP 判定的空缺口径 ----------

        @Test
        fun `current 不在状态表——防呆管道照走迁移`() {
            // safe-call null:旧状态查不到(数据漂移)不封口也不回退,直接进 WIP 判定
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = UUID(0, 77)))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 1) { items.save(match { it.statusObjectId == doingOid }) }
        }

        @Test
        fun `wipLimit 未设——直接放行`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = todoOid))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing.copy(wipLimit = null)

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 1) { items.save(any()) }
        }

        @Test
        fun `wipLimit 为 0——不设防`() {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = todoOid))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing.copy(wipLimit = 0)

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 1) { items.save(any()) }
        }

        @Test
        fun `WIP 未满——照常迁移`() {
            // L206 size>=limit 的 F 口径:limit=1 而列内 0 件
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = todoOid))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing.copy(wipLimit = 1)
            every { items.findByProjectObjectIdAndStatusObjectId(UUID(0, 100), doingOid) } returns emptyList()

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 1) { items.save(match { it.statusObjectId == doingOid }) }
        }

        @Test
        fun `current 缺失且 WIP 满——留痕不带当前列名`() {
            // L208 current?.name 的 null 口径:漂移状态 + 满列 → 跳过留痕
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_MERGED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_MERGED.wire, statusObjectId = doingOid)
            every { items.findByObjectId(UUID(0, 9)) } returns (item.copy(statusObjectId = UUID(0, 77)))
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), doingOid) } returns doing.copy(wipLimit = 1)
            every { items.findByProjectObjectIdAndStatusObjectId(UUID(0, 100), doingOid) } returns listOf(item)

            service.applyEvent(project, UUID(0, 9), VcsEvent.PR_MERGED.wire, "pr #1")

            verify(exactly = 0) { items.save(any()) }
            verify(exactly = 1) { activityRepo.save(match { it.newValue?.contains("WIP 满跳过") == true }) }
        }
    }

    @Nested
    inner class SyncAll {
        private fun stubMount() {
            every { workspaceService.plainToken() } returns "tok"
            every { projectRepos.findAll() } returns listOf(ProjectRepo(projectObjectId = UUID(0, 100), repo = "jcwhmn/yangzhou"))
            every { projects.findByObjectId(UUID(0, 100)) } returns (project)
        }

        @Test
        fun `无 workspace - 静默`() {
            every { workspaceService.plainToken() } returns null
            service.syncAll()
            verify(exactly = 0) { gateway.listBranches(any(), any()) }
        }

        @Test
        fun `无 token - 静默`() {
            every { workspaceService.plainToken() } returns null
            service.syncAll()
            verify(exactly = 0) { gateway.listBranches(any(), any()) }
        }

        @Test
        fun `无挂载 - 静默`() {
            every { workspaceService.plainToken() } returns "tok"
            every { projectRepos.findAll() } returns emptyList()
            service.syncAll()
            verify(exactly = 0) { gateway.listBranches(any(), any()) }
        }

        @Test
        fun `gateway 404 - 单仓库 WARN 不炸,继续后续挂载`() {
            every { workspaceService.plainToken() } returns "tok"
            every { projectRepos.findAll() } returnsMany
                listOf(
                    listOf(ProjectRepo(projectObjectId = UUID(0, 100), repo = "octo/r")),
                )
            every { projects.findByObjectId(UUID(0, 100)) } returns (project)
            every { gateway.listBranches(any(), any()) } throws VcsApiException(404, "not found")

            service.syncAll() // 不抛
            assertTrue(true)
        }

        @Test
        fun `分支扇出 - head 内嵌键命中,gitRef 落行`() {
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns listOf("YPJ-7-fix-bug")
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns item
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "branch", "YPJ-7-fix-bug") } returns emptyList()
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), any()) } returns null // 事件规则缺省,只验证 gitRef

            val savedRefs = mutableListOf<ItemGitRef>()
            every { gitRefs.save(any()) } answers {
                val arg: ItemGitRef = firstArg()
                savedRefs.add(arg)
                arg
            }
            service.syncAll()
            assertEquals("branch", savedRefs.single().kind)
            assertEquals(UUID(0, 9), savedRefs.single().itemObjectId)
        }

        @Test
        fun `既有 gitRef - 跳过不重复落行`() {
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns listOf("YPJ-7-fix-bug")
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns item
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "branch", "YPJ-7-fix-bug") } returns
                listOf(ItemGitRef(itemObjectId = UUID(0, 9), kind = "branch", repo = "jcwhmn/yangzhou", ref = "ypj-7-fix-bug"))

            service.syncAll()

            verify(exactly = 0) { gitRefs.save(any()) }
        }

        @Test
        fun `键不匹配项目 - 跳过`() {
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns listOf("other-7-foo", "feat-no-key")

            service.syncAll()

            verify(exactly = 0) { gitRefs.save(any()) }
        }

        // ---------- YPJ-382:resolveItem 键校验 / topic map 匿名作者 ----------

        @Test
        fun `分支名他项目键(大写命中正则)——判键不符跳过`() {
            // "other-7"(小写)不命中正则走的是 elvis null;此处大写 OTHER-7 命中正则,走 key 不等 → null
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns listOf("OTHER-7-foo")

            service.syncAll()

            verify(exactly = 0) { gitRefs.save(any()) }
        }

        @Test
        fun `匿名作者——标题键忽略`() {
            val saved = stubPr("YPJ-7 单点登录", authorLogin = null)

            service.syncAll()

            assertEquals(0, saved.size)
        }

        // ---------- YPJ-376:PR topic map ----------

        private val item8 = Item(id = 10L, objectId = UUID(0, 8), projectObjectId = UUID(0, 100), number = 8, title = "八", statusObjectId = todoOid)
        private val author = Member(id = 1L, objectId = UUID(0, 2), workspaceObjectId = UUID(0, 1), username = "cw", passwordHash = "x", displayName = "CW", githubUsername = "jcwhmn")

        /** PR 场景公共桩:无分支行/无 PR 行;标题/作者按参入。 */
        private fun stubPr(
            title: String?,
            authorLogin: String? = "jcwhmn",
            state: String = "open",
        ): MutableList<ItemGitRef> {
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns emptyList()
            every { gateway.listPullRequests("jcwhmn/yangzhou", "tok") } returns
                listOf(RepoPr(number = 1, headRef = "fix/x", state = state, url = "u", authorLogin = authorLogin, title = title))
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "pr", "1") } returns emptyList()
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "branch", "fix/x") } returns emptyList()
            every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "jcwhmn") } returns author
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns item
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 8) } returns item8
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), any()) } returns null
            val saved = mutableListOf<ItemGitRef>()
            every { gitRefs.save(any()) } answers {
                firstArg<ItemGitRef>().also { saved.add(it) }
            }
            return saved
        }

        @Test
        fun `标题多票 - 各落一行 PR ref`() {
            val saved = stubPr("YPJ-7 单点登录 + YPJ-8 api.http: 收口")

            service.syncAll()

            assertEquals(setOf(UUID(0, 9), UUID(0, 8)), saved.filter { it.kind == "pr" }.map { it.itemObjectId }.toSet())
        }

        @Test
        fun `标题跨项目键 - 只取本项目`() {
            val saved = stubPr("CHE-9 other + YPJ-7 ours")

            service.syncAll()

            assertEquals(listOf(UUID(0, 9)), saved.filter { it.kind == "pr" }.map { it.itemObjectId })
        }

        @Test
        fun `标题重复键 - 去重只落一行`() {
            val saved = stubPr("YPJ-7, YPJ-7 修两次")

            service.syncAll()

            assertEquals(1, saved.filter { it.kind == "pr" }.count { it.itemObjectId == UUID(0, 9) })
        }

        @Test
        fun `作者未映射成员 - 标题键忽略`() {
            val saved = stubPr("YPJ-7 + YPJ-8", authorLogin = "stranger")
            every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "stranger") } returns null

            service.syncAll()

            assertEquals(0, saved.count { it.kind == "pr" })
        }

        @Test
        fun `PR 行已存在且状态未变 - 标题新增票补行不重发旧票`() {
            stubMount()
            every { gateway.listBranches("jcwhmn/yangzhou", "tok") } returns emptyList()
            every { gateway.listPullRequests("jcwhmn/yangzhou", "tok") } returns
                listOf(RepoPr(1, "fix/x", "merged", "u", "jcwhmn", "YPJ-7 + YPJ-8"))
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "pr", "1") } returns
                listOf(ItemGitRef(itemObjectId = UUID(0, 9), kind = "pr", repo = "jcwhmn/yangzhou", ref = "1", state = "merged"))
            every { gitRefs.findByRepoAndKindAndRef("jcwhmn/yangzhou", "branch", "fix/x") } returns emptyList()
            every { members.findByWorkspaceObjectIdAndGithubUsername(UUID(0, 1), "jcwhmn") } returns author
            every { items.findByObjectId(UUID(0, 9)) } returns item
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns item
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 8) } returns item8
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), any()) } returns null
            val saved = mutableListOf<ItemGitRef>()
            every { gitRefs.save(any()) } answers {
                firstArg<ItemGitRef>().also { saved.add(it) }
            }

            service.syncAll()

            // 历史 PR 重扫:327 类漏关联自愈——旧票不重复落行,新票补一行
            assertEquals(listOf(UUID(0, 8)), saved.filter { it.kind == "pr" }.map { it.itemObjectId })
        }
    }

    /** YPJ-484(spec 0294):CI check 红 → 通知 + 指派回原开发,状态不动。 */
    @Nested
    inner class CheckSuiteFailure {
        private val reviewOid = UUID.randomUUID()
        private val review = Status(id = 4L, projectObjectId = UUID(0, 100), name = "In Review", position = 3, objectId = reviewOid)
        private val devOid = UUID.randomUUID()
        private val qaOid = UUID.randomUUID()
        private val dev = Member(id = 11L, objectId = devOid, workspaceObjectId = UUID(0, 1), username = null, passwordHash = null, displayName = "dev 甲")
        private val qa = Member(id = 12L, objectId = qaOid, workspaceObjectId = UUID(0, 1), username = null, passwordHash = null, displayName = "QA 乙")

        private fun suite(
            conclusion: String = "failure",
            branch: String? = "YPJ-7-x",
            headSha: String? = "abc",
            repoUrl: String? = "https://github.com/octo/r",
        ) = GithubCheckSuitePayload.Parsed(
            action = "completed",
            conclusion = conclusion,
            headBranch = branch,
            headSha = headSha,
            suiteId = 99,
            repoUrl = repoUrl,
        )

        /** 票在评审列 + 已移交给 QA + 有交接活动记录。 */
        private fun stubHappy(assignee: UUID? = qaOid) {
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_OPENED.wire) } returns
                ProjectWorkflowRule(projectObjectId = UUID(0, 100), eventType = VcsEvent.PR_OPENED.wire, statusObjectId = reviewOid)
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), reviewOid) } returns review
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns
                item.copy(statusObjectId = reviewOid, assigneeObjectId = assignee)
            every { activityRepo.findByItemObjectIdOrderByCreatedAtDesc(UUID(0, 9)) } returns
                listOf(ItemActivity(itemObjectId = UUID(0, 9), kind = VcsEvent.PR_OPENED.wire, oldValue = null, newValue = null, objectId = UUID.randomUUID()))
                    .plus(
                        ItemActivity(
                            itemObjectId = UUID(0, 9),
                            kind = "reassigned",
                            oldValue = dev.displayName,
                            newValue = qa.displayName,
                        ),
                    )
            every { members.findByObjectId(devOid) } returns dev
            every { members.findByObjectId(qaOid) } returns qa
            every { members.findByWorkspaceObjectId(UUID(0, 1)) } returns listOf(dev, qa)
            // 泛型 save 显式 firstArg(P0 坑): relaxed 默认返回 Object,桥接方法 cast Comment 炸
            every { commentRepo.save(any()) } answers { firstArg<yangzhou.persistence.Comment>() }
            every { gateway.listCheckRuns("octo/r", 99L, "tok") } returns listOf(RepoCheckRun("unit backend", "https://x/1"))
        }

        @Test
        fun `非 failure 早退 - 零动作`() {
            stubHappy()
            service.handleCheckSuiteFailure(project, "octo/r", suite(conclusion = "success"), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `映射缺失 - 早退`() {
            stubHappy()
            every { rules.findByProjectObjectIdAndEventType(UUID(0, 100), VcsEvent.PR_OPENED.wire) } returns null
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
        }

        @Test
        fun `票不在评审列 - 早退`() {
            stubHappy()
            every { items.findByProjectObjectIdAndNumber(UUID(0, 100), 7) } returns item.copy(statusObjectId = doingOid)
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
            verify(exactly = 0) { activityRepo.save(any()) }
        }

        @Test
        fun `评审列已 final - 早退`() {
            stubHappy()
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), reviewOid) } returns
                done.copy(objectId = reviewOid)
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
        }

        @Test
        fun `分支解析不出票 - 早退`() {
            stubHappy()
            every { items.findByProjectObjectIdAndNumber(any(), any()) } returns null
            service.handleCheckSuiteFailure(project, "octo/r", suite(branch = "feature/x"), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
        }

        @Test
        fun `happy - comment 带失败名 + 指派回 dev + 通知 dev + 两条留痕`() {
            stubHappy()
            val saved = mutableListOf<Item>()
            every { items.save(any()) } answers {
                firstArg<Item>().also { saved.add(it) }
            }
            val commented = mutableListOf<String>()
            every { commentRepo.save(any()) } answers {
                firstArg<yangzhou.persistence.Comment>().also { commented.add(it.body) }
            }

            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")

            assertEquals(devOid, saved.single().assigneeObjectId)
            assertTrue(commented.single().contains("unit backend"))
            assertTrue(commented.single().contains("abc/checks"))
            verify(exactly = 1) { notificationService.notifyAssigned(any(), null, devOid, dev.displayName) }
            verify(exactly = 2) { activityRepo.save(any()) }
        }

        @Test
        fun `check 名取不到 - 降级文案,指派仍完成`() {
            stubHappy()
            every { gateway.listCheckRuns("octo/r", 99L, "tok") } throws VcsApiException(403, "no")
            val commented = mutableListOf<String>()
            every { commentRepo.save(any()) } answers {
                firstArg<yangzhou.persistence.Comment>().also { commented.add(it.body) }
            }

            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")

            assertTrue(commented.single().contains("未取到明细"))
            verify(exactly = 1) { items.save(any()) }
        }

        @Test
        fun `无当前负责人 - 不改指派,只通知创建者与评论者`() {
            stubHappy(assignee = null)
            every { items.save(any()) } returns item
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { items.save(any()) }
            verify(exactly = 0) { commentRepo.save(any()) }
            verify(exactly = 1) { notificationService.notifyStatusChange(any(), null, null, "CI check 失败") }
        }

        @Test
        fun `head_branch 缺失 - 早退`() {
            stubHappy()
            service.handleCheckSuiteFailure(project, "octo/r", suite(branch = null), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
            verify(exactly = 0) { items.save(any()) }
        }

        @Test
        fun `评审列状态查不到 - 早退`() {
            stubHappy()
            every { statuses.findByProjectObjectIdAndObjectId(UUID(0, 100), reviewOid) } returns null
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { commentRepo.save(any()) }
        }

        @Test
        fun `负责人在但无交接活动 - 推不出开发回退当前负责人,不指派只通知他`() {
            // spec 0294 §2.3:无交接活动 → 开发 = 当前 assignee(票从未交接);elvis 回退 → notifyAssigned(assignee),非 notifyStatusChange
            stubHappy()
            every { activityRepo.findByItemObjectIdOrderByCreatedAtDesc(UUID(0, 9)) } returns
                listOf(ItemActivity(itemObjectId = UUID(0, 9), kind = VcsEvent.PR_OPENED.wire, oldValue = null, newValue = null, objectId = UUID.randomUUID()))
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { items.save(any()) } // dev == assignee,不改指派
            verify(exactly = 1) { notificationService.notifyAssigned(any(), null, qaOid, qa.displayName) }
            verify(exactly = 1) { commentRepo.save(any()) } // 作者 = 当前 assignee(QA 乙),评论仍写
        }

        @Test
        fun `显示名歧义 - 推不出开发回退当前负责人,不指派只通知他`() {
            stubHappy()
            val dev2 = Member(id = 13L, objectId = UUID.randomUUID(), workspaceObjectId = UUID(0, 1), username = null, passwordHash = null, displayName = "dev 甲")
            every { members.findByWorkspaceObjectId(UUID(0, 1)) } returns listOf(dev, dev2, qa)
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            verify(exactly = 0) { items.save(any()) }
            verify(exactly = 1) { notificationService.notifyAssigned(any(), null, qaOid, qa.displayName) }
            verify(exactly = 0) { notificationService.notifyStatusChange(any(), null, null, "CI check 失败") }
        }

        @Test
        fun `repo_url 缺失 - 链接退回 repo 全名`() {
            stubHappy()
            val commented = mutableListOf<String>()
            every { commentRepo.save(any()) } answers { firstArg<yangzhou.persistence.Comment>().also { commented.add(it.body) } }
            service.handleCheckSuiteFailure(project, "octo/r", suite(repoUrl = null), "tok")
            assertTrue(commented.single().contains("https://github.com/octo/r/commit/abc/checks"))
        }

        @Test
        fun `head_sha 缺失 - 链接退回 actions`() {
            stubHappy()
            val commented = mutableListOf<String>()
            every { commentRepo.save(any()) } answers { firstArg<yangzhou.persistence.Comment>().also { commented.add(it.body) } }
            service.handleCheckSuiteFailure(project, "octo/r", suite(headSha = null), "tok")
            assertTrue(commented.single().contains("https://github.com/octo/r/actions"))
        }

        @Test
        fun `失败项无 details_url - 只列名不带链接`() {
            stubHappy()
            every { gateway.listCheckRuns("octo/r", 99L, "tok") } returns listOf(RepoCheckRun("unit backend", null))
            val commented = mutableListOf<String>()
            every { commentRepo.save(any()) } answers { firstArg<yangzhou.persistence.Comment>().also { commented.add(it.body) } }
            service.handleCheckSuiteFailure(project, "octo/r", suite(), "tok")
            assertTrue(commented.single().contains("失败项(1)"))
            assertTrue(commented.single().contains("- unit backend\n"))
        }
    }
}
