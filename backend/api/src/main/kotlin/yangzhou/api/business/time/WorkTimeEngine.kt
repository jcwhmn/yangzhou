package yangzhou.api.business.time

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.item.workdayBounds
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.StatusType
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.WorkTimeDismissal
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
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID

private val UTC: ZoneOffset = ZoneOffset.UTC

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
        // YPJ-594(spec 0355):项目/成员一次预载、状态按项目缓存,候选 N 项不再各查一次
        val projectById = projects.findAll().associateBy { it.objectId }
        val memberById = members.findAll().associateBy { it.objectId }
        val statusesByProject = mutableMapOf<UUID, List<yangzhou.persistence.Status>>()
        // YPJ-607(spec 0367):逐 item 五类行(timeEntries/gitRefs/events/histories/dismissals)一次预载;
        // withDefault = 批量路径缺行回空列表,不回落逐查;单 item 直调路径仍走仓内逐查
        val manualByItem =
            timeEntries.findByItemObjectIdIn(candidates).groupBy { it.itemObjectId }.withDefault { emptyList<TimeEntry>() }
        val refsByItem =
            gitRefs.findByItemObjectIdIn(candidates).groupBy { it.itemObjectId }.withDefault { emptyList<ItemGitRef>() }
        val eventsByItem =
            activityEvents.findByItemObjectIdIn(candidates).groupBy { it.itemObjectId }
                .withDefault { emptyList<WorkActivityEvent>() }
        val historiesByItem =
            histories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(candidates).groupBy { it.itemObjectId }
                .withDefault { emptyList<ItemStatusHistory>() }
        val dismissedByItem =
            dismissals.findByItemObjectIdIn(candidates).groupBy { it.itemObjectId }
        for (itemObjectId in candidates) {
            runCatching {
                reconcileItem(
                    itemObjectId,
                    projectById,
                    memberById,
                    statusesByProject,
                    manualByItem,
                    refsByItem,
                    eventsByItem,
                    historiesByItem,
                    dismissedByItem,
                    batch = true,
                )
            }.onSuccess { done++ }
                .onFailure { log.warn("工时重算失败(不阻塞其它 item) item={}", itemObjectId, it) }
        }
        if (candidates.isNotEmpty()) log.info("工时重算:候选 {} 项,成功 {}", candidates.size, done)
    }

    /**
     * 单 item 重算。起点首次算出即冻结(`item_git_ref.work_started_at`),重算不再漂。
     * 收口锚 = 首次进 FINAL ∪ 首次 pr_merged 取早;未收口 → min(now, 末活动 + idle)。
     */
    @Transactional
    fun reconcileItem(itemObjectId: UUID): Unit = reconcileItem(
        itemObjectId,
        emptyMap(),
        emptyMap(),
        mutableMapOf(),
        emptyMap(),
        emptyMap(),
        emptyMap(),
        emptyMap(),
        emptyMap(),
    )

    /** 批量化入口(spec 0355/0367):batch=true 时五类行走预载 map,否则逐查。 */
    private fun reconcileItem(
        itemObjectId: UUID,
        projectById: Map<UUID, yangzhou.persistence.Project>,
        memberById: Map<UUID, yangzhou.persistence.Member>,
        statusesByProject: MutableMap<UUID, List<yangzhou.persistence.Status>>,
        manualByItem: Map<UUID, List<TimeEntry>>,
        refsByItem: Map<UUID, List<ItemGitRef>>,
        eventsByItem: Map<UUID, List<WorkActivityEvent>>,
        historiesByItem: Map<UUID, List<ItemStatusHistory>>,
        dismissedByItem: Map<UUID, List<WorkTimeDismissal>>,
        batch: Boolean = false,
    ) {
        val item = items.findByObjectId(itemObjectId) ?: return
        // YPJ-607(spec 0367):batch=true 缺行 = 真“无数据”,不回落逐查;组内排序对齐原 OrderBy 子句
        val manual =
            (
                if (batch) {
                    manualByItem[itemObjectId] ?: emptyList()
                } else {
                    timeEntries.findByItemObjectIdOrderByStartedAtDesc(itemObjectId)
                }
                )
                .sortedByDescending { it.startedAt }
                .filter { it.source == "manual" && it.minutes == null }
                .map { WorkInterval(it.startedAt, it.endedAt ?: clock.instant()) }

        val ref = (
            if (batch) {
                refsByItem[itemObjectId] ?: emptyList()
            } else {
                gitRefs.findByItemObjectId(itemObjectId)
            }
            ).firstOrNull { it.kind == "branch" }
        val assignee = item.assigneeObjectId
        if (ref == null || assignee == null) {
            timeEntries.deleteAutoByItemObjectId(itemObjectId)
            return
        }

        // YPJ-594(spec 0355):同一 item 的活动一次取回,commits / pr_merged 同源过滤
        val events = (
            if (batch) {
                eventsByItem[itemObjectId] ?: emptyList()
            } else {
                activityEvents.findByItemObjectIdOrderByOccurredAt(itemObjectId)
            }
            ).sortedBy { it.occurredAt }
        val commits = events.filter { it.kind == "commit" }
        val start =
            ref.workStartedAt ?: leadStart(
                ref.createdAt,
                commits.firstOrNull()?.occurredAt,
                Duration.ofMinutes(leadMinutes),
            ).also { gitRefs.save(ref.copy(workStartedAt = it)) }

        val mergeAnchor = events.filter { it.kind == "pr_merged" }.minOfOrNull { it.occurredAt }
        val finalIds =
            statusesByProject
                .getOrPut(item.projectObjectId) { statuses.findByProjectObjectIdOrderByPosition(item.projectObjectId) }
                .filter { it.statusType == StatusType.FINAL }
                .mapNotNull { it.objectId }
                .toSet()
        val doneAnchor =
            (
                if (batch) {
                    historiesByItem[itemObjectId] ?: emptyList()
                } else {
                    histories.findByItemObjectIdOrderByCreatedAtAsc(itemObjectId)
                }
                )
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
        // spec 0257:边界 = [起点, c1..cn, 收口];相邻边界一段
        // spec 0258:构造不再预封顶(预截会把「全包午休」的段尾截掉);封顶移到休息减法后按段内总时长算
        val branchPieces =
            if (segmentCapMinutes <= 0L) {
                listOf(WorkInterval(start, maxOf(start, minOf(now, end))))
            } else {
                boundaries.zipWithNext().mapNotNull { (s, e) ->
                    if (e > s) WorkInterval(s, e) else null
                }
            }

        val project = projectById[item.projectObjectId] ?: projects.findByObjectId(item.projectObjectId) ?: return
        val dismissed =
            if (batch) {
                dismissedByItem[itemObjectId] ?: emptyList()
            } else {
                dismissals.findByItemObjectId(itemObjectId)
            }
        val (ws, we) = workdayBounds(project)
        val skipWeekends = project.workMode == "work"
        // YPJ-399(spec 0258):午休(可空);须落在工作窗内(写入侧校验),读取侧非法存值兑退 null
        val bs = project.workdayBreakStart?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
        val be = project.workdayBreakEnd?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }?.takeIf { bs != null && it.isAfter(bs) }
        val pieces =
            branchPieces
                .flatMap { seg ->
                    // spec 0257:手工减除(subtractIntervals 内部会 merge 相邻段,整表一次会把切段并回去)
                    val afterManual = subtractIntervals(listOf(seg), manual)
                    // spec 0258(取代 0254 v2-3 裁剪):只减「全包」休息窗(以段为基准);部分重叠=加班照算
                    val rest = restWindowsFor(seg, ws, we, skipWeekends, bs, be)
                    val afterRest = afterManual.flatMap { subtractFullyContainedRest(it, rest) }
                    // spec 0258:封顶在休息减法后,按段内总时长依序截断(用户例:11:00→14:10 减午休=1h10 不触 cap;11:00→13:30 不减=2h30→2h)
                    capPieces(afterRest.filter { it.minutes > 0 }, cap).filter { it.minutes > 0 }
                }
                // spec 0255(YPJ-272):墓碑区间逐段挖除(整表减法会把相邻切段并回)
                .flatMap { subtractIntervals(listOf(it), dismissed.map { d -> WorkInterval(d.startedAt, d.endedAt) }) }
                .filter { it.minutes > 0 }

        timeEntries.deleteAutoByItemObjectId(itemObjectId)
        if (pieces.isEmpty()) return
        val name = (memberById[assignee] ?: members.findByObjectId(assignee))?.displayName ?: "?"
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

/**
 * spec 0258(YPJ-399):段覆盖日期范围内的休息窗——逐日夜间(非全天窗)+ 午休(若配)+ 周末全日(work 制)。
 * UTC 口径与报表明细一致;只列候选,「全包」过滤在 subtractFullyContainedRest。
 */
fun restWindowsFor(
    segment: WorkInterval,
    workdayStart: LocalTime,
    workdayEnd: LocalTime,
    skipWeekends: Boolean,
    breakStart: LocalTime?,
    breakEnd: LocalTime?,
): List<WorkInterval> {
    val fullDay = workdayStart == LocalTime.MIDNIGHT && workdayEnd == LocalTime.MIDNIGHT
    val out = ArrayList<WorkInterval>()
    var day = segment.start.atZone(UTC).toLocalDate()
    val lastDay = segment.end.atZone(UTC).toLocalDate()
    while (!day.isAfter(lastDay)) {
        val dayStart = day.atStartOfDay().toInstant(UTC)
        val dayEnd = day.plusDays(1).atStartOfDay().toInstant(UTC)
        if (skipWeekends && day.dayOfWeek.value >= 6) {
            out += WorkInterval(dayStart, dayEnd)
        } else {
            if (!fullDay) {
                out += WorkInterval(dayStart, day.atTime(workdayStart).toInstant(UTC))
                out += WorkInterval(day.atTime(workdayEnd).toInstant(UTC), dayEnd)
            }
            if (breakStart != null && breakEnd != null) {
                out += WorkInterval(day.atTime(breakStart).toInstant(UTC), day.atTime(breakEnd).toInstant(UTC))
            }
        }
        day = day.plusDays(1)
    }
    return out
}
