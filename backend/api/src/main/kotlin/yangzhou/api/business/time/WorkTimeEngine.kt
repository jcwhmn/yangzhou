package yangzhou.api.business.time

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.item.workdayBounds
import yangzhou.api.business.workday.WorkdayCalculator
import yangzhou.persistence.StatusType
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import yangzhou.persistence.repository.TimeEntryRepository
import yangzhou.persistence.repository.WorkActivityEventRepository
import yangzhou.persistence.repository.WorkTimeDismissalRepository
import java.time.Clock
import java.time.Duration
import java.util.UUID

/**
 * spec 0254 v2(YPJ-271):工时段落账引擎——分支区间为主,与手工计时并集,补时只进总数。
 * 幂等靠「未冻结 auto 行按 item 全删重建」;手工行零触碰。纯算术全在 [WorkIntervalMath]。
 */
@Service
class WorkTimeEngine(
    private val projects: ProjectRepository,
    private val items: ItemRepository,
    private val gitRefs: ItemGitRefRepository,
    private val timeEntries: TimeEntryRepository,
    private val activityEvents: WorkActivityEventRepository,
    private val dismissals: WorkTimeDismissalRepository,
    private val histories: ItemStatusHistoryRepository,
    private val statuses: StatusRepository,
    private val members: MemberRepository,
    private val clock: Clock,
    @Value("\${yangzhou.worktime.branch-lead-minutes:120}") private val leadMinutes: Long,
    @Value("\${yangzhou.worktime.idle-tail-minutes:120}") private val idleMinutes: Long,
    // spec 0257(YPJ-398):逐 commit 切段每段封顶分钟;0 = 关,回落单段粗算
    @Value("\${yangzhou.worktime.commit-segment-cap-minutes:120}") private val segmentCapMinutes: Long,
) {
    private val log = LoggerFactory.getLogger(WorkTimeEngine::class.java)

    /** 定时重算入口:候选 = 有分支 ref 的 item(手工计时无 auto 行,无需扫)。 */
    fun reconcileAll() {
        val candidates = gitRefs.findItemObjectIdsWithBranch()
        var done = 0
        for (itemObjectId in candidates) {
            runCatching { reconcileItem(itemObjectId) }
                .onSuccess { done++ }
                .onFailure { log.warn("工时重算失败(不阻塞其它 item) item={} cause={}", itemObjectId, it.message) }
        }
        if (candidates.isNotEmpty()) log.info("工时重算:候选 {} 项,成功 {}", candidates.size, done)
    }

    /**
     * 单 item 重算。起点首次算出即冻结(`item_git_ref.work_started_at`),重算不再漂。
     * 收口锚 = 首次进 FINAL ∪ 首次 pr_merged 取早;未收口 → min(now, 末活动 + idle)。
     */
    @Transactional
    fun reconcileItem(itemObjectId: UUID) {
        val item = items.findByObjectId(itemObjectId) ?: return
        val manual =
            timeEntries.findByItemObjectIdOrderByStartedAtDesc(itemObjectId)
                .filter { it.source == "manual" && it.minutes == null }
                .map { WorkInterval(it.startedAt, it.endedAt ?: clock.instant()) }

        val ref = gitRefs.findByItemObjectId(itemObjectId).firstOrNull { it.kind == "branch" }
        val assignee = item.assigneeObjectId
        if (ref == null || assignee == null) {
            timeEntries.deleteAutoByItemObjectId(itemObjectId)
            return
        }

        val commits = activityEvents.findByItemObjectIdOrderByOccurredAt(itemObjectId).filter { it.kind == "commit" }
        val start =
            ref.workStartedAt ?: leadStart(
                ref.createdAt,
                commits.firstOrNull()?.occurredAt,
                Duration.ofMinutes(leadMinutes),
            ).also { gitRefs.save(ref.copy(workStartedAt = it)) }

        val mergeAnchor = activityEvents.findByItemObjectIdOrderByOccurredAt(itemObjectId)
            .filter { it.kind == "pr_merged" }
            .minOfOrNull { it.occurredAt }
        val finalIds =
            statuses.findByProjectObjectIdOrderByPosition(item.projectObjectId)
                .filter { it.statusType == StatusType.FINAL }
                .mapNotNull { it.objectId }
                .toSet()
        val doneAnchor = histories.findByItemObjectIdOrderByCreatedAtAsc(itemObjectId)
            .firstOrNull { it.toStatusObjectId in finalIds }
            ?.createdAt

        val now = clock.instant()
        val anchor = listOfNotNull(mergeAnchor, doneAnchor).minOrNull()
        val end =
            anchor ?: idleEnd(
                start,
                commits.lastOrNull()?.occurredAt ?: ref.createdAt,
                now,
                Duration.ofMinutes(idleMinutes),
            )
        // spec 0257(YPJ-398):边界 = [起点, c1..cn, 收口];相邻边界一段,每段封顶 segmentCapMinutes(0=关,回落单段)
        val boundaries = buildList {
            add(start)
            commits.forEach { add(it.occurredAt) }
            add(end)
        }
        val cap = Duration.ofMinutes(segmentCapMinutes)
        val branchPieces =
            if (segmentCapMinutes <= 0L) {
                listOf(WorkInterval(start, maxOf(start, minOf(now, end))))
            } else {
                boundaries.zipWithNext().mapNotNull { (s, e) ->
                    val capped = minOf(e, s.plus(cap), now)
                    if (capped > s) WorkInterval(s, capped) else null
                }
            }

        val project = projects.findByObjectId(item.projectObjectId) ?: return
        val dismissed = dismissals.findByItemObjectId(itemObjectId)
        val (ws, we) = workdayBounds(project)
        val calendar = WorkdayCalculator(ws, we, skipWeekends = project.workMode == "work")
        val pieces =
            branchPieces
                // spec 0257:逐段减法(subtractIntervals 内部会 merge 相邻段,整表一次会把切段并回去)
                .flatMap { subtractIntervals(listOf(it), manual) }
                .flatMap { trimToWorkday(it, calendar) }
                .filter { it.minutes > 0 }
                // spec 0255(YPJ-272)+0257:墓碑区间逐段挖除(整表减法会把相邻切段并回)
                .flatMap { subtractIntervals(listOf(it), dismissed.map { d -> WorkInterval(d.startedAt, d.endedAt) }) }
                .filter { it.minutes > 0 }

        timeEntries.deleteAutoByItemObjectId(itemObjectId)
        if (pieces.isEmpty()) return
        val name = members.findByObjectId(assignee)?.displayName ?: "?"
        timeEntries.saveAll(
            pieces.map {
                TimeEntry(
                    itemObjectId = itemObjectId,
                    memberObjectId = assignee,
                    startedAt = it.start,
                    endedAt = it.end,
                    note = "分支 ${ref.ref}",
                    source = "auto",
                    sourceKey = sourceKeyOf(it),
                )
            },
        )
        log.info("工时落账:item={} ref={} 段={} 归属={}", itemObjectId, ref.ref, pieces.size, name)
    }
}

/** spec 0255(YPJ-272):派生段稳定锚 = 区间端点毫秒(同输入同 key;墓碑据此落库、冻结时保留)。 */
fun sourceKeyOf(i: WorkInterval): String = "${i.start.toEpochMilli()}-${i.end.toEpochMilli()}"
