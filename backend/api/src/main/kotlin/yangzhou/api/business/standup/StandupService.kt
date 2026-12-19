package yangzhou.api.business.standup

import org.springframework.stereotype.Service
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.persistence.repository.ItemActivityRepository
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * V9-S4 每日站会:按人三组(昨日完成/今日名下/阻塞中),自然日窗口,范围 = workspace 全项目。
 * doneYesterday = 本人是 assignee 且昨日(自然日)有 status_changed 推进;
 * today = 本人是 assignee 且非终态;blocked = 本人是 assignee 且依赖未清。
 */
@Service
class StandupService(
    private val projects: ProjectRepository,
    private val items: ItemRepository,
    private val statuses: StatusRepository,
    private val members: MemberRepository,
    private val activities: ItemActivityRepository,
    private val dependencies: ItemDependencyRepository,
    private val memberService: MemberService,
    private val adminGuard: AdminGuard,
) {
    fun standup(memberObjectId: UUID?): StandupDto {
        // YPJ-443(spec 0284 §3.2.2):站会仅本人 ∨ admin;未认证他人的 member 参数统一 403,不泄露成员存在性
        val me = memberService.current()
        if (memberObjectId != null && memberObjectId != me.objectId && !adminGuard.isAdmin()) {
            throw ForbiddenException("仅可查看本人站会")
        }
        val member =
            memberObjectId?.let { members.findByObjectId(it) ?: throw NotFoundException("成员不存在") }
                ?: me
        val memberObjectId = member.objectId!!
        val zone = ZoneId.systemDefault()
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant()
        val yesterdayStart = todayStart.minus(Duration.ofDays(1))
        val movedYesterday =
            activities
                .findByKindAndCreatedAtBetween("status_changed", yesterdayStart, todayStart)
                .map { it.itemObjectId }
                .toSet()

        // YPJ-594(spec 0355):按 assignee 窄查询取代「遍历全项目 → 内存筛 assignee」;顺序保持原「项目顺序 → 编号」
        val projectOrder = projects.findAll().mapNotNull { p -> p.objectId?.let { it to p.key } }
        val orderById = projectOrder.withIndex().associate { (i, p) -> p.first to i }
        val keyById = projectOrder.toMap()
        val mine =
            items.findByAssigneeObjectIdAndDeletedAtIsNull(member.objectId!!)
                .sortedWith(compareBy({ orderById[it.projectObjectId] ?: Int.MAX_VALUE }, { it.number }))
        val preds = if (mine.isEmpty()) emptyList() else dependencies.findByItemObjectIdIn(mine.mapNotNull { it.objectId })
        val predById =
            if (preds.isEmpty()) {
                emptyMap()
            } else {
                items
                    .findAllByObjectIdIn(preds.map { it.dependsOnItemObjectId }.toSet())
                    .filter { it.deletedAt == null }
                    .associateBy { it.objectId }
            }
        val statusById =
            statuses
                .findAllByObjectIdIn((mine.map { it.statusObjectId } + predById.values.map { it.statusObjectId }).toSet())
                .associateBy { it.objectId }
        // 阻塞 = 前置票(未删)未终态;语义同 DependencyService.blockedSnapshot,只对本人票取前置
        val blockedIds =
            preds
                .filter { row ->
                    val target = predById[row.dependsOnItemObjectId] ?: return@filter false // 前置已删/不存在 = 不阻塞
                    statusById[target.statusObjectId]?.statusType != yangzhou.persistence.StatusType.FINAL
                }.map { it.itemObjectId }
                .toSet()

        val done = mutableListOf<StandupItemDto>()
        val today = mutableListOf<StandupItemDto>()
        val blocked = mutableListOf<StandupItemDto>()

        for (item in mine) {
            val status = statusById[item.statusObjectId] ?: continue
            val dto =
                StandupItemDto(
                    itemId = item.objectId,
                    number = "${keyById[item.projectObjectId] ?: "?"}-${item.number}",
                    projectKey = keyById[item.projectObjectId] ?: "?",
                    title = item.title,
                    statusName = status.name,
                )
            val iid = item.objectId!!
            if (iid in movedYesterday) done.add(dto)
            if (status.statusType != yangzhou.persistence.StatusType.FINAL) {
                today.add(dto)
                if (iid in blockedIds) blocked.add(dto)
            }
        }
        return StandupDto(member.objectId, member.displayName, done, today, blocked)
    }
}

data class StandupItemDto(
    val itemId: UUID,
    val number: String,
    val projectKey: String,
    val title: String,
    val statusName: String,
)

data class StandupDto(
    val memberId: UUID,
    val displayName: String,
    val doneYesterday: List<StandupItemDto>,
    val today: List<StandupItemDto>,
    val blocked: List<StandupItemDto>,
)
