package yangzhou.api.business.project

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.github.VcsEvent
import yangzhou.api.business.item.LifecycleTimes
import yangzhou.api.business.item.estimateHours
import yangzhou.api.business.item.workdayBounds
import yangzhou.api.business.item.workdayCalculator
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.persistence.MemberRole
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectWorkflowRule
import yangzhou.persistence.Role
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectDeletionRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.ProjectWorkflowRuleRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.LocalDateTime
import java.util.UUID

/** YPJ-233(spec 0148)+ YPJ-244/SRS v4 修订(2026-11-21 拍板;第三方评审 P0-2/P1-1 修订):排序锚 = 渲染锚——
 *  叶行锚 = min(计划层左端(startDate ?? dueDate ?? 借锚位), 实际层左端(actualStart ?? actualEnd 完成点))——行序与可见条最左端一致;
 *  借锚位 = 依赖锚 ?? 父链 group 借锚(与前端 groupStartOf 同口径,兜底路径 SRS §5.3)(YPJ-245 §8.2);
 *  父行 = 可见子树**每行**(含父行自己)渲染元素并集最早端(YPJ-422/spec 0407 反向修订 SRS §4.3:
 *  父行自有日期不再作废;自有**状态史**仍不参与)。
 *  未排期 = 叶行计划层(含借锚位)与实际层均无任何可渲染元素(start/due/借锚/actualStart/actualEnd 全空,SRS §5.4);
 *  未排靠后,number 兜底。纯函数直测(GanttRowOrderTest)。 */
internal fun ganttWalkOrder(
    siblings: List<yangzhou.persistence.Item>,
    childrenOf: (UUID) -> List<yangzhou.persistence.Item>,
    borrowedAnchorOf: (yangzhou.persistence.Item) -> LocalDateTime?,
    actualOf: (yangzhou.persistence.Item) -> Pair<LocalDateTime?, LocalDateTime?>,
): List<yangzhou.persistence.Item> {
    val memo = HashMap<UUID, LocalDateTime?>()
    fun subtreeMinOf(item: yangzhou.persistence.Item): LocalDateTime? {
        val id = item.objectId!!
        if (memo.containsKey(id)) return memo[id]
        val kids = childrenOf(id)
        val (aS, aE) = actualOf(item)
        // YPJ-422(spec 0407,反向修订 SRS §4.3):父行自有元素**并入**包络(不再作废),
        // 与前端 useEnvelope.summaryOf 同口径(计划左端 start??due??借锚 + 实际左端 actualStart??完成点)
        val own =
            listOfNotNull(item.startDate ?: item.dueDate ?: borrowedAnchorOf(item), aS ?: aE)
        val a = (own + kids.mapNotNull { c -> subtreeMinOf(c) }).minOrNull()
        memo[id] = a
        return a
    }
    siblings.forEach { subtreeMinOf(it) }
    fun isUnscheduled(item: yangzhou.persistence.Item): Boolean {
        if (childrenOf(item.objectId!!).isNotEmpty()) return memo[item.objectId!!] == null
        val (aS, aE) = actualOf(item)
        return item.startDate == null && item.dueDate == null && borrowedAnchorOf(item) == null && aS == null && aE == null
    }
    fun anchorOf(item: yangzhou.persistence.Item): LocalDateTime? {
        if (childrenOf(item.objectId!!).isNotEmpty()) return memo[item.objectId!!]
        val (aS, aE) = actualOf(item)
        return listOfNotNull(item.startDate ?: item.dueDate ?: borrowedAnchorOf(item), aS ?: aE).minOrNull()
    }
    return siblings.sortedWith(
        compareBy(
            { isUnscheduled(it) }, // 未排期靠后
            { anchorOf(it) ?: LocalDateTime.MAX }, // 锚升序
            { it.number }, // 稳定兜底:同锚 / 未排期组内按创建序
        ),
    )
}

/** Project = 编号(key-N)+ workflow + 视图容器(ADR-0001)。 */
@Service
class ProjectService(
    private val adminGuard: AdminGuard,
    private val projects: ProjectRepository,
    private val statuses: StatusRepository,
    private val workflowRules: ProjectWorkflowRuleRepository,
    private val items: yangzhou.persistence.repository.ItemRepository,
    private val workspaceService: WorkspaceService,
    private val deletions: ProjectDeletionRepository,
    private val members: yangzhou.api.business.member.MemberService,
    private val projectMembers: yangzhou.persistence.repository.ProjectMemberRepository,
    private val memberRoles: MemberRoleRepository,
    private val groupTypes: yangzhou.persistence.repository.ItemGroupTypeRepository,
    private val itemTypes: yangzhou.persistence.repository.ItemTypeRepository,
    private val groupWorkflow: yangzhou.api.business.itemgroup.GroupWorkflowService,
    // spec 0141(YPJ-220):范围过滤——board/group 复用 ItemGroupService 语义,milestone/release 直取挂接表
    private val itemGroupService: yangzhou.api.business.itemgroup.ItemGroupService,
    private val milestones: yangzhou.persistence.repository.MilestoneRepository,
    private val milestoneItems: yangzhou.persistence.repository.MilestoneItemRepository,
    private val releases: yangzhou.persistence.repository.ReleaseRepository,
    private val releaseItems: yangzhou.persistence.repository.ReleaseItemRepository,
    private val dependencyService: yangzhou.api.business.dependency.DependencyService,
    // YPJ-222(spec 0147):实际起止推导 + 清单完成率 + 负责人名
    private val historyRepo: yangzhou.persistence.repository.ItemStatusHistoryRepository,
    private val checklists: yangzhou.persistence.repository.ChecklistItemRepository,
    private val memberRepo: yangzhou.persistence.repository.MemberRepository,
    private val timeEntries: yangzhou.persistence.repository.TimeEntryRepository,
    private val itemDependencies: yangzhou.persistence.repository.ItemDependencyRepository,
    private val baselines: yangzhou.persistence.repository.ItemGroupBaselineRepository,
    /** YPJ-324(spec 0411):看板序(列内 position)供「按看板顺序串联」排序 */
    private val boardOrders: yangzhou.persistence.repository.BoardItemOrderRepository,
    private val mapper: ObjectMapper,
    private val lookupCache: yangzhou.api.cache.LookupCache,
) {

    private val log = LoggerFactory.getLogger(ProjectService::class.java)

    data class StatusDto(val statusId: UUID, val name: String, val icon: String?, val statusType: StatusType, val position: Int, val requireCloseReason: Boolean = false) // YPJ-274:前端据源状态决定转终态是否弹窗
    data class ProjectDto(
        val projectId: UUID,
        val key: String,
        val name: String,
        val archived: Boolean,
        val feasSignal: String?,
        val releaseEnabled: Boolean,
        val milestoneEnabled: Boolean,
        /** YPJ-180:工作量刻度(null 存储=内置默认)。 */
        val estimateScales: List<EstimateScaleDto>,
        val estimateRequired: Boolean,
        val estimateScalesIsDefault: Boolean,
        /** YPJ-208(spec 0138 切片 b):工作日历(HH:mm)。 */
        val workdayStart: String,
        val workdayEnd: String,
        /** YPJ-399(spec 0258):午休窗(HH:mm,可空=无午休)。 */
        val workdayBreakStart: String?,
        val workdayBreakEnd: String?,
        /** YPJ-506(spec 0296):周起始日 1=周一…7=周日。 */
        val weekStartDay: Int,
        /** YPJ-226(spec 0163):work=工作制(跳周末) / wall=墙钟制。 */
        val workMode: String,
        /** YPJ-216(spec 0164):组拉入缺省(null=未设置,渲染回退中档/0)。 */
        val defaultEstimateValue: String?,
        val defaultEstimateUnit: String?,
        val defaultStartOffsetMinutes: Long?,
        /** YPJ-266(spec 0409):甘特「已完成组」默认收起(项目级;false=默认展开)。 */
        val ganttCollapseCompleted: Boolean = false,
        val statuses: List<StatusDto>,
    )

    @Transactional
    fun create(key: String, name: String): ProjectDto {
        if (projects.existsByKey(key)) throw ConflictException("项目 key 已存在:$key")
        val workspaceObjectId = workspaceService.required().objectId!!
        val project = projects.save(Project(workspaceObjectId = workspaceObjectId, key = key, name = name, workMode = WORK_MODE_DEFAULT))
        // 默认 workflow:To Do / In Progress / In Review / QA / Done(final)——模板系统的最小预置(V7 5 列)
        val saved = defaultStatuses(project.objectId!!).map { statuses.save(it) }
        seedDefaultRules(project.objectId!!, saved)
        // 0047:创建者自动入池(池=合法指派范围,保证创建者至少能给自己指派)
        // S3(YPJ-300):创建即管——创建者落 (creator, editor, project) 行(矩阵行 25;池行+角色行)
        val me = members.current()
        projectMembers.save(
            yangzhou.persistence.ProjectMember(
                projectObjectId = project.objectId!!, memberObjectId = me.objectId!!, // 唯一凭据者语义沿用(create 内既有用法)
            ),
        )
        memberRoles.save(
            yangzhou.persistence.MemberRole(memberId = me.id!!, role = Role.LEAD.value, projectId = project.id!!),
        )
        lookupCache.evictMemberRoles(me.id!!)
        // YPJ-165(spec 0131):不再种子 release 组类型(旧组实现已拆,Release 将以独立实体重建,PRD v1.2);
        // 组结构由用户「加 level」自配
        // YPJ-177(spec 0123):item type 四值全种——初始化占位(修订:builtin 概念移除,可增删改)
        listOf("task" to "Task", "bug" to "Bug", "story" to "Story", "goal" to "Goal").forEach { (k, n) ->
            itemTypes.save(yangzhou.persistence.ItemType(projectObjectId = project.objectId!!, typeKey = k, name = n))
        }
        return get(key)
    }

    /** 可见性(矩阵行 6):admin → null(全量);否则池行∪角色行的 project objectId 集。 */
    fun visibleProjectObjectIds(): Set<UUID>? {
        if (adminGuard.isAdmin()) return null
        val me = members.current()
        val poolIds = projectMembers.findByMemberObjectId(me.objectId!!).map { it.projectObjectId }
        val roleIds = lookupCache.memberRolesByMember(me.id!!).mapNotNull { it.projectId }
        return (poolIds + projects.findAllById(roleIds).mapNotNull { it.objectId }).toSet()
    }

    /** 私有可见性,组装前先按 id 筛,省全量组装。 */
    fun list(): List<ProjectDto> {
        val visible = visibleProjectObjectIds()
        val candidates =
            if (visible == null) {
                projects.findAll()
            } else {
                projects.findAllByObjectIdIn(visible).sortedBy { it.id } // 与 findAll 同为建项序
            }
        return candidates.map { it.key }.mapNotNull { key ->
            runCatching { get(key) }
                .onFailure { log.warn("项目组装失败,列表中跳过 key={}", key, it) }
                .getOrNull()
        }
    }

    fun get(key: String): ProjectDto {
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        val statusDtos = statuses.findByProjectObjectIdOrderByPosition(project.objectId!!).map {
            StatusDto(it.objectId, it.name, it.icon, it.statusType, it.position, it.requireCloseReason)
        }
        val scales = EstimateScales.parse(mapper, project.estimateScales)
        return ProjectDto(
            project.objectId,
            project.key,
            project.name,
            project.archivedAt != null,
            project.feasSignal,
            project.releaseEnabled,
            project.milestoneEnabled,
            scales,
            project.estimateRequired,
            project.estimateScales == null,
            project.workdayStart,
            project.workdayEnd,
            project.workdayBreakStart,
            project.workdayBreakEnd,
            project.weekStartDay,
            project.workMode,
            project.defaultEstimateValue,
            project.defaultEstimateUnit,
            project.defaultStartOffsetMinutes,
            project.ganttCollapseCompleted,
            statusDtos,
        )
    }

    /** YPJ-151:项目设置——release/milestone 启停(null=不改);仅存取,门控在前端。 */
    fun updateSettings(
        key: String,
        request: UpdateProjectSettingsRequest,
    ): ProjectDto {
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        // YPJ-208 切片 b + SRS v4 §3.2:工作日历校验(格式 + start<end;全天窗 00:00–24:00 合法;null=不改)
        val ws = request.workdayStart
        val we = request.workdayEnd
        if (ws != null) runCatching { java.time.LocalTime.parse(ws) }.getOrElse { throw BadRequestException("workdayStart 格式应为 HH:mm") }
        if (we != null && we.trim() != "24:00") runCatching { java.time.LocalTime.parse(we) }.getOrElse { throw BadRequestException("workdayEnd 格式应为 HH:mm 或 24:00") }
        val newWs = ws ?: project.workdayStart
        val newWe = we ?: project.workdayEnd

        // 分钟数比较:“24:00”=1440(当日终点);两端 00:00 = 全天窗合法,其余仍须 start<end
        fun endMinutes(s: String): Long = if (s.trim() == "24:00") 1440L else java.time.LocalTime.parse(s).toSecondOfDay() / 60L
        val fullDay = newWs == "00:00" && newWe == "24:00"
        if (!fullDay && java.time.LocalTime.parse(newWs).toSecondOfDay() / 60L >= endMinutes(newWe)) {
            throw BadRequestException("workdayStart 必须早于 workdayEnd($newWs >= $newWe)")
        }
        // YPJ-399(spec 0258):午休校验(成对 + breakStart<breakEnd + 落在工作窗内;全天窗禁配)
        val newBs = request.workdayBreakStart ?: project.workdayBreakStart
        val newBe = request.workdayBreakEnd ?: project.workdayBreakEnd
        if ((request.workdayBreakStart != null) != (request.workdayBreakEnd != null)) {
            throw BadRequestException("workdayBreakStart/workdayBreakEnd 必须成对配置")
        }
        if (newBs != null || newBe != null) {
            val bs = runCatching { java.time.LocalTime.parse(newBs) }.getOrElse { throw BadRequestException("workdayBreakStart 格式应为 HH:mm") }
            val be = runCatching { java.time.LocalTime.parse(newBe) }.getOrElse { throw BadRequestException("workdayBreakEnd 格式应为 HH:mm") }
            if (bs >= be) throw BadRequestException("workdayBreakStart 必须早于 workdayBreakEnd($newBs >= $newBe)")
            if (fullDay) throw BadRequestException("全天窗(00:00-24:00)不可配置午休")
            val wsM = java.time.LocalTime.parse(newWs).toSecondOfDay() / 60L
            val beM = be.toSecondOfDay() / 60L
            if (bs.toSecondOfDay() / 60L < wsM || beM > endMinutes(newWe)) {
                throw BadRequestException("午休须落在工作窗($newWs-$newWe)内")
            }
        }
        // YPJ-226(spec 0163):制式校验(work/wall);窗口与制式正交——工作制+全天窗 = 只跳周末,合法
        val newMode = request.workMode ?: project.workMode
        if (newMode !in listOf("work", "wall")) throw BadRequestException("workMode 应为 work 或 wall")
        // YPJ-506(spec 0296):周起始日 1=周一…7=周日(null=不改;越界 400)
        request.weekStartDay?.let { if (it < 1 || it > 7) throw BadRequestException("weekStartDay 应为 1–7(1=周一)") }
        // YPJ-216(spec 0164):组拉入缺省(null=不改;value 需 >0 数字,unit 枚举,offset ≥0)
        request.defaultEstimateValue?.let { v ->
            v.toDoubleOrNull()?.let { if (it <= 0) throw BadRequestException("defaultEstimateValue 应为正数") }
                ?: throw BadRequestException("defaultEstimateValue 应为正数")
        }
        request.defaultEstimateUnit?.let { if (it !in listOf("hour", "day", "week")) throw BadRequestException("defaultEstimateUnit 应为 hour/day/week") }
        request.defaultStartOffsetMinutes?.let { if (it < 0) throw BadRequestException("defaultStartOffsetMinutes 应 ≥0") }
        val saved =
            projects.save(
                project.copy(
                    releaseEnabled = request.releaseEnabled ?: project.releaseEnabled,
                    milestoneEnabled = request.milestoneEnabled ?: project.milestoneEnabled,
                    estimateScales = if (request.estimateScales != null) {
                        EstimateScales.validate(request.estimateScales)
                        EstimateScales.serialize(mapper, request.estimateScales)
                    } else {
                        project.estimateScales
                    },
                    estimateRequired = request.estimateRequired ?: project.estimateRequired,
                    workdayStart = request.workdayStart ?: project.workdayStart,
                    workdayEnd = request.workdayEnd ?: project.workdayEnd,
                    workdayBreakStart = request.workdayBreakStart ?: project.workdayBreakStart,
                    workdayBreakEnd = request.workdayBreakEnd ?: project.workdayBreakEnd,
                    weekStartDay = request.weekStartDay ?: project.weekStartDay,
                    workMode = newMode,
                    defaultEstimateValue = request.defaultEstimateValue ?: project.defaultEstimateValue,
                    defaultEstimateUnit = request.defaultEstimateUnit ?: project.defaultEstimateUnit,
                    defaultStartOffsetMinutes = request.defaultStartOffsetMinutes ?: project.defaultStartOffsetMinutes,
                    ganttCollapseCompleted = request.ganttCollapseCompleted ?: project.ganttCollapseCompleted,
                ),
            )
        lookupCache.evictProject(saved)
        return get(saved.key)
    }

    /** YPJ-60:删除预览——将随项目物理删除的数据量(只读,不动库)。 */
    fun deletionPreview(key: String): DeletionPreviewDto {
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        val pid = project.objectId ?: error("no id")
        val r = deletions.deletionPreview(pid)
        return DeletionPreviewDto(
            key = project.key,
            name = project.name,
            itemCount = r.itemCount,
            groupCount = r.groupCount,
            milestoneCount = r.milestoneCount,
            viewCount = r.viewCount,
            statusCount = r.statusCount,
            memberCount = r.memberCount,
        )
    }

    data class DeletionPreviewDto(
        val key: String,
        val name: String,
        val itemCount: Long,
        val groupCount: Long,
        val milestoneCount: Long,
        val viewCount: Long,
        val statusCount: Long,
        val memberCount: Long,
    )

    /** YPJ-60:物理删除项目及全部从属数据(含回收站软删 item);FK 依赖序见 spec 0046。 */
    @Transactional
    fun delete(key: String) {
        adminGuard.requireAdmin() // C3:删项目仅 admin(spec 0177 行 26)
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        val pid = project.objectId ?: error("no id")
        deletions.purgeRequirements(pid)
        deletions.purgeItemGroupMembers(pid)
        // 子表(评论/工时/动态/状态历史/依赖/清单/git_ref/通知/群成员历史)随 item 级联;软删 item 一并物理删
        deletions.purgeItems(pid)
        // milestone 在 sprint/release 同表(item_group)之后清(YPJ-165:milestone_id 列已随旧 release 实现拆除)
        deletions.purgeItemGroups(pid)
        deletions.purgeItemGroupTypes(pid)
        deletions.purgeItemTypes(pid) // YPJ-177:item_type 随项目清(不清则 FK 违例 409)
        deletions.purgeMilestones(pid)
        deletions.purgeReleaseItems(pid) // YPJ-461:弱引用叉表先清(指向 release 的 FK 在 release 本体)
        deletions.purgeReleases(pid) // YPJ-461:fk_release_project 不清则删项目必 409
        deletions.purgeStatuses(pid) // transition/workflow_rule 级联
        deletions.purgeProjectViews(pid)
        deletions.clearLastProjectKey(key)
        deletions.deleteProject(pid) // repo/rule/favorite/project_member 级联
    }

    /** V8-S2 甘特数据:全量 item 按树序(父先子后,number 次序);日期可空;overdue 同看板语义。
     * spec 0141(YPJ-220):范围过滤,缺省 board(⚠ 契约变更,原缺省=全部);树形 = 命中 ∪ 后代 ∪ 祖先链(不截断)。 */
    @Transactional(readOnly = true)
    fun gantt(
        key: String,
        scope: String = "board",
        scopeIds: String? = null,
    ): GanttDto {
        val project = projects.findByKey(key) ?: throw NotFoundException("项目不存在")
        val projectId = project.objectId ?: error("no id")
        val all = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectId)
        val statusById = statuses.findByProjectObjectIdOrderByPosition(projectId).associateBy { it.objectId }
        // YPJ-591(spec 0354):阻塞 + 依赖锚点共用同一份依赖行;YPJ-227(spec 0413):resolveScope 也用同一份(blocked 子图)
        val depRows = itemDependencies.findByItemObjectIdIn(all.mapNotNull { it.objectId })
        val matched = resolveScope(key, projectId, scope, scopeIds, all, statusById, depRows)
        val depSnapshot = dependencyService.snapshot(project.key, all, statusById, depRows)
        val blocked = depSnapshot.blockedIds
        val anchors = depSnapshot.anchors
        // YPJ-260(spec 0408):FS 箭头数据——两端都在本次 rows 内的依赖(复用同一份依赖行,零额外查询)
        val dependencies =
            depRows
                .filter { it.itemObjectId in matched && it.dependsOnItemObjectId in matched }
                .map { GanttDependency(fromItemId = it.dependsOnItemObjectId, toItemId = it.itemObjectId) }
        val byId = all.associateBy { it.objectId }
        val now = LocalDateTime.now() // YPJ-208:时刻口径(spec 0138;甘特无 Clock seam,页面级展示容忍)

        // YPJ-222(spec 0147):实际起止 = status_history 首迁非 START / 首迁 FINAL;清单完成率;负责人名(均批量)
        val startIds = statusById.values.filter { it.statusType == StatusType.START }.mapNotNull { it.objectId }.toSet()
        val finalIds = statusById.values.filter { it.statusType == StatusType.FINAL }.mapNotNull { it.objectId }.toSet()
        val checklistCounts = checklists.countByProject(projectId).associateBy { it.itemId }
        val assigneeIds = all.mapNotNull { it.assigneeObjectId }.toSet()
        val assigneeNames =
            if (assigneeIds.isEmpty()) {
                emptyMap()
            } else {
                memberRepo.findAllByObjectIdIn(assigneeIds).associateBy({ it.objectId }, { it.displayName })
            }

        // YPJ-218(spec 0139)B1:孤儿兑底——父已删/不存在的 item 归入根组,不消失
        val effectiveParent = { item: yangzhou.persistence.Item ->
            item.parentObjectId?.takeIf { byId.containsKey(it) }
        }
        val byParent = all.groupBy { effectiveParent(it) }

        // spec 0141(YPJ-636 修订):keep = 命中 ∪ 祖先链(祖先不被过滤截断);后代不再跟随——仍在板的后代自身就在命中集,离板的不带进甘特(与 /board 口径一致)
        val keep = mutableSetOf<UUID>()
        keep.addAll(matched)
        all.filter { it.objectId in keep }.forEach { item ->
            var cursor = effectiveParent(item)
            while (cursor != null && cursor !in keep) {
                keep.add(cursor)
                cursor = effectiveParent(byId[cursor] ?: break)
            }
        }

        // YPJ-591(spec 0354):历史按可见集 keep 下推(原为全项目历史),与 byParentKept 同段
        val histories = historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(keep).groupBy { it.itemObjectId }

        // YPJ-210(spec 0412):基线 = 每个 item 最近一次 sprint 快照(created_at/id 降序取首);空集短路同既有纪律
        val baselineByItem =
            if (keep.isEmpty()) {
                emptyMap()
            } else {
                baselines
                    .findAllByItemObjectIdIn(keep)
                    .groupBy { it.itemObjectId }
                    .mapValues { e -> e.value.maxWith(compareBy({ it.createdAt }, { it.id })) }
            }

        // YPJ-245(spec 0152 §10.5):排序与未排期判定按过滤后可见树(keep)——包络/排序/fit 三处同源基于可见子孙
        val byParentKept = all.filter { it.objectId in keep }.groupBy { effectiveParent(it) }

        // YPJ-255(spec 0159):工时合计批量取——覆盖进度兜底分母(口径同 ItemService:minutes 优先,否则起止折算,进行中折算到 now)
        // 空集短路:原生 @Query 不解空 IN(空项目导出/写账会 500)
        val minutesByItem =
            if (keep.isEmpty()) {
                emptyMap()
            } else {
                timeEntries
                    .sumMinutesByItemIn(keep, java.time.Instant.now())
                    .associate { it.itemObjectId to (it.minutes ?: 0L) }
            }

        // YPJ-245(spec 0152 §8.2):借锚位 = 依赖锚 ?? 父链上溯最近祖先 startDate(与前端 groupStartOf 同口径,兜底 §5.3)
        fun groupStartOf(item: yangzhou.persistence.Item): LocalDateTime? {
            var cursor = effectiveParent(item)
            while (cursor != null) {
                val p = byId[cursor] ?: return null
                p.startDate?.let { return it }
                cursor = effectiveParent(p)
            }
            return null
        }

        fun borrowedAnchorOf(item: yangzhou.persistence.Item): LocalDateTime? = anchors[item.objectId] ?: groupStartOf(item)

        // YPJ-324(spec 0411):看板列内序批量取(空集短路:原生 @Query 不解空 IN)
        val boardPositionByItem =
            if (keep.isEmpty()) {
                emptyMap()
            } else {
                boardOrders
                    .findByItemObjectIdIn(keep)
                    .associate { it.itemObjectId to it.position }
            }

        fun depthOf(item: yangzhou.persistence.Item): Int {
            var depth = 0
            var cursor = effectiveParent(item)
            while (cursor != null) {
                depth++
                cursor = effectiveParent(byId[cursor] ?: return depth)
            }
            return depth
        }

        fun walk(parent: UUID?): List<GanttRow> = ganttWalkOrder(
            byParentKept[parent].orEmpty(),
            { id -> byParentKept[id].orEmpty() },
            { item -> borrowedAnchorOf(item) },
        ) { item ->
            // 状态史 createdAt 为 Instant,排序锚取本地墙钟(与前端渲染同口径)
            // YPJ-132:口径单点 LifecycleTimes(0150 §3.4/§6.6;首次迁出 START/最近迁入 FINAL,YPJ-245 校准)
            val hist = histories[item.objectId].orEmpty()
            val aS = LifecycleTimes.startedAt(hist, startIds, finalIds)
                ?.let { LocalDateTime.ofInstant(it, java.time.ZoneId.systemDefault()) }
            val aE = LifecycleTimes.completedAt(hist, finalIds)
                ?.let { LocalDateTime.ofInstant(it, java.time.ZoneId.systemDefault()) }
            aS to aE
        }.flatMap { item ->
            val status = statusById[item.statusObjectId]
            val hist = histories[item.objectId!!].orEmpty()
            val cc = checklistCounts[item.objectId!!]
            val row = GanttRow(
                itemId = item.objectId,
                parentItemId = item.parentObjectId,
                number = "${project.key}-${item.number}",
                title = item.title,
                startDate = item.startDate?.toString(),
                dueDate = item.dueDate?.toString(),
                statusName = status?.name ?: "?",
                statusType = status?.statusType?.name, // YPJ-218(spec 0139):FINAL 置灰判定
                overdue = item.dueDate?.let { now > it } == true && status?.statusType != StatusType.FINAL,
                blocked = item.objectId in blocked,
                estimateValue = item.estimateValue,
                estimateUnit = item.estimateUnit,
                depth = depthOf(item),
                actualStart = LifecycleTimes.startedAt(hist, startIds, finalIds)?.toString(),
                // 0262(YPJ-377):前导轮仅供 Hover 展示,不参与条几何/排序锚/包络
                prevSegments =
                LifecycleTimes.prevSegments(hist, startIds, finalIds).map { (s, e) ->
                    GanttPrevSegment(s.toString(), e.toString())
                },
                // SRS §3.4/§6.6:actualEnd = 最近一次迁入 FINAL(多次返工取最近;0150 首次口径修订 2026-11-21 评审 P1-4)——YPJ-132 起公式单点 LifecycleTimes
                actualEnd = LifecycleTimes.completedAt(hist, finalIds)?.toString(),
                assigneeName = item.assigneeObjectId?.let { assigneeNames[it] },
                anchorDate = anchors[item.objectId]?.toString(),
                // YPJ-324(spec 0411):看板序排序输入(列序 = 状态 position;列内 = board_item_order.position,null=未排过)
                statusPosition = status?.position ?: 0,
                boardOrder = boardPositionByItem[item.objectId],
                checklistDone = cc?.done?.toInt(),
                checklistTotal = cc?.total?.toInt(),
                totalMinutes = minutesByItem[item.objectId!!] ?: 0L,
                baselineStartDate = baselineByItem[item.objectId!!]?.startDate?.toString(),
                baselineDueDate = baselineByItem[item.objectId!!]?.dueDate?.toString(),
            )
            listOf(row) + walk(item.objectId)
        }

        // walk 只经过可见树(byParentKept),无需再过滤;YPJ-260:依赖边只留两端都在渲染行内的
        val rows = walk(null)
        val renderedIds = rows.mapNotNull { it.itemId }.toSet()
        val scopedDependencies = dependencies.filter { it.fromItemId in renderedIds && it.toItemId in renderedIds }
        // YPJ-211(spec 0415):关键路径——节点时长(小时)= estimate 折工时(工作窗);无 estimate 回落起止工时
        val (ws, we) = workdayBounds(project)
        val calc = workdayCalculator(project, ws, we, project.workMode == "work")
        fun durationHours(item: yangzhou.persistence.Item): Double {
            estimateHours(item.estimateValue, item.estimateUnit, ws, we)?.let { return it }
            val s = item.startDate
            val d = item.dueDate
            return if (s != null && d != null) calc.hoursBetween(s, d) else 0.0
        }
        val criticalPathItemIds =
            CriticalPath.compute(
                nodes =
                rows.mapIndexed { idx, row ->
                    CriticalPath.Node(row.itemId, durationHours(byId.getValue(row.itemId)), idx)
                },
                edges = scopedDependencies.map { CriticalPath.Edge(it.fromItemId, it.toItemId) },
            )
        return GanttDto(
            rows = rows,
            dependencies = scopedDependencies,
            criticalPathItemIds = criticalPathItemIds,
        )
    }

    /** spec 0141:范围 → 命中 item objectId 集;board 复用看板口径,group 多选并集,milestone/release 取挂接表。 */
    private fun resolveScope(
        key: String,
        projectId: UUID,
        scope: String,
        scopeIds: String?,
        all: List<yangzhou.persistence.Item>,
        statusById: Map<UUID, yangzhou.persistence.Status>,
        depRows: List<yangzhou.persistence.ItemDependency>,
    ): Set<UUID> {
        val ids = scopeIds
            ?.split(',')
            ?.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        val uuids = ids.map { id ->
            runCatching { UUID.fromString(id) }.getOrElse { throw BadRequestException("scopeIds 含非法 UUID") }
        }
        return when (scope) {
            "all" -> all.map { it.objectId }.toSet()
            "board" -> itemGroupService.boardItemObjectIds(key)
            "group" -> {
                if (uuids.isEmpty()) throw BadRequestException("scope=group 需 scopeIds")
                itemGroupService.groupMemberItemObjectIds(key, uuids)
            }
            "milestone" -> {
                if (uuids.size != 1) throw BadRequestException("scope=milestone 需恰一个 scopeIds")
                val m = milestones.findByProjectObjectIdAndObjectId(projectId, uuids[0])
                    ?: throw NotFoundException("milestone 不存在")
                milestoneItems.findByMilestoneObjectId(m.objectId).map { it.itemObjectId }.toSet()
            }
            "release" -> {
                if (uuids.size != 1) throw BadRequestException("scope=release 需恰一个 scopeIds")
                val r = releases.findByProjectObjectIdAndObjectId(projectId, uuids[0])
                    ?: throw NotFoundException("release 不存在")
                releaseItems.findByReleaseObjectId(r.objectId).map { it.itemObjectId }.toSet()
            }
            // YPJ-227(spec 0413):三种无二级选择器的扩展范围(集合源=全项目,与 all 同源)
            "assigned" -> {
                val me = members.current().objectId
                all.filter { it.assigneeObjectId == me }.mapNotNull { it.objectId }.toSet()
            }
            "open" -> all.filter { statusById[it.statusObjectId]?.statusType != StatusType.FINAL }.mapNotNull { it.objectId }.toSet()
            "blocked" -> {
                val blockedIds = dependencyService.blockedSnapshot(key, all, statusById, depRows).blockedIds
                val idsInAll = all.mapNotNull { it.objectId }.toSet()
                val upstream =
                    depRows
                        .filter { it.itemObjectId in idsInAll && it.dependsOnItemObjectId in idsInAll }
                        .groupBy({ it.itemObjectId }, { it.dependsOnItemObjectId })
                val closure = mutableSetOf<UUID>()
                val frontier = ArrayDeque(blockedIds)
                while (frontier.isNotEmpty()) {
                    val cur = frontier.removeFirst()
                    if (!closure.add(cur)) continue
                    upstream[cur]?.forEach { frontier.add(it) }
                }
                closure
            }
            else -> throw BadRequestException("scope 只能是 board/group/milestone/release/assigned/open/blocked/all")
        }
    }

    data class GanttRow(
        val itemId: UUID,
        val parentItemId: UUID?,
        val number: String,
        val title: String,
        val startDate: String?,
        val dueDate: String?,
        val statusName: String,
        val statusType: String?,
        val overdue: Boolean,
        val blocked: Boolean,
        val estimateValue: Double?,
        val estimateUnit: String?,
        val depth: Int,
        // YPJ-222(spec 0147):实际条/偏移量/hover 卡/进度遮罩;Instant 串(UTC),前端 parseLocal 兼容
        val actualStart: String? = null,
        val actualEnd: String? = null,
        val assigneeName: String? = null,
        val anchorDate: String? = null, // YPJ-243(spec 0150):依赖锚点=多前置最晚 due(无 due 退 start);null=无可用前置时间
        /** YPJ-324(spec 0411):看板列序(状态 position)与列内序(board_item_order.position;null=未排过) */
        val statusPosition: Int = 0,
        val boardOrder: Int? = null,
        val checklistDone: Int? = null,
        val checklistTotal: Int? = null,
        val totalMinutes: Long = 0, // YPJ-255(spec 0159):覆盖进度兜底 = totalMinutes/Estimate
        // YPJ-210(spec 0412):基线快照起止(同 startDate/dueDate 字符串格式;无快照恒 null)
        val baselineStartDate: String? = null,
        val baselineDueDate: String? = null,
        // 0262(YPJ-377):已闭合轮次(Hover「上一轮」);不参与渲染几何
        val prevSegments: List<GanttPrevSegment> = emptyList(),
    )

    data class GanttPrevSegment(val startedAt: String, val endedAt: String)

    /** spec 0408:FS 依赖边(from=前置 dependsOn,to=后继);仅含两端都在本次 rows 内的依赖 */
    data class GanttDependency(val fromItemId: UUID, val toItemId: UUID)

    data class GanttDto(
        val rows: List<GanttRow>,
        val dependencies: List<GanttDependency> = emptyList(),
        /** spec 0415(YPJ-211):关键路径 itemId(首→末);空=无关键路径 */
        val criticalPathItemIds: List<UUID> = emptyList(),
    )

    /** YPJ-40 方案 A:默认规则按语义推导(branch→首个非 start、pr_open→次个非 start(无则不种=人管)、pr_merged→首个 final、unmerged 恒不种);标准 V7 五列下与旧按名映射结果一致。 */
    private fun seedDefaultRules(projectId: UUID, saved: List<Status>) {
        defaultRuleSeeds(saved).forEach { (event, status) ->
            workflowRules.save(ProjectWorkflowRule(projectObjectId = projectId, eventType = event.wire, statusObjectId = status.objectId))
        }
    }

    private fun defaultStatuses(projectId: UUID) = listOf( // V7:5 列(评审环节天然有位置);存量项目不动
        Status(projectObjectId = projectId, name = "To Do", statusType = StatusType.START, position = 0),
        Status(projectObjectId = projectId, name = "In Progress", statusType = StatusType.ACTIVE, position = 1), // YPJ-120→spec 0097:进行态 = ACTIVE 类
        Status(projectObjectId = projectId, name = "In Review", position = 2),
        Status(projectObjectId = projectId, name = "QA", position = 3),
        Status(projectObjectId = projectId, name = "Done", statusType = StatusType.FINAL, position = 4),
    )

    companion object {
        /** YPJ-40 方案 A 的推导核心(纯函数,单测直测):branch→首个非 start、pr_open→次个非 start(无则不种=人管)、pr_merged→首个 final;缺失即不种,非标 workflow 开箱有定义。 */
        fun defaultRuleSeeds(statuses: List<Status>): List<Pair<VcsEvent, Status>> = buildList {
            val nonStart = statuses.filter { it.statusType != StatusType.START }
            nonStart.firstOrNull()?.let { add(VcsEvent.BRANCH_CREATED to it) }
            nonStart.getOrNull(1)?.let { add(VcsEvent.PR_OPENED to it) }
            statuses.firstOrNull { it.statusType == StatusType.FINAL }?.let { add(VcsEvent.PR_MERGED to it) }
        }
    }
}

data class CreateProjectRequest(
    @field:NotBlank
    @field:Pattern(regexp = "^[A-Z][A-Z0-9]{1,9}$", message = "key 为 2–10 位大写字母/数字,如 CHE")
    val key: String,
    @field:NotBlank val name: String,
)

data class UpdateProjectSettingsRequest(
    val releaseEnabled: Boolean? = null,
    val milestoneEnabled: Boolean? = null,
    /** YPJ-180:null=不改;传数组即整体替换(恢复默认=传默认五档)。 */
    val estimateScales: List<EstimateScaleDto>? = null,
    val estimateRequired: Boolean? = null,
    /** YPJ-208(spec 0138 切片 b):工作日历(HH:mm;null=不改)。 */
    val workdayStart: String? = null,
    val workdayEnd: String? = null,
    /** YPJ-399(spec 0258):午休窗(HH:mm;null=不改;须成对)。 */
    val workdayBreakStart: String? = null,
    val workdayBreakEnd: String? = null,
    /** YPJ-506(spec 0296):周起始日 1=周一…7=周日(null=不改)。 */
    val weekStartDay: Int? = null,
    /** YPJ-226(spec 0163):轴制式(work/wall;null=不改)。 */
    val workMode: String? = null,
    /** YPJ-216(spec 0164):组拉入缺省(null=不改)。 */
    val defaultEstimateValue: String? = null,
    val defaultEstimateUnit: String? = null,
    val defaultStartOffsetMinutes: Long? = null,
    /** YPJ-266(spec 0409):甘特「已完成组」默认收起(null=不改;false=默认展开)。 */
    val ganttCollapseCompleted: Boolean? = null,
)

/** YPJ-226(spec 0163):新建项目缺省工作制;存量迁移默认 wall(V68)。 */
internal const val WORK_MODE_DEFAULT = "work"
internal const val WORK_MODE_WORK = "work"
