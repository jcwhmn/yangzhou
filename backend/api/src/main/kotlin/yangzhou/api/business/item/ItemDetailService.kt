package yangzhou.api.business.item

import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.stereotype.Service
import yangzhou.api.business.attachment.AttachmentResponse
import yangzhou.api.business.attachment.AttachmentService
import yangzhou.api.business.checklist.ChecklistService
import yangzhou.api.business.comment.CommentService
import yangzhou.api.business.dependency.DependencyService
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.release.ReleaseService
import yangzhou.api.business.time.TimeEntryService
import yangzhou.api.error.BadRequestException
import java.util.UUID

/**
 * YPJ-580 S3(spec 0344):详情页首屏聚合——一次 GET 带回票本体 + `include` 指定段(缺省空 = 只返票本体)。
 * 每段形状与各自既有端点**完全一致**(纯聚合,不裁剪不重排),读门由各 service 自带的 requireMember 把关。
 */
@Service
class ItemDetailService(
    private val items: ItemService,
    private val comments: CommentService,
    private val attachments: AttachmentService,
    private val checklists: ChecklistService,
    private val dependencies: DependencyService,
    private val time: TimeEntryService,
    private val releases: ReleaseService,
    private val groups: ItemGroupService,
    private val participants: yangzhou.api.business.participant.ParticipantService,
) {
    /** 可 include 的段名(逗号列表,与 `view=nav` 同风格)。 */
    private val known = setOf("comments", "attachments", "checklist", "dependencies", "time", "release", "subitems", "nav", "participants")

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class ItemDetailDto(
        val item: ItemService.ItemDto,
        val comments: List<CommentService.CommentDto>? = null,
        val attachments: List<AttachmentResponse>? = null,
        val checklist: ChecklistService.ChecklistDto? = null,
        val dependencies: DependencyService.DependencyListDto? = null,
        val time: TimeEntryService.ItemTimeLog? = null,
        val release: ReleaseSectionDto? = null,
        val subitems: List<SubitemIndexDto>? = null,
        val nav: NavDto? = null,
        val participants: List<yangzhou.api.business.participant.ParticipantService.ParticipantDto>? = null,
    )

    /**
     * 子条目段 = **项目全量票的轻量投影**(只带页面用到的 6 字段)。
     * 客户端据此筛直接子、算编号直达命中(YPJ-384)与完成前子树处置(spec 0247)——两者都要全量,
     * 而全量 `ItemDto` 太重(YPJ 实测 1.0MB / 290KB gzip),投影 ~90KB / 12KB gzip。
     */
    data class SubitemIndexDto(
        val itemId: UUID,
        val number: String,
        val title: String,
        val parentItemId: UUID?,
        val status: String,
        val overdue: Boolean,
    )

    /** 右栏 release 段 = 挂接(1 次) + 项目 release 列表(下拉用,客户端自己筛 planned)。 */
    data class ReleaseSectionDto(
        val releaseId: UUID? = null,
        val releases: List<ReleaseService.ReleaseDto>,
    )

    /**
     * 桶内导航的**数据**而非算好的 prev/next(spec 0168 的看板过滤是客户端 localStorage 状态,
     * 服务端算会分叉语义):按客户端同一判定挑桶(board → backlog → planned/active L1 组),回原列表。
     */
    data class NavDto(
        val source: String,
        // YPJ-600(spec 0359 §6-A):桶内列表同看板卡片投影(前端 types.ts Item 同型);board 桶本就窄型,其余桶降型保持一致
        val items: List<ItemService.ItemCardDto> = emptyList(),
        val groupId: UUID? = null,
    )

    fun detail(
        itemId: UUID,
        include: String?,
    ): ItemDetailDto {
        val parts =
            (include ?: "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        val unknown = parts.filterNot { it in known }.distinct()
        if (unknown.isNotEmpty()) throw BadRequestException("未知 include 项:${unknown.joinToString(",")}")
        val wanted = parts.toSet()

        val item = items.get(itemId)
        val key = items.projectKeyOf(itemId)
        val itemObjectId = item.itemId
        return ItemDetailDto(
            item = item,
            comments = if ("comments" in wanted) comments.list(itemId) else null,
            attachments = if ("attachments" in wanted) attachments.list(itemObjectId) else null,
            checklist = if ("checklist" in wanted) checklists.list(itemObjectId) else null,
            dependencies = if ("dependencies" in wanted) dependencies.list(itemId) else null,
            time = if ("time" in wanted) time.listForItem(itemId) else null,
            release = if ("release" in wanted) ReleaseSectionDto(releases.getMembership(itemId).releaseId, releases.list(key)) else null,
            subitems =
            if ("subitems" in wanted) {
                items.list(key).map {
                    SubitemIndexDto(it.itemId, it.number, it.title, it.parentItemId, it.status, it.overdue)
                }
            } else {
                null
            },
            nav = if ("nav" in wanted) nav(item, key) else null,
            participants = if ("participants" in wanted) participants.list(itemId) else null,
        )
    }

    private fun nav(
        item: ItemService.ItemDto,
        key: String,
    ): NavDto {
        val board = groups.board(key).items
        if (board.any { it.itemId == item.itemId }) return NavDto("board", board)
        val backlog = groups.backlog(key).map(ItemService.ItemCardDto::of)
        if (backlog.any { it.itemId == item.itemId }) return NavDto("backlog", backlog)
        for (g in groups.listGroups(key, typeKey = null, level = 1).filter { it.status != "completed" }) {
            val members = groups.items(key, g.groupId).map(ItemService.ItemCardDto::of)
            if (members.any { it.itemId == item.itemId }) return NavDto("group", members, g.groupId)
        }
        return NavDto("none")
    }
}
