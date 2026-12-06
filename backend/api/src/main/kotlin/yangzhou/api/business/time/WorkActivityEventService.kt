package yangzhou.api.business.time

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.github.RepoCommit
import yangzhou.api.business.github.RepoPr
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.WorkActivityEventRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * YPJ-270(spec 0253,259a):可观测活动事件出口。
 * commit / PR 状态由采集钩子写入;幂等键全局唯一,重复观测零新增。
 * 状态迁移不在此复制——item_status_history 即该源出口(271 合并两流读取)。
 * 全部 best-effort:采集失败 warn,绝不阻塞同步/读接口/状态迁移。
 */
@Service
class WorkActivityEventService(
    private val events: WorkActivityEventRepository,
    private val gitRefs: ItemGitRefRepository,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(WorkActivityEventService::class.java)

    companion object {
        private const val KIND_COMMIT = "commit"
        private const val KIND_PR_OPENED = "pr_opened"
        private const val KIND_PR_MERGED = "pr_merged"
        private const val KIND_PR_CLOSED = "pr_closed"
        private const val KIND_BRANCH = "branch"
        private const val ACTOR_MAX = 100
        private const val MESSAGE_MAX = 200
    }

    /** push webhook:ref 唯一键 (repo,kind,ref) → 至多一个 item;无关联分支静默跳过。 */
    fun recordPushedCommits(
        repo: String,
        ref: String,
        commits: List<RepoCommit>,
    ) {
        for (row in gitRefs.findByRepoAndKindAndRef(repo, KIND_BRANCH, ref)) {
            recordCommits(row.itemObjectId, repo, ref, commits, source = "webhook")
        }
    }

    /** commit 事件(source 由调用点定:webhook / read / finalize);坏时间戳跳过。 */
    fun recordCommits(
        itemObjectId: UUID,
        repo: String,
        ref: String,
        commits: List<RepoCommit>,
        source: String,
    ) {
        for (commit in commits) {
            val occurredAt = parseInstant(commit.date) ?: continue
            record(
                kind = KIND_COMMIT,
                itemObjectId = itemObjectId,
                occurredAt = occurredAt,
                source = source,
                actorLogin = commit.author,
                dedupeKey = "commit:$repo:${commit.sha}:$itemObjectId",
                payload =
                json(
                    mapOf(
                        "sha" to commit.sha,
                        "ref" to ref,
                        "message" to commit.message.take(MESSAGE_MAX),
                        "url" to commit.url,
                    ),
                ),
            )
        }
    }

    /** PR state 观测(open/merged/closed);occurredAt = 观测时刻(spec 0253 §二.2 已知限)。 */
    fun recordPr(
        itemObjectId: UUID,
        repo: String,
        pr: RepoPr,
        source: String,
    ) {
        val kind =
            when (pr.state) {
                "open" -> KIND_PR_OPENED
                "merged" -> KIND_PR_MERGED
                else -> KIND_PR_CLOSED
            }
        record(
            kind = kind,
            itemObjectId = itemObjectId,
            occurredAt = clock.instant(),
            source = source,
            actorLogin = pr.authorLogin,
            dedupeKey = "pr:$repo:#${pr.number}:${pr.state}:$itemObjectId",
            payload =
            json(
                mapOf(
                    "number" to pr.number,
                    "state" to pr.state,
                    "headRef" to pr.headRef,
                    "url" to pr.url,
                    "title" to pr.title,
                ),
            ),
        )
    }

    private fun record(
        kind: String,
        itemObjectId: UUID,
        occurredAt: Instant,
        source: String,
        actorLogin: String?,
        dedupeKey: String,
        payload: String?,
    ): Boolean = runCatching {
        if (events.findByDedupeKey(dedupeKey) != null) {
            false
        } else {
            events.save(
                WorkActivityEvent(
                    itemObjectId = itemObjectId,
                    kind = kind,
                    source = source,
                    occurredAt = occurredAt,
                    actorLogin = actorLogin?.take(ACTOR_MAX),
                    dedupeKey = dedupeKey,
                    payload = payload,
                    createdAt = clock.instant(),
                ),
            )
            true
        }
    }.getOrElse { e ->
        // 唯一键并发冲突/DB 异常:记录失败不阻塞业务,事件缺口由下次观测补
        log.warn("工作活动事件记录失败(忽略):kind={} item={} cause={}", kind, itemObjectId, e.message)
        false
    }

    private fun parseInstant(text: String?): Instant? = text?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private fun json(value: Map<String, Any?>): String = objectMapper.writeValueAsString(value)
}
