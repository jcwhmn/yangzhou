package yangzhou.api.business.project

import org.springframework.stereotype.Service
import yangzhou.api.business.favorite.FavoriteService
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.release.ReleaseService

/**
 * YPJ-582 S3(spec 0348):项目页常驻外壳(chrome)聚合——侧栏导航树 + release 列表 + 本项目是否已收藏。
 *
 * 只组合既有 service 的既有方法。项目开关/状态/里程碑已在 `GET /meta`(S1),故不重复进 chrome。
 * `groups`/`groupTypes` 是侧栏 Sprint 段的数据(前端组装树),曾由 `listGroupTree` 自拉 2 条,现随 chrome 一次回。
 */
@Service
class ProjectChromeService(
    private val items: ItemService,
    private val releases: ReleaseService,
    private val favorites: FavoriteService,
    private val groups: ItemGroupService,
) {
    data class ProjectChromeDto(
        /** 侧栏导航树(同 `GET /items?view=nav` 的轻量投影)。 */
        val nav: List<ItemService.ItemNavDto>,
        val releases: List<ReleaseService.ReleaseDto>,
        /** 当前成员对本项目是否已收藏(替掉项目页那条 `/api/favorites` 全量列表)。 */
        val favorite: Boolean,
        /** 全项目组(侧栏 Sprint 段建树用;原前端 `/groups`)。 */
        val groups: List<ItemGroupService.GroupDto> = emptyList(),
        /** 组类型(level 双向表;原前端 `/group-types`)。 */
        val groupTypes: List<ItemGroupService.GroupTypeDto> = emptyList(),
    )

    fun get(key: String): ProjectChromeDto = ProjectChromeDto(
        nav = items.listNav(key),
        releases = releases.list(key),
        favorite = favorites.isFavorite(key),
        groups = groups.listGroups(key, null),
        groupTypes = groups.listTypes(key),
    )
}
