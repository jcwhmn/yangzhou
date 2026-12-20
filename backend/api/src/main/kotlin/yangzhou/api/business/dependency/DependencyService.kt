package yangzhou.api.business.dependency

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.LocalDateTime
import java.util.UUID

/**
 * V9-S3 item 依赖:本 item 依赖 depends_on_item;依赖未到终态 → ⛔ 被阻塞。
 * 仅标识+过滤,不强制流转(V9-Q6);增依赖时沿链查环。
 */
@Service
class DependencyService(
    private val dependencies: ItemDependencyRepository,
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val statuses: StatusRepository,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    // spec 0273(YPJ-418):加/删依赖留痕,old/new = 对方编号(解析不了的行跳过留痕)
    private val activityLogger: yangzhou.api.business.item.ItemActivityLogger,
    private val memberService: yangzhou.api.business.member.MemberService,
) {
    data class DependencyDto(
        val dependencyItemId: UUID, // 行 object_id(删除用)
        val itemId: UUID, // 被依赖项 objectId
        val number: String,
        val title: String,
        val statusName: String,
        val final: Boolean,
    )

    data class DependencyListDto(
        val dependencies: List<DependencyDto>,
        val blocked: Boolean,
    )

    fun list(itemId: UUID): DependencyListDto {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        val projectObjectId = item.projectObjectId
        val project = projects.findByObjectId(projectObjectId)
        val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
        val depRows = dependencies.findByItemObjectId(item.objectId!!)
        // YPJ-590(spec 0353 §4-3):被依赖 item 一次批量取回(N+1 → 1)
        val targetById = items.findAllByObjectIdIn(depRows.map { it.dependsOnItemObjectId }.toSet()).associateBy { it.objectId }
        val deps =
            depRows.map { row ->
                val target = targetById[row.dependsOnItemObjectId]
                val status = target?.let { statusById[it.statusObjectId] }
                DependencyDto(
                    dependencyItemId = row.objectId,
                    itemId = target?.objectId ?: UUID(0, 0),
                    number = target?.let { "${project?.key}-${it.number}" } ?: "?",
                    title = target?.title ?: "",
                    statusName = status?.name ?: "?",
                    final = status?.statusType == yangzhou.persistence.StatusType.FINAL,
                )
            }
        return DependencyListDto(deps, blocked = deps.any { !it.final })
    }

    @Transactional
    fun add(
        itemId: UUID,
        dependsOnItemId: UUID,
    ): DependencyDto {
        if (itemId == dependsOnItemId) throw BadRequestException("item 不能依赖自己")
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级作业
        val target = items.findByObjectId(dependsOnItemId) ?: throw BadRequestException("被依赖 item 不存在")
        if (target.projectObjectId != item.projectObjectId) throw BadRequestException("依赖仅限同项目 item")
        val itemObjectIdLong = item.objectId!!
        val targetIdLong = target.objectId!!
        if (dependencies.existsByItemObjectIdAndDependsOnItemObjectId(itemObjectIdLong, targetIdLong)) throw ConflictException("依赖已存在")
        if (reaches(itemObjectIdLong, targetIdLong)) throw BadRequestException("会产生依赖环")
        val saved = dependencies.save(ItemDependency(itemObjectId = itemObjectIdLong, dependsOnItemObjectId = targetIdLong))
        val project = projects.findByObjectId(item.projectObjectId)
        val number = project?.let { "${it.key}-${target.number}" }
        if (number != null) activityLogger.log(itemObjectIdLong, "dependency_added", null, number, memberService.current().objectId!!)
        val status =
            statuses
                .findByProjectObjectIdOrderByPosition(item.projectObjectId)
                .firstOrNull { it.objectId == target.statusObjectId }
        return DependencyDto(
            dependencyItemId = saved.objectId,
            itemId = target.objectId,
            number = "${project?.key}-${target.number}",
            title = target.title,
            statusName = status?.name ?: "?",
            final = status?.statusType == yangzhou.persistence.StatusType.FINAL,
        )
    }

    @Transactional
    fun remove(rowObjectId: UUID) {
        val row = dependencies.findByObjectId(rowObjectId) ?: throw NotFoundException("依赖不存在")
        val item = items.findByObjectId(row.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级作业
        dependencies.delete(row)
        // 留痕:删前取对方编号;项目/目标已不可解析(脏数据)→ 跳过
        val target = items.findByObjectId(row.dependsOnItemObjectId)
        val number = target?.let { t -> projects.findByObjectId(item.projectObjectId)?.let { "${it.key}-${t.number}" } }
        if (number != null) activityLogger.log(item.objectId!!, "dependency_removed", number, null, memberService.current().objectId!!)
    }

    /** YPJ-571(spec 0336):一次遍历同时产出 blocked 集合与 blockedBy 映射(口径 = 原两方法,单一口径)。 */
    data class BlockedSnapshot(
        val blockedIds: Set<UUID>,
        val blockedBy: Map<UUID, List<String>>,
    )

    /**
     * YPJ-571(spec 0336):按调用方已加载的 projectItems + statusById 计算阻塞快照,不重查项目/状态。
     * 谓词与原 blockedItemObjectIds/blockedByMap 逐字一致:前置在未删项目票内且未终态 → 该行 item 被阻塞。
     */
    fun blockedSnapshot(
        projectKey: String,
        projectItems: List<yangzhou.persistence.Item>,
        statusById: Map<UUID, yangzhou.persistence.Status>,
    ): BlockedSnapshot = blockedSnapshot(
        projectKey,
        projectItems,
        statusById,
        dependencies.findByItemObjectIdIn(projectItems.mapNotNull { it.objectId }),
    )

    /** YPJ-600(spec 0359):看板单集——前置票(可能不在看板集)按依赖行定向补查。 */
    fun blockerTargets(itemObjectIds: List<UUID>): List<yangzhou.persistence.Item> {
        if (itemObjectIds.isEmpty()) return emptyList()
        val targetIds = dependencies.findByItemObjectIdIn(itemObjectIds).map { it.dependsOnItemObjectId }.toSet()
        if (targetIds.isEmpty()) return emptyList()
        return items.findAllByObjectIdIn(targetIds).filter { it.deletedAt == null }
    }

    /** YPJ-604(spec 0365):原始依赖行公开——调用方一次取行,blockerTargets 与 blockedSnapshot 复用同一份。 */
    fun dependencyRows(itemObjectIds: List<UUID>): List<ItemDependency> = if (itemObjectIds.isEmpty()) emptyList() else dependencies.findByItemObjectIdIn(itemObjectIds)

    /** YPJ-591(spec 0354):调用方已有依赖行时直接传入,省一次全项目依赖查询。 */
    fun blockedSnapshot(
        projectKey: String,
        projectItems: List<yangzhou.persistence.Item>,
        statusById: Map<UUID, yangzhou.persistence.Status>,
        depRows: List<ItemDependency>,
    ): BlockedSnapshot {
        val itemById = projectItems.associateBy { it.objectId }
        val blockedIds = mutableSetOf<UUID>()
        val blockedBy = mutableMapOf<UUID, MutableList<String>>()
        for (row in depRows) {
            val target = itemById[row.dependsOnItemObjectId] ?: continue
            if (statusById[target.statusObjectId]?.statusType == yangzhou.persistence.StatusType.FINAL) continue
            blockedIds += row.itemObjectId
            blockedBy.getOrPut(row.itemObjectId) { mutableListOf() } += "$projectKey-${target.number}"
        }
        return BlockedSnapshot(blockedIds, blockedBy)
    }

    /** YPJ-472(spec 0290 §2.2):项目内 item → 未完成前置编号列表(看板卡片「等 YPJ-XX」用);无阻塞 = 空列表。 */
    fun blockedByMap(projectObjectId: UUID): Map<UUID, List<String>> {
        val projectKey = projects.findByObjectId(projectObjectId)?.key ?: return emptyMap()
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
        val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
        return blockedSnapshot(projectKey, projectItems, statusById).blockedBy
    }

    /** YPJ-472(spec 0290 §3.2):窄口径开工闸——blocked 票禁拉入/禁迁非终态;终态与整理动作豁免(调用方判)。 */
    fun assertNotBlocked(item: yangzhou.persistence.Item) {
        val blockers = unfinishedBlockerNumbers(item)
        if (blockers.isNotEmpty()) throw ConflictException("存在未完成前置:${blockers.joinToString("、")};完成后自动解锁")
    }

    /** 单票版未完成前置编号(依赖行本身查,不扫全项目)。YPJ-572(spec 0338 D1):过滤软删前置,与 get() 原 blockedSnapshot 口径对齐(软删前置不算阻塞,顺带修 assertNotBlocked 软删误拦)。 */
    fun unfinishedBlockerNumbers(item: yangzhou.persistence.Item): List<String> {
        val rows = dependencies.findByItemObjectId(item.objectId!!)
        if (rows.isEmpty()) return emptyList()
        val project = projects.findByObjectId(item.projectObjectId) ?: return emptyList()
        val targets = items.findAllByObjectIdIn(rows.map { it.dependsOnItemObjectId }).filter { it.deletedAt == null }
        val finalByObjectId =
            statuses
                .findByProjectObjectIdOrderByPosition(item.projectObjectId)
                .associate { it.objectId to (it.statusType == yangzhou.persistence.StatusType.FINAL) }
        return rows.mapNotNull { row ->
            val target = targets.firstOrNull { it.objectId == row.dependsOnItemObjectId } ?: return@mapNotNull null
            if (finalByObjectId[target.statusObjectId] == true) return@mapNotNull null
            "${project.key}-${target.number}"
        }.sorted()
    }

    /** 项目内被阻塞 item 的内部 id 集合(看板列表用;依赖未终态即阻塞,终态自身不算阻塞他人)。 */
    fun blockedItemObjectIds(projectObjectId: UUID): Set<UUID> {
        val projectKey = projects.findByObjectId(projectObjectId)?.key ?: return emptySet()
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
        val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
        return blockedSnapshot(projectKey, projectItems, statusById).blockedIds
    }

    /** YPJ-243(spec 0150):甘特行依赖锚点——successor → 前置中最晚 due(无 due 退 start);FS 语义,供前端点定位(YPJ-244)。 */
    fun predecessorAnchors(projectObjectId: UUID): Map<UUID, LocalDateTime> {
        val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
        return anchorsOf(
            projectItems.associateBy { it.objectId },
            dependencies.findByItemObjectIdIn(projectItems.mapNotNull { it.objectId }),
        )
    }

    /** YPJ-591(spec 0354):锚点纯函数(与 predecessorAnchors 同口径,吃调用方已加载的 items + 依赖行)。 */
    fun anchorsOf(
        itemById: Map<UUID, yangzhou.persistence.Item>,
        depRows: List<ItemDependency>,
    ): Map<UUID, LocalDateTime> = depRows
        .mapNotNull { row ->
            val pred = itemById[row.dependsOnItemObjectId] ?: return@mapNotNull null
            val anchor = pred.dueDate ?: pred.startDate ?: return@mapNotNull null
            row.itemObjectId to anchor
        }.groupBy({ it.first }) { it.second }
        .mapValues { (_, v) -> v.max() }

    /** YPJ-591(spec 0354):甘特一次装配用——同一份 items/statusById/依赖行同时产出 blocked 与锚点。 */
    data class DependencySnapshot(
        val blockedIds: Set<UUID>,
        val anchors: Map<UUID, LocalDateTime>,
    )

    fun snapshot(
        projectKey: String,
        projectItems: List<yangzhou.persistence.Item>,
        statusById: Map<UUID, yangzhou.persistence.Status>,
        depRows: List<ItemDependency>,
    ): DependencySnapshot = DependencySnapshot(
        blockedIds = blockedSnapshot(projectKey, projectItems, statusById, depRows).blockedIds,
        anchors = anchorsOf(projectItems.associateBy { it.objectId }, depRows),
    )

    private fun reaches(
        from: UUID,
        target: UUID,
    ): Boolean {
        var frontier = listOf(from)
        val seen = mutableSetOf<UUID>()
        while (frontier.isNotEmpty()) {
            val next = mutableListOf<UUID>()
            for (node in frontier) {
                if (node == target) return true
                if (!seen.add(node)) continue
                dependencies.findByDependsOnItemObjectId(node).forEach { next.add(it.itemObjectId) }
            }
            frontier = next
        }
        return false
    }
}

data class CreateDependencyRequest(
    val dependsOnItemId: UUID,
)
