package yangzhou.persistence

import org.springframework.data.annotation.CreatedBy
import org.springframework.data.annotation.CreatedDate
import org.springframework.data.annotation.Id
import org.springframework.data.annotation.LastModifiedBy
import org.springframework.data.annotation.LastModifiedDate
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@Table("workspace")
data class Workspace(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val name: String = "default",
    val githubToken: String? = null,
    val patKeyVersion: Int? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("member")
data class Member(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val workspaceObjectId: UUID,
    val username: String?,
    val passwordHash: String?,
    val displayName: String,
    val color: String? = null,
    val lastProjectKey: String? = null,
    val githubUsername: String? = null,
    val status: MemberStatus = MemberStatus.ACTIVE,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** spec 0177(S1):账号状态;disabled 登录与请求链即拒(§2.3 A 表)。 */
enum class MemberStatus {
    ACTIVE,
    DISABLED,
}

/** spec 0177(S1)§4.3:member 级黑名单(禁用/重置密码/自助改密入列);每成员至多一行,过期行惰性清理。 */
@Table("member_blacklist")
data class MemberBlacklist(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val memberId: Long,
    val expiresAt: Instant,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

/** spec 0240:单点登录 jti 注册表。每 (member_id, client_type) 一行,记录当前有效 jti。 */
@Table("member_token")
data class MemberToken(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val memberId: Long,
    val clientType: String,
    val jti: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
)

/** YPJ-292(spec 0248):邀请入池。只存 SHA-256(token) hex,原文仅在创建响应返回一次;撤销=物理删。 */
@Table("invite")
data class Invite(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val tokenHash: String,
    val roleTarget: String = Role.MEMBER.value,
    val createdBy: UUID,
    val expiresAt: Instant,
    var usedAt: Instant? = null,
    var usedBy: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

/** 角色取值唯一定义点(YPJ-314):wire 值即 value,主代码一律 Role.X.value,禁止字面量。MEMBER=池基础,计算值,CHECK(V75)刻意拒绝落库。 */
enum class Role(val value: String) {
    ADMIN("admin"),
    LEAD("lead"),
    MEMBER("member"),
}

/** spec 0177(S1)§3.1:统一角色叉表。admin 仅 workspace 级(project_id NULL);lead 必关联项目(CHECK 落库,YPJ-314 改名 editor→lead/viewer→member)。 */
@Table("member_role")
data class MemberRole(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val memberId: Long,
    val role: String = Role.ADMIN.value,
    val projectId: Long? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
)

@Table("team")
data class Team(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val workspaceObjectId: UUID,
    val name: String,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("team_member")
data class TeamMember(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val teamObjectId: UUID,
    val memberObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("item_activity")
data class ItemActivity(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val kind: String,
    val oldValue: String? = null,
    val newValue: String? = null,
    val reason: String? = null, // spec 0275(YPJ-417):升顶层/挂摘原因(ck_item_activity_reason 四值),存量行 null
    val actorMemberObjectId: UUID? = null,
    val createdAt: Instant = Instant.now(),
)

@Table("item_status_history")
data class ItemStatusHistory(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val fromStatusObjectId: UUID? = null,
    val toStatusObjectId: UUID,
    val source: String,
    val actorMemberObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("group_status_history")
data class GroupStatusHistory(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupObjectId: UUID,
    val fromGroupStatusObjectId: UUID? = null,
    val toGroupStatusObjectId: UUID,
    val source: String,
    /** YPJ-387(spec 0270):操作人;null = 系统/存量行。 */
    val actorMemberObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
)

/** YPJ-387(spec 0270):组级事件(updateGroup 改名/起止/搬父 + 收尾聚合);与两张史表并成时间线。 */
@Table("group_activity")
data class GroupActivity(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupObjectId: UUID,
    val kind: String,
    val fromValue: String? = null,
    val toValue: String? = null,
    val actorMemberObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

@Table("comment")
data class Comment(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val authorMemberObjectId: UUID,
    val body: String,
    /** spec 0399(YPJ-618):编辑时刻;NULL = 从未编辑(「已编辑」标记的唯一真值) */
    val editedAt: Instant? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("attribute_definition")
data class AttributeDefinition(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val workspaceObjectId: UUID,
    val name: String,
    val kind: String = "skill",
    val leveled: Boolean = false,
    val parentObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("capability")
data class Capability(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val memberObjectId: UUID,
    val attributeDefinitionObjectId: UUID,
    val level: Int? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("project")
data class Project(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val workspaceObjectId: UUID,
    val key: String,
    val name: String,
    val lastItemNumber: Int = 0,
    val archivedAt: Instant? = null,
    val feasSignal: String? = null,
    val releaseEnabled: Boolean = true,
    val milestoneEnabled: Boolean = true,
    /** V60:工作量刻度(JSON 数组 [{key,label,value,unit}]);null=内置默认。 */
    val estimateScales: String? = null,
    /** V60:立票必须填预估(item 写入侧强制在 YPJ-186 接)。 */
    val estimateRequired: Boolean = false,
    /** YPJ-208(spec 0138 切片 b):工作日历(HH:mm);date-only 默认填充与时长换算用。SRS v4 §3.2(2026-11-21 拍板):缺省 24h 全天窗,"24:00"=全天终点(WorkdayCalculator 同口径)。 */
    val workdayStart: String = "00:00",
    val workdayEnd: String = "24:00",
    /** YPJ-226(spec 0163):轴制式 work=工作制(跳周末,真窗) / wall=墙钟制(钟表线性);存量默认 wall,新建 API 缺省 work。 */
    val workMode: String = "wall",
    /** YPJ-399(spec 0258):午休窗(HH:mm,可空=无午休);工时休息减法用,须落在工作窗内。 */
    val workdayBreakStart: String? = null,
    val workdayBreakEnd: String? = null,
    /** YPJ-506(spec 0296):周起始日 1=周一…7=周日(Calendar 轴;与 ISO DayOfWeek.value 同号)。 */
    val weekStartDay: Int = 1,
    /** YPJ-216(spec 0164):组拉入缺省——甘特缺省画图输入;null=未设置(回退:预估取刻度中档,偏移取 0)。 */
    val defaultEstimateValue: String? = null,
    val defaultEstimateUnit: String? = null,
    val defaultStartOffsetMinutes: Long? = null,
    /** YPJ-266(spec 0409):甘特「已完成组」默认收起(项目级;false=默认展开)。 */
    val ganttCollapseCompleted: Boolean = false,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("project_member")
data class ProjectMember(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val memberObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-138(spec 0097 S1):每状态恰属一类(START 起点 / FINAL 终态 / ACTIVE 进行)。 */
enum class StatusType {
    START,
    FINAL,
    ACTIVE,
}

@Table("status")
data class Status(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val name: String,
    val icon: String? = null,
    val statusType: StatusType = StatusType.ACTIVE,
    val transitions: String = "[]", // YPJ-138(spec 0097 S1):出边 JSON 内嵌 [{"function","target"}],空数组 = 自由迁移
    val wipLimit: Int? = null,
    val position: Int = 0,
    val requireCloseReason: Boolean = false, // YPJ-274(spec 0167):从此状态迁出到终态时前端须弹窗问关闭理由
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("item")
data class Item(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val number: Int,
    val title: String,
    val description: String? = null,
    val type: String = "task",
    val parentObjectId: UUID? = null,
    val assigneeObjectId: UUID? = null,
    /** spec 0290(YPJ-470):报告人——业务上提需求/问题的人(可改),与 created_by 审计列区分;NULL=未记录(历史空行/报告人被删)。 */
    val reporterObjectId: UUID? = null,
    val externalRef: String? = null,
    val statusObjectId: UUID,
    val startDate: LocalDateTime? = null,
    val dueDate: LocalDateTime? = null,
    val feasSignal: String? = null,
    val priority: String? = null,
    val estimateValue: Double? = null, // YPJ-186(spec 0128):预估快照(选档=写档值;unit 封闭枚举 CHECK)
    val estimateUnit: String? = null,
    val onBoard: Boolean = false,
    val closeReason: String? = null, // YPJ-274(spec 0167):终态票恒非空(done 缺省);NULL = 未处于终态。枚举见 ck_item_close_reason
    val closeNote: String? = null,
    val deletedAt: Instant? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V7:站内通知(收件人维度;动作按钮读时现算,不落库)。 */
@Table("notification")
data class Notification(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val recipientMemberObjectId: UUID,
    val itemObjectId: UUID,
    val kind: String,
    val actorMemberObjectId: UUID? = null,
    val oldValue: String? = null,
    val newValue: String? = null,
    val readAt: Instant? = null,
    val createdAt: Instant = Instant.now(),
)

/** spec 0422(YPJ-658):提名(人 × 工作角色 × target);流程状态只存本表,通知只是指针(spec §5.3)。 */
@Table("nomination")
data class Nomination(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val nomineeMemberObjectId: UUID,
    val nominatorMemberObjectId: UUID,
    val roleObjectId: UUID,
    val target: String,
    val status: String = "pending",
    val reason: String? = null,
    val message: String? = null,
    val note: String? = null,
    val expiresAt: Instant? = null,
    val respondedAt: Instant? = null,
    val createdAt: Instant = Instant.now(),
    val createdByObjectId: UUID? = null,
)

/** V9:item 检查清单条目(text + done,随 item 级联)。 */
@Table("checklist_item")
data class ChecklistItem(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val text: String,
    val done: Boolean = false,
    val position: Int = 0,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V9:item 依赖(阻塞关系):本 item 依赖 depends_on_item;依赖未终态 → 本 item 被阻塞。 */
@Table("item_dependency")
data class ItemDependency(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val dependsOnItemObjectId: UUID,
    val createdAt: Instant = Instant.now(),
)

/** spec 0278(YPJ-389):票间通用关联(relates_to)——与父子/依赖正交的纯阅览关系;无序对+kind 唯一在库层。 */
@Table("item_relation")
data class ItemRelation(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val relatedItemObjectId: UUID,
    val kind: String = "relates_to",
    val createdAt: Instant = Instant.now(),
)

/** spec 0424(YPJ-657):票参与者(人 × 工作角色);软移出保留历史,owner 仍在 item.assignee。 */
@Table("item_participant")
data class ItemParticipant(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val memberObjectId: UUID,
    val roleObjectId: UUID,
    val source: String,
    val addedAt: Instant = Instant.now(),
    val removedAt: Instant? = null,
    val createdByObjectId: UUID? = null,
)

/** V9:成员收藏的项目(跨浏览器/重装持久)。 */
@Table("favorite")
data class Favorite(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val memberObjectId: UUID,
    val projectObjectId: UUID,
    val createdAt: Instant = Instant.now(),
)

/** V8:工时(计时器 ended_at 空=计时中 + 手动补录 minutes)。 */
@Table("time_entry")
data class TimeEntry(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val memberObjectId: UUID,
    val startedAt: Instant,
    val endedAt: Instant? = null,
    val minutes: Int? = null,
    val note: String? = null,
    /** spec 0254 v2(V86):manual = 手写(计时/补录/建议落账);auto = 引擎派生(重算只删重建 auto 行)。 */
    val source: String = "manual",
    /** spec 0255(V87,YPJ-272):auto 行的区间派生锚;冻结为 manual 时保留,删除时进墓碑。 */
    val sourceKey: String? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant? = null,
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** spec 0255(V87,YPJ-272):删除抑制墓碑——重算按区间重叠从重建中挖掉,已删 auto 段不再复活。 */
@Table("work_time_dismissal")
data class WorkTimeDismissal(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val sourceKey: String,
    val startedAt: Instant,
    val endedAt: Instant,
    val dismissedAt: Instant = Instant.now(),
)

/** V6:项目挂载的 GitHub 仓库(monorepo 1 个,前后端分离/微服务多个);无 default 标记。 */
@Table("project_repo")
data class ProjectRepo(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val repo: String,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V6:item↔GitHub 分支/PR 链接;YPJ-39 起分支/PR 可挂多票(uk 每票唯一)。 */
@Table("item_git_ref")
data class ItemGitRef(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val kind: String,
    val repo: String,
    val ref: String,
    val url: String? = null,
    val state: String? = null,
    /** spec 0254 v2-6(V86):分支区间起点,首见时算一次并冻结;null = 尚未计算。 */
    val workStartedAt: Instant? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V6:每项目「GitHub 事件→目标状态」映射(Kaneo WorkflowRule 同款);GitHub 永不知道状态名。 */
@Table("project_workflow_rule")
data class ProjectWorkflowRule(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val eventType: String,
    val statusObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("item_attribute")
data class ItemAttribute(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val attributeDefinitionObjectId: UUID,
    val value: String,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V76(spec 0197):item 标签 = kind=label 词表在 item 上的多对多附着;无值无等级,不进匹配引擎。 */
@Table("item_label")
data class ItemLabel(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val attributeDefinitionObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

@Table("requirement")
data class Requirement(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val attributeDefinitionObjectId: UUID,
    val minLevel: Int? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-139(spec 0097 S2):组类型的状态机定义;ItemGroupType 即 workflow 宿主(类型 1→1),组实例只存 currentStatus。 */
@Table("group_status")
data class GroupStatus(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupTypeId: Long,
    val name: String,
    val statusType: StatusType = StatusType.ACTIVE,
    val transitions: String = "[]", // 出边 JSON [{"function","target"}]
    val position: Int = 0,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
)

@Table("item_group")
data class ItemGroup(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val type: String,
    val name: String,
    val status: String = "planned",
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    /** spec 0111(YPJ-111):父组(level-2);固定两层,叶层组可挂父,父层组必为 null。 */
    val parentObjectId: UUID? = null,
    /** spec 0315(YPJ-464):sprint 主题与容量(开跑录入;planned 可空;形状对齐 item 预估 V61)。 */
    val theme: String? = null,
    val capacityValue: Double? = null,
    val capacityUnit: String? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** V35 YPJ-48:项目级 group 类型运行时定义(PRD §6)。V48 spec 0100 切片A:level=嵌套层级(自底向上分配,恰一 level-1;NULL=非嵌套如 release),timed=时间盒;sprint 已去内置(存量回填 level=1/timed=true/builtin=false)。 */
@Table("item_group_type")
data class ItemGroupType(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val typeKey: String,
    val name: String,
    val builtin: Boolean = false,
    val level: Int? = null,
    val timed: Boolean = false,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-177(spec 0123):item type 项目级运行时定义——镜像 ItemGroupType(无 level/timed,type 非嵌套非时间盒)。
 * 修订(spec 0123,2026-11-14):builtin 概念移除,种子只是初始化占位,所有 type 可增删改(V58 摘列)。 */
@Table("item_type")
data class ItemType(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val typeKey: String,
    val name: String,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** item × group 多对多;不变量「至多一个 planned/active sprint」在 SprintService 保证(见 spec 0010 裁决 2);release 归属同理单选(release 端点语义,spec 0012)。 */
@Table("item_group_member")
data class ItemGroupMember(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupObjectId: UUID,
    val itemObjectId: UUID,
    val createdAt: Instant = Instant.now(),
)

/** YPJ-210(spec 0412):sprint 进入 ACTIVE 时冻结的成员计划基线(group×item 唯一);甘特取 item 最近一次快照。 */
@Table("item_group_baseline")
data class ItemGroupBaseline(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupObjectId: UUID,
    val itemObjectId: UUID,
    val startDate: LocalDateTime? = null,
    val dueDate: LocalDateTime? = null,
    val createdAt: Instant = Instant.now(),
)

/** V32 YPJ-54:成员加/离留痕(episode 式);同组同 item 至多一行 removed_at 为 null(部分唯一索引 ux_igmh_open)。
 *  V77 YPJ-329(spec 0201):join/leave 同一行——fromGroupObjectId=来源组 + addedReason(join 原因),toGroupObjectId=去向组(null=回 Backlog) + removedReason(leave 原因);存量行皆空。 */
@Table("item_group_member_history")
data class ItemGroupMemberHistory(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val groupObjectId: UUID,
    val itemObjectId: UUID,
    val addedAt: Instant,
    val removedAt: Instant? = null,
    val fromGroupObjectId: UUID? = null,
    val toGroupObjectId: UUID? = null,
    val addedReason: String? = null,
    val removedReason: String? = null,
    /** YPJ-387(spec 0270):操作人;null = 系统/存量行。 */
    val actorMemberObjectId: UUID? = null,
)

/** YPJ-238(spec 0166):看板视图级排序记忆(项目 × item);方案 B,与组归属脱钩;item 删除级联清。 */
@Table("board_item_order")
data class BoardItemOrder(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val itemObjectId: UUID,
    val position: Int,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
)

/** V14 Milestone:项目时间轴目标节点(PRD §9);非 ItemGroup;0..1 in_progress 由 ux_milestone_project_current 硬约束。 */
@Table("milestone")
data class Milestone(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val name: String,
    val status: String = "planned",
    val targetDate: LocalDate? = null,
    val description: String? = null,
    val ownerObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-171(spec 0116 §3.2):milestone gate 挂接——tracks 引用非归属,可多站共用。 */
@Table("milestone_item")
data class MilestoneItem(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val milestoneObjectId: UUID,
    val itemObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

/** V63 Release:交付集合(PRD v1.2 §4.1,spec 0132);独立实体,planned→released 单向终态;
 * stage 封闭枚举属性(非状态),version 归组维度(非实体)。 */
@Table("release")
data class Release(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val name: String,
    val version: String? = null,
    val stage: String? = null,
    val status: String = "planned",
    val targetDate: LocalDate? = null,
    val releasedDate: LocalDate? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-200(spec 0133):US-R3 item 挂接——release_item 叉表(弱引用无 FK,同 milestone_item 形态)。 */
@Table("release_item")
data class ReleaseItem(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val releaseObjectId: UUID,
    val itemObjectId: UUID,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

/** YPJ-202(spec 0135):US-R6 挂接变更留痕——挂/摘各记一行,永不删(release 删除也不清)。 */
@Table("release_item_history")
data class ReleaseItemHistory(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val releaseObjectId: UUID,
    val itemObjectId: UUID,
    val action: String,
    val actorMemberObjectId: UUID? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
)

/** YPJ-47 视图配置:表格筛选/列配置按 用户×项目 私有保存(spec 0045)。filters/columns 为小 JSON 串(TEXT 列)。 */
@Table("project_view")
data class ProjectView(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val projectObjectId: UUID,
    val creatorObjectId: UUID,
    val name: String,
    val filters: String = "{}",
    val columns: String = "{}",
    val sort: String? = null,
    val query: String? = null,
    val colOrder: String? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-50:item 附件元数据;字节在 S3 兼容存储(presign 直传直取),objectKey 即桶内路径。 */
@Table("attachment")
data class Attachment(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    /** YPJ-500(spec 0301):所属评论,可空;评论删 → set null 留存为 item 级(D2)。 */
    val commentObjectId: UUID? = null,
    val filename: String,
    val contentType: String,
    val sizeBytes: Long,
    val objectKey: String,
    /** YPJ-512(spec 0320):缩略对象 key,可空;null = 未生成。派生物,可随时重生成。 */
    val thumbnailKey: String? = null,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
    @CreatedBy
    var createdByObjectId: UUID? = null,
    @LastModifiedBy
    var updatedByObjectId: UUID? = null,
)

/** YPJ-184(spec 0125):item 分支 commits 快照——Done 联动(finalize)+ 读时缓存(read)双写,upsert 幂等按 (item, repo, ref)。 */
@Table("item_commit_snapshot")
data class ItemCommitSnapshot(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val repo: String,
    val ref: String,
    val via: String,
    val commitsJson: String,
    val commitCount: Int,
    val capturedAt: Instant,
    val capturedBy: String,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant? = null,
)

/**
 * YPJ-270(spec 0253,259a):可观测活动事件(append-only)——commit / PR 状态采集出口。
 * 状态迁移不复制,读 item_status_history;幂等键全局唯一,重复观测零新增。
 */
@Table("work_activity_event")
data class WorkActivityEvent(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val itemObjectId: UUID,
    val kind: String,
    val source: String,
    val occurredAt: Instant,
    val actorLogin: String? = null,
    val dedupeKey: String,
    val payload: String? = null,
    val createdAt: Instant = Instant.now(),
)

/** spec 0392(YPJ-647):workspace 级内容模板(Slash 模板命令,M2-6a)— alias 小写唯一,内容为 Markdown 源文本。 */
@Table("content_template")
data class ContentTemplate(
    @Id val id: Long? = null,
    val objectId: UUID = UUID.randomUUID(),
    val alias: String,
    val name: String,
    val content: String,
    val sortOrder: Int = 0,
    val enabled: Boolean = true,
    @CreatedDate
    var createdAt: Instant = Instant.now(),
    @LastModifiedDate
    var updatedAt: Instant = Instant.now(),
)
