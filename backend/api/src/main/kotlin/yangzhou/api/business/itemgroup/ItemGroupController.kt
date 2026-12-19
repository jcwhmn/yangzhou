package yangzhou.api.business.itemgroup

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
import yangzhou.api.business.item.ItemService
import yangzhou.api.general.ConditionalGet
import java.util.UUID

/** 统一组端点(spec 0097 S2):/groups* + 动作 + group-membership;/sprints* 与 PUT /items/{id}/sprint 下线,无兼容层。 */
@RestController
@RequestMapping("/api")
class ItemGroupController(
    private val service: ItemGroupService,
    private val page: GroupPageService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val conditionalGet: ConditionalGet,
) {
    // ---------- 类型 ----------

    @GetMapping("/projects/{key}/group-types")
    fun listTypes(
        @PathVariable key: String,
    ): List<ItemGroupService.GroupTypeDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.listTypes(key)
    }

    @PostMapping("/projects/{key}/group-types")
    @ResponseStatus(HttpStatus.CREATED)
    fun createType(
        @PathVariable key: String,
        @RequestBody request: ItemGroupService.CreateGroupTypeRequest,
    ): ItemGroupService.GroupTypeDto = service.createType(key, request)

    @PatchMapping("/projects/{key}/group-types/{typeKey}")
    fun updateType(
        @PathVariable key: String,
        @PathVariable typeKey: String,
        @RequestBody request: ItemGroupService.UpdateGroupTypeRequest,
    ): ItemGroupService.GroupTypeDto = service.updateType(key, typeKey, request)

    @DeleteMapping("/projects/{key}/group-types/{typeKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteType(
        @PathVariable key: String,
        @PathVariable typeKey: String,
    ) = service.deleteType(key, typeKey)

    @GetMapping("/projects/{key}/group-types/{typeKey}/workflow")
    fun workflow(
        @PathVariable key: String,
        @PathVariable typeKey: String,
    ): List<GroupWorkflowService.GroupStatusDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.workflow(key, typeKey)
    }

    @PutMapping("/projects/{key}/group-types/{typeKey}/workflow")
    fun updateWorkflow(
        @PathVariable key: String,
        @PathVariable typeKey: String,
        @RequestBody requests: List<GroupWorkflowService.StatusTransitionsRequest>,
    ): List<GroupWorkflowService.GroupStatusDto> = service.updateWorkflow(key, typeKey, requests)

    // ---------- 组 ----------

    @GetMapping("/projects/{key}/groups")
    fun listGroups(
        @PathVariable key: String,
        @RequestParam(required = false) type: String?,
        @RequestParam(required = false) level: Int?,
        @RequestParam(required = false) parentId: UUID?,
    ): List<ItemGroupService.GroupDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.listGroups(key, type, level, parentId)
    }

    @PostMapping("/projects/{key}/groups")
    @ResponseStatus(HttpStatus.CREATED)
    fun createGroup(
        @PathVariable key: String,
        @RequestBody request: ItemGroupService.CreateGroupRequest,
    ): ItemGroupService.GroupDto = service.createGroup(key, request)

    @GetMapping("/projects/{key}/groups/{groupId}")
    fun getGroup(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ): ItemGroupService.GroupDto {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.getGroup(key, groupId)
    }

    // YPJ-582 S2(spec 0348):组页首屏聚合(组/类型/组列表/票/workflow/时间线/燃尽一次返回)
    @GetMapping("/projects/{key}/groups/{groupId}/page")
    fun groupPage(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ): GroupPageService.GroupPageDto {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return page.page(key, groupId)
    }

    @GetMapping("/projects/{key}/groups/{groupId}/timeline")
    fun timeline(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ): List<ItemGroupService.GroupTimelineDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.getGroupTimeline(key, groupId)
    }

    @PatchMapping("/projects/{key}/groups/{groupId}")
    fun updateGroup(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
        @RequestBody request: ItemGroupService.UpdateGroupRequest,
    ): ItemGroupService.GroupDto = service.updateGroup(key, groupId, request)

    @DeleteMapping("/projects/{key}/groups/{groupId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteGroup(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ) = service.deleteGroup(key, groupId)

    /** 动作端点:查 currentStatus 出边,无匹配 function → 409「当前状态无此动作」。complete 可带处置计划(spec 0110)。 */
    @PostMapping("/projects/{key}/groups/{groupId}/actions/{function}")
    fun action(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
        @PathVariable function: String,
        @RequestBody(required = false) request: ItemGroupService.GroupActionRequest? = null,
    ): ItemGroupService.GroupDto = service.action(key, groupId, function, request)

    @GetMapping("/projects/{key}/groups/{groupId}/items")
    fun items(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ): List<ItemService.ItemDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.items(key, groupId)
    }

    /** spec 0203(YPJ-331):曾属本组候选(完成处置散落票,重开组拉回段);拉回仍走 PUT group-membership,零新写入口。 */
    @GetMapping("/projects/{key}/groups/{groupId}/former-members")
    fun formerMembers(
        @PathVariable key: String,
        @PathVariable groupId: UUID,
    ): List<ItemGroupService.FormerMemberDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.formerMembers(key, groupId)
    }

    // ---------- 派生视图 ----------

    @GetMapping("/projects/{key}/backlog")
    fun backlog(
        @PathVariable key: String,
    ): List<ItemService.ItemDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.backlog(key)
    }

    @GetMapping("/projects/{key}/board")
    fun board(
        @PathVariable key: String,
        @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<ItemGroupService.BoardDto> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        // YPJ-593(spec 0357):条件 GET —— 命中 304 无体,不装配看板
        return conditionalGet.respond(key, ConditionalGet.PROJECTION_BOARD, ifNoneMatch) { service.board(key) }
    }

    /** 归属替换(按组类型正交):{groupId|null, groupType}。 */
    @PutMapping("/items/{itemId}/group-membership")
    fun replaceMembership(
        @PathVariable itemId: UUID,
        @RequestBody request: ItemGroupService.MembershipRequest,
        // spec 0201(YPJ-329):手工挪/看板拉入/退板统一经此端点,来源原因由服务端判定(请求体不收 reason)
    ): ItemService.ItemDto = service.replaceMembership(itemId, request, reason = "manual")

    /** 看板拉入/退回(spec 0099):{onBoard}。拉入同时挂最早 active sprint;退回同时移出非 completed sprint 成员行。 */
    @PutMapping("/items/{itemId}/board-membership")
    fun boardMembership(
        @PathVariable itemId: UUID,
        @RequestBody request: ItemGroupService.BoardMembershipRequest,
    ): ItemService.ItemDto = service.boardMembership(itemId, request)
}
