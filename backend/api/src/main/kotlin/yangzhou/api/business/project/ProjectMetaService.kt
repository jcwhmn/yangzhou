package yangzhou.api.business.project

import org.springframework.stereotype.Service
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.itemtype.ItemTypeService
import yangzhou.api.business.milestone.MilestoneService
import yangzhou.api.business.projectmember.ProjectMemberService

/**
 * YPJ-580 S2(spec 0344):详情页首屏的项目级 7 项合并成一次 GET,省 6 条请求。
 * 每段形状与各自既有端点完全一致(纯聚合,不裁剪、不重排);读门由 controller 的 requireMember 把关。
 */
@Service
class ProjectMetaService(
    private val projects: ProjectService,
    private val attributes: AttributeService,
    private val groups: ItemGroupService,
    private val milestones: MilestoneService,
    private val itemTypes: ItemTypeService,
    private val members: ProjectMemberService,
    private val items: ItemService,
) {
    data class ProjectMetaDto(
        val project: ProjectService.ProjectDto,
        val attributes: List<AttributeService.AttributeDto>,
        /** level-1 组(= sprint 语义),同 `GET /groups?level=1`。 */
        val sprints: List<ItemGroupService.GroupDto>,
        val milestones: List<MilestoneService.MilestoneDto>,
        val itemTypes: List<ItemTypeService.ItemTypeDto>,
        val members: List<ProjectMemberService.MemberDto>,
        val labels: List<ItemService.LabelUsageDto>,
    )

    fun get(key: String): ProjectMetaDto = ProjectMetaDto(
        project = projects.get(key),
        attributes = attributes.list(),
        sprints = groups.listGroups(key, typeKey = null, level = 1),
        milestones = milestones.list(key),
        itemTypes = itemTypes.list(key),
        members = members.list(key),
        labels = items.projectLabels(key),
    )
}
