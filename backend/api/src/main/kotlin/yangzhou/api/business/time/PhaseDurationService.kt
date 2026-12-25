package yangzhou.api.business.time

import org.springframework.stereotype.Service
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** YPJ-661(spec 0423):单票阶段段(墙钟;exitedAt=null 表示当前开放段)。 */
data class PhaseSegmentDto(
    val statusId: String,
    val statusName: String,
    val statusType: String,
    val enteredAt: String,
    val exitedAt: String?,
    val durationSeconds: Long,
    val ongoing: Boolean,
)

/** 按状态聚合(单票 byStatus 与项目 statuses 共用)。 */
data class StatusDurationDto(
    val statusId: String,
    val statusName: String,
    val statusType: String,
    val totalSeconds: Long,
    val visitCount: Int,
    val openCount: Int,
    val avgSeconds: Long,
)

data class ItemPhaseDurationsResponse(
    val itemId: String,
    val asOf: String,
    val totalSeconds: Long,
    val phases: List<PhaseSegmentDto>,
    val byStatus: List<StatusDurationDto>,
)

data class ProjectPhaseDurationsResponse(
    val projectKey: String,
    val asOf: String,
    val statuses: List<StatusDurationDto>,
)

/** 纯函数:status_history 相邻迁移时刻差 → 阶段段;无历史行回落当前状态的开放段。 */
object PhaseDurationMath {
    data class RawSegment(
        val statusId: UUID,
        val enteredAt: Instant,
        val exitedAt: Instant?,
    ) {
        val ongoing: Boolean get() = exitedAt == null
    }

    data class Aggregated(
        val statusId: UUID,
        val totalSeconds: Long,
        val visitCount: Int,
        val openCount: Int,
    ) {
        val avgSeconds: Long get() = if (visitCount > 0) totalSeconds / visitCount else 0L
    }

    fun segments(
        histories: List<ItemStatusHistory>,
        fallbackStatusId: UUID,
        fallbackEnteredAt: Instant,
    ): List<RawSegment> {
        if (histories.isEmpty()) return listOf(RawSegment(fallbackStatusId, fallbackEnteredAt, null))
        return histories.mapIndexed { i, h ->
            RawSegment(
                statusId = h.toStatusObjectId,
                enteredAt = h.createdAt,
                exitedAt = histories.getOrNull(i + 1)?.createdAt,
            )
        }
    }

    fun seconds(
        segment: RawSegment,
        now: Instant,
    ): Long {
        val end = segment.exitedAt ?: now
        return maxOf(0L, Duration.between(segment.enteredAt, end).seconds)
    }

    /** 聚合全部阶段段;未知状态保持出现,排序由调用方按状态 position 负责。 */
    fun aggregate(
        segments: List<RawSegment>,
        now: Instant,
    ): List<Aggregated> = segments
        .groupBy { it.statusId }
        .map { (statusId, list) ->
            Aggregated(
                statusId = statusId,
                totalSeconds = list.sumOf { seconds(it, now) },
                visitCount = list.size,
                openCount = list.count { it.ongoing },
            )
        }

    fun itemResponse(
        itemId: UUID,
        histories: List<ItemStatusHistory>,
        fallbackStatusId: UUID,
        fallbackEnteredAt: Instant,
        statuses: List<yangzhou.persistence.Status>,
        now: Instant,
    ): ItemPhaseDurationsResponse {
        val byId = statuses.associateBy { it.objectId }
        val order = statuses.withIndex().associate { (i, s) -> s.objectId to i }
        val segments = segments(histories, fallbackStatusId, fallbackEnteredAt)
        val phases =
            segments.map { seg ->
                val status = byId[seg.statusId]
                PhaseSegmentDto(
                    statusId = seg.statusId.toString(),
                    statusName = status?.name ?: "未知状态",
                    statusType = (status?.statusType ?: StatusType.ACTIVE).name,
                    enteredAt = seg.enteredAt.toString(),
                    exitedAt = seg.exitedAt?.toString(),
                    durationSeconds = seconds(seg, now),
                    ongoing = seg.ongoing,
                )
            }
        val byStatus =
            aggregate(segments, now)
                .sortedBy { order[it.statusId] ?: Int.MAX_VALUE }
                .map { agg ->
                    val status = byId[agg.statusId]
                    StatusDurationDto(
                        statusId = agg.statusId.toString(),
                        statusName = status?.name ?: "未知状态",
                        statusType = (status?.statusType ?: StatusType.ACTIVE).name,
                        totalSeconds = agg.totalSeconds,
                        visitCount = agg.visitCount,
                        openCount = agg.openCount,
                        avgSeconds = agg.avgSeconds,
                    )
                }
        return ItemPhaseDurationsResponse(
            itemId = itemId.toString(),
            asOf = now.toString(),
            totalSeconds = segments.sumOf { seconds(it, now) },
            phases = phases,
            byStatus = byStatus,
        )
    }
}

@Service
class PhaseDurationService(
    private val projects: ProjectRepository,
    private val items: ItemRepository,
    private val histories: ItemStatusHistoryRepository,
    private val statuses: StatusRepository,
    private val projectGuard: ProjectGuard,
    private val clock: Clock,
) {
    fun itemDurations(itemId: UUID): ItemPhaseDurationsResponse {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val rows = histories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(listOf(item.objectId!!))
        val projectStatuses = statuses.findByProjectObjectIdOrderByPosition(item.projectObjectId)
        return PhaseDurationMath.itemResponse(
            itemId = item.objectId!!,
            histories = rows,
            fallbackStatusId = item.statusObjectId,
            fallbackEnteredAt = item.createdAt,
            statuses = projectStatuses,
            now = clock.instant(),
        )
    }

    fun projectDurations(key: String): ProjectPhaseDurationsResponse {
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        projectGuard.requireMember(project.objectId!!)
        val now = clock.instant()
        val projectStatuses = statuses.findByProjectObjectIdOrderByPosition(project.objectId!!)
        val byId = projectStatuses.associateBy { it.objectId }
        val order = projectStatuses.withIndex().associate { (i, s) -> s.objectId to i }
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
        val historyByItem = histories.forProject(project.objectId!!).groupBy { it.itemObjectId }
        val allSegments =
            projectItems.flatMap { item ->
                PhaseDurationMath.segments(
                    histories = historyByItem[item.objectId!!] ?: emptyList(),
                    fallbackStatusId = item.statusObjectId,
                    fallbackEnteredAt = item.createdAt,
                )
            }
        val aggregated =
            PhaseDurationMath.aggregate(allSegments, now)
                .filter { it.visitCount > 0 }
                .sortedBy { order[it.statusId] ?: Int.MAX_VALUE }
                .map { agg ->
                    val status = byId[agg.statusId]
                    StatusDurationDto(
                        statusId = agg.statusId.toString(),
                        statusName = status?.name ?: "未知状态",
                        statusType = (status?.statusType ?: StatusType.ACTIVE).name,
                        totalSeconds = agg.totalSeconds,
                        visitCount = agg.visitCount,
                        openCount = agg.openCount,
                        avgSeconds = agg.avgSeconds,
                    )
                }
        return ProjectPhaseDurationsResponse(
            projectKey = project.key,
            asOf = now.toString(),
            statuses = aggregated,
        )
    }
}
