package yangzhou.api.business.relation

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.ItemRelation
import yangzhou.persistence.repository.ItemRelationRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/**
 * spec 0278(YPJ-389):票间通用关联(relates to)——纯阅览关系,与父子/依赖正交:
 * 不进 blocked 判定、不进甘特、不影响可行性/看板/完成处置。
 * 口径(2026-12-12 用户拍板):仅同项目;自关联拒;无序对+kind 唯一(同对同 kind 幂等);
 * 软删不动边但 UI 过滤且建边拒软删对端;物理删靠 FK cascade;双向显示;记活动日志。
 */
@Service
class RelationService(
    private val relations: ItemRelationRepository,
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val projectGuard: ProjectGuard,
    private val activityLogger: yangzhou.api.business.item.ItemActivityLogger,
    private val memberService: yangzhou.api.business.member.MemberService,
) {
    data class RelationDto(
        val relationItemId: UUID, // 行 object_id(删除用)
        val itemId: UUID, // 对端 objectId
        val number: String,
        val title: String,
        val kind: String,
    )

    data class RelationListDto(
        val relations: List<RelationDto>,
    )

    data class CreateRelationRequest(
        val relatedItemId: UUID,
        val kind: String? = null, // 缺省 relates_to;白名单本期仅此一种(CHECK 落库兜底)
    )

    fun list(itemId: UUID): RelationListDto {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 项目内成员可读(与依赖行 6/7 同)
        val project = projects.findByObjectId(item.projectObjectId)
        // 双向收集;软删邻居过滤(全列表类查询同口径;边保留为恢复留路)
        val rows = relations.findByItemObjectId(item.objectId!!) +
            relations.findByRelatedItemObjectId(item.objectId)
        return RelationListDto(
            rows.mapNotNull { row ->
                val otherObjectId =
                    if (row.itemObjectId == item.objectId) row.relatedItemObjectId else row.itemObjectId
                val target = items.findByObjectId(otherObjectId) ?: return@mapNotNull null
                if (target.deletedAt != null) return@mapNotNull null
                RelationDto(
                    relationItemId = row.objectId,
                    itemId = target.objectId,
                    number = "${project?.key}-${target.number}",
                    title = target.title,
                    kind = row.kind,
                )
            }.sortedBy { it.number },
        )
    }

    @Transactional
    fun add(
        itemId: UUID,
        request: CreateRelationRequest,
    ): RelationDto {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // item 级作业(与依赖行 10 同)
        val target = items.findByObjectId(request.relatedItemId) ?: throw BadRequestException("关联 item 不存在")
        if (target.objectId == item.objectId) throw BadRequestException("item 不能关联自己")
        if (target.projectObjectId != item.projectObjectId) throw BadRequestException("关联仅限同项目 item")
        if (target.deletedAt != null) throw BadRequestException("不能关联已删除的 item")
        val kind = request.kind ?: "relates_to"
        // 无序对规范化:小 id 在前,与 uk_item_relation_pair 对齐
        val (x, y) =
            if (item.objectId!! < target.objectId!!) item.objectId!! to target.objectId!! else target.objectId!! to item.objectId!!
        // 幂等:同对同 kind 已存在 → 返回既有行,不重复建、不重复留痕(无序对已规范化,x 侧查找必命中)
        val existing = relations.findByItemObjectId(x).find { it.relatedItemObjectId == y && it.kind == kind }
        val row = existing ?: relations.save(ItemRelation(itemObjectId = x, relatedItemObjectId = y, kind = kind))
        val project = projects.findByObjectId(item.projectObjectId)
        val number = project?.let { "${it.key}-${target.number}" }
        if (existing == null && number != null) {
            activityLogger.log(item.objectId!!, "relation_added", null, number, memberService.current().objectId!!)
        }
        return RelationDto(
            relationItemId = row.objectId,
            itemId = target.objectId,
            number = "${project?.key}-${target.number}",
            title = target.title,
            kind = row.kind,
        )
    }

    @Transactional
    fun remove(rowObjectId: UUID) {
        val row = relations.findByObjectId(rowObjectId) ?: throw NotFoundException("关联不存在")
        // 鉴权锚在行任一端的项目(无序对两端同项目,取 item 端即可)
        val anchor = items.findByObjectId(row.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(anchor.projectObjectId)
        relations.delete(row)
        // 留痕:对端编号;脏数据解析不了则跳过(与依赖同)
        val otherObjectId =
            if (row.relatedItemObjectId == anchor.objectId) row.itemObjectId else row.relatedItemObjectId
        val target = items.findByObjectId(otherObjectId)
        val number = target?.let { t -> projects.findByObjectId(anchor.projectObjectId)?.let { "${it.key}-${t.number}" } }
        if (number != null) {
            activityLogger.log(anchor.objectId!!, "relation_removed", number, null, memberService.current().objectId!!)
        }
    }
}
