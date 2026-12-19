package yangzhou.api.business.item

import jakarta.validation.Valid
import jakarta.validation.constraints.NotEmpty
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.general.ConditionalGet
import java.util.UUID

@RestController
@RequestMapping("/api")
class ItemController(
    private val service: ItemService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val detailService: ItemDetailService,
    private val conditionalGet: ConditionalGet,
) {
    @PostMapping("/projects/{key}/items")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @PathVariable key: String,
        @Valid @RequestBody request: CreateItemRequest,
    ): ItemService.ItemDto {
        projectGuard.requireMember(key) // 行 9:项目内成员可建(viewer 去向强制在 service 内)
        return service.create(
            projectKey = key,
            title = request.title.trim(),
            description = request.description,
            type = request.type,
            parentItemId = request.parentItemId,
            statusItemId = request.statusItemId,
            externalRef = request.externalRef,
            sprintId = request.sprintId,
            estimateValue = request.estimateValue,
            estimateUnit = request.estimateUnit,
            container = request.container,
            reporterItemId = request.reporterItemId,
            requirements = request.requirements.map { ItemService.RequirementDto(it.attribute.trim(), it.minLevel) },
        )
    }

    @GetMapping("/projects/{key}/items")
    fun list(
        @PathVariable key: String,
        // YPJ-575(spec 0339 D3):view=nav 走侧栏轻量投影(契约加法,缺省行为不变)
        @RequestParam(required = false) view: String?,
        @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<Any> {
        projectGuard.requireMember(key) // 行 6/7:项目内成员可读(spec 0182 读门)
        // YPJ-593(spec 0357):条件 GET —— 命中 304 无体,nav 与全量版本元组不串用
        val nav = view == "nav"
        return conditionalGet.respond(key, if (nav) ConditionalGet.PROJECTION_NAV else ConditionalGet.PROJECTION_ITEMS, ifNoneMatch) {
            if (nav) service.listNav(key) else service.list(key)
        }
    }

    /** YPJ-238(spec 0166 §3.1):看板列内箭头排序(move 交换);响应带该列全序。 */
    @PostMapping("/projects/{key}/board-order/move")
    fun moveBoardOrder(
        @PathVariable key: String,
        @RequestBody request: MoveBoardOrderRequest,
    ): ItemService.MoveBoardOrderResponse {
        projectGuard.requireMember(key) // 行 13:看板列间移动,项目内成员可作业
        return service.moveBoardOrder(key, request.itemId, request.dir)
    }

    data class MoveBoardOrderRequest(
        val itemId: UUID,
        val dir: String,
    )

    /** YPJ-279(spec 0169):整列重排——宽容语义(重复后序覆盖/无效忽略/跨列合法),响应带 report。 */
    @PostMapping("/projects/{key}/board-order/apply")
    fun applyBoardOrder(
        @PathVariable key: String,
        @Valid @RequestBody request: ApplyBoardOrderRequest,
    ): ItemService.ApplyBoardOrderResponse {
        projectGuard.requireMember(key) // 行 13:看板作业(整列重排,spec 0182 开放决策 2)
        return service.applyBoardOrder(key, request.itemIds)
    }

    data class ApplyBoardOrderRequest(
        @field:NotEmpty val itemIds: List<UUID>,
    )

    @GetMapping("/items/{itemId}")
    fun get(
        @PathVariable itemId: UUID,
    ): ItemService.ItemDto = service.get(itemId)

    /** YPJ-580 S3(spec 0344):首屏聚合——item + `include=comments,attachments,checklist,dependencies,time,release,subitems,nav`。 */
    @GetMapping("/items/{itemId}/detail")
    fun detail(
        @PathVariable itemId: UUID,
        @RequestParam(required = false) include: String? = null,
    ): ItemDetailService.ItemDetailDto = detailService.detail(itemId, include)

    @PutMapping("/items/{itemId}/requirements")
    fun replaceRequirements(
        @PathVariable itemId: UUID,
        @RequestBody request: ReplaceRequirementsRequest,
    ): ItemService.ItemDto = service.replaceRequirements(
        itemId,
        request.requirements.map { ItemService.RequirementDto(it.attribute.trim(), it.minLevel) },
    )

    @PutMapping("/items/{itemId}/attributes")
    fun replaceAttributes(
        @PathVariable itemId: UUID,
        @RequestBody request: ReplaceItemAttributesRequest,
    ): ItemService.ItemDto = service.replaceAttributes(
        itemId,
        request.values.map { ItemService.ItemAttributeDto(it.attribute.trim(), it.value) },
    )

    /** spec 0197(YPJ-320):item 标签整表替换(名字须为 kind=label 词表)。 */
    /** YPJ-322(spec 0269 b):项目级在用标签计数，供详情页标签下拉「在用优先」排序。 */
    @GetMapping("/projects/{key}/labels")
    fun projectLabels(
        @PathVariable key: String,
    ): List<ItemService.LabelUsageDto> {
        projectGuard.requireMember(key)
        return service.projectLabels(key)
    }

    @PutMapping("/items/{itemId}/labels")
    fun replaceLabels(
        @PathVariable itemId: UUID,
        @RequestBody request: ReplaceLabelsRequest,
    ): ItemService.ItemDto = service.replaceLabels(itemId, request.labels)

    @PutMapping("/items/{itemId}/assignee")
    fun assign(
        @PathVariable itemId: UUID,
        @RequestBody request: AssigneeRequest,
    ): ItemService.ItemDto = service.assign(itemId, request.assigneeItemId, request.force)

    /** spec 0290(YPJ-470):改报告人(专用端点,镜像 assignee;null/缺字段 → 400)。 */
    @PutMapping("/items/{itemId}/reporter")
    fun setReporter(
        @PathVariable itemId: UUID,
        @RequestBody request: ReporterRequest,
    ): ItemService.ItemDto = service.setReporter(itemId, request.reporterItemId)

    @GetMapping("/items/{itemId}/activity")
    fun activity(
        @PathVariable itemId: UUID,
    ) = service.activity(itemId)

    @DeleteMapping("/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable itemId: UUID,
    ) = service.delete(itemId)

    /** YPJ-407(spec 0267):移出子条目(解除父子,幂等)。 */
    @DeleteMapping("/items/{itemId}/parent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun detachParent(
        @PathVariable itemId: UUID,
    ) = service.detachParent(itemId)

    @PatchMapping("/items/{itemId}")
    fun update(
        @PathVariable itemId: UUID,
        @RequestBody request: UpdateItemRequest,
    ): ItemService.ItemDto = service.update(
        itemId,
        request.title,
        request.description,
        request.type,
        request.statusItemId,
        request.parentItemId,
        request.startDate,
        request.dueDate,
        request.priority,
        request.estimateValue,
        request.estimateUnit,
        request.closeReason,
        request.closeNote,
        request.promoteOpenChildren,
    )
}
