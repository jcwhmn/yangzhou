package yangzhou.api.business.time

import jakarta.validation.constraints.NotNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.github.GithubCommitService
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.projectmember.ProjectMemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.StatusType
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.WorkTimeDismissal
import yangzhou.persistence.repository.ItemCommitSnapshotRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import yangzhou.persistence.repository.TimeEntryRepository
import yangzhou.persistence.repository.WorkTimeDismissalRepository
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TreeMap
import java.util.UUID

/**
 * V8-S3 工时:计时器(全局唯一,开新自动停旧)+ 手动补录。
 * 任意项目成员可记(池语义同指派);进行中条目不计 minutes,读时折算到 now。
 */
@Service
class TimeEntryService(
    private val timeEntries: TimeEntryRepository,
    private val items: ItemRepository,
    private val projects: yangzhou.persistence.repository.ProjectRepository,
    private val members: MemberRepository,
    private val memberService: MemberService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val projectMembers: ProjectMemberService,
    private val githubCommits: GithubCommitService,
    private val commitSnapshots: ItemCommitSnapshotRepository,
    private val objectMapper: ObjectMapper,
    private val groups: ItemGroupRepository,
    private val groupMembers: ItemGroupMemberRepository,
    private val itemTypes: ItemTypeRepository,
    private val dismissals: WorkTimeDismissalRepository,
    private val statuses: StatusRepository,
    private val activityLogger: yangzhou.api.business.item.ItemActivityLogger, // spec 0281(YPJ-423):用户可达工时动作全留痕
) {
    data class TimeEntryDto(
        val timeEntryId: UUID,
        val itemId: UUID,
        val member: String,
        val startedAt: String,
        val endedAt: String?,
        val minutes: Long,
        val note: String?,
        /** spec 0254 v2(YPJ-271):manual = 手写;auto = 分支区间派生(重算可重建)。 */
        val source: String,
    )

    data class ItemTimeLog(
        val entries: List<TimeEntryDto>,
        val totalMinutes: Long,
        val humanMinutes: Long,
        val branchSpanMinutes: Long,
    )

    data class MemberSummary(
        val memberId: UUID,
        val displayName: String,
        val totalMinutes: Long,
        val entryCount: Int,
        val humanMinutes: Long,
        val branchSpanMinutes: Long,
    )

    /** minutes 空 = 开计时(自动停旧);minutes 非空 = 补录(不得再带 startedAt/endedAt)。 */
    @Transactional
    fun create(
        itemId: UUID,
        minutes: Int?,
        startedAtText: String?,
        endedAtText: String?,
        note: String?,
    ): TimeEntryDto {
        // 补录(minutes)与起止(startedAt/endedAt)互斥(V8-S3 验收)
        if (minutes != null && (startedAtText != null || endedAtText != null)) {
            throw BadRequestException("补录只填 minutes 与备注;计时模式由服务端生成起止")
        }
        if (minutes == null && startedAtText == null && endedAtText != null) {
            throw BadRequestException("起止需成对:startedAt 与 endedAt 都要给")
        }
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:工时项目内成员可作业
        val me = memberService.current()
        projectMembers.assertAssignable(item.projectObjectId, me.objectId!!)

        val entry =
            when {
                minutes == null && startedAtText != null -> { // V16-3 起止补录(工时建议落账走这里);首末 commit ≈ 开工/收工
                    val endText = endedAtText ?: throw BadRequestException("起止需成对:startedAt 与 endedAt 都要给")
                    val start = parseInstant(startedAtText) ?: throw BadRequestException("startedAt 应为 ISO-8601(如 2026-10-07T14:00:00Z)")
                    val end = parseInstant(endText) ?: throw BadRequestException("endedAt 应为 ISO-8601")
                    if (!end.isAfter(start)) throw BadRequestException("endedAt 必须晚于 startedAt")
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = start, endedAt = end, note = note)
                }
                minutes == null -> { // 计时:停掉我所有进行中的,再开新的;YPJ-396:计时只允许 In Progress 票
                    val cur = statuses.findByObjectId(item.statusObjectId)
                    if (cur != null && cur.statusType != StatusType.ACTIVE) {
                        throw ConflictException("计时需在 In Progress 票上;当前票状态:${cur.name},请先推进/回退")
                    }
                    // spec 0281:开新计时自动停旧也逐条留痕——由用户「开新」动作触发,审计对账需要
                    timeEntries
                        .findByMemberObjectIdAndEndedAtIsNull(me.objectId!!)
                        .forEach { running ->
                            val stoppedAt = Instant.now()
                            timeEntries.save(running.copy(endedAt = stoppedAt))
                            activityLogger.log(running.itemObjectId, "time_stopped", running.startedAt.toString(), stoppedAt.toString(), me.objectId!!)
                        }
                    val startedAt = Instant.now()
                    activityLogger.log(item.objectId!!, "time_started", null, startedAt.toString(), me.objectId!!)
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = startedAt, note = note)
                }
                minutes <= 0 -> throw BadRequestException("minutes 必须为正数")
                else ->
                    TimeEntry(
                        itemObjectId = item.objectId!!,
                        memberObjectId = me.objectId!!,
                        startedAt = Instant.now().minusSeconds(minutes * 60L),
                        endedAt = Instant.now(),
                        minutes = minutes,
                        note = note,
                    )
            }
        val savedEntry = timeEntries.save(entry)
        // spec 0281:补录留痕——minutes 分支与起止分支同记 time_logged(new 形态不同)
        if (minutes != null) {
            activityLogger.log(item.objectId!!, "time_logged", null, "$minutes 分钟", me.objectId!!)
        } else if (entry.endedAt != null) { // 起止补录(UI 无入口,API/工时建议落账路径)
            activityLogger.log(item.objectId!!, "time_logged", null, "${entry.startedAt} ~ ${entry.endedAt}", me.objectId!!)
        }
        return toDto(savedEntry, me.displayName)
    }

    /** 停止自己的计时;非本人/不存在 404,已结束 409。 */
    @Transactional
    fun stop(entryId: UUID): TimeEntryDto {
        val (entry, name) = ownEntry(entryId)
        if (entry.endedAt != null) throw ConflictException("计时已结束")
        val stoppedAt = Instant.now()
        val saved = timeEntries.save(entry.copy(endedAt = stoppedAt))
        // spec 0281:停止计时留痕
        activityLogger.log(entry.itemObjectId, "time_stopped", entry.startedAt.toString(), stoppedAt.toString(), entry.memberObjectId)
        return toDto(saved, name)
    }

    /**
     * spec 0255(YPJ-272):修正分钟/备注(区间不可改);confirm 或任一变化 → 冻结为 manual(保 source_key)。
     * 非本人/不存在 404,计时中 409。
     */
    @Transactional
    fun update(
        entryId: UUID,
        minutes: Int?,
        note: String?,
        confirm: Boolean,
    ): TimeEntryDto {
        if (minutes == null && note == null && !confirm) throw BadRequestException("至少提供 minutes / note / confirm 之一")
        if (minutes != null && minutes <= 0) throw BadRequestException("minutes 必须为正数")
        val (entry, name) = ownEntry(entryId)
        if (entry.endedAt == null) throw ConflictException("计时中请先停止")
        val effectiveNote = if (note == null) entry.note else note.takeIf { it.isNotBlank() }
        val changed = (minutes != null && minutes != entry.minutes) || effectiveNote != entry.note
        val saved =
            timeEntries.save(
                entry.copy(
                    minutes = minutes ?: entry.minutes,
                    note = effectiveNote,
                    source = if (confirm || changed) "manual" else entry.source,
                ),
            )
        // spec 0281:编辑留痕——值有变化才记(confirm 冻结无值变化不记,留痕无意义)
        if (changed) {
            activityLogger.log(
                entry.itemObjectId,
                "time_edited",
                entry.minutes?.let { "$it 分钟" },
                "${saved.minutes} 分钟${if (effectiveNote != entry.note) " · 备注更新" else ""}",
                entry.memberObjectId,
            )
        }
        return toDto(saved, name)
    }

    /** spec 0255(YPJ-272):硬删;auto 段(source_key 非空)同写墓碑,引擎重算不再重建。 */
    @Transactional
    fun delete(entryId: UUID) {
        val (entry, _) = ownEntry(entryId)
        val endedAt = entry.endedAt ?: throw ConflictException("计时中请先停止")
        entry.sourceKey?.let { key ->
            if (dismissals.findByItemObjectIdAndSourceKey(entry.itemObjectId, key) == null) {
                dismissals.save(
                    WorkTimeDismissal(
                        itemObjectId = entry.itemObjectId,
                        sourceKey = key,
                        startedAt = entry.startedAt,
                        endedAt = endedAt,
                    ),
                )
            }
        }
        timeEntries.delete(entry)
        // spec 0281:删除留痕(old = 被删区间)
        activityLogger.log(
            entry.itemObjectId,
            "time_deleted",
            "${entry.startedAt} ~ $endedAt · ${minutesOf(entry, endedAt)} 分钟",
            null,
            entry.memberObjectId,
        )
    }

    /** stop/update/delete 共用的归属门:非本人/不存在 404,项目外成员 404(requireMember)。 */
    private fun ownEntry(entryId: UUID): Pair<TimeEntry, String> {
        val meId = memberService.current().objectId!!
        val entry = timeEntries.findByObjectId(entryId) ?: throw NotFoundException("工时记录不存在")
        val item = items.findByObjectId(entry.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:工时项目内成员可作业
        if (entry.memberObjectId != meId) throw NotFoundException("工时记录不存在")
        val name = members.findByObjectId(entry.memberObjectId)?.displayName ?: "?"
        return entry to name
    }

    fun listForItem(itemId: UUID): ItemTimeLog {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:工时项目内成员可作业
        val rows = timeEntries.findByItemObjectIdOrderByStartedAtDesc(item.objectId!!)
        val memberMap = members.findAllByObjectIdIn(rows.map { it.memberObjectId }.toSet()).associateBy { it.objectId }
        val now = Instant.now()
        val entries = rows.map { toDto(it, memberMap[it.memberObjectId]?.displayName ?: "?", now) }
        val (human, branch) = splitMinutes(rows, now)
        return ItemTimeLog(
            entries = entries,
            totalMinutes = entries.sumOf { it.minutes },
            humanMinutes = human,
            branchSpanMinutes = branch,
        )
    }

    fun summary(projectKey: String): List<MemberSummary> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
        val rows = timeEntries.findByItemObjectIdIn(projectItems.mapNotNull { it.objectId })
        val memberMap = members.findAllByObjectIdIn(rows.map { it.memberObjectId }.toSet()).associateBy { it.objectId }
        val now = Instant.now()
        return rows
            .groupBy { it.memberObjectId }
            .map { (memberId, list) ->
                val (human, branch) = splitMinutes(list, now)
                MemberSummary(
                    memberId = memberMap[memberId]?.objectId ?: UUID(0, 0),
                    displayName = memberMap[memberId]?.displayName ?: "?",
                    totalMinutes = list.sumOf { minutesOf(it, now) },
                    entryCount = list.size,
                    humanMinutes = human,
                    branchSpanMinutes = branch,
                )
            }.sortedByDescending { it.totalMinutes }
    }

    /** YPJ-179(spec 0124)项目工时报表:byMember/byType/byDay 一次返回。from/to 为 ISO-8601 闭区间(锚=startedAt);groupId 限组成员 item。 */
    fun report(
        key: String,
        fromS: String?,
        toS: String?,
        groupObjectId: UUID?,
    ): TimeReportDto {
        val from = fromS?.let { parseInstant(it) ?: throw BadRequestException("from 应为 ISO-8601(如 2026-11-14T00:00:00Z)") }
        val to = toS?.let { parseInstant(it) ?: throw BadRequestException("to 应为 ISO-8601") }
        if (from != null && to != null && from.isAfter(to)) throw BadRequestException("from 必须早于 to")
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
        val rows =
            groupObjectId?.let { gid ->
                val g = groups.findByProjectObjectIdAndObjectId(project.objectId, gid) ?: throw NotFoundException("组不存在")
                val memberItemIds = groupMembers.findByGroupObjectId(g.objectId).map { it.itemObjectId }.toSet()
                projectItems.filter { it.objectId in memberItemIds }
            } ?: projectItems
        val itemIds = rows.mapNotNull { it.objectId }
        val entries = if (itemIds.isEmpty()) emptyList() else timeEntries.findByItemObjectIdInAndStartedAtRange(itemIds, from, to)
        val memberMap = members.findAllByObjectIdIn(entries.map { it.memberObjectId }.toSet()).associateBy { it.objectId }
        val now = Instant.now()
        val byMember =
            entries
                .groupBy { it.memberObjectId }
                .map { (memberId, list) ->
                    val (human, branch) = splitMinutes(list, now)
                    MemberSummary(
                        memberId = memberId,
                        displayName = memberMap[memberId]?.displayName ?: "?",
                        totalMinutes = list.sumOf { minutesOf(it, now) },
                        entryCount = list.size,
                        humanMinutes = human,
                        branchSpanMinutes = branch,
                    )
                }.sortedByDescending { it.totalMinutes }
        val typeNames = itemTypes.findByProjectObjectIdOrderByCreatedAt(project.objectId).associateBy({ it.typeKey }, { it.name })
        return TimeReportDto(
            byMember = byMember,
            byType = typeBuckets(entries, rows.associate { it.objectId!! to it.type }, typeNames, now),
            byDay = dayBuckets(entries, now),
        )
    }

    data class SuggestedEntry(
        val repo: String,
        val ref: String,
        val commitCount: Int,
        val startedAt: String,
        val endedAt: String,
        val note: String,
    )

    /** 快照行解码后的整 ref 视图(编排层解 JSON,companion 纯函数消费)。 */
    data class SnapshotRef(
        val repo: String,
        val ref: String,
        val capturedAt: Instant,
        val capturedBy: String,
        val commits: List<GithubCommitService.CommitDto>,
    )

    /** V16-3 工时建议:分支 commit 时间轴 ≈ 工作记录(首 commit ≈ 开工,末 commit ≈ 收工);只出草稿,不落账。 */
    fun suggest(itemId: UUID): List<SuggestedEntry> {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        val live = githubCommits.commitsForItem(itemId) // 副作用:读时缓存快照(YPJ-184)
        val segments = buildSuggestions(live)
        val doneRefs = segments.map { it.repo to it.ref }.toSet()
        val snapshots =
            commitSnapshots.findByItemObjectId(itemId).mapNotNull { row ->
                runCatching {
                    SnapshotRef(
                        repo = row.repo,
                        ref = row.ref,
                        capturedAt = row.capturedAt,
                        capturedBy = row.capturedBy,
                        commits = objectMapper.readTree(row.commitsJson).values().map { n ->
                            GithubCommitService.CommitDto(
                                sha = n.get("sha").asText(),
                                message = n.get("message").asText(),
                                author = n.get("author")?.takeIf { !it.isNull }?.asText(),
                                date = n.get("date")?.takeIf { !it.isNull }?.asText(),
                                url = n.get("url")?.takeIf { !it.isNull }?.asText(),
                            )
                        },
                    )
                }.getOrNull() // 快照行损坏不炸建议
            }
        return segments + buildSuggestionsFromSnapshots(doneRefs, snapshots)
    }

    private fun parseInstant(text: String): Instant? = runCatching { Instant.parse(text) }.getOrNull()

    companion object {
        /** minutes 落库优先;缺省按起止折算,进行中折到 now(截断到分钟)。 */
        fun minutesOf(
            e: TimeEntry,
            now: Instant,
        ): Long = e.minutes?.toLong() ?: Duration.between(e.startedAt, e.endedAt ?: now).toMinutes()

        /** spec 0423 §3.3:auto 段及其冻结副本(source_key 保留)归分支跨度,其余归人时。 */
        fun isBranchSpan(e: TimeEntry): Boolean = e.source == "auto" || e.sourceKey != null

        fun splitMinutes(
            rows: List<TimeEntry>,
            now: Instant,
        ): Pair<Long, Long> {
            var human = 0L
            var branch = 0L
            for (e in rows) {
                val m = minutesOf(e, now)
                if (isBranchSpan(e)) branch += m else human += m
            }
            return human to branch
        }

        /** 纯映射:按 UTC startedAt 所在天聚合;首末日之间补零桶(图表连线连续)。 */
        fun dayBuckets(
            rows: List<TimeEntry>,
            now: Instant,
        ): List<DayMinutesDto> {
            val totals = TreeMap<LocalDate, DayMinutesDto>()
            for (e in rows) {
                val day = e.startedAt.atZone(ZoneOffset.UTC).toLocalDate()
                val m = minutesOf(e, now)
                val cur = totals[day] ?: DayMinutesDto(day.toString(), 0, 0, 0)
                totals[day] =
                    DayMinutesDto(
                        date = cur.date,
                        minutes = cur.minutes + m,
                        humanMinutes = cur.humanMinutes + if (isBranchSpan(e)) 0 else m,
                        branchSpanMinutes = cur.branchSpanMinutes + if (isBranchSpan(e)) m else 0,
                    )
            }
            if (totals.isEmpty()) return emptyList()
            val out = mutableListOf<DayMinutesDto>()
            var d = totals.firstKey()
            while (!d.isAfter(totals.lastKey())) {
                out += totals[d] ?: DayMinutesDto(d.toString(), 0, 0, 0)
                d = d.plusDays(1)
            }
            return out
        }

        /** 纯映射:按 item.typeKey 聚合;定义名缺失回退 key(YPJ-177 防御);item 类型映射缺失跳过(删档 item 不计)。 */
        fun typeBuckets(
            rows: List<TimeEntry>,
            itemTypeByObjectId: Map<UUID, String>,
            typeNames: Map<String, String>,
            now: Instant,
        ): List<TypeMinutesDto> = rows
            .mapNotNull { e -> itemTypeByObjectId[e.itemObjectId]?.let { it to e } }
            .groupBy { it.first }
            .map { (typeKey, pairs) ->
                val list = pairs.map { it.second }
                val (human, branch) = splitMinutes(list, now)
                TypeMinutesDto(
                    typeKey = typeKey,
                    typeName = typeNames[typeKey] ?: typeKey,
                    minutes = list.sumOf { minutesOf(it, now) },
                    entryCount = list.size,
                    humanMinutes = human,
                    branchSpanMinutes = branch,
                )
            }.sortedBy { it.typeKey }

        /** 纯映射:≥2 个带时间戳的 commit 才成段(单 commit 无从定义收工);无日期 commit 忽略。 */
        fun buildSuggestions(refs: List<GithubCommitService.RefCommitsDto>): List<SuggestedEntry> = refs.mapNotNull { ref ->
            val dates =
                ref.commits
                    .mapNotNull { c -> c.date?.let { d -> runCatching { Instant.parse(d) }.getOrNull() } }
                    .sorted()
            if (dates.size < 2) return@mapNotNull null
            SuggestedEntry(
                repo = ref.repo,
                ref = ref.ref,
                commitCount = ref.commits.size,
                startedAt = dates.first().toString(),
                endedAt = dates.last().toString(),
                note = "分支 ${ref.ref} · ${ref.commits.size} commits",
            )
        }

        /**
         * YPJ-184(spec 0125)快照回退段:live 不足的 ref 查快照补段。
         * per ref——live 已出段的跳过;快照 ≥2 dated 同现有口径;恰 1 dated 且 capturedBy=finalize
         * (FINAL 锚,终止时间 = Done 时刻)→ 单提交段;0 dated / 无 FINAL 锚 → 不出。
         */
        fun buildSuggestionsFromSnapshots(
            doneRefs: Set<Pair<String, String>>,
            snapshots: List<SnapshotRef>,
        ): List<SuggestedEntry> = snapshots.mapNotNull { s ->
            if (s.repo to s.ref in doneRefs) return@mapNotNull null
            val dates =
                s.commits
                    .mapNotNull { c -> c.date?.let { d -> runCatching { Instant.parse(d) }.getOrNull() } }
                    .sorted()
            when {
                dates.size >= 2 ->
                    SuggestedEntry(
                        repo = s.repo,
                        ref = s.ref,
                        commitCount = s.commits.size,
                        startedAt = dates.first().toString(),
                        endedAt = dates.last().toString(),
                        note = "分支 ${s.ref} · ${s.commits.size} commits",
                    )
                dates.size == 1 && s.capturedBy == "finalize" ->
                    SuggestedEntry(
                        repo = s.repo,
                        ref = s.ref,
                        commitCount = 1,
                        startedAt = dates.first().toString(),
                        endedAt = s.capturedAt.toString(),
                        note = "分支 ${s.ref} · 单提交(commit→完成时刻)",
                    )
                else -> null
            }
        }
    }

    // ---------- 内部 ----------

    private fun toDto(
        e: TimeEntry,
        memberName: String,
        now: Instant = Instant.now(),
    ) = TimeEntryDto(
        timeEntryId = e.objectId,
        itemId = items.findByObjectId(e.itemObjectId)?.objectId ?: UUID(0, 0),
        member = memberName,
        startedAt = e.startedAt.toString(),
        endedAt = e.endedAt?.toString(),
        minutes = minutesOf(e, now),
        note = e.note,
        source = e.source,
    )
}

data class CreateTimeEntryRequest(
    @field:NotNull val minutes: Int?,
    val startedAt: String?,
    val endedAt: String?,
    val note: String?,
)

data class UpdateTimeEntryRequest(
    val minutes: Int?,
    val note: String?,
    val confirm: Boolean = false,
)

data class TypeMinutesDto(
    val typeKey: String,
    val typeName: String,
    val minutes: Long,
    val entryCount: Int,
    val humanMinutes: Long,
    val branchSpanMinutes: Long,
)

data class DayMinutesDto(
    val date: String,
    val minutes: Long,
    val humanMinutes: Long,
    val branchSpanMinutes: Long,
)

data class TimeReportDto(
    val byMember: List<TimeEntryService.MemberSummary>,
    val byType: List<TypeMinutesDto>,
    val byDay: List<DayMinutesDto>,
)
