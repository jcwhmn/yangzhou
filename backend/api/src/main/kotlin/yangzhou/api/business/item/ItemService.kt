package yangzhou.api.business.item

import jakarta.validation.constraints.NotBlank
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.workday.WorkdayCalculator
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.general.DisplayEnum
import yangzhou.api.general.requireValid
import yangzhou.markdown.ContentSurface
import yangzhou.markdown.MarkdownContentValidator
import yangzhou.persistence.Item
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.Requirement
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemGroupTypeRepository
import yangzhou.persistence.repository.ItemNumberRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemTreeRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MilestoneItemRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.RequirementRepository
import yangzhou.persistence.repository.StatusRepository
import yangzhou.persistence.repository.TimeEntryRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

/** Item:项目内递增编号(key-N)、type 属性、parentObjectId 同质树、自由迁移(ADR-0002)。 */
@Service
class ItemService(
    private val projects: ProjectRepository,
    private val itemRepo: ItemRepository,
    private val statuses: StatusRepository,
    private val requirementRepo: RequirementRepository,
    private val itemAttributes: yangzhou.persistence.repository.ItemAttributeRepository,
    private val itemLabels: yangzhou.persistence.repository.ItemLabelRepository,
    private val definitions: AttributeDefinitionRepository,
    private val numbering: ItemNumberRepository,
    private val itemTree: ItemTreeRepository,
    private val itemTypes: ItemTypeRepository,
    private val workflow: yangzhou.api.business.workflow.WorkflowService,
    private val members: yangzhou.persistence.repository.MemberRepository,
    private val memberService: yangzhou.api.business.member.MemberService,
    private val projectMembers: yangzhou.api.business.projectmember.ProjectMemberService,
    private val activityRepo: yangzhou.persistence.repository.ItemActivityRepository,
    private val activityLogger: ItemActivityLogger,
    private val historyRepo: yangzhou.persistence.repository.ItemStatusHistoryRepository,
    private val gitRefs: ItemGitRefRepository,
    private val feasibilityService: yangzhou.api.business.feasibility.FeasibilityService,
    private val dependencyService: yangzhou.api.business.dependency.DependencyService,
    private val dependencies: yangzhou.persistence.repository.ItemDependencyRepository,
    private val boardOrders: yangzhou.persistence.repository.BoardItemOrderRepository,
    private val groups: ItemGroupRepository,
    private val groupTypes: ItemGroupTypeRepository,
    private val lookupCache: yangzhou.api.cache.LookupCache, // YPJ-586:sprint 归属与状态读走 574 缓存
    private val memberships: ItemGroupMemberRepository,
    private val notificationService: yangzhou.api.business.notification.NotificationService,
    private val nominationService: yangzhou.api.business.nomination.NominationService, // YPJ-658:认领/改派作废 pending 提名
    // YPJ-612(spec 0373):内容规范校验(纯 Kotlin 模块,零 Spring)
    private val contentValidator: MarkdownContentValidator,
    // YPJ-595(spec 0356):assign/update 的通知与活动行改为提交后执行(AFTER_COMMIT)
    private val effects: yangzhou.api.general.event.PostCommitEffects,
    private val memberHistory: yangzhou.persistence.repository.ItemGroupMemberHistoryRepository,
    private val milestoneItems: MilestoneItemRepository,
    private val itemFinalize: ItemFinalizeService,
    private val timeEntries: yangzhou.persistence.repository.TimeEntryRepository,
    // @Lazy 破环:itemgroup→item 既有依赖,spec 0182 起反向需要拉入语义(仅 viewer 建号直落调用)
    @Lazy private val itemGroups: yangzhou.api.business.itemgroup.ItemGroupService,
    // YPJ-384(spec 0260):父组终态判定用组 workflow;GroupWorkflowService 无反向依赖,不需 @Lazy
    private val groupWorkflow: yangzhou.api.business.itemgroup.GroupWorkflowService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val rescheduleService: yangzhou.api.business.dependency.RescheduleService, // YPJ-212(spec 0416)
    private val participantService: yangzhou.api.business.participant.ParticipantService, // spec 0424
    private val clock: Clock,
) {
    companion object {
        /** YPJ-474(spec 0291):每人并行上限(v1 固定 2,项目级不可配;票面拍板)。 */
        private const val PERSON_WIP_LIMIT = 2

        /** YPJ-559(spec 0330):In Review 列不计入人 WIP(本项目三态工作流固定列名;列名可配置化另票)。 */
        private const val IN_REVIEW_STATUS_NAME = "In Review"
    }

    /** YPJ-571(spec 0336):list() 过滤范围。NON_BACKLOG = BACKLOG 谓词的补集(看板无 active 分支单次调用)。 */
    enum class ListScope { ALL, BACKLOG, NON_BACKLOG }
    data class RequirementDto(
        val attribute: String,
        val minLevel: Int?,
    )

    data class ItemAttributeDto(
        val attribute: String,
        val value: String,
    )

    data class GitRefDto(
        val kind: String,
        val repo: String,
        val ref: String,
        val url: String?,
        val state: String?,
    )

    data class ItemDto(
        val itemId: UUID,
        val number: String,
        val title: String,
        val description: String?,
        val type: String,
        val status: String,
        val assignee: String?,
        /** spec 0290(YPJ-470):报告人显示名;null=未记录(历史空行/报告人被删) */
        val reporter: String? = null,
        val reporterColor: String? = null,
        val parentItemId: UUID?,
        val parentNumber: String? = null,
        val externalRef: String?,
        val requirements: List<RequirementDto>,
        val attributes: List<ItemAttributeDto> = emptyList(),
        val labels: List<String> = emptyList(), // spec 0197(YPJ-320):标签名,字典序;不进引擎
        val gitRefs: List<GitRefDto> = emptyList(),
        val assigneeColor: String? = null,
        /** YPJ-311(spec 0191):负责人为停用成员(前端「负责人已停用」chip);复职即 false */
        val assigneeDisabled: Boolean = false,
        val dueSoon: Boolean = false,
        val startDate: String? = null,
        val dueDate: String? = null,
        val overdue: Boolean = false,
        val feasSignal: String? = null,
        val blocked: Boolean = false,
        val blockedBy: List<String> = emptyList(), // YPJ-472(spec 0290 §2.2):未完成前置编号(看板卡片「等 YPJ-XX」);仅批量端点填
        val priority: String? = null,
        val estimateValue: Double? = null, // YPJ-186(spec 0128):预估快照
        val estimateUnit: String? = null,
        val container: Boolean = false, // spec 0276(YPJ-421):有未删子票的父票(派生,不落库)
        val createdAt: String? = null,
        val sprintId: UUID? = null,
        val sprintName: String? = null,
        val boardOrder: Int? = null, // YPJ-238(spec 0166):看板排序记忆(null=未排过,前端沉底)
        val onBoard: Boolean = false,
        val closeReason: String? = null, // YPJ-274(spec 0167):终态票恒非空(done 缺省);null=未处于终态
        val closeNote: String? = null,
        val autoAssignedSprintName: String? = null, // YPJ-120 仅 PATCH 触发自动挂载时非空
        val warnings: List<String> = emptyList(), // YPJ-243(spec 0150):互算警告,仅 PATCH 响应携带
        /** 票 2(US-M7):gate 多归属回显,仅详情回填(列表批量代价高)。 */
        val milestoneIds: List<UUID> = emptyList(),
        /** YPJ-182(spec 0130):时间合计(分钟),仅列表填充;口径同 minutesOf。 */
        val totalMinutes: Long = 0,
        /** YPJ-132(spec 0171):生命周期时刻,纯派生(与甘特 0150 同口径);详情/列表均填。 */
        val startedAt: String? = null,
        val completedAt: String? = null,
    )

    /**
     * YPJ-600(spec 0359 §6-A):看板卡片投影——恰好前端 `web/app/p/[key]/types.ts` Item 消费的 23 字段;
     * 详情 nav 桶复用同一投影(前端同型)。加字段前先确认看板真读:board 响应体曾因 `description` 独占 65.7%。
     */
    data class ItemCardDto(
        val itemId: UUID,
        val number: String,
        val title: String,
        val status: String,
        val assignee: String?,
        val assigneeColor: String?,
        val assigneeDisabled: Boolean,
        val parentItemId: UUID?,
        val parentNumber: String?,
        val requirements: List<RequirementDto>,
        val labels: List<String>,
        val feasSignal: String?,
        val dueDate: String?,
        val overdue: Boolean,
        val dueSoon: Boolean,
        val estimateValue: Double?,
        val estimateUnit: String?,
        val boardOrder: Int?,
        val blocked: Boolean,
        val blockedBy: List<String>,
        val container: Boolean, // YPJ-649(spec 0396):看板卡片「伞票」标记(派生,同 ItemDto.container)
        val sprintName: String?,
        val closeReason: String?,
        val closeNote: String?,
    ) {
        companion object {
            /** 字段白名单单点(spec 0359 §6-A)。 */
            fun of(d: ItemDto) = ItemCardDto(
                itemId = d.itemId,
                number = d.number,
                title = d.title,
                status = d.status,
                assignee = d.assignee,
                assigneeColor = d.assigneeColor,
                assigneeDisabled = d.assigneeDisabled,
                parentItemId = d.parentItemId,
                parentNumber = d.parentNumber,
                requirements = d.requirements,
                labels = d.labels,
                feasSignal = d.feasSignal,
                dueDate = d.dueDate,
                overdue = d.overdue,
                dueSoon = d.dueSoon,
                estimateValue = d.estimateValue,
                estimateUnit = d.estimateUnit,
                boardOrder = d.boardOrder,
                blocked = d.blocked,
                blockedBy = d.blockedBy,
                container = d.container,
                sprintName = d.sprintName,
                closeReason = d.closeReason,
                closeNote = d.closeNote,
            )
        }
    }

    @Transactional
    fun create(
        projectKey: String,
        title: String,
        description: String?,
        type: String,
        parentItemId: UUID?,
        statusItemId: UUID?,
        requirements: List<RequirementDto>,
        externalRef: String? = null,
        sprintId: UUID? = null,
        estimateValue: String? = null,
        estimateUnit: String? = null,
        container: Boolean = false,
        reporterItemId: UUID? = null,
    ): ItemDto {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        projectGuard.requireMember(project.objectId!!) // 行 7:项目内成员可建(池∪角色∪admin)
        contentValidator.requireValid(ContentSurface.DESCRIPTION, description, "description") // YPJ-612:建票前 fail-fast
        val editor = projectGuard.isEditor(project) // 行 9/R7:viewer 去向强制判定
        // 行 9/R7:viewer 去向强制判定;YPJ-384 带父创建时 sprintId 被忽略,不适用(组籍由后端按父派生)
        if (!editor && sprintId != null && parentItemId == null) throw ForbiddenException("viewer/池成员建 item 仅看板去向,归置由 editor 评审")
        // YPJ-186(spec 0128):预估解析先于取号锁(fail fast);required=立票必须非空
        val estimate = EstimateInput.parse(estimateValue, estimateUnit)
        // spec 0276(YPJ-421):container 声明仅作建票预估豁免(不落库;父票身份派生自有子票)
        if (project.estimateRequired && !container && (estimate == null || estimate.first == null)) {
            throw BadRequestException("本项目立票必须填预估(父票可声明 container 免填)")
        }
        // YPJ-177(spec 0123):type 校验改查项目级定义(白名单退役,CK 已放开)
        if (itemTypes.findByProjectObjectIdAndTypeKey(project.objectId!!, type) == null) {
            throw BadRequestException("type 取值非法")
        }
        val projectObjectId = project.objectId!!

        // spec 0290(YPJ-470):报告人——缺省=当前用户(代录时显式传他人);虚拟/池外成员同 assignee 口径拒绝
        val reporterObjectId =
            reporterItemId?.let { mid ->
                val member = members.findByObjectId(mid) ?: throw NotFoundException("成员不存在")
                projectMembers.assertAssignable(projectObjectId, member.objectId!!)
                member.objectId!!
            } ?: memberService.current().objectId!!

        // YPJ-128:nextNumber 的 UPDATE project 即本事务第一把锁——锁序统一 project→item(spec 0096)
        val number = numbering.nextNumber(projectObjectId) // 原子取号,行锁防并发重号

        val status =
            when {
                statusItemId != null ->
                    statuses.findByProjectObjectIdAndObjectId(projectObjectId, statusItemId)
                        ?: throw BadRequestException("状态不属于该项目")
                else ->
                    statuses
                        .findByProjectObjectIdOrderByPosition(projectObjectId)
                        .let { list -> list.filter { it.statusType == StatusType.START }.minByOrNull { it.position } ?: list.firstOrNull() }
                        ?: throw ConflictException("项目无状态")
            }

        // YPJ-384(spec 0260):带父创建 → 组籍按父派生(请求 sprintId 一律忽略);父组终态 → 409(0261 不变量的显式兑底)
        val parentGroup =
            parentItemId?.let {
                val parent = itemRepo.findByObjectId(it) ?: throw BadRequestException("父 item 不存在")
                if (parent.projectObjectId != project.objectId) throw BadRequestException("父 item 不属于该项目")
                val level1 = level1Key(projectObjectId)
                memberships.findByItemObjectIdIn(listOf(parent.objectId!!))
                    .firstOrNull { m -> groups.findByProjectObjectIdAndObjectId(projectObjectId, m.groupObjectId)?.type == level1 }
                    ?.let { m -> groups.findByProjectObjectIdAndObjectId(projectObjectId, m.groupObjectId)!! }
                    ?.also { g ->
                        val gt = groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, g.type)
                        if (gt != null && groupWorkflow.statusType(gt, g.status) == StatusType.FINAL) {
                            throw ConflictException("父条目在已完成组「${g.name}」,不能加子条目")
                        }
                    }
            }

        val item =
            itemRepo.save(
                Item(
                    projectObjectId = projectObjectId,
                    number = number,
                    title = title,
                    description = description,
                    type = type,
                    parentObjectId = parentItemId,
                    externalRef = externalRef,
                    statusObjectId = status.objectId,
                    estimateValue = estimate?.first,
                    estimateUnit = estimate?.second,
                    reporterObjectId = reporterObjectId,
                    createdByObjectId = memberService.current().objectId!!,
                ),
            )
        val itemId = item.objectId!!
        resolveRequirements(project.workspaceObjectId, requirements).forEach { (defId, minLevel) ->
            requirementRepo.save(Requirement(itemObjectId = itemId, attributeDefinitionObjectId = defId, minLevel = minLevel))
        }
        logActivity(itemId, "created", null, title, memberService.current().objectId!!)
        historyRepo.save(
            ItemStatusHistory(
                itemObjectId = itemId,
                toStatusObjectId = status.objectId!!,
                source = "created",
                actorMemberObjectId = memberService.current().objectId!!,
            ),
        )
        feasibilityService.recomputeProjectSignal(projectObjectId) // V9-S1
        if (parentItemId != null) { // YPJ-384(spec 0260):组籍恒随父(无组籍 → 不挂,backlog);请求 sprintId 忽略(组籍不再是调用方归置动作,viewer 403 不适用);跳过 !editor 直落看板(防漂移到最早 active 组/S0)
            parentGroup?.let { g ->
                memberships.save(ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = itemId))
                memberHistory.recordAdd(
                    g.objectId!!,
                    itemId,
                    clock.instant(),
                    addedReason = "created",
                    actorMemberObjectId = memberService.current().objectId,
                )
                if (groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, g.type)?.timed == true) {
                    applySprintPullSchedule(item, null, null)
                }
            }
        } else { // 无父创建:现状完全不变
            if (sprintId != null) { // YPJ-56:创建时初始归属,校验同 assignItem(sprint 归属该项目;completed 拒);同事务,负例下 item 不落库
                val sprint =
                    groups.findByProjectObjectIdAndObjectId(projectObjectId, sprintId)
                        ?.takeIf { it.type == level1Key(projectObjectId) } // spec 0100 切片B:只认 level-1 组
                        ?: throw NotFoundException("sprint 不存在")
                if (sprint.status == "completed") throw ConflictException("sprint 已完成,不能指派")
                memberships.save(ItemGroupMember(groupObjectId = sprint.objectId!!, itemObjectId = itemId))
                memberHistory.recordAdd(
                    sprint.objectId!!,
                    itemId,
                    clock.instant(),
                    addedReason = "created",
                    actorMemberObjectId = memberService.current().objectId,
                ) // YPJ-54 留痕(同事务,负例不落库语义不变)
                // YPJ-216(spec 0164):timed sprint 拉入排期守卫(同事务,负例不落库)
                if (groupTypes.findByProjectObjectIdAndTypeKey(projectObjectId, sprint.type)?.timed == true) {
                    applySprintPullSchedule(item, null, null)
                }
            }
            if (!editor) { // 行 9/R7 直落:viewer 建号必入看板(拉入语义零复制;无 sprint 可挂 409 时同事务整体回滚)
                itemGroups.boardMembershipInternal(item.objectId!!, yangzhou.api.business.itemgroup.ItemGroupService.BoardMembershipRequest(onBoard = true))
            }
        }
        return getSlim(item.objectId)
    }

    /** YPJ-238(spec 0166 §3.1):看板列内箭头排序——与相邻项交换位次,至多 2 行 position 写;响应带该列全序。
     * YPJ-285:可见口径对齐看板展示(仅 active sprint 成员 ∨ onBoard)——planned 组成员不上板,不参与交换。
     * YPJ-286:project 行锁串行化(166 多用户前置;锁序 spec 0096——第一把锁必须是 project 行)。 */
    @Transactional
    fun moveBoardOrder(
        projectKey: String,
        itemId: UUID,
        dir: String,
    ): MoveBoardOrderResponse {
        val direction = DisplayEnum.parse<BoardMoveDirection>(dir)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        projects.lockByObjectId(project.objectId!!) // YPJ-286:并发防护(丢更新竞态),锁序同上
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        if (item.projectObjectId != project.objectId) throw NotFoundException("item 不属于该项目")
        // 列 = 该 item 当前 status 的看板可见子集;buildCtx 按传入列表取成员关系,不扫全项目
        val column = itemRepo.findByProjectObjectIdAndStatusObjectId(project.objectId!!, item.statusObjectId)
        val ctx = buildCtx(project, column)
        // YPJ-285:currentSprint 含 planned 成员(backlog 谓词语义),但看板只展示 active 成员(spec 0117)——交换判定必须对齐展示口径
        val visible = column.filter { it.onBoard || ctx.currentSprint[it.objectId]?.status == "active" }
        val rowList = boardOrders.findByItemObjectIdIn(visible.mapNotNull { it.objectId })
        val rows = rowList.associateBy { it.itemObjectId }
        // 显示序(含未排:沉底按编号);边界/交换判定一律基于此列表,不用未排序的 visible
        val ordered =
            visible.sortedWith(
                compareBy(
                    { rows[it.objectId]?.position ?: Int.MAX_VALUE },
                    { it.number },
                ),
            )
        val idx = ordered.indexOfFirst { it.objectId == itemId }
        val j = idx + if (direction == BoardMoveDirection.UP) -1 else 1
        if (idx < 0 || j < 0 || j >= ordered.size) return response(statusName(ctx, item), ordered)
        // 首次触碰未排序列:未排行按显示序一次性物化(此后每次 move 恒为双行 swap;边界无操作零写入)
        // position 为列内稀疏 Int,逼近 Int.MAX_VALUE 需全列重编——当前数据规模不可能,不做投机防御(YPJ-285 review #4)
        var next = (rowList.maxOfOrNull { it.position } ?: -1) + 1
        val mutableRows = rows.toMutableMap()
        // ordered 已保证未排段在尾部且按 number 升序,无需再 sortedBy(YPJ-285 review #3)
        for (it in ordered.filter { it.objectId !in rows }) {
            mutableRows[it.objectId!!] = saveRow(it, project.objectId!!, next)
            next++
        }
        // 纯双行 swap(两行此时均已物化);写入前显式缓存双方原 position(YPJ-285 review #2)
        val movingRow = mutableRows[ordered[idx].objectId]!!
        val neighborRow = mutableRows[ordered[j].objectId]!!
        val movingPos = movingRow.position
        val neighborPos = neighborRow.position
        saveRow(movingRow, neighborPos)
        saveRow(neighborRow, movingPos)
        // ordered 传入的是写前快照,response() 按写后新鲜位次重查重排,无须就地改序
        return response(statusName(ctx, item), ordered)
    }

    private fun statusName(
        ctx: ItemCtx,
        item: Item,
    ): String = ctx.statusById[item.statusObjectId]?.name ?: ""

    /** YPJ-279(spec 0169):整列重排——宽容语义:重复后序覆盖、无效忽略、跨列逐列重写;未列入成员保持相对序接后。
     * YPJ-286:project 行锁串行化(166 多用户前置;锁序 spec 0096——第一把锁必须是 project 行)。 */
    @Transactional
    fun applyBoardOrder(
        projectKey: String,
        rawIds: List<UUID>,
    ): ApplyBoardOrderResponse {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        projects.lockByObjectId(project.objectId!!) // YPJ-286:并发防护(丢更新竞态),锁序同上
        // 去重:保留末次出现(后序覆盖前序);被覆盖的早期出现进报告
        val lastIndex = HashMap<UUID, Int>()
        rawIds.forEachIndexed { i, id -> lastIndex[id] = i }
        val deduped = rawIds.filterIndexed { i, id -> lastIndex[id] == i }
        // YPJ-586:一次批量取回本次涉及的全部 item,替代下面三处逐条 findByObjectId
        val rowsById = itemRepo.findAllByObjectIdIn(rawIds.toSet()).associateBy { it.objectId!! }
        fun codeOf(id: UUID): String = rowsById[id]?.let { "${project.key}-${it.number}" } ?: id.toString()
        val dedupedReport = rawIds.filterIndexed { i, id -> lastIndex[id] != i }.map(::codeOf)
        // 宽容解析:不存在/不属该项目 → 忽略
        val valid = deduped.mapNotNull { id -> rowsById[id]?.takeIf { it.projectObjectId == project.objectId } }
        val validIds = valid.mapNotNull { it.objectId }.toSet()
        val ignored = deduped.filter { it !in validIds }.map(::codeOf)
        // 逐列重写:同列成员按列表相对序在前,未列入按显示序接后(物化);各列位次独立从 0 起
        val appliedIds = mutableSetOf<UUID>()
        val orderedOut = mutableListOf<OrderedBoardOrder>()
        var firstStatus: String? = null
        val byStatus = valid.groupBy { it.statusObjectId!! }
        // YPJ-607(spec 0367):各列先取回(查询数不变),项目级装配 buildCtx 一次跨列复用
        val columns =
            byStatus.entries.associate { (statusId, _) ->
                statusId to itemRepo.findByProjectObjectIdAndStatusObjectId(project.objectId!!, statusId)
            }
        val ctx = buildCtx(project, columns.values.flatten())
        for ((_, members) in byStatus) {
            val column = columns.getValue(members[0].statusObjectId!!)
            // YPJ-285:与 move 同口径——仅 active sprint 成员 ∨ onBoard(planned 组成员不上板,不参与排序)
            val visible = column.filter { it.onBoard || ctx.currentSprint[it.objectId]?.status == "active" }
            val visibleIds = visible.mapNotNull { it.objectId }.toSet()
            val applied = members.filter { visibleIds.contains(it.objectId) }
            if (applied.isEmpty()) continue
            if (firstStatus == null) firstStatus = statusName(ctx, applied[0])
            applied.forEach { appliedIds.add(it.objectId!!) }
            val rows = boardOrders.findByItemObjectIdIn(visible.mapNotNull { it.objectId }).associateBy { it.itemObjectId }
            val rest =
                visible.filter { it.objectId !in applied.map { x -> x.objectId } }
                    .sortedWith(compareBy({ rows[it.objectId]?.position ?: Int.MAX_VALUE }, { it.number }))
            var next = 0
            for (it in applied + rest) {
                val row = rows[it.objectId]
                val pos = next++
                if (row != null) saveRow(row, pos) else saveRow(it, project.objectId!!, pos)
                orderedOut.add(OrderedBoardOrder(it.objectId!!, pos))
            }
        }
        if (appliedIds.isEmpty()) throw BadRequestException("itemIds 无有效可排项(全部无效或为空)")
        // 报告按列表原序;有效但未上板的也算忽略
        val appliedNumbers = valid.filter { it.objectId in appliedIds }.map { "${project.key}-${it.number}" }
        val offBoard = valid.filter { it.objectId !in appliedIds }.map { "${project.key}-${it.number}" }
        return ApplyBoardOrderResponse(
            firstStatus ?: "",
            orderedOut,
            ApplyReport(applied = appliedNumbers, ignored = ignored + offBoard, deduped = dedupedReport),
        )
    }

    data class ApplyBoardOrderResponse(
        val status: String,
        val ordered: List<OrderedBoardOrder>,
        val report: ApplyReport,
    )

    data class ApplyReport(
        val applied: List<String>,
        val ignored: List<String>,
        val deduped: List<String>,
    )

    private fun response(
        status: String,
        ordered: List<Item>,
    ): MoveBoardOrderResponse {
        val all = boardOrders.findByItemObjectIdIn(ordered.mapNotNull { it.objectId }).associateBy { it.itemObjectId }
        // 按写入后的新鲜位次排(调用方传入的 ordered 可能基于写前快照)
        val sorted = ordered.sortedWith(compareBy({ all[it.objectId]?.position ?: Int.MAX_VALUE }, { it.number }))
        return MoveBoardOrderResponse(
            status,
            sorted.map { OrderedBoardOrder(it.objectId!!, all[it.objectId]?.position) },
        )
    }

    private fun saveRow(
        row: yangzhou.persistence.BoardItemOrder,
        position: Int,
    ) {
        if (row.position != position) boardOrders.save(row.copy(position = position, updatedAt = clock.instant()))
    }

    private fun saveRow(
        item: Item,
        projectObjectId: UUID,
        position: Int,
    ): yangzhou.persistence.BoardItemOrder = boardOrders.save(
        yangzhou.persistence.BoardItemOrder(
            projectObjectId = projectObjectId,
            itemObjectId = item.objectId!!,
            position = position,
        ),
    )

    data class MoveBoardOrderResponse(val status: String, val ordered: List<OrderedBoardOrder>)

    data class OrderedBoardOrder(val itemId: UUID, val boardOrder: Int?)

    /** YPJ-238:退板删行(回 backlog 无列内位次记忆);幂等。 */
    @Transactional
    fun removeBoardOrder(itemObjectId: UUID) {
        boardOrders.findByItemObjectId(itemObjectId)?.let { boardOrders.delete(it) }
    }

    /** YPJ-238:状态迁移 → 已有 order 行重置到新列末尾(该列 max+1);无行不动(沉底)。CLI 同批迁移逐次调,相对序自然保持。 */
    private fun repositionAtEnd(
        projectObjectId: UUID,
        itemObjectId: UUID,
        toStatusObjectId: UUID,
    ) {
        val row = boardOrders.findByProjectObjectIdAndItemObjectId(projectObjectId, itemObjectId) ?: return
        val columnIds = itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, toStatusObjectId).mapNotNull { it.objectId }.toSet()
        val max = boardOrders.findByItemObjectIdIn(columnIds)
            .maxOfOrNull { it.position } ?: -1
        boardOrders.save(row.copy(position = max + 1, updatedAt = clock.instant()))
    }

    @Transactional(readOnly = true)
    fun list(
        projectKey: String,
        scope: ListScope = ListScope.ALL,
        onlyIds: Set<UUID>? = null,
    ): List<ItemDto> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val projectItems = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
        val ctx = buildCtx(project, projectItems)
        val scoped =
            when (scope) {
                ListScope.ALL -> projectItems
                ListScope.BACKLOG -> projectItems.filter {
                    it.statusObjectId !in ctx.finalIds && it.objectId !in ctx.currentSprint && !it.onBoard
                }
                ListScope.NON_BACKLOG -> projectItems.filter {
                    it.statusObjectId in ctx.finalIds || it.objectId in ctx.currentSprint || it.onBoard
                }
            }
        val visible = if (onlyIds == null) scoped else scoped.filter { it.objectId in onlyIds }
        if (visible.isEmpty()) return emptyList()
        // YPJ-84 决策 2:父前缀标识(同项目全量行内可解析,直接查表)
        val numberById = projectItems.associate { it.objectId to "${project.key}-${it.number}" }
        return assemble(ctx, visible, numberById)
    }

    /** YPJ-600(spec 0359):看板批量——只按 objectId 取看板行装配,不再先拉全项目再内存裁剪。
     * 与原 list(onlyIds) 逐字段等价:阻塞前置/父票定向补查(spec §4 语义保持清单)。 */
    @Transactional(readOnly = true)
    fun listBoardItems(
        projectKey: String,
        itemObjectIds: Set<UUID>,
    ): List<ItemCardDto> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        if (itemObjectIds.isEmpty()) return emptyList()
        val rows =
            itemRepo
                .findAllByObjectIdIn(itemObjectIds)
                .filter { it.projectObjectId == project.objectId && it.deletedAt == null }
                .sortedBy { it.number }
        if (rows.isEmpty()) return emptyList()
        // YPJ-604(spec 0365):依赖行一次取,blockerTargets 与 blockedSnapshot 复用同一份(每请求省 1 条 SQL)
        val depRows = dependencyService.dependencyRows(rows.mapNotNull { it.objectId })
        val blockerIds = depRows.map { it.dependsOnItemObjectId }.toSet()
        val blockers = if (blockerIds.isEmpty()) emptyList() else itemRepo.findAllByObjectIdIn(blockerIds).filter { it.deletedAt == null }
        // blocked 判定要前置票本身(可能不在看板);parentNumber 要父票
        val ctx = buildCtx(project, rows, blockedSourceItems = rows + blockers, depRows = depRows)
        val parentIds = rows.mapNotNull { it.parentObjectId }.toSet()
        val parents = if (parentIds.isEmpty()) emptyList() else itemRepo.findAllByObjectIdIn(parentIds).filter { it.deletedAt == null }
        val numberById = (rows + parents).associate { it.objectId to "${project.key}-${it.number}" }
        return assemble(ctx, rows, numberById).map(ItemCardDto::of)
    }

    /** YPJ-604(spec 0365):NON_BACKLOG id 投影——与 list() 退化分支同谓词,不为取 id 做全装配(board 甘特范围用)。 */
    @Transactional(readOnly = true)
    fun nonBacklogObjectIds(projectKey: String): Set<UUID> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val projectItems = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
        val statusById = lookupCache.statusesByProject(project.objectId!!).associateBy { it.objectId }
        val finalIds = statusById.filterValues { it.statusType == StatusType.FINAL }.keys
        val itemObjectIds = projectItems.mapNotNull { it.objectId }
        val ms = if (itemObjectIds.isEmpty()) emptyList() else memberships.findByItemObjectIdIn(itemObjectIds)
        val groupById =
            if (ms.isEmpty()) {
                emptyMap()
            } else {
                groups.findAllByObjectIdIn(ms.map { it.groupObjectId }.toSet()).associateBy { it.objectId!! }
            }
        val currentSprint = if (ms.isEmpty()) emptyMap<UUID, yangzhou.persistence.ItemGroup>() else sprintMembership(project.objectId!!, ms, groupById).first
        return projectItems
            .filter { it.statusObjectId in finalIds || it.objectId in currentSprint || it.onBoard }
            .mapNotNull { it.objectId }
            .toSet()
    }

    /** YPJ-600(spec 0359):装配尾段——list() 与 listBoardItems() 共用,保证字段与派生值一致。 */
    private fun assemble(
        ctx: ItemCtx,
        visible: List<Item>,
        numberById: Map<UUID, String>,
    ): List<ItemDto> {
        val attrsByItem = itemAttributes.findByItemObjectIdIn(visible.mapNotNull { it.objectId }).groupBy { it.itemObjectId }
        // YPJ-575(spec 0339 D2):时间合计 SQL SUM 下推(口径同 minutesOf:进行中折算到服务端同一 now)
        val minutesByItem = timeEntries
            .sumMinutesByItemIn(visible.mapNotNull { it.objectId }, clock.instant())
            .associate { it.itemObjectId to (it.minutes ?: 0L) }
        val attrNames =
            definitions.findAllByObjectIdIn(attrsByItem.values.flatten().map { it.attributeDefinitionObjectId }).associate {
                it.objectId!! to
                    it.name
            }
        // YPJ-238(spec 0166):看板排序记忆回填(无行 = null,前端沉底按编号);YPJ-586:只取 visible 的行
        val boardOrderMap =
            boardOrders.findByItemObjectIdIn(visible.mapNotNull { it.objectId }).associate { it.itemObjectId to it.position }
        // YPJ-575(spec 0339 D1):生命周期时刻 SQL 下推(等价 LifecycleTimes 轮次口径,公式单点仍归 get()/甘特出口)
        val startedByItem = historyRepo
            .startedAtByItemIn(visible.mapNotNull { it.objectId }, ctx.startIds, ctx.finalIds)
            .associate { it.itemObjectId to it.startedAt }
        val completedByItem = historyRepo
            .completedAtByItemIn(visible.mapNotNull { it.objectId }, ctx.finalIds)
            .associate { it.itemObjectId to it.completedAt }
        return visible.map {
            ctx.toDto(it).copy(
                parentNumber = it.parentObjectId?.let(numberById::get),
                totalMinutes = minutesByItem[it.objectId] ?: 0L,
                boardOrder = boardOrderMap[it.objectId],
                startedAt = startedByItem[it.objectId]?.toString(),
                completedAt = completedByItem[it.objectId]?.toString(),
                attributes =
                attrsByItem[it.objectId].orEmpty().map { a ->
                    ItemAttributeDto(attrNames[a.attributeDefinitionObjectId] ?: "?", a.value)
                },
            )
        }
    }

    /** YPJ-575(spec 0339 D3):侧栏轻量投影 = layout.tsx NavItem 6 字段;其余消费方仍走全量端点。 */
    data class ItemNavDto(
        val itemId: UUID,
        val number: String,
        val title: String,
        val type: String,
        val parentItemId: UUID?,
        val feasSignal: String?,
    )

    /** YPJ-575(spec 0339 D3):view=nav 轻量投影——1 次项目 item 查询,无批量表。 */
    @Transactional(readOnly = true)
    fun listNav(projectKey: String): List<ItemNavDto> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        return itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!).map {
            ItemNavDto(
                itemId = it.objectId,
                number = "$projectKey-${it.number}",
                title = it.title,
                type = it.type,
                parentItemId = it.parentObjectId,
                feasSignal = it.feasSignal,
            )
        }
    }

    /** YPJ-580 S3(spec 0344):详情页聚合需要项目 key(派生视图/nav 桶),读门同 `get`。 */
    @Transactional(readOnly = true)
    fun projectKeyOf(itemId: UUID): String {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        return projectOf(item.projectObjectId).key
    }

    @Transactional(readOnly = true)
    fun get(itemId: UUID): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读(内部调用方均在己方 editor 门后)
        val project = projectOf(item.projectObjectId)
        // YPJ-572(spec 0338):单票装配,不再全项目 buildCtx;blocked 走 unfinishedBlockerNumbers(软删前置过滤,字典序)
        val ctx = singleCtx(project, item, slim = false)
        // 已软删 item 不在 list()(回收站预览语义):toDto 内加 [已删除] 前缀
        val parentNumber = item.parentObjectId?.let { itemRepo.findByObjectId(it) }?.let { "${project.key}-${it.number}" }
        val hist = historyRepo.findByItemObjectIdOrderByCreatedAtAsc(item.objectId!!) // YPJ-132 派生
        return ctx.toDto(item).copy(
            parentNumber = parentNumber,
            startedAt = LifecycleTimes.startedAt(hist, ctx.startIds, ctx.finalIds)?.toString(),
            completedAt = LifecycleTimes.completedAt(hist, ctx.finalIds)?.toString(),
            gitRefs =
            gitRefs.findByItemObjectId(item.objectId!!).map {
                GitRefDto(it.kind, it.repo, it.ref, it.url, it.state)
            },
            attributes = toAttrDtos(itemAttributes.findByItemObjectId(item.objectId!!)),
            milestoneIds = milestoneItems.findByItemObjectId(item.objectId!!).map { it.milestoneObjectId },
        )
    }

    @Transactional
    fun update(
        itemId: UUID,
        title: String?,
        description: String?,
        type: String?,
        statusItemId: UUID?,
        parentItemId: UUID?,
        startDateText: String? = null,
        dueDateText: String? = null,
        priorityText: String? = null,
        estimateValueText: String? = null,
        estimateUnitText: String? = null,
        closeReason: String? = null,
        closeNote: String? = null,
        promoteOpenChildren: Boolean = false,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:编辑/状态迁移项目内成员可作业
        val project = projectOf(item.projectObjectId)
        var current = item

        val projectObjectId = project.objectId ?: error("no id")
        val actor = memberService.current()
        val actorId = actor.objectId!!
        var autoSprintName: String? = null // YPJ-120 自动挂载的 sprint 名;仅本次 PATCH 触发时非空
        // YPJ-274(spec 0167):理由合法性先校验——非法枚举/非终态带理由(无 statusItemId 时按当前状态判)400
        if (closeReason != null && closeReason !in CLOSE_REASONS) throw BadRequestException("closeReason 取值非法")
        if (closeNote != null && closeNote.length > 2000) throw BadRequestException("closeNote 超长(≤2000)")
        // YPJ-612(spec 0373):关闭说明走同一套内容校验(既有的 2000 更严,保留)
        contentValidator.requireValid(ContentSurface.CLOSE_NOTE, closeNote, "closeNote")
        val targetStatusForReason =
            if (statusItemId != null) statuses.findByProjectObjectIdAndObjectId(projectObjectId, statusItemId) ?: throw BadRequestException("状态不属于该项目") else null
        if (closeReason != null && statusItemId == null && statuses.findByProjectObjectIdAndObjectId(projectObjectId, current.statusObjectId)?.statusType != StatusType.FINAL) {
            throw BadRequestException("仅终态 item 可设置关闭理由")
        }
        val reasonForTransition =
            if (statusItemId != null && targetStatusForReason?.statusType == StatusType.FINAL) closeReason ?: "done" else null
        if (statusItemId != null && closeReason != null && targetStatusForReason?.statusType != StatusType.FINAL) {
            throw BadRequestException("仅转终态可填关闭理由")
        }
        if (statusItemId != null) {
            val status =
                statuses.findByProjectObjectIdAndObjectId(projectObjectId, statusItemId)
                    ?: throw BadRequestException("状态不属于该项目")
            val oldStatus =
                statuses
                    .findByProjectObjectIdOrderByPosition(projectObjectId)
                    .firstOrNull { it.objectId == current.statusObjectId }
            if (oldStatus != null) {
                workflow.assertTransitionAllowed(projectObjectId, oldStatus.objectId!!, status.objectId!!)
            }
            // YPJ-472(spec 0290 §2.3):窄口径开工闸——存在未完成前置时禁迁非终态;迁终态/整理豁免
            if (status.statusType != StatusType.FINAL) {
                dependencyService.assertNotBlocked(current)
            }
            // 开工须有主:离开起点状态去进行态前必须已指派(V4-S3);
            // 直迁终态豁免(2026-11-25 用户拍板:决定不做/放弃的票不该被强制先指派)
            // spec 0291(YPJ-473):隐式认领替代原「开工须有主」409——空票移入非始非终态即认领给操作人
            if (
                current.assigneeObjectId == null &&
                oldStatus?.statusType == StatusType.START &&
                status.statusType != StatusType.START &&
                status.statusType != StatusType.FINAL
            ) {
                current = itemRepo.save(current.copy(assigneeObjectId = actorId))
                effects.activity(current.objectId!!, "claimed", null, actor.displayName, actorId)
                effects.claimed(current, actorId, actor.displayName)
                nominationService.cancelPendingForItem(current, "claimed", actorId)
            }
            // YPJ-311(spec 0191):负责人停用禁启动(→ACTIVE 拒;回起点/终态不限,复职即解)
            val assigneeObjectId = current.assigneeObjectId
            if (
                status.statusType == StatusType.ACTIVE &&
                assigneeObjectId != null &&
                members.findByObjectId(assigneeObjectId)?.status == MemberStatus.DISABLED
            ) {
                throw ConflictException("负责人已停用,请先改派后再启动")
            }
            // YPJ-474(spec 0291 §2.2):人 WIP——进入 ACTIVE 时,该 assignee 项目内进行中票数达上限即拒;
            // 当前票已在 ACTIVE(列间挪动)不计;assign/终态/回 START 豁免。跨项目不累计(额度按项目独立)。
            // YPJ-559(spec 0330):目标票是伞票 → 跳过(父票无实现成本,与 525 计数侧同判据);
            // 目标列是 In Review → 跳过(入列不占额度);计数侧 In Review 列的票不计。
            if (
                status.statusType == StatusType.ACTIVE &&
                assigneeObjectId != null &&
                oldStatus?.statusType != StatusType.ACTIVE &&
                status.name != IN_REVIEW_STATUS_NAME &&
                !itemRepo.existsByParentObjectIdAndDeletedAtIsNull(current.objectId!!)
            ) {
                val activeCount = itemRepo
                    .findByAssigneeObjectIdAndDeletedAtIsNull(assigneeObjectId)
                    .count {
                        it.projectObjectId == projectObjectId &&
                            it.objectId != current.objectId &&
                            // YPJ-525(用户 2026-12-18 拍板):伞票=有未删子票的父票,自己无实现,不占额度
                            !itemRepo.existsByParentObjectIdAndDeletedAtIsNull(it.objectId!!) &&
                            statuses.findByProjectObjectIdOrderByPosition(projectObjectId)
                                .find { s -> s.objectId == it.statusObjectId }
                                ?.let { s -> s.statusType == StatusType.ACTIVE && s.name != IN_REVIEW_STATUS_NAME } == true
                    }
                if (activeCount >= PERSON_WIP_LIMIT) {
                    throw ConflictException("已达每人并行上限:$PERSON_WIP_LIMIT;完成一张后可再开工")
                }
            }
            // WIP 限制:目标列已有 item 数 >= 上限 → 409(V5-W1)
            val limit = status.wipLimit
            if (limit != null && limit > 0) {
                val wipCount = itemRepo.findByProjectObjectIdAndStatusObjectId(projectObjectId, status.objectId).size
                if (wipCount >= limit) throw ConflictException("该列 WIP 已满:$wipCount/$limit")
            }
            // spec 0247(YPJ-161):进入终态时,含非终态项的子树必须先如实处置(升为顶层);未确认即拒。
            // 已是终态再改(理由/换终态)不再校验——上一轮已处置。
            val blockedChildren =
                if (status.statusType == StatusType.FINAL && oldStatus?.statusType != StatusType.FINAL) {
                    blockingChildrenOf(current)
                } else {
                    emptyList()
                }
            if (blockedChildren.isNotEmpty() && !promoteOpenChildren) {
                val numbers = blockedChildren.joinToString("、") { "${project.key}-${it.item.number}" }
                throw ConflictException("父 item 下有未完成子条目:$numbers;确认升为顶层后重试")
            }
            current = itemRepo.save(current.copy(statusObjectId = status.objectId))
            // YPJ-274(spec 0167):转终态写理由(不带=done);reopen 清空。终态票恒非空
            // spec 0425(YPJ-663):done 也落 closeNote(此前 takeIf 静默丢弃;reopen 清空不变)
            if (reasonForTransition != null) {
                current = itemRepo.save(current.copy(closeReason = reasonForTransition, closeNote = closeNote))
            } else if (oldStatus?.statusType == StatusType.FINAL && status.statusType != StatusType.FINAL) {
                current = itemRepo.save(current.copy(closeReason = null, closeNote = null))
            }
            if (blockedChildren.isNotEmpty()) {
                // spec 0247:阻塞的子树连根升为顶层(孙辈不动,不劈树);同事务随状态落库
                promoteChildrenToTopLevel(project.key, current, blockedChildren, actorId)
            }
            val reasonLabel =
                if (reasonForTransition != null && reasonForTransition != "done") {
                    val note = closeNote?.takeIf { it.isNotBlank() }?.let { ":$it" } ?: ""
                    "(${CLOSE_REASON_LABELS[reasonForTransition]}${note.take(100)})"
                } else {
                    ""
                }
            effects.activity(current.objectId!!, "status_changed", oldStatus?.name, status.name + reasonLabel, actorId)
            if (status.objectId != oldStatus?.objectId) {
                // spec 0424:工作流物化(必须在本次 history 落库前判定「首次进 ACTIVE」)
                participantService.materializeOnStatusChange(current.objectId!!, projectObjectId, current.assigneeObjectId, oldStatus?.objectId, status, actorId)
                // YPJ-238:迁移有序行 → 新列末尾 max+1
                repositionAtEnd(projectObjectId, current.objectId!!, status.objectId)
                historyRepo.save(
                    ItemStatusHistory(
                        itemObjectId = current.objectId!!,
                        fromStatusObjectId = oldStatus?.objectId,
                        toStatusObjectId = status.objectId!!,
                        source = "manual",
                        actorMemberObjectId = actorId,
                    ),
                )
            }
            effects.statusChanged(current, actorId, oldStatus?.name, status.name)
            // spec 0422 §6.8(YPJ-660):票转终态 → pending 提名统一 cancelled(非终态不动)
            if (status.statusType == StatusType.FINAL) nominationService.cancelPendingForItems(listOf(current.objectId!!), "item_closed", actorId)
            // YPJ-242(spec 0162):FINAL 冻结/rollup 排除靠迁移后重算生效;批量后亚秒级
            feasibilityService.recomputeProjectSignal(projectObjectId)
            // YPJ-120(spec 0089):开始动作自动入当前 sprint——离开 start 态、目标为进行态、且无 sprint 时,
            // 挂到最早创建的 active sprint(与 board activeSprints[0] 同序);无 active/已有 sprint 静默跳过。
            if (oldStatus?.statusType == StatusType.START && status.statusType == StatusType.ACTIVE) {
                val rows = memberships.findByItemObjectIdIn(listOf(current.objectId!!))
                val rowGroups = if (rows.isEmpty()) {
                    emptyMap()
                } else {
                    groups.findAllByObjectIdIn(rows.map { it.groupObjectId }.toSet()).associateBy { it.objectId!! }
                }
                // spec 0097 泄漏 4 收口:只认 sprint 归属为 live(release/自定义组不再抑制自动挂载)
                val l1 = level1Key(projectObjectId) // YPJ-586:提到 lambda 外(原每行各查一次)
                val hasLive = rows.any { rowGroups[it.groupObjectId]?.let { g -> g.status != "completed" && g.type == l1 } == true }
                if (!hasLive) {
                    val first = groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId)
                        .firstOrNull { it.type == l1 && it.status == "active" } // spec 0100 切片B:自动挂载只挂 level-1
                    if (first != null) { // 同 create 初始归属模式(YPJ-56):save + 留痕,同事务
                        memberships.save(ItemGroupMember(groupObjectId = first.objectId!!, itemObjectId = current.objectId!!))
                        memberHistory.recordAdd(
                            first.objectId!!,
                            current.objectId!!,
                            clock.instant(),
                            addedReason = "reopen",
                            actorMemberObjectId = actorId,
                        )
                        autoSprintName = first.name
                    }
                }
            }
            // YPJ-553(spec 0320):子票开工父票联动——进入 ACTIVE 即沿祖先链向上推(向上单向;完成永远手动)
            if (status.objectId != oldStatus?.objectId && status.statusType == StatusType.ACTIVE) {
                propagateActiveToAncestors(current, projectObjectId, actorId)
            }
            // YPJ-184(spec 0125):首次进 FINAL 触发统一后置动作(快照等;best-effort 不阻塞);
            // 重开再完成会再次快照(upsert 幂等,以最后一次 Done 为准)
            if (status.statusType == StatusType.FINAL && oldStatus?.statusType != StatusType.FINAL) {
                itemFinalize.onFinalized(current.objectId!!)
            }
        } else if (closeReason != null && (closeReason != current.closeReason || (closeNote != null && closeNote != current.closeNote))) {
            // YPJ-274(spec 0167):终态票事后改理由(不动状态)
            // spec 0425(YPJ-663):done 也落 closeNote(不带 note 时置 null,与「改回 done 清 note」一致)
            // spec 0425:只改 note 不算理由变更——重复/纯 note 调用不留 close_reason_changed(否则完成→完成 噪音,幂等语义自相矛盾)
            if (closeReason != current.closeReason) {
                logActivity(current.objectId!!, "close_reason_changed", CLOSE_REASON_LABELS[current.closeReason] ?: current.closeReason, CLOSE_REASON_LABELS[closeReason] ?: closeReason, actorId)
            }
            current = itemRepo.save(current.copy(closeReason = closeReason, closeNote = closeNote))
        }

        if (parentItemId != null) {
            val parent = itemRepo.findByObjectId(parentItemId) ?: throw BadRequestException("父 item 不存在")
            if (parent.projectObjectId != project.objectId) throw BadRequestException("父 item 不属于该项目")
            ensureNoCycle(current, parent)
            // spec 0247 D5(2026-12-06 拍板:允许挂到已完成父下,但必须留痕)
            if (current.parentObjectId != parent.objectId) {
                val oldParent = current.parentObjectId?.let { itemRepo.findByObjectId(it) }
                current = itemRepo.save(current.copy(parentObjectId = parent.objectId))
                logActivity(
                    current.objectId!!,
                    "parent_changed",
                    oldParent?.let { "${project.key}-${it.number}" },
                    "${project.key}-${parent.number}",
                    actorId,
                )
                // spec 0275(YPJ-417):父侧挂入留痕,同值跳过与子侧同条件
                logActivity(parent.objectId!!, "parent_attached", null, "${project.key}-${current.number}", actorId, reason = "attach_manual")
            }
        }

        if (type != null && type != current.type) {
            // YPJ-177(spec 0123):同值跳过不变;异值查项目级定义
            val definition =
                itemTypes.findByProjectObjectIdAndTypeKey(current.projectObjectId, type)
                    ?: throw BadRequestException("type 取值非法")
            // spec 0271(YPJ-388):old 用显示名,查不到定义回落 typeKey(与前端兜底回显同口径);空 = 原本无类型
            val oldType = (itemTypes.findByProjectObjectIdAndTypeKey(current.projectObjectId, current.type)?.name ?: current.type).ifBlank { null }
            current = itemRepo.save(current.copy(type = type))
            logActivity(current.objectId!!, "type_changed", oldType, definition.name, actorId)
        }
        if (title != null && title != current.title) {
            logActivity(current.objectId!!, "title_changed", current.title, title, actorId)
            current = itemRepo.save(current.copy(title = title))
        }
        if (description != null && description != current.description) {
            contentValidator.requireValid(ContentSurface.DESCRIPTION, description, "description") // YPJ-612:同值跳过,异值先校验
            logActivity(current.objectId!!, "description_changed", current.description, description, actorId)
            current = itemRepo.save(current.copy(description = description))
        }
        // V10-S2 优先级:null = 不变;空串 = 清除;P0-P3 = 设置
        if (priorityText != null) {
            val p = priorityText.trim().ifEmpty { null }
            if (p != null && p !in setOf("P0", "P1", "P2", "P3")) {
                throw BadRequestException("priority 只能是 P0–P3:\$p")
            }
            if (p != current.priority) {
                val oldPriority = current.priority ?: "无"
                current = itemRepo.save(current.copy(priority = p))
                logActivity(current.objectId!!, "priority_changed", oldPriority, p ?: "无", actorId)
            }
        }

        // YPJ-186(spec 0128):预估三态合并(required 项目禁显式清除;同值跳过不记日志)
        val withEstimate =
            applyEstimate(
                current,
                estimateValueText,
                estimateUnitText,
                project.estimateRequired,
                hasChildren = current.objectId?.let { itemRepo.existsByParentObjectIdAndDeletedAtIsNull(it) } ?: false, // spec 0276:父票放行清空
            )
        val estimateChanged = withEstimate !== current
        if (estimateChanged) {
            val old = estimateText(current.estimateValue, current.estimateUnit)
            current = itemRepo.save(withEstimate)
            logActivity(current.objectId!!, "estimate_changed", old, estimateText(current.estimateValue, current.estimateUnit), actorId)
        }

        // V8-S1 日期:参数 null = 不变;空串 = 清除;ISO 文本 = 设置。start<=due 由 DB CHECK + 此处双保险
        val warnings = mutableListOf<String>() // YPJ-243(spec 0150):互算警告,仅本次 PATCH 响应携带
        val prevDue = current.dueDate // YPJ-212(spec 0416):联动 Δ 基准(互算落定前的存量 due)
        if (startDateText != null || dueDateText != null || estimateChanged) {
            // YPJ-208(spec 0138 切片 b):date-only → 项目工作日界默认时刻;datetime 原样
            val (ws, we) = workdayBounds(project)

            // YPJ-226(spec 0163):工作制 = 跳周末;墙钟制 = 周六日照算(原行为)
            fun parse(
                text: String?,
                field: String,
                defaultTime: LocalTime,
            ): LocalDateTime? = text?.trim()?.ifEmpty { null }?.let { raw ->
                runCatching { LocalDateTime.parse(raw) }
                    .recoverCatching { LocalDate.parse(raw).atTime(defaultTime) }
                    .getOrElse { throw BadRequestException("$field 格式应为 yyyy-MM-dd 或 yyyy-MM-dd'T'HH:mm:$it") }
            }
            val newStart = parse(startDateText, "startDate", ws)
            val dueCleared = dueDateText != null && dueDateText.trim().isEmpty()
            val dueExplicit = dueDateText != null && !dueCleared
            // date-only due 默认时刻 = 工作窗终点;全天窗取当日 23:59:59(秒精度日末)——
            // LocalTime.MAX 是纳秒精度,Postgres timestamp(6) 微秒入库四舍五入进位成次日 00:00(2026-11-21 实锤);
            // 截止=当日日末,避免"当天到期即逾期"伪问题
            val dueDefaultTime = if (we == LocalTime.MIDNIGHT) LocalTime.of(23, 59, 59) else we
            val newDueExplicit = parse(dueDateText, "dueDate", dueDefaultTime)
            var due = when {
                dueDateText == null -> current.dueDate
                dueCleared -> null
                else -> newDueExplicit
            }
            val start = newStart ?: current.startDate
            // SRS v4 §12.5(YPJ-245)/YPJ-405:结果态 start——未携带 = 保持存量(探针实锤:旧码 copy(startDate=newStart)
            // 会把存量 start 抹成 null,due-only PATCH 破坏数据,2026-11-21 修复);显式空串 = 清除;显式日期 = 新值
            val resultStart = if (startDateText == null) current.startDate else newStart
            val estHours = estimateHours(current.estimateValue, current.estimateUnit, ws, we)
            val calc = workdayCalculator(project, ws, we, project.workMode == "work")
            // YPJ-243(spec 0150)双向互算·后写者为准(真值表见 spec §2.1;推翻 0146 两处,用户 2026-11-20 拍板)
            when {
                // estimate 后写(显式改预估且变化;due 未显式携带)→ due 按预估重算;无 start 只警告
                estimateChanged && estHours != null && dueDateText == null -> {
                    if (start != null) {
                        val recalc = calc.dueFrom(start, estHours)
                        if (recalc != due) {
                            due = recalc
                            warnings += W_DUE_FROM_ESTIMATE
                        }
                    } else {
                        warnings += W_NO_START_ESTIMATE
                    }
                }
                // due 显式清除且预估有值 → 铺算回填(H2,推翻 0146「清除不回填」);YPJ-405:同请求清 start 时结果态 start 为 null,不回填
                dueCleared && estHours != null && resultStart != null -> {
                    due = calc.dueFrom(resultStart, estHours)
                    warnings += W_DUE_CLEAR_BACKFILL
                }
                // due 后写(显式改 due 且变化;start 未同发——start+due 同发=排期窗口,双存不动 estimate;预估本次未变)
                // → estimate 按起止反推(H3 已拍板:无预估填/有预估改)
                dueExplicit && newStart == null && due != current.dueDate && !estimateChanged -> {
                    if (start != null) {
                        val h = calc.hoursBetween(start, due!!)
                        if (h > 0) {
                            var value = h
                            if (value > 999.0) {
                                value = 999.0
                                warnings += W_EST_CLAMP
                            }
                            if (current.estimateValue != value || current.estimateUnit != "hour") {
                                val old = estimateText(current.estimateValue, current.estimateUnit)
                                current = itemRepo.save(current.copy(estimateValue = value, estimateUnit = "hour"))
                                logActivity(current.objectId!!, "estimate_changed", old, estimateText(value, "hour"), actorId)
                                warnings += String.format(W_EST_FROM_DATES, estimateText(value, "hour"))
                            }
                        }
                    } else {
                        warnings += W_NO_START_DUE
                    }
                    // YPJ-523(spec 0312):due-only 合法化,无 start 时预估不反推,仅警告
                }
                // 双显式(H1):due+estimate 同请求都变 → 双存不互算;冲突仅警告(后写者为准由前端发送顺序保证)
                estimateChanged && dueExplicit && start != null && estHours != null -> {
                    val h = calc.hoursBetween(start, due!!)
                    if (kotlin.math.abs(h - estHours) > 0.01) warnings += W_CONFLICT
                }
                // 0146 既有:start 显式、due 未携带、预估未变 → due 按存量预估铺算(果随因)
                newStart != null && dueDateText == null && estHours != null && !estimateChanged -> {
                    val recalc = calc.dueFrom(newStart, estHours)
                    if (recalc != due) due = recalc
                }
            }
            // YPJ-523(spec 0312):推翻 §12.5(YPJ-245)due-only 废除——start/due 独立字段,唯一不变量 = 双有时 start ≤ due
            if (start != null && due != null && start > due) throw BadRequestException("开始日期不能晚于截止日期")
            if (resultStart != current.startDate || due != current.dueDate) {
                val old = "${current.startDate ?: "—"} ~ ${current.dueDate ?: "—"}"
                current = itemRepo.save(current.copy(startDate = resultStart, dueDate = due))
                logActivity(current.objectId!!, "dates_changed", old, "${resultStart ?: "—"} ~ ${due ?: "—"}", actorId)
                // YPJ-212(spec 0416):最终 due 有变 → FS 后继差值平移、级联;结果进 warnings 即时反馈
                val rescheduled = rescheduleService.propagate(current, prevDue, due, actorId)
                if (rescheduled.shiftedNumbers.isNotEmpty()) {
                    warnings += "后继联动:已平移 ${rescheduled.shiftedNumbers.size} 项(${rescheduled.shiftedNumbers.joinToString("、")})"
                }
            }
        }
        return getSlim(current.objectId).copy(autoAssignedSprintName = autoSprintName, warnings = warnings) // YPJ-120
    }

    /** 需求整表替换(同 transitions 语义);供 item 详情编辑用。 */
    @Transactional
    fun replaceRequirements(
        itemId: UUID,
        requirements: List<RequirementDto>,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10/12:item 级作业
        val project = projectOf(item.projectObjectId)
        projects.lockByObjectId(item.projectObjectId) // YPJ-128 统一锁序:第一把锁必须是 project 行(spec 0096)
        val rowId = item.objectId!!
        val oldSummary = requirementSnapshot(rowId) // spec 0271(YPJ-388):old 不再恒 null
        requirementRepo.deleteByItemObjectId(rowId)
        resolveRequirements(project.workspaceObjectId, requirements).forEach { (defId, minLevel) ->
            requirementRepo.save(Requirement(itemObjectId = rowId, attributeDefinitionObjectId = defId, minLevel = minLevel))
        }
        val summary = requirements.joinToString(";") { r -> r.attribute + (r.minLevel?.let { ">=" + it } ?: "") }
        logActivity(rowId, "requirement_changed", oldSummary, summary.ifEmpty { "(清空)" }, actorId())
        // YPJ-26:不单独先锁本 item 行——与并发重算的编号序扫描成环(40P01);信号由下方按编号序的扫全量覆盖
        feasibilityService.recomputeProjectSignal(project.objectId!!) // V9-S1
        return getSlim(item.objectId)
    }

    /** item 自定义属性整表替换(spec 0082);仅 custom 词表;描述性,永不进匹配引擎。 */
    @Transactional
    fun replaceAttributes(
        itemId: UUID,
        values: List<ItemAttributeDto>,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10/12:item 级作业
        val project = projectOf(item.projectObjectId)
        val rowId = item.objectId!!
        val resolved = resolveAttributes(project.workspaceObjectId, values)
        val oldSummary = attributeSnapshot(rowId) // spec 0271(YPJ-388)
        itemAttributes.deleteByItemObjectId(rowId)
        resolved.forEach { (defId, value) ->
            itemAttributes.save(
                yangzhou.persistence.ItemAttribute(itemObjectId = rowId, attributeDefinitionObjectId = defId, value = value),
            )
        }
        val summary = values.joinToString(";") { it.attribute + "=" + it.value }
        logActivity(rowId, "attribute_changed", oldSummary, summary.ifEmpty { "(清空)" }, actorId())
        return getSlim(item.objectId)
    }

    private fun toAttrDtos(rows: List<yangzhou.persistence.ItemAttribute>): List<ItemAttributeDto> {
        if (rows.isEmpty()) return emptyList()
        val names = definitions.findAllByObjectIdIn(rows.map { it.attributeDefinitionObjectId }).associate { it.objectId!! to it.name }
        return rows.map { ItemAttributeDto(names[it.attributeDefinitionObjectId] ?: "?", it.value) }
    }

    /** item 标签整表替换(spec 0197);名字须为 kind=label 词表;重复名去重;不进匹配引擎。 */
    @Transactional
    fun replaceLabels(
        itemId: UUID,
        names: List<String>,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10/12:item 级作业
        val project = projectOf(item.projectObjectId)
        val rowId = item.objectId!!
        val resolved = resolveLabels(project.workspaceObjectId, names)
        val oldSummary = labelSnapshot(project.workspaceObjectId, rowId) // spec 0271(YPJ-388)
        itemLabels.deleteByItemObjectId(rowId)
        resolved.forEach { (defId, _) ->
            itemLabels.save(yangzhou.persistence.ItemLabel(itemObjectId = rowId, attributeDefinitionObjectId = defId))
        }
        logActivity(rowId, "label_changed", oldSummary, resolved.map { it.second }.joinToString(";").ifEmpty { "(清空)" }, actorId())
        return getSlim(item.objectId)
    }

    /** YPJ-322(spec 0269 b):项目级在用标签(name+count,在用降序、名字升序）。 */
    fun projectLabels(projectKey: String): List<LabelUsageDto> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val counts = itemLabels.countByProject(project.objectId!!)
        val names = definitions.findAllByObjectIdIn(counts.map { it.attributeId }).associateBy { it.objectId }
        return counts
            .mapNotNull { row -> names[row.attributeId]?.let { LabelUsageDto(it.name, row.cnt) } }
            .sortedWith(compareByDescending<LabelUsageDto> { it.count }.thenBy { it.name })
    }

    data class LabelUsageDto(
        val name: String,
        val count: Long,
    )

    private fun resolveLabels(
        workspaceObjectId: UUID,
        names: List<String>,
    ): List<Pair<UUID, String>> {
        val defs = definitions.findByWorkspaceObjectId(workspaceObjectId)
        return names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { name ->
            val def = defs.firstOrNull { it.name == name } ?: throw BadRequestException("词表中没有标签:$name(先建标签)")
            if (def.kind != "label") throw BadRequestException("该词表不是标签类")
            def.objectId!! to def.name
        }.sortedBy { it.second }
    }

    private fun resolveAttributes(
        workspaceObjectId: UUID,
        values: List<ItemAttributeDto>,
    ): List<Pair<UUID, String>> {
        val seen = HashSet<String>()
        return values.map { v ->
            val name = v.attribute.trim()
            if (!seen.add(name)) throw BadRequestException("item 属性重复:$name")
            val value = v.value.trim()
            if (value.isEmpty()) throw BadRequestException("属性值不能为空:$name")
            if (value.length > 500) throw BadRequestException("属性值超长(≤500):$name")
            val def =
                definitions.findByWorkspaceObjectIdAndName(workspaceObjectId, name)
                    ?: throw NotFoundException("词表中没有属性:$name(先建 custom 类属性)")
            if (def.kind != "custom") throw BadRequestException("仅 custom 类词表可挂 item 属性:${def.name}")
            def.objectId!! to value
        }
    }

    /** spec 0290(YPJ-470):改报告人(专用端点,镜像 assign);项目内成员可作业;不接受 null(报告人不可清空)。 */
    @Transactional
    fun setReporter(
        itemId: UUID,
        reporterItemId: UUID?,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:字段编辑,项目内成员可作业(同 assignee)
        if (reporterItemId == null) throw BadRequestException("报告人不能为空")
        // 同值不写、不留痕(对齐 title/description 房规;避免「张三 → 张三」噪声)
        if (item.reporterObjectId == reporterItemId) return getSlim(item.objectId)
        val member = members.findByObjectId(reporterItemId) ?: throw NotFoundException("成员不存在")
        projectMembers.assertAssignable(item.projectObjectId, member.objectId!!)
        val actorId = memberService.current().objectId!!
        val oldName = item.reporterObjectId?.let { oid -> members.findByObjectId(oid)?.displayName }
        itemRepo.save(item.copy(reporterObjectId = reporterItemId))
        logActivity(item.objectId!!, "reported", oldName, member.displayName, actorId)
        return getSlim(item.objectId)
    }

    /** 指派/认领/取消(assigneeItemObjectId=null 取消)。spec 0291(YPJ-473):单端点分叉语义——
     *  target=操作人即「认领」(冲突 409/失效接管/幂等),target=他人即「分配」(lead 专属)。
     *  force 仅供 lead 从 409 弹层「仍要改派」进入改派路径。
     *  shortcut: 无并发保护,升级时机 = 出现真实双写竞态(条件 UPDATE 版本号)(spec 0291 §7-8)。 */
    @Transactional
    fun assign(
        itemId: UUID,
        assigneeItemObjectId: UUID?,
        force: Boolean = false,
    ): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val actor = memberService.current()
        val actorId = actor.objectId!!
        val project = projectOf(item.projectObjectId)
        val oldAssigneeId = item.assigneeObjectId
        val oldName = oldAssigneeId?.let { oid -> members.findByObjectId(oid)?.displayName }

        if (assigneeItemObjectId == null) {
            // spec 0291 真值表行 9/10:取消指派 = 负责人本人或 lead
            if (oldAssigneeId != null && oldAssigneeId != actorId && !projectGuard.isEditor(project)) {
                throw ForbiddenException("仅负责人本人或 lead 可取消指派")
            }
            itemRepo.save(item.copy(assigneeObjectId = null))
            effects.activity(item.objectId!!, "unassigned", oldName, null, actorId)
            if (oldAssigneeId != null && oldAssigneeId != actorId && onDuty(project, oldAssigneeId)) {
                effects.reassigned(item, actorId, oldAssigneeId, oldName, null)
            }
            return getSlim(item.objectId)
        }

        val target = members.findByObjectId(assigneeItemObjectId) ?: throw NotFoundException("成员不存在")
        val self = assigneeItemObjectId == actorId
        if (!self) {
            // spec 0291 真值表行 6/8:分配给他人 = lead/admin 专属
            if (!projectGuard.isEditor(project)) throw ForbiddenException("仅 lead 可指派他人")
            projectMembers.assertAssignable(item.projectObjectId, target.objectId!!)
        }
        if (oldAssigneeId != null && oldAssigneeId == assigneeItemObjectId) return getSlim(item.objectId) // 幂等

        if (self) {
            if (oldAssigneeId != null) {
                // 认领已有人票:失效 assignee 放行接管(行 4);在岗他人 → 409(行 3),lead 可 force 改派
                if (onDuty(project, oldAssigneeId)) {
                    if (!force || !projectGuard.isEditor(project)) {
                        throw ConflictException("已被 $oldName 认领")
                    }
                    itemRepo.save(item.copy(assigneeObjectId = actorId))
                    effects.activity(item.objectId!!, "reassigned", oldName, actor.displayName, actorId)
                    effects.reassigned(item, actorId, oldAssigneeId, oldName, actor.displayName)
                    effects.claimed(item, actorId, actor.displayName)
                    nominationService.cancelPendingForItem(item, "reassigned", actorId)
                    return getSlim(item.objectId)
                }
            }
            itemRepo.save(item.copy(assigneeObjectId = actorId))
            effects.activity(item.objectId!!, "claimed", oldName, actor.displayName, actorId)
            effects.claimed(item, actorId, actor.displayName)
            nominationService.cancelPendingForItem(item, "claimed", actorId)
        } else {
            itemRepo.save(item.copy(assigneeObjectId = assigneeItemObjectId))
            val verb = if (oldAssigneeId == null) "assigned" else "reassigned"
            effects.activity(item.objectId!!, verb, oldName, target.displayName, actorId)
            effects.assigned(item, actorId, target.objectId!!, target.displayName)
            effects.actorNudge(item, actorId, actor.displayName, target.displayName)
            if (oldAssigneeId != null && oldAssigneeId != actorId && onDuty(project, oldAssigneeId)) {
                effects.reassigned(item, actorId, oldAssigneeId, oldName, target.displayName)
            }
            nominationService.cancelPendingForItem(item, "reassigned", actorId)
        }
        return getSlim(item.objectId)
    }

    /** spec 0291:在岗 = 未停用 ∧ 仍在项目成员池。失效(任一不满足)可被认领直接接管。 */
    private fun onDuty(project: yangzhou.persistence.Project, memberObjectId: UUID): Boolean {
        val member = members.findByObjectId(memberObjectId) ?: return false
        if (member.status == MemberStatus.DISABLED) return false
        return projectMembers.isInPool(project.objectId!!, member.objectId!!)
    }

    /** YPJ-216(spec 0164):sprint 拉入排期守卫——三条拉入路径(create 直挂 / replaceMembership / boardMembership)共用。
     *  真值表:无预估 409;start 决策序 = 显式 > 存量 > 前置可推(最晚前置 due+1 顺延工作时刻)> 今天;前置全未排 409;
     *  due = WorkdayCalculator 铺算(显式/存量 due 覆盖,不反推 estimate)。item 已有 start 视为已显式,保留不重排。 */
    fun applySprintPullSchedule(
        item: Item,
        explicitStart: LocalDateTime? = null,
        explicitDue: LocalDateTime? = null,
    ): Item {
        val project = projects.findByObjectId(item.projectObjectId) ?: return item
        if (item.estimateValue == null || item.estimateUnit == null) {
            // YPJ-216(SRS 4.1):仅「预估必填」项目拒绝;非必填放行(不铺算,存量日期不动;甘特按缺省画图)
            if (project.estimateRequired) {
                throw ConflictException("拉入组须先填预估时长(estimateValue + estimateUnit)")
            }
            return item
        }
        val (ws, we) = workdayBounds(project)
        val workMode = project.workMode == "work"
        val calc = workdayCalculator(project, ws, we, workMode)
        val estHours = estimateHours(item.estimateValue, item.estimateUnit, ws, we) ?: return item
        val start: LocalDateTime =
            explicitStart
                ?: item.startDate
                ?: run {
                    val preds =
                        dependencies
                            .findByItemObjectId(item.objectId!!)
                            .mapNotNull { itemRepo.findByObjectId(it.dependsOnItemObjectId) }
                            .filter { it.deletedAt == null }
                    if (preds.isEmpty()) {
                        todayStart(ws, we, workMode)
                    } else {
                        val scheduled = preds.mapNotNull { it.dueDate }
                        if (scheduled.isEmpty()) {
                            throw ConflictException("前置依赖(${preds.size} 条)均未排期,无法推导开始日期;请先排前置或显式给开始日期")
                        }
                        nextWorkMoment(scheduled.max()!!.plusMinutes(1), ws, we, workMode)
                    }
                }
        val due = explicitDue ?: item.dueDate ?: calc.dueFrom(start, estHours)
        if (start > due) throw BadRequestException("开始日期不能晚于截止日期")
        if (start != item.startDate || due != item.dueDate) {
            val old = "${item.startDate ?: "—"} ~ ${item.dueDate ?: "—"}"
            val saved = itemRepo.save(item.copy(startDate = start, dueDate = due))
            logActivity(saved.objectId!!, "dates_changed", old, "$start ~ $due", memberService.current().objectId!!)
            return saved
        }
        return item
    }

    /** 今天的起点:wall=现在(避免日中拉入 due 落在过去立刻超期);work=钳到当前时刻的下一工作时刻(周末→周一窗起)。 */
    private fun todayStart(ws: LocalTime, we: LocalTime, workMode: Boolean): LocalDateTime {
        val now = LocalDateTime.ofInstant(clock.instant(), java.time.ZoneId.systemDefault())
        return nextWorkMoment(now, ws, we, workMode)
    }

    /** YPJ-216:下一工作时刻(仅工作制生效;wall 原样返回)。周末→下周一窗起;当日窗前→窗起;窗后→次工作日窗起。 */
    private fun nextWorkMoment(t: LocalDateTime, ws: LocalTime, we: LocalTime, workMode: Boolean): LocalDateTime {
        if (!workMode) return t
        val fullDay = ws == LocalTime.MIDNIGHT && we == LocalTime.MIDNIGHT
        var day = t.toLocalDate()
        while (day.dayOfWeek.value >= 6) day = day.plusDays(1)
        var cand = if (t.toLocalDate() == day) maxOf(t, day.atTime(ws)) else day.atTime(ws)
        if (!fullDay && cand.toLocalTime() >= we) {
            day = day.plusDays(1)
            while (day.dayOfWeek.value >= 6) day = day.plusDays(1)
            cand = day.atTime(ws)
        }
        return cand
    }

    /** 删除 item(V9-Q9 软删):置 deleted_at,连子树;全列表类查询自动过滤;回收站可恢复/物理删。 */
    @Transactional
    fun delete(itemId: UUID) {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireEditor(item.projectObjectId) // 行 11/C4:删除 editor+
        projects.lockByObjectId(item.projectObjectId) // YPJ-128 统一锁序:第一把锁必须是 project 行(spec 0096)
        val at = clock.instant()
        detachSubtreeFromGroups(item.id!!) // spec 0261 B2:组籍行 = 活成员真相,软删先清(留 history,removed=deleted)
        softDeleteSubtree(item.id!!, at) // 触碰即迁移:原裸 Instant.now() 历史债(spec 0049)
        // spec 0271(YPJ-388):子树只在根条目留一行汇总,子条目不留行(台账 §二.6)
        logActivity(item.objectId!!, "deleted", null, subtreeSummary(item.id!!), actorId())
        // spec 0422 §6.8(YPJ-660):软删整棵子树 → 各自 pending 提名 cancelled(留不存在的提名不干扰票面)
        nominationService.cancelPendingForItems(itemTree.subtreeObjectIds(item.id!!), "item_deleted", actorId())
        feasibilityService.recomputeProjectSignal(item.projectObjectId) // V9-S1
    }

    /**
     * YPJ-407(spec 0267):手动移出子条目——只清父指针(单行),组籍/状态/排期/预估全不动;
     * 无父幂等 no-op;权限与挂子(PATCH parentItemId)同口径(项目内成员)。不造通知(手动动作)。
     */
    @Transactional
    fun detachParent(itemId: UUID) {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val parentId = item.parentObjectId ?: return
        val parent = itemRepo.findByObjectId(parentId)
        val project = projectOf(item.projectObjectId)
        val actorId = memberService.current().objectId!!
        val saved = itemRepo.save(item.copy(parentObjectId = null))
        val childKey = parent?.let { "${project.key}-${it.number}" }
        logActivity(saved.objectId!!, "parent_promoted", childKey, null, actorId, reason = "detach_manual")
        if (parent != null) {
            // spec 0275:父侧补一行移出留痕(一行一子)
            logActivity(parent.objectId!!, "parent_detached", "${project.key}-${item.number}", null, actorId, reason = "detach_manual")
        }
    }

    /** spec 0261(YPJ-403)B2:软删子树全体成员按类型移出组(走 replaceMembership 留痕,reason=deleted);组籍表 = 活成员真相。 */
    private fun detachSubtreeFromGroups(rootId: Long) {
        val ids = itemTree.subtreeObjectIds(rootId)
        val rows = memberships.findByItemObjectIdIn(ids)
        val typeByGroup =
            if (rows.isEmpty()) {
                emptyMap()
            } else {
                groups.findAllByObjectIdIn(rows.map { it.groupObjectId }.toSet()).associate { it.objectId!! to it.type }
            }
        rows.groupBy { it.itemObjectId }.forEach { (itemObjectId, itemRows) ->
            itemRows.mapNotNull { typeByGroup[it.groupObjectId] }.distinct().forEach { type ->
                itemGroups.replaceMembership(itemObjectId, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = null, groupType = type), reason = "deleted")
            }
        }
    }

    /** spec 0261 B2:恢复尽量回原组——取每段最近一次 leave 为 deleted 且不早于删除时刻的组;组已终态/拉入守卫拒(如 timed 缺预估)则留 Backlog。 */
    private fun reattachSubtreeToGroups(
        rootId: Long,
        deletedAt: Instant,
    ) {
        val ids = itemTree.subtreeObjectIds(rootId)
        ids.forEach { itemObjectId ->
            memberHistory.findByItemObjectIdIn(listOf(itemObjectId))
                .groupBy { it.groupObjectId }
                .values
                .mapNotNull { episodes -> episodes.maxByOrNull { it.id ?: 0 } }
                .filter { it.removedReason == "deleted" && it.removedAt != null && !it.removedAt!!.isBefore(deletedAt) }
                .forEach { ep ->
                    try {
                        itemGroups.replaceMembership(itemObjectId, yangzhou.api.business.itemgroup.ItemGroupService.MembershipRequest(groupId = ep.groupObjectId, groupType = null), reason = "restore")
                    } catch (e: ConflictException) {
                        // 组已终态(完成组不收 item)→ 留 Backlog
                    }
                }
        }
    }

    /** 子树软删/恢复(SQL 见 ItemTreeRepository)。 */
    private fun subtreeUpdate(
        rootId: Long,
        at: Instant?,
    ) {
        itemTree.updateSubtreeDeletedAt(rootId, at)
    }

    private fun softDeleteSubtree(
        rootId: Long,
        at: Instant,
    ) = subtreeUpdate(rootId, at)

    private fun restoreSubtree(rootId: Long) {
        itemTree.updateSubtreeDeletedAt(rootId, null)
        itemTree.backfillCloseReasonInSubtree(rootId) // YPJ-274:恢复终态票补 done
    }

    /** 物理删(回收站彻底删除):需求无级联先手动清(子树全量),item 子树随后真删。 */
    @Transactional
    fun purgeSubtree(rootId: Long) {
        itemTree.purgeRequirementsInSubtree(rootId)
        itemTree.purgeItemsInSubtree(rootId)
    }

    /** 回收站列表(已删 item 的子树根,删除时间倒序;子条目随父恢复,不单列)。 */
    fun recycleBin(): List<RecycleItemDto> {
        val rows = itemRepo.findByDeletedAtIsNotNullOrderByDeletedAtDesc()
        val rowObjectIds = rows.map { it.objectId }.toSet()
        // 只留子树根:父本身未删的才是根
        val parentObjectIds = rows.mapNotNull { it.parentObjectId }.toSet()
        val parentById =
            if (parentObjectIds.isEmpty()) {
                emptyMap()
            } else {
                itemRepo
                    .findByObjectIdIn(
                        parentObjectIds,
                    ).associateBy { it.objectId }
            }
        val roots =
            rows.filter { r ->
                val parent = r.parentObjectId?.let { parentById[it] }
                parent == null || parent.deletedAt == null
            }
        val visible = projectGuard.visibleProjectObjectIds() // YPJ-443:只返回可见项目的软删 item
        val projectMap = projects.findAll().associateBy { it.objectId }
        return roots
            .filter { visible == null || it.projectObjectId in visible }
            .map { item ->
                val project = projectMap[item.projectObjectId]
                RecycleItemDto(
                    itemId = item.objectId,
                    number = "${project?.key ?: "?"}-${item.number}",
                    title = item.title,
                    projectName = project?.name ?: "?",
                    deletedAt = item.deletedAt?.toString(),
                )
            }
    }

    data class RecycleItemDto(
        val itemId: UUID,
        val number: String,
        val title: String,
        val projectName: String,
        val deletedAt: String?,
    )

    @Transactional
    fun restore(itemId: UUID) {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireEditor(item.projectObjectId) // 行 11 延伸(spec 0182 开放决策 3):回收站恢复 editor+
        if (item.deletedAt == null) throw ConflictException("该 item 不在回收站")
        val deletedAt = item.deletedAt!! // 先记:子树置 null 后查不到
        restoreSubtree(item.id!!)
        reattachSubtreeToGroups(item.id!!, deletedAt)
        promoteRestoredUnderFinalParent(item)
        // spec 0271(YPJ-388):与 deleted 对称,只在根条目一行;放最后 → 阅读顺序「恢复 → 脱离原父」
        logActivity(item.objectId!!, "restored", null, subtreeSummary(item.id!!), actorId())
    }

    /**
     * spec 0247 D2(2026-12-06 拍板):恢复的子树若仍挂在**已完成**父条目下 → 逐级升为顶层,
     * 否则恢复即制造「Done 父 + 非终态子」失真。逐层 BFS:父已非终态后孙辈随父,不再单独提升。
     */
    private fun promoteRestoredUnderFinalParent(root: Item) {
        val project = projectOf(root.projectObjectId)
        val rows = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(root.projectObjectId)
        val byObjectId = rows.associateBy { it.objectId }
        val finalIds =
            statuses.findByProjectObjectIdOrderByPosition(root.projectObjectId)
                .filter { it.statusType == StatusType.FINAL }
                .mapNotNull { it.objectId }
                .toSet()
        val childrenByParent = rows.filter { it.parentObjectId != null }.groupBy { it.parentObjectId!! }
        val queue = ArrayDeque(listOf(root.objectId!!))
        val actor = actorId()
        while (queue.isNotEmpty()) {
            val node = byObjectId[queue.removeFirst()] ?: continue
            val parent = node.parentObjectId?.let { byObjectId[it] }
            val current =
                if (parent != null && parent.statusObjectId in finalIds && node.statusObjectId !in finalIds) {
                    val saved = itemRepo.save(node.copy(parentObjectId = null))
                    val parentNumber = "${project.key}-${parent.number}"
                    logActivity(saved.objectId!!, "parent_promoted", parentNumber, null, actor, reason = "promote_restore")
                    logActivity(parent.objectId!!, "parent_detached", "${project.key}-${node.number}", null, actor, reason = "promote_restore")
                    notificationService.notifyParentPromoted(saved, actor, parentNumber, "恢复时升为顶层")
                    saved
                } else {
                    node
                }
            childrenByParent[current.objectId]?.forEach { queue.addLast(it.objectId!!) }
        }
    }

    @Transactional
    fun purge(itemId: UUID) {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireEditor(item.projectObjectId) // 行 11/C4:彻底删 editor+
        if (item.deletedAt == null) throw ConflictException("该 item 不在回收站")
        projects.lockByObjectId(item.projectObjectId) // YPJ-128 统一锁序:第一把锁必须是 project 行(spec 0096)
        purgeSubtree(item.id!!)
        feasibilityService.recomputeProjectSignal(item.projectObjectId)
    }

    /**
     * YPJ-553(spec 0320):任意后代进入 ACTIVE → 祖先链上仍处 START 的票随之转入该项目 position 最小的 ACTIVE 状态。
     * 只进不退(R3):祖先已 ACTIVE/FINAL 不动(FINAL 是人拍板的完成,机器不得翻案);完成/回退永远手动。
     * spec 0307 §7「子票全 Done 父票可自动 Done」同票废止——本联动只覆盖「是否开工」半边。
     * 非 private:GithubSyncService.applyEvent(webhook 自动转 ACTIVE)同口径复用。
     */
    fun propagateActiveToAncestors(item: Item, projectObjectId: UUID, actorId: UUID?) {
        val activeStatus = statuses.findByProjectObjectIdOrderByPosition(projectObjectId)
            .firstOrNull { it.statusType == StatusType.ACTIVE } ?: return
        var parentId = item.parentObjectId
        while (parentId != null) {
            val parent = itemRepo.findByObjectId(parentId) ?: break
            val parentStatus = statuses.findByProjectObjectIdAndObjectId(projectObjectId, parent.statusObjectId)
            if (parentStatus?.statusType == StatusType.START) {
                val saved = itemRepo.save(parent.copy(statusObjectId = activeStatus.objectId))
                participantService.materializeOnStatusChange(saved.objectId!!, projectObjectId, saved.assigneeObjectId, parentStatus.objectId, activeStatus, actorId)
                repositionAtEnd(projectObjectId, saved.objectId!!, activeStatus.objectId!!)
                historyRepo.save(
                    ItemStatusHistory(
                        itemObjectId = saved.objectId!!, // YPJ-553:联动非人手,actor 留操作者但 source 区分
                        fromStatusObjectId = parent.statusObjectId,
                        toStatusObjectId = activeStatus.objectId!!, // source=auto_child:父票联动(非手动/非 github)
                        source = "auto_child",
                        actorMemberObjectId = actorId,
                    ),
                )
                logActivity(saved.objectId!!, "status_changed", parentStatus.name, "${activeStatus.name}(子票开工联动)", actorId)
                notificationService.notifyStatusChange(saved, actorId, parentStatus.name, activeStatus.name)
            }
            parentId = parent.parentObjectId
        }
    }

    private fun actorId(): UUID = memberService.current().objectId!!

    /** spec 0247(YPJ-161):阻塞子树判定——直接子中"自身或任一后代非终态"者(web 预检 / GB 留痕 / update 校验共用口径)。 */
    fun blockingChildrenOf(item: Item): List<BlockingChild> {
        val rows = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(item.projectObjectId)
        val finalIds =
            statuses.findByProjectObjectIdOrderByPosition(item.projectObjectId)
                .filter { it.statusType == StatusType.FINAL }
                .mapNotNull { it.objectId }
                .toSet()
        return blockingChildren(rows, { it in finalIds }, item.objectId!!)
    }

    private fun promoteChildrenToTopLevel(
        projectKey: String,
        parent: Item,
        blocked: List<BlockingChild>,
        actorId: UUID,
    ) {
        val numbers = blocked.joinToString("、") { "$projectKey-${it.item.number}" }
        blocked.forEach { child ->
            val saved = itemRepo.save(child.item.copy(parentObjectId = null))
            logActivity(saved.objectId!!, "parent_promoted", "$projectKey-${parent.number}", null, actorId, reason = "promote_auto")
            // spec 0247 D3:负责人才收通知(creator/评论者不惊动;自己点自己完成则跳过)
            notificationService.notifyParentPromoted(saved, actorId, "$projectKey-${parent.number}", "随父完成升为顶层")
        }
        logActivity(parent.objectId!!, "children_promoted", null, "已升为顶层", actorId, reason = "promote_auto")
    }

    private fun logActivity(
        itemId: UUID,
        kind: String,
        oldValue: String?,
        newValue: String?,
        actorId: UUID?, // YPJ-553:联动路径(webhook)无人工来源,允许 null
        reason: String? = null,
    ) {
        activityLogger.log(itemId, kind, oldValue, newValue, actorId, reason)
    }

    /** spec 0202(YPJ-330):归属变更活动行,供 ItemGroupService 两处写入口同事务调;null 侧 = Backlog(派生桶,非实体)。 */
    fun logMembershipActivity(
        itemId: UUID,
        fromGroup: String?,
        toGroup: String?,
        reason: String?,
    ) {
        logActivity(itemId, "membership_changed", fromGroup ?: "Backlog", (toGroup ?: "Backlog") + MEMBERSHIP_REASON_LABELS[reason].orEmpty(), actorId())
    }

    /** spec 0271(YPJ-388):子树软删/恢复的汇总值——只在根条目一行,子条目不留行(台账 §二.6)。 */
    private fun subtreeSummary(rootId: Long): String? = (itemTree.subtreeObjectIds(rootId).size - 1).takeIf { it > 0 }?.let { "含 $it 个子条目" }

    /** spec 0271:整表替换前的同构快照,old 不再恒 null,可看出增删。 */
    private fun requirementSnapshot(itemObjectId: UUID): String {
        val rows = requirementRepo.findByItemObjectId(itemObjectId)
        if (rows.isEmpty()) return "(清空)"
        val names = definitions.findAllByObjectIdIn(rows.map { it.attributeDefinitionObjectId }.toSet()).associate { it.objectId!! to it.name }
        return rows.joinToString(";") { r -> (names[r.attributeDefinitionObjectId] ?: "?") + (r.minLevel?.let { ">=" + it } ?: "") }
    }

    private fun attributeSnapshot(itemObjectId: UUID): String = toAttrDtos(itemAttributes.findByItemObjectId(itemObjectId)).joinToString(";") { it.attribute + "=" + it.value }.ifEmpty { "(清空)" }

    private fun labelSnapshot(
        workspaceObjectId: UUID,
        itemObjectId: UUID,
    ): String {
        val names = definitions.findByWorkspaceObjectId(workspaceObjectId).associate { it.objectId!! to it.name }
        return itemLabels
            .findByItemObjectIdIn(listOf(itemObjectId))
            .map { names[it.attributeDefinitionObjectId] ?: "?" }
            .joinToString(";")
            .ifEmpty { "(清空)" }
    }

    /** wire 契约 = HEAD 命名(actorMemberId;值已是 objectId)。web Activity 类型按此消费。 */
    data class ActivityDto(
        val objectId: UUID,
        val kind: String,
        val oldValue: String?,
        val newValue: String?,
        val reason: String?,
        val actorMemberId: UUID?,
        val createdAt: java.time.Instant,
    )

    /** 项目 level-1 类型 key(spec 0100 切片B 唯一口径);无 level-1 → null(项目无 sprint 语义)。 */
    private fun level1Key(projectObjectId: UUID): String? = lookupCache.groupTypeAtLevel(projectObjectId, 1)?.typeKey // YPJ-586:走 574 缓存(写侧已逐出)

    fun activity(itemId: UUID): List<ActivityDto> {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        return activityRepo
            .findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!)
            .map { ActivityDto(it.objectId, it.kind, it.oldValue, it.newValue, it.reason, it.actorMemberObjectId, it.createdAt) }
    }

    // ---------- 内部 ----------

    /** 防环:沿新父链上行,遇到自身即拒绝(领域规则 2)。 */
    private fun ensureNoCycle(
        item: Item,
        newParent: Item,
    ) {
        var cursor: UUID? = newParent.objectId
        var hops = 0
        while (cursor != null) {
            if (cursor == item.objectId) throw ConflictException("不能把 item 挂到自己的后代下")
            cursor = itemTree.findParentObjectId(cursor)
            if (++hops > 10_000) throw ConflictException("item 树异常,拒绝操作") // ponytail: 深度上限兜底
        }
    }

    /** D3(spec 0052):按 id 直取项目行,替代 findAll().firstOrNull 的整表扫描。 */
    private fun projectOf(projectObjectId: UUID): yangzhou.persistence.Project = projects.findByObjectId(projectObjectId) ?: throw NotFoundException("项目不存在")

    /** D3(spec 0052):单项目 item 组装上下文,list()/get() 共享。 */
    /** YPJ-572(spec 0338):level-1 sprint 归属(活行优先,否则最近历史行;YPJ-174/YPJ-62 口径,0336 单遍历)。 */
    private fun sprintMembership(
        projectObjectId: UUID,
        ms: List<ItemGroupMember>,
        groupById: Map<UUID, yangzhou.persistence.ItemGroup>,
    ): Pair<Map<UUID, yangzhou.persistence.ItemGroup>, Map<UUID, yangzhou.persistence.ItemGroup>> {
        val l1 = level1Key(projectObjectId)
        val currentSprint = LinkedHashMap<UUID, yangzhou.persistence.ItemGroup>()
        val firstNonCompleted = HashMap<UUID, yangzhou.persistence.ItemGroup>()
        val maxCompleted = HashMap<UUID, yangzhou.persistence.ItemGroup>()
        for (m in ms) {
            val g = groupById[m.groupObjectId] ?: continue
            if (g.type != l1) continue
            if (g.status != "completed") {
                currentSprint[m.itemObjectId] = g // 后者覆盖:与原 .toMap() 一致
                firstNonCompleted.putIfAbsent(m.itemObjectId, g)
            } else {
                val prev = maxCompleted[m.itemObjectId]
                if (prev == null || prev.createdAt < g.createdAt) maxCompleted[m.itemObjectId] = g // 并列取先到:与原 maxBy 一致
            }
        }
        val latestSprint = LinkedHashMap<UUID, yangzhou.persistence.ItemGroup>()
        for ((id, g) in firstNonCompleted) latestSprint[id] = g
        for ((id, g) in maxCompleted) if (id !in firstNonCompleted) latestSprint[id] = g
        return currentSprint to latestSprint
    }

    /**
     * YPJ-572(spec 0338):get() 单票装配——不再全项目 buildCtx。
     * slim=true(写路径返回体):依赖/需求/标签不查,对应派生段恒空(契约形状不变;spec §3.2 方案 A)。
     */
    private fun singleCtx(
        project: yangzhou.persistence.Project,
        item: Item,
        slim: Boolean,
    ): ItemCtx {
        val projectObjectId = project.objectId!!
        val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
        val attrNames = definitions.findByWorkspaceObjectId(project.workspaceObjectId).associate { it.objectId!! to it.name }
        val memberObjectIds = listOfNotNull(item.assigneeObjectId, item.reporterObjectId)
        val memberMap =
            if (memberObjectIds.isEmpty()) {
                emptyMap()
            } else {
                members.findAllByObjectIdIn(memberObjectIds).associateBy { it.objectId }
            }
        // sprint 归属恒真值(0338 方案 A 保真字段:PATCH 响应读 sprintName;web api.http 均断言)
        val ms = memberships.findByItemObjectIdIn(listOf(item.objectId!!))
        val (currentSprint, latestSprint) =
            if (ms.isEmpty()) {
                emptyMap<UUID, yangzhou.persistence.ItemGroup>() to emptyMap()
            } else {
                val groupById =
                    groups
                        .findAllByObjectIdIn(
                            ms
                                .map {
                                    it.groupObjectId
                                }.toSet(),
                        ).associateBy { it.objectId!! }
                sprintMembership(projectObjectId, ms, groupById)
            }
        val blockers = if (slim) emptyList() else dependencyService.unfinishedBlockerNumbers(item)
        val reqs = if (slim) emptyList() else requirementRepo.findByItemObjectId(item.objectId!!)
        val labelsByItem: Map<UUID, List<String>> =
            if (slim) {
                emptyMap()
            } else {
                itemLabels
                    .findByItemObjectIdIn(listOf(item.objectId!!))
                    .groupBy { it.itemObjectId }
                    .mapValues { (_, rows) -> rows.map { attrNames[it.attributeDefinitionObjectId] ?: "?" }.sorted() }
            }
        val containerIds = itemRepo.findParentObjectIdsIn(listOf(item.objectId!!)).toSet() // spec 0276(YPJ-421),单票口径
        return ItemCtx(
            project,
            statusById,
            if (blockers.isEmpty()) emptySet() else setOf(item.objectId!!),
            attrNames,
            memberMap,
            reqs,
            currentSprint,
            latestSprint,
            labelsByItem,
            containerIds,
            if (blockers.isEmpty()) emptyMap() else mapOf(item.objectId!! to blockers),
        )
    }

    /**
     * YPJ-572(spec 0338):写路径精简返回体——ItemDto 全形状,派生昂贵段恒空
     * (requirements/attributes/labels/gitRefs/blockedBy=[]、startedAt/completedAt/milestoneIds/parentNumber=null、blocked=false);
     * 保真 = toDto 核心字段,warnings/autoAssignedSprintName 由调用方 copy 追加(spec §3.2 证据表)。
     */
    fun getSlim(itemId: UUID): ItemDto {
        val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 与 get() 同门:写路径返回体不越权
        return singleCtx(projectOf(item.projectObjectId), item, slim = true).toDto(item)
    }

    private fun buildCtx(
        project: yangzhou.persistence.Project,
        projectItems: List<Item>,
        blockedSourceItems: List<Item> = projectItems, // YPJ-571(spec 0336):list() 复用已加载 projectItems;get() 显式传全项目(YPJ-572 再收窄)
        depRows: List<ItemDependency>? = null, // YPJ-604(spec 0365):调用方已有依赖行时直传,省一次同集查询(591 重载)
    ): ItemCtx {
        val projectObjectId = project.objectId!!
        val statusById = lookupCache.statusesByProject(projectObjectId).associateBy { it.objectId } // YPJ-586:走 574 缓存
        // YPJ-571(spec 0336):blocked 一次快照(原 blockedItemObjectIds + blockedByMap 各自重查全项目 item/status/dependency)
        val blockedSnapshot =
            if (depRows != null) {
                dependencyService.blockedSnapshot(project.key, blockedSourceItems, statusById, depRows)
            } else {
                dependencyService.blockedSnapshot(project.key, blockedSourceItems, statusById)
            }
        val attrNames = definitions.findByWorkspaceObjectId(project.workspaceObjectId).associate { it.objectId!! to it.name }
        val memberMap = members.findByWorkspaceObjectId(project.workspaceObjectId).associateBy { it.objectId }
        val itemObjectIds = projectItems.mapNotNull { it.objectId }
        val containerIds = itemObjectIds.takeIf { it.isNotEmpty() }?.let { itemRepo.findParentObjectIdsIn(it) }?.toSet() ?: emptySet() // spec 0276(YPJ-421):父票派生口径唯一来源
        val reqs = requirementRepo.findByItemObjectIdIn(itemObjectIds)
        val labelsByItem =
            itemLabels.findByItemObjectIdIn(itemObjectIds).groupBy { it.itemObjectId }.mapValues { (_, rows) ->
                rows.map { attrNames[it.attributeDefinitionObjectId] ?: "?" }.sorted()
            }
        val ms = memberships.findByItemObjectIdIn(itemObjectIds)
        // YPJ-586:一次算出并复用(原在 else 分支里重查一遍 findAllByObjectIdIn,前一次结果完全未使用)
        val groupById =
            if (ms.isEmpty()) {
                emptyMap()
            } else {
                groups.findAllByObjectIdIn(ms.map { it.groupObjectId }.toSet()).associateBy { it.objectId!! }
            }
        // YPJ-572(spec 0338):level-1 sprint 归属单遍历(0336 口径)抽给 buildCtx 与单票装配共用
        val (currentSprint, latestSprint) =
            if (ms.isEmpty()) {
                emptyMap<UUID, yangzhou.persistence.ItemGroup>() to emptyMap()
            } else {
                sprintMembership(projectObjectId, ms, groupById)
            }
        return ItemCtx(project, statusById, blockedSnapshot.blockedIds, attrNames, memberMap, reqs, currentSprint, latestSprint, labelsByItem, containerIds, blockedSnapshot.blockedBy)
    }

    private inner class ItemCtx(
        val project: yangzhou.persistence.Project,
        val statusById: Map<UUID, yangzhou.persistence.Status>,
        val blockedIds: Set<UUID>,
        val attrNames: Map<UUID, String>,
        val memberMap: Map<UUID, yangzhou.persistence.Member>,
        val reqs: List<Requirement>,
        val currentSprint: Map<UUID, yangzhou.persistence.ItemGroup>,
        val latestSprint: Map<UUID, yangzhou.persistence.ItemGroup>,
        val labelsByItem: Map<UUID, List<String>> = emptyMap(),
        val containerIds: Set<UUID> = emptySet(), // spec 0276(YPJ-421)
        val blockedByMap: Map<UUID, List<String>> = emptyMap(), // YPJ-472(spec 0290 §2.2)
    ) {
        val finalIds: Set<UUID> = statusById.filterValues { it.statusType == StatusType.FINAL }.keys
        val startIds: Set<UUID> = statusById.filterValues { it.statusType == StatusType.START }.keys // YPJ-132 生命周期派生用
        private val statusNames = statusById.mapValues { it.value.name }
        private val memberNames = memberMap.mapValues { it.value.displayName }
        private val reqsByItem = reqs.groupBy { it.itemObjectId } // YPJ-571(spec 0336):toDto O(N×M) filter → 索引
        private val now = LocalDateTime.now(clock) // YPJ-571(spec 0336):每条两次 now → 每上下文一次

        fun statusName(item: Item): String? = statusNames[item.statusObjectId]

        fun toDto(item: Item): ItemDto = ItemDto(
            itemId = item.objectId,
            number = "${project.key}-${item.number}",
            title = item.title,
            description = item.description,
            type = item.type,
            status = statusNames[item.statusObjectId]?.let { if (item.deletedAt != null) "[已删除] $it" else it } ?: "?",
            startDate = item.startDate?.toString(),
            dueDate = item.dueDate?.toString(),
            overdue = isOverdue(item.dueDate, now, statusById[item.statusObjectId]?.statusType == StatusType.FINAL),
            feasSignal = item.feasSignal,
            priority = item.priority,
            estimateValue = item.estimateValue,
            estimateUnit = item.estimateUnit,
            container = item.objectId in containerIds,
            blocked = item.objectId in blockedIds,
            blockedBy = blockedByMap[item.objectId] ?: emptyList(), // YPJ-472(spec 0290 §2.2)
            assignee = item.assigneeObjectId?.let { memberNames[it] },
            assigneeColor = item.assigneeObjectId?.let { memberMap[it]?.color },
            // spec 0290(YPJ-470):报告人(名字 + 色,同 assignee 形态)
            reporter = item.reporterObjectId?.let { memberNames[it] },
            reporterColor = item.reporterObjectId?.let { memberMap[it]?.color },
            // YPJ-311(spec 0191):负责人停用标记(前端三处 chip;复职即消失)
            assigneeDisabled = item.assigneeObjectId?.let { memberMap[it]?.status == MemberStatus.DISABLED } ?: false,
            dueSoon = isDueSoon(item.dueDate, now),
            createdAt = item.createdAt.toString(),
            sprintId = latestSprint[item.objectId]?.objectId,
            sprintName = latestSprint[item.objectId]?.name,
            onBoard = item.onBoard,
            closeReason = item.closeReason,
            closeNote = item.closeNote,
            externalRef = item.externalRef,
            parentItemId = item.parentObjectId,
            requirements =
            reqsByItem[item.objectId].orEmpty().map {
                RequirementDto(attrNames[it.attributeDefinitionObjectId] ?: "?", it.minLevel)
            },
            labels = labelsByItem[item.objectId].orEmpty(),
        )
    }

    private fun resolveRequirements(
        workspaceObjectId: UUID,
        requirements: List<RequirementDto>,
    ): List<Pair<UUID, Int?>> {
        val defs = definitions.findByWorkspaceObjectId(workspaceObjectId)
        return requirements
            .groupBy { it.attribute }
            .map { (name, list) ->
                if (list.size > 1) throw BadRequestException("需求属性重复:$name 只能出现一次")
                val def =
                    defs.firstOrNull { it.name == name }
                        ?: throw BadRequestException("词表中没有属性:$name(先建属性)")
                if (def.kind == "label") throw BadRequestException("标签类词表请走 /items/{id}/labels") // spec 0197:标签≠需求
                def.objectId!! to list.first().minLevel
            }
    }
}

data class RequirementInput(
    val attribute: String,
    val minLevel: Int? = null,
)

data class CreateItemRequest(
    @field:NotBlank val title: String,
    val description: String? = null,
    val type: String = "task",
    val parentItemId: UUID? = null,
    val statusItemId: UUID? = null,
    val externalRef: String? = null,
    val requirements: List<RequirementInput> = emptyList(),
    val sprintId: UUID? = null,
    val estimateValue: String? = null, // YPJ-186(spec 0128):预估三态,与 priority/日期同式
    val estimateUnit: String? = null,
    val container: Boolean = false, // spec 0276(YPJ-421):声明父票——仅作建票预估豁免,不落库
    val reporterItemId: UUID? = null, // spec 0290(YPJ-470):报告人,缺省=当前用户
)

data class ReporterRequest(
    val reporterItemId: UUID? = null,
)

data class AssigneeRequest(
    val assigneeItemId: UUID? = null,
    /** spec 0291:lead 从 409 弹层「仍要改派」进入;普通成员无效。 */
    val force: Boolean = false,
)

data class ReplaceRequirementsRequest(
    val requirements: List<RequirementInput> = emptyList(),
)

data class ReplaceItemAttributesRequest(
    val values: List<AttributeValueInput> = emptyList(),
)

data class ReplaceLabelsRequest(
    val labels: List<String> = emptyList(),
)

data class AttributeValueInput(
    val attribute: String,
    val value: String,
)

data class UpdateItemRequest(
    val title: String? = null,
    val description: String? = null,
    val type: String? = null,
    val statusItemId: UUID? = null,
    val parentItemId: UUID? = null,
    val startDate: String? = null,
    val dueDate: String? = null,
    val priority: String? = null,
    val estimateValue: String? = null, // YPJ-186(spec 0128):预估三态
    val estimateUnit: String? = null,
    val closeReason: String? = null, // YPJ-274(spec 0167):仅转终态或终态票可带
    val closeNote: String? = null,
    val promoteOpenChildren: Boolean = false, // spec 0247(YPJ-161):确认把含非终态项的子树升为顶层
)

/** YPJ-274(spec 0167):关闭理由封闭枚举(与 ck_item_close_reason 一致)及中文文案(活动留痕/CLI 用)。 */
val CLOSE_REASONS = setOf("done", "wontfix", "expired", "duplicate", "superseded")
val CLOSE_REASON_LABELS = mapOf("done" to "完成", "wontfix" to "不做", "expired" to "过期", "duplicate" to "重复", "superseded" to "被取代")

/** spec 0202(YPJ-330):归属变更活动行 new 尾缀的理由标签(只认处置;manual/null 不显,old→new 自明)。 */
val MEMBERSHIP_REASON_LABELS = mapOf("disposition" to "(随组完成处置)")

/** dueSoon/overdue 纯函数(时钟纪律:today 由注入 Clock 提供,可测;spec 0051)。 */
/** YPJ-208(spec 0138 切片 b):解析项目工作日历(非法存值兑退缺省;SRS v4 §3.2 缺省全天窗,信任边界在 settings 写入)。 */
internal fun workdayBounds(project: yangzhou.persistence.Project): Pair<LocalTime, LocalTime> {
    val ws = runCatching { LocalTime.parse(project.workdayStart) }.getOrElse { DEFAULT_WORKDAY_START }
    // "24:00"=全天窗终点(SRS v4 §3.2,2026-11-21 拍板);LocalTime.parse 不认 24:00,显式拦截
    val we = if (project.workdayEnd.trim() == "24:00") {
        LocalTime.MIDNIGHT
    } else {
        runCatching { LocalTime.parse(project.workdayEnd) }.getOrElse { DEFAULT_WORKDAY_END }
    }
    return ws to we
}

/** spec 0259(YPJ-400):排期换算的日历实例——带上项目午休(休息窗),缺省/非法票=无休息窗。 */
internal fun workdayCalculator(
    project: yangzhou.persistence.Project,
    ws: LocalTime,
    we: LocalTime,
    skipWeekends: Boolean,
): WorkdayCalculator {
    fun time(s: String?): LocalTime? = s?.let { runCatching { LocalTime.parse(it.trim()) }.getOrNull() }
    return WorkdayCalculator(
        ws,
        we,
        skipWeekends = skipWeekends,
        breakStart = time(project.workdayBreakStart),
        breakEnd = time(project.workdayBreakEnd),
    )
}

/** date-only 输入的默认工作日界(日历缺失/非法时兜底;SRS v4:00:00/24:00 全天窗)。 */
internal val DEFAULT_WORKDAY_START: LocalTime = LocalTime.MIDNIGHT
internal val DEFAULT_WORKDAY_END: LocalTime = LocalTime.MIDNIGHT

/** 每日窗分钟数(单点;两端 00:00 = 全天 1440,与 WorkdayCalculator.isFullDay 同口径)。 */
internal fun workdayWindowMinutes(ws: LocalTime, we: LocalTime): Long = if (ws == LocalTime.MIDNIGHT && we == LocalTime.MIDNIGHT) {
    1440L
} else {
    java.time.Duration.between(ws, we).toMinutes()
}

/** YPJ-235(spec 0146):estimate → WorkdayCalculator 小时;unit 缺失/未知按 hour兜底(信任边界在 EstimateInput)。 */
// YPJ-243(spec 0150):互算警告文案集中(中文,前端 toast 原文展示)
private const val W_DUE_FROM_ESTIMATE = "截止时间已按预估重算"
private const val W_NO_START_ESTIMATE = "无开始日期,截止时间未铺算"
private const val W_NO_START_DUE = "无开始日期,预估未按起止反推"
private const val W_DUE_CLEAR_BACKFILL = "截止时间已按预估回填(清除被推算覆盖)"
private const val W_EST_FROM_DATES = "预估已按起止重算:%s"
private const val W_EST_CLAMP = "预估超出上限 999,已钳制"
private const val W_CONFLICT = "起止时长与预估不一致,已按双值保存"

internal fun estimateHours(
    estimateValue: Double?,
    estimateUnit: String?,
    workdayStart: LocalTime,
    workdayEnd: LocalTime,
): Double? {
    val v = estimateValue ?: return null
    val winMin = workdayWindowMinutes(workdayStart, workdayEnd).toDouble()
    return when (estimateUnit ?: "hour") {
        "hour" -> v
        "day" -> v * winMin / 60.0
        // SRS v4 §3.3(2026-11-21 拍板):week = 7 天(无 weekend 休息日语义;旧 5×窗废止)
        "week" -> v * 7 * winMin / 60.0
        else -> v
    }
}

internal fun isOverdue(
    due: LocalDate?,
    today: LocalDate,
    statusFinal: Boolean,
): Boolean = due != null && due < today && !statusFinal

/** YPJ-208(spec 0138):item 起止升到时刻级,overdue 改时刻口径;LocalDate 重载供 milestone targetDate(保持 DATE)同用。 */
internal fun isOverdue(
    due: LocalDateTime?,
    now: LocalDateTime,
    statusFinal: Boolean,
): Boolean = due != null && now > due && !statusFinal

internal fun isDueSoon(
    due: LocalDate?,
    today: LocalDate,
): Boolean = due != null && due >= today && due < today.plusDays(3)

/** 时刻口径:窗口 [now, now+3d) 右开;与日期版同语义的 minute 级平移。 */
internal fun isDueSoon(
    due: LocalDateTime?,
    now: LocalDateTime,
): Boolean = due != null && due >= now && due < now.plusDays(3)

/** YPJ-186(spec 0128):预估显示文本(activity log 用;数值去尾零+单位 key)。 */
internal fun estimateText(
    value: Double?,
    unit: String?,
): String = when {
    value == null || unit == null -> "(空)"
    value == value.toLong().toDouble() -> "${value.toLong()} $unit"
    else -> "$value $unit"
}

/** YPJ-186(spec 0128):预估三态合并(与 priority/日期同式)——两 null=不改;空对=清除;值对=设置。required 项目显式清除 → 400(spec 0276:有未删子票的父票放行)。 */
internal fun applyEstimate(
    current: Item,
    valueText: String?,
    unitText: String?,
    required: Boolean,
    hasChildren: Boolean = false,
): Item {
    val parsed = EstimateInput.parse(valueText, unitText) ?: return current
    val (value, unit) = parsed
    // 同值跳过在前:required 项目里「已空再清」=无变化,不拦(spec 0128:required 只禁「从有到无」)
    if (value == current.estimateValue && unit == current.estimateUnit) return current
    if (value == null && required && !hasChildren) throw BadRequestException("本项目立票必须填预估,不能清除")
    return current.copy(estimateValue = value, estimateUnit = unit)
}

/** YPJ-186(spec 0128):预估输入——value+unit 成对,unit 封闭枚举(复用 180 的 EstimateScales.UNITS)。 */
object EstimateInput {
    /** 三态:null=不改/未提供;Pair(null,null)=清除;Pair(v,u)=设置(校验 value∈(0,999]、unit∈枚举)。单给其一 → 400。 */
    fun parse(
        valueText: String?,
        unitText: String?,
    ): Pair<Double?, String?>? {
        if (valueText == null && unitText == null) return null
        val v = valueText?.trim().orEmpty()
        val u = unitText?.trim().orEmpty()
        if (v.isEmpty() && u.isEmpty()) return null to null
        if (v.isEmpty() || u.isEmpty()) throw BadRequestException("estimateValue 与 estimateUnit 须成对提供")
        val value = v.toDoubleOrNull() ?: throw BadRequestException("estimateValue 须为数字")
        if (value <= 0.0 || value > 999.0) throw BadRequestException("estimateValue 须在 (0,999] 区间")
        if (u !in yangzhou.api.business.project.EstimateScales.UNITS) {
            throw BadRequestException("estimateUnit 须为 hour/day/week")
        }
        return value to u
    }
}
