package yangzhou.api.business.itemgroup

import org.springframework.stereotype.Service
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.metrics.BurndownResponse
import yangzhou.api.business.metrics.MetricsService
import java.util.UUID

/**
 * YPJ-582 S2(spec 0348):sprint/组页首屏聚合——一次请求带回组页所需的全部数据。
 *
 * 只做组合,不新写查询语义:每个字段都来自既有 service 的既有方法(切片边界不变)。
 * `burndown` 在组无起止日期时返回 null(frontend 渲染既有空态文案),**不再让客户端去打
 * `/metrics/burndown` 拿 400**(该端点的 400 契约与单测保持不动)。
 */
@Service
class GroupPageService(
    private val groups: ItemGroupService,
    private val metrics: MetricsService,
) {
    data class GroupPageDto(
        val group: ItemGroupService.GroupDto,
        /** 组类型显示名(按钮文案「开始{类型名}」);类型缺失为 null。 */
        val typeName: String? = null,
        /** 类型 level(1 = 叶层判据,替代前端单拉的 group-types)。 */
        val typeLevel: Int? = null,
        /** 全项目组列表(处置目标树/建父组用;原 `/groups` 那条)。 */
        val groups: List<ItemGroupService.GroupDto>,
        val items: List<ItemService.ItemDto>,
        val workflow: List<GroupWorkflowService.GroupStatusDto>,
        val timeline: List<ItemGroupService.GroupTimelineDto>,
        val burndown: BurndownResponse? = null,
        /** L+1 类型的显示名(选择器标额);无上层类型为 null(=平面项目,不渲染). */
        val parentTypeName: String? = null,
        /** 上层组候选(原前端 `listParentCandidates` 自拉的那条 `/groups` + `/group-types`). */
        val parentCandidates: List<ItemGroupService.GroupDto> = emptyList(),
    )

    fun page(
        key: String,
        groupId: UUID,
    ): GroupPageDto {
        val g = groups.getGroup(key, groupId)
        val types = groups.listTypes(key)
        val type = types.find { it.typeKey == g.typeKey }
        val up = type?.level?.let { lv -> types.find { it.level == lv + 1 } }
        val allGroups = groups.listGroups(key, null)
        return GroupPageDto(
            group = g,
            typeName = type?.name,
            typeLevel = type?.level,
            groups = allGroups,
            items = groups.items(key, groupId),
            workflow = groups.workflow(key, g.typeKey),
            timeline = groups.getGroupTimeline(key, groupId),
            burndown = if (g.startDate != null && g.endDate != null) metrics.burndown(key, g.groupId) else null,
            parentTypeName = up?.name,
            parentCandidates = up?.let { u -> allGroups.filter { it.typeKey == u.typeKey } } ?: emptyList(),
        )
    }
}
