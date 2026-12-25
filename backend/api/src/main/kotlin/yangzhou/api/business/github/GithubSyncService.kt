package yangzhou.api.business.github

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import yangzhou.persistence.Comment
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.ProjectWorkflowRuleRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Instant
import java.util.UUID

/**
 * V6-S2 轮询同步:GitHub 分支/PR → item_git_ref 关联 + 按项目映射自动移列。
 * 幂等锚点 = item_git_ref 的每票 uk(item,repo,kind,ref)(YPJ-39 多对多);防呆:只前进/final 封口/WIP 超限跳过留痕。
 */
@Service
class GithubSyncService(
    private val workspaceService: yangzhou.api.business.workspace.WorkspaceService,
    private val projectRepos: ProjectRepoRepository,
    private val projects: ProjectRepository,
    private val items: ItemRepository,
    private val statuses: StatusRepository,
    private val rules: ProjectWorkflowRuleRepository,
    private val gitRefs: ItemGitRefRepository,
    private val commentRepo: yangzhou.persistence.repository.CommentRepository,
    private val activityRepo: ItemActivityRepository,
    private val historyRepo: yangzhou.persistence.repository.ItemStatusHistoryRepository,
    private val members: yangzhou.persistence.repository.MemberRepository,
    private val projectMembers: yangzhou.api.business.projectmember.ProjectMemberService,
    private val notificationService: yangzhou.api.business.notification.NotificationService,
    private val itemService: yangzhou.api.business.item.ItemService, // YPJ-553:转 ACTIVE 联动祖先(单一实现在 ItemService)
    private val participantService: yangzhou.api.business.participant.ParticipantService, // spec 0424
    private val gateway: VcsGateway,
    private val activityEvents: yangzhou.api.business.time.WorkActivityEventService,
) {
    companion object {
        private val log = LoggerFactory.getLogger(GithubSyncService::class.java)

        /** 分支/PR head 内嵌 item 键(Jira 同款):`KEY-123-slug`;手工分支 `cwjiang/KEY-123-x` 同样命中。 */
        private val ITEM_KEY = Regex("([A-Z][A-Z0-9]+)-(\\d+)")
        private const val KIND_BRANCH = "branch"
        private const val KIND_PR = "pr"
        private const val ACT_GITHUB = "github_status_changed"

        /** YPJ-484(spec 0294):CI 红自动留痕(不进原开发推导的交接集合)。 */
        private const val ACT_CI_FAILED = "ci_failed"

        /** spec 0294 §2.3:交接类活动(给谁 = newValue,上家 = oldValue)。 */
        private val ASSIGN_KINDS = setOf("assigned", "reassigned", "claimed")

        /** YPJ-376:一个 PR 标题最多采信多少票，防标题刷屏。 */
        private const val MAX_TITLE_ITEMS = 10
    }

    /** 每轮同步:无 PAT / 无挂载仓库静默跳过;单仓库失败只 WARN,不炸下一轮。 */
    fun syncAll() {
        val token = workspaceService.plainToken() ?: return
        val mounts = projectRepos.findAll().toList()
        if (mounts.isEmpty()) return
        for (mount in mounts) {
            val project = projects.findByObjectId(mount.projectObjectId) ?: continue
            try {
                syncRepo(project, mount.repo, token)
            } catch (e: VcsApiException) {
                if (e.status == 401) {
                    log.warn("GitHub 认证失败(401),请检查 workspace PAT:{}", mount.repo)
                } else {
                    log.warn("GitHub API 失败({}):{}", e.status, mount.repo)
                }
            } catch (e: Exception) {
                log.warn("GitHub 同步失败,下轮重试:{}", mount.repo, e)
            }
        }
    }

    internal fun syncRepo(
        project: Project,
        repo: String,
        token: String,
        source: String = "sync",
    ) {
        for (name in gateway.listBranches(repo, token)) {
            val item = headItem(project, name) ?: continue
            if (gitRefs.findByRepoAndKindAndRef(repo, KIND_BRANCH, name).isNotEmpty()) continue
            gitRefs.save(ItemGitRef(itemObjectId = item.objectId!!, kind = KIND_BRANCH, repo = repo, ref = name))
            applyEvent(project, item.objectId!!, VcsEvent.BRANCH_CREATED.wire, "branch $name")
        }

        for (pr in gateway.listPullRequests(repo, token)) {
            val prRef = pr.number.toString()
            val existingRows = gitRefs.findByRepoAndKindAndRef(repo, KIND_PR, prRef)
            // YPJ-39:既有 PR 行按票扇出状态(行内 itemObjectId 直用,不经 item 解析)
            for (row in existingRows) {
                if (row.state == pr.state) continue
                gitRefs.save(row.copy(state = pr.state, updatedAt = Instant.now()))
                activityEvents.recordPr(row.itemObjectId, repo, pr, source)
                applyEvent(project, row.itemObjectId, eventForState(pr.state), "pr #${pr.number} ${pr.url.orEmpty()}")
            }
            // YPJ-376 topic map:新目标 = 分支行 ∪ 标题票号 ∪ 分支名内嵌键(后者仅在两处都未入册时回退)。
            // 不能用「PR 行非空即短路」——那样标题新增的票（乃至 #342 漏掉的 327）永远补不上。
            val branchRows = gitRefs.findByRepoAndKindAndRef(repo, KIND_BRANCH, pr.headRef)
            val fallback = if (existingRows.isEmpty() && branchRows.isEmpty()) listOfNotNull(headItem(project, pr.headRef)) else emptyList()
            val existingIds = existingRows.map { it.itemObjectId }.toSet()
            val newTargets =
                (
                    branchRows.mapNotNull { items.findByObjectId(it.itemObjectId) } +
                        titleItems(project, pr) +
                        fallback
                    ).distinctBy { it.objectId }
                    .filter { it.objectId !in existingIds }

            for (item in newTargets) {
                gitRefs.save(
                    ItemGitRef(
                        itemObjectId = item.objectId!!,
                        kind = KIND_PR,
                        repo = repo,
                        ref = prRef,
                        url = pr.url,
                        state = pr.state,
                    ),
                )
                autoAssign(project, item, pr)
                activityEvents.recordPr(item.objectId!!, repo, pr, source)
                applyEvent(project, item.objectId!!, eventForState(pr.state), "pr #${pr.number} ${pr.url.orEmpty()}")
            }
        }
    }

    /** YPJ-270(spec 0253):push 载荷 commits 归属到该 ref 的 item(webhook 后台任务,失败只 warn)。 */
    fun recordPushedCommits(
        repo: String,
        ref: String,
        commits: List<RepoCommit>,
    ) = activityEvents.recordPushedCommits(repo, ref, commits)

    /**
     * YPJ-376:PR 标题里的票号(KEY-N,同分支名正则)。标题外界可控,仅当作者映射到本 workspace
     * 成员时采信;跨项目键/重复键忽略,最多 MAX_TITLE_ITEMS 票(防标题刷屏)。
     */
    private fun titleItems(
        project: Project,
        pr: RepoPr,
    ): List<Item> {
        val title = pr.title ?: return emptyList()
        val keys =
            ITEM_KEY
                .findAll(title)
                .filter { it.groupValues[1] == project.key }
                .map { it.groupValues[2].toInt() }
                .distinct()
                .take(MAX_TITLE_ITEMS)
                .toList()
        if (keys.isEmpty()) return emptyList()
        val login = pr.authorLogin
        if (login == null || members.findByWorkspaceObjectIdAndGithubUsername(project.workspaceObjectId, login) == null) {
            log.warn("PR #{} 标题含票号 {} 但作者 {} 未映射成员,忽略 topic map", pr.number, keys, login ?: "(匿名)")
            return emptyList()
        }
        return keys
            .mapNotNull { items.findByProjectObjectIdAndNumber(project.objectId!!, it) }
            .distinctBy { it.objectId }
    }

    /** V10-S5:PR author → github_username 映射成员 → 池内自动 assign(未配置池/找不到则留痕跳过)。 */
    private fun autoAssign(
        project: Project,
        item: Item,
        pr: RepoPr,
    ) {
        if (item.assigneeObjectId != null || pr.authorLogin == null) return
        val wsId = projects.findByObjectId(project.objectId)?.workspaceObjectId ?: return
        val authorMember = members.findByWorkspaceObjectIdAndGithubUsername(wsId, pr.authorLogin) ?: return
        val authorId = authorMember.objectId ?: return
        runCatching { projectMembers.assertAssignable(project.objectId!!, authorId) }
            .onFailure { log.warn("PR 自动指派跳过(作者不在指派池?),事件照常应用", it) }
            .onSuccess { items.save(item.copy(assigneeObjectId = authorId)) }
    }

    /** head/分支名内嵌 item 键解析(YPJ-39 自 PR 循环抽出复用):跨项目/解析不出返回 null。 */
    private fun headItem(
        project: Project,
        name: String,
    ): Item? {
        val m = ITEM_KEY.find(name) ?: return null
        if (m.groupValues[1] != project.key) return null
        return items.findByProjectObjectIdAndNumber(project.objectId!!, m.groupValues[2].toInt())
    }

    private fun eventForState(state: String) = when (state) {
        "open" -> VcsEvent.PR_OPENED.wire
        "merged" -> VcsEvent.PR_MERGED.wire
        else -> VcsEvent.PR_CLOSED_UNMERGED.wire
    }

    /** spec 0247:自动完成时的阻塞子树提示(空串 = 无);与 ItemService 同一纯函数口径。 */
    private fun openChildrenHint(
        projectObjectId: UUID,
        projectKey: String,
        itemObjectId: UUID,
    ): String {
        val rows = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
        val finalIds =
            statuses.findByProjectObjectIdOrderByPosition(projectObjectId)
                .filter { it.statusType == yangzhou.persistence.StatusType.FINAL }
                .mapNotNull { it.objectId }
                .toSet()
        val blocked = yangzhou.api.business.item.blockingChildren(rows, { it in finalIds }, itemObjectId)
        if (blocked.isEmpty()) return ""
        return "〔${blocked.size} 项未完成子条目仍开放:" + blocked.joinToString("、") { "$projectKey-${it.item.number}" } + "〕"
    }

    /** 防呆:未配映射忽略;当前 final 封口;只按 position 前进;WIP 超限跳过并留痕。S3 建分支后也走此管道。 */
    fun applyEvent(
        project: Project,
        itemObjectId: UUID,
        event: String,
        detail: String,
    ) {
        val projectObjectId = project.objectId ?: return
        val rule = rules.findByProjectObjectIdAndEventType(projectObjectId, event) ?: return
        val target = statuses.findByProjectObjectIdAndObjectId(projectObjectId, rule.statusObjectId) ?: return
        val item = items.findByObjectId(itemObjectId) ?: return
        val current =
            statuses
                .findByProjectObjectIdOrderByPosition(projectObjectId)
                .firstOrNull { it.objectId == item.statusObjectId }
        if (current?.statusType == yangzhou.persistence.StatusType.FINAL) return
        if (current != null && target.position <= current.position) return
        val limit = target.wipLimit
        if (limit != null &&
            limit > 0 &&
            items.findByProjectObjectIdAndStatusObjectId(projectObjectId, target.objectId).size >= limit
        ) {
            logActivity(itemObjectId, current?.name, "WIP 满跳过:${target.name}($event $detail)")
            return
        }
        // YPJ-274(spec 0167):自动化入口转终态不带理由 → done
        val closeReason = if (target.statusType == yangzhou.persistence.StatusType.FINAL) "done" else null
        // spec 0307(YPJ-524):父票(有未完成子条目)不自动转终态——与手动路径 409 同一不变量,留痕跳过
        val openHint = if (closeReason != null) openChildrenHint(projectObjectId, project.key, itemObjectId) else ""
        if (openHint.isNotEmpty()) {
            logActivity(itemObjectId, current?.name, "跳过自动完成($event $detail)$openHint")
            return
        }
        val saved = items.save(item.copy(statusObjectId = target.objectId, closeReason = closeReason, closeNote = null))
        participantService.materializeOnStatusChange(itemObjectId, projectObjectId, saved.assigneeObjectId, current?.objectId, target, null)
        logActivity(itemObjectId, current?.name, "${target.name}($event $detail)")
        historyRepo.save(
            ItemStatusHistory(
                itemObjectId = itemObjectId,
                fromStatusObjectId = current?.objectId,
                toStatusObjectId = target.objectId!!,
                source = "github",
            ),
        )
        notificationService.notifyStatusChange(saved, null, current?.name, target.name)
        // YPJ-553(spec 0320):webhook 自动转 ACTIVE 同样联动祖先(与 update() 同口径;否则 branch_created 自动开工漏联动)
        if (target.statusType == yangzhou.persistence.StatusType.ACTIVE) {
            itemService.propagateActiveToAncestors(saved, projectObjectId, actorId = null)
        }
    }

    /**
     * YPJ-484(spec 0294):`check_suite` 失败 → 票面 comment + 指派回原开发 + 站内通知。
     * 守卫 = 本项目「评审中」列(pr_opened 映射目标),不硬编码名字;状态不动(回退语义归 YPJ-485)。
     */
    fun handleCheckSuiteFailure(
        project: Project,
        repo: String,
        suite: GithubCheckSuitePayload.Parsed,
        token: String,
    ) {
        if (!suite.isFailureCompleted) return // 双保险:调用方(controller)已判,service 不依赖
        val projectObjectId = project.objectId ?: return
        val item = suite.headBranch?.let { headItem(project, it) } ?: return
        val reviewStatusId =
            rules.findByProjectObjectIdAndEventType(projectObjectId, VcsEvent.PR_OPENED.wire)?.statusObjectId ?: return
        if (item.statusObjectId != reviewStatusId) return
        val reviewStatus = statuses.findByProjectObjectIdAndObjectId(projectObjectId, reviewStatusId) ?: return
        if (reviewStatus.statusType == yangzhou.persistence.StatusType.FINAL) return

        val failed =
            runCatching { gateway.listCheckRuns(repo, suite.suiteId, token) }
                .onFailure { log.warn("check-runs 取名失败,降级 suite 级文案:{}", repo, it) }
                .getOrDefault(emptyList())
        val assignee = item.assigneeObjectId?.let { members.findByObjectId(it) }
        val dev = assignee?.let { handoverDev(project, item, it) } ?: assignee
        val itemObjectId = item.objectId!!

        // 作者:webhook 无登录主体(spec 0294 §2.4)→ 票面当前负责人(建 PR 的 QA),否则原开发
        (assignee ?: dev)?.let { author ->
            commentRepo.save(
                Comment(
                    itemObjectId = itemObjectId,
                    authorMemberObjectId = author.objectId!!,
                    body = failureComment(suite, failed, repo),
                ),
            )
        }
        if (dev != null && dev.objectId != item.assigneeObjectId) {
            items.save(item.copy(assigneeObjectId = dev.objectId))
            logActivity(itemObjectId, assignee?.displayName, "指派回 ${dev.displayName}", ACT_CI_FAILED)
        }
        val names = failed.joinToString("、") { it.name }.ifBlank { "见详情" }
        logActivity(itemObjectId, null, "CI 失败(${suite.conclusion}):$names", ACT_CI_FAILED)
        if (dev != null) {
            notificationService.notifyAssigned(item, null, dev.objectId!!, dev.displayName)
        } else {
            // 推不出原开发(spec 0294 §5 #3):只通知,不改指派
            notificationService.notifyStatusChange(item, null, null, "CI check 失败")
        }
    }

    /** spec 0294 §2.3:最近一次「当前负责人获得该票」的交接,其 oldValue 即原开发;显示名歧义/无记录 → null。 */
    private fun handoverDev(
        project: Project,
        item: Item,
        current: yangzhou.persistence.Member,
    ): yangzhou.persistence.Member? {
        val prevName =
            activityRepo
                .findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!)
                .firstOrNull { it.kind in ASSIGN_KINDS && it.newValue == current.displayName }
                ?.oldValue ?: return null
        val hits = members.findByWorkspaceObjectId(project.workspaceObjectId).filter { it.displayName == prevName }
        return hits.singleOrNull()
    }

    private fun failureComment(
        suite: GithubCheckSuitePayload.Parsed,
        failed: List<RepoCheckRun>,
        repo: String,
    ): String {
        val base = suite.repoUrl ?: "https://github.com/$repo"
        val link = suite.headSha?.let { "$base/commit/$it/checks" } ?: "$base/actions"
        return buildString {
            append("[自动化 · spec 0294]CI check 失败")
            suite.suiteId?.let { append("(suite $it)") }
            append("\n")
            if (failed.isEmpty()) {
                append("失败项:未取到明细(缺权限/PAT),请打开详情自查\n")
            } else {
                append("失败项(${failed.size}):\n")
                failed.forEach { f ->
                    append("- ${f.name.ifBlank { "(未命名)" }}")
                    f.detailsUrl?.let { append(" $it") }
                    append("\n")
                }
            }
            append("详情:$link\n")
            append("处理:修复后往同分支推;票停留 In Review(状态回退见 YPJ-485)")
        }
    }

    private fun logActivity(
        itemObjectId: UUID,
        oldValue: String?,
        newValue: String?,
        kind: String = ACT_GITHUB,
    ) {
        activityRepo.save(ItemActivity(itemObjectId = itemObjectId, kind = kind, oldValue = oldValue, newValue = newValue))
    }
}
