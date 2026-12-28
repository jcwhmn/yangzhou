package yangzhou.api.business.notification

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.Notification
import yangzhou.persistence.repository.CommentRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.NotificationRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

/** 通知收件人 = assignee + 创建者 + 既有评论者(去重、排除操作者;GitHub 事件 actor null 不排除)。 */
const val KIND_STATUS = "status_changed"
const val KIND_ASSIGNED = "assigned"
const val KIND_COMMENTED = "commented"
const val KIND_PARENT_PROMOTED = "parent_promoted" // spec 0247(YPJ-161):随父完成升为顶层
const val KIND_MENTIONED = "mentioned" // spec 0335(YPJ-546):comment 里 @<精确显示名>
const val KIND_AUTO_RESCHEDULED = "auto_rescheduled" // YPJ-212(spec 0416):依赖联动平移
const val KIND_NOMINATION = "nomination" // spec 0422(YPJ-658):提名闭环;newValue=提名 objectId 指针
const val KIND_NOMINATION_REMINDER = "nomination_reminder" // spec 0428 §4(YPJ-660):无 owner 超时 → 提醒 lead 去提名

/**
 * V7-S1:站内通知。触发方(ItemService/CommentService/GithubSyncService)只管喊,
 * 收件人推导集中在这里;动作按钮读时现算「下一列」,不落库、不硬编码状态名。
 */
@Service
class NotificationService(
    private val notifications: NotificationRepository,
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val statuses: StatusRepository,
    private val members: MemberRepository,
    private val comments: CommentRepository,
    private val memberService: MemberService,
    private val lookupCache: yangzhou.api.cache.LookupCache,
) {
    // ---------- 触发 ----------

    fun notifyStatusChange(
        item: Item,
        actorMemberObjectId: UUID?,
        oldValue: String?,
        newValue: String?,
    ) = notify(item, KIND_STATUS, actorMemberObjectId, oldValue, newValue)

    fun notifyAssigned(
        item: Item,
        actorMemberObjectId: UUID?,
        assigneeMemberObjectId: UUID,
        assigneeName: String?,
    ) {
        if (actorMemberObjectId != null && actorMemberObjectId == assigneeMemberObjectId) return // 自己指派自己不通知
        save(assigneeMemberObjectId, item, KIND_ASSIGNED, actorMemberObjectId, null, assigneeName)
    }

    /** spec 0291(YPJ-473):认领成功通知操作人本人(原 notifyAssigned 跳过自指派,认领需要反向告知)。 */
    fun notifyClaimed(
        item: Item,
        actorMemberObjectId: UUID,
        actorName: String?,
    ) = save(actorMemberObjectId, item, KIND_ASSIGNED, actorMemberObjectId, null, actorName)

    /** spec 0291(YPJ-473):改派/取消时告知原 assignee(被换下的人必须知道);自己操作自己不通知。 */
    fun notifyReassigned(
        item: Item,
        actorMemberObjectId: UUID,
        previousAssigneeObjectId: UUID,
        previousName: String?,
        newName: String?,
    ) {
        if (actorMemberObjectId == previousAssigneeObjectId) return
        save(previousAssigneeObjectId, item, KIND_ASSIGNED, actorMemberObjectId, previousName, newName)
    }

    /** spec 0291(YPJ-473):分配给他人时同时告知操作人(用户拍板:actor 与 assignee 都要收到)。 */
    fun notifyActor(
        item: Item,
        actorMemberObjectId: UUID,
        actorName: String?,
        assigneeName: String?,
    ) = save(actorMemberObjectId, item, KIND_ASSIGNED, actorMemberObjectId, null, assigneeName)

    /** spec 0335(YPJ-546):@ 到的人只收 mentioned(语义更强、同为唤醒源);其余收件人照旧 commented。
     *  解析用**全文**(take(200) 可能截断 @),通知正文仍截 200。 */
    fun notifyComment(
        item: Item,
        actorMemberObjectId: UUID,
        body: String,
    ) {
        val mentioned = mentionIds(item, body) - actorMemberObjectId
        val excerpt = yangzhou.markdown.MarkdownPlainText.render(body).take(200) // YPJ-612(spec 0373 §3.7):先剥离标记再截断
        val commentedRecipients = baseRecipients(item) - setOfNotNull(actorMemberObjectId) - mentioned
        commentedRecipients.forEach { save(it, item, KIND_COMMENTED, actorMemberObjectId, null, excerpt) }
        mentioned.forEach { save(it, item, KIND_MENTIONED, actorMemberObjectId, null, excerpt) }
    }

    /** spec 0400(YPJ-619):稳定 token(@{uuid}) ∪ legacy(@显示名) —— 同一人只留一条(Set 去重)。 */
    private fun mentionIds(item: Item, body: String): Set<UUID> {
        val stable = yangzhou.markdown.MentionCodec.ids(body)
        val workspace = projects.findByObjectId(item.projectObjectId)?.workspaceObjectId ?: return stable
        return stable + extractMentions(body, members.findByWorkspaceObjectId(workspace))
    }

    /** spec 0247 D3(2026-12-06 拍板):被升为顶层的子条目——只通知该条目负责人(creator/评论者不惊动),自己操作自己就跳过。 */
    fun notifyParentPromoted(
        item: Item,
        actorMemberObjectId: UUID?,
        oldParentNumber: String?,
        newValue: String?,
    ) {
        val assignee = item.assigneeObjectId ?: return
        if (actorMemberObjectId != null && actorMemberObjectId == assignee) return
        save(assignee, item, KIND_PARENT_PROMOTED, actorMemberObjectId, oldParentNumber, newValue)
    }

    /** YPJ-212(spec 0416):被联动平移的 item 告知其指派人;自己触发自己名下的不通知。 */
    fun notifyAutoRescheduled(
        item: Item,
        actorMemberObjectId: UUID?,
        oldRange: String?,
        newRange: String?,
    ) {
        val assignee = item.assigneeObjectId ?: return
        if (actorMemberObjectId != null && actorMemberObjectId == assignee) return
        save(assignee, item, KIND_AUTO_RESCHEDULED, actorMemberObjectId, oldRange, newRange)
    }

    /** spec 0422(YPJ-658):提名事件统一一条通知管道;oldValue=角色文案,newValue=提名 objectId(通知中心据此渲染接受/拒绝)。
     *  actor 可为 null(系统定时扫:过期/停用作废,无操作者)。 */
    fun notifyNomination(
        item: Item,
        recipientMemberObjectId: UUID,
        actorMemberObjectId: UUID?,
        roleLabel: String,
        nominationId: UUID,
    ) {
        if (recipientMemberObjectId == actorMemberObjectId) return
        save(recipientMemberObjectId, item, KIND_NOMINATION, actorMemberObjectId, roleLabel, nominationId.toString())
    }

    /** spec 0428 §4(YPJ-660):无 owner 超 N 工作时长 → 提醒项目 lead 去提名(只提醒,不自动提名)。
     *  同票只提醒一次靠 `item_activity` kind=`nomination_reminder` 留痕去重(调用方只落一行业务行)。 */
    fun notifyNominationReminder(
        item: Item,
        leadMemberObjectId: UUID,
    ) {
        save(leadMemberObjectId, item, KIND_NOMINATION_REMINDER, null, null, null)
    }

    private fun notify(
        item: Item,
        kind: String,
        actorMemberObjectId: UUID?,
        oldValue: String?,
        newValue: String?,
    ) {
        val recipients = baseRecipients(item) - setOfNotNull(actorMemberObjectId)
        recipients.forEach { save(it, item, kind, actorMemberObjectId, oldValue, newValue) }
    }

    private fun save(
        recipientMemberObjectId: UUID,
        item: Item,
        kind: String,
        actorMemberObjectId: UUID?,
        oldValue: String?,
        newValue: String?,
    ) {
        notifications.save(
            Notification(
                recipientMemberObjectId = recipientMemberObjectId,
                itemObjectId = item.objectId!!,
                kind = kind,
                actorMemberObjectId = actorMemberObjectId,
                oldValue = oldValue,
                newValue = newValue,
            ),
        )
    }

    companion object {
        private val FENCED = Regex("```[\\s\\S]*?```")
        private val INLINE_CODE = Regex("`[^`\\n]*`")
        private const val INCREMENTAL_DEFAULT_LIMIT = 50
        private const val INCREMENTAL_MAX_LIMIT = 200

        /**
         * spec 0335(YPJ-546):comment 里 `@<精确显示名>` → 收件人。
         * 只认精确显示名(不猜拼音/别名);长名优先(「QA Agent」不被「QA」抢);@ 一次消费掉,重叠不重复计;
         * 围栏块与行内反引号内的 @ 不解析(防误触发)。未知名字自然不命中,静默忽略。
         */
        fun extractMentions(body: String, directory: List<Member>): Set<UUID> {
            val text = INLINE_CODE.replace(FENCED.replace(body, " "), " ")
            val ids = mutableSetOf<UUID>()
            var rest = text
            directory
                .filter { it.displayName.isNotBlank() && it.objectId != null }
                .sortedByDescending { it.displayName.length }
                .forEach { m ->
                    val token = "@" + m.displayName
                    if (rest.contains(token)) {
                        ids += m.objectId!!
                        rest = rest.replace(token, "@") // 消费:避免「QA Agent」与「QA」重复命中同一处
                    }
                }
            return ids
        }
    }

    private fun baseRecipients(item: Item): Set<UUID> {
        val ids = mutableSetOf<UUID>()
        item.assigneeObjectId?.let { members.findByObjectId(it)?.objectId?.let(ids::add) }
        // spec 0290(YPJ-470):报告人优先、创建人兜底——代录场景(PM 替客户录票)通知发给真正关心的人
        (item.reporterObjectId ?: item.createdByObjectId)?.let(ids::add)
        comments.findByItemObjectId(item.objectId!!).forEach { ids.add(it.authorMemberObjectId) }
        return ids
    }

    // ---------- 读取 ----------

    data class ActionDto(
        val statusItemId: UUID,
        val statusName: String,
    )

    data class NotificationDto(
        val notificationId: UUID,
        val itemId: UUID,
        val number: String,
        val projectKey: String,
        val title: String,
        val kind: String,
        val actor: String?,
        val oldValue: String?,
        val newValue: String?,
        val read: Boolean,
        val createdAt: String,
        val action: ActionDto?,
    )

    /** 自己的通知;未读在前,同组按创建时间倒序(id 兜底,objectId 是随机 UUID 不作排序键),最近 50 条;action = 下一列(当前非 final 才有),读时现算。
     *  YPJ-576(spec 0341):排序 + LIMIT 50 下推到 SQL(逐字等价 YPJ-566),project 装配改批量查(原每行一次 N+1)。 */
    fun list(): List<NotificationDto> {
        val meId = memberService.current().objectId!!
        return toDtos(notifications.findLatestForRecipient(meId))
    }

    /** YPJ-666(spec 0429):since 缺省走旧窗口(limit 仍校验但忽略);带 since 走增量事件流,created_at >= since 升序。 */
    fun list(since: String?, limit: String?): List<NotificationDto> {
        val sinceInstant = since?.let(::parseSince)
        val limitValue = parseLimit(limit)
        if (sinceInstant == null) return list()
        val meId = memberService.current().objectId!!
        return toDtos(notifications.findByRecipientSince(meId, sinceInstant, limitValue))
    }

    private fun parseSince(raw: String): Instant = try {
        Instant.parse(raw)
    } catch (e: DateTimeParseException) {
        throw BadRequestException("since 须为 ISO-8601 Instant")
    }

    private fun parseLimit(raw: String?): Int {
        if (raw == null) return INCREMENTAL_DEFAULT_LIMIT
        val parsed = raw.toIntOrNull() ?: throw BadRequestException("limit 须为正整数")
        if (parsed !in 1..INCREMENTAL_MAX_LIMIT) throw BadRequestException("limit 须在 1..200 之间")
        return parsed
    }

    private fun toDtos(rows: List<Notification>): List<NotificationDto> {
        if (rows.isEmpty()) return emptyList()
        val itemMap = items.findAllByObjectIdIn(rows.map { it.itemObjectId }).associateBy { it.objectId }
        val actorMap = members.findAllByObjectIdIn(rows.mapNotNull { it.actorMemberObjectId }.toSet()).associateBy { it.objectId }
        val projectMap =
            projects
                .findAllByObjectIdIn(rows.mapNotNull { itemMap[it.itemObjectId]?.projectObjectId }.toSet())
                .associateBy { it.objectId }
        val statusCache = mutableMapOf<UUID, List<yangzhou.persistence.Status>>() // YPJ-574:status 走缓存后本 map 退化为请求内去重
        return rows.map { n ->
            val item = itemMap.getValue(n.itemObjectId)
            val project = projectMap[item.projectObjectId]
            val sts = statusCache.getOrPut(item.projectObjectId) { lookupCache.statusesByProject(item.projectObjectId) }
            val current = sts.firstOrNull { it.objectId == item.statusObjectId }
            val action =
                if (current != null && current.statusType != yangzhou.persistence.StatusType.FINAL) {
                    sts
                        .filter { it.position > current.position }
                        .minByOrNull { it.position }
                        ?.let { ActionDto(it.objectId, it.name) }
                } else {
                    null
                }
            NotificationDto(
                notificationId = n.objectId,
                itemId = item.objectId,
                number = "${project?.key ?: "?"}-${item.number}",
                projectKey = project?.key ?: "?",
                title = item.title,
                kind = n.kind,
                actor = n.actorMemberObjectId?.let { actorMap[it]?.displayName },
                oldValue = n.oldValue,
                newValue = n.newValue,
                read = n.readAt != null,
                createdAt = n.createdAt.toString(),
                action = action,
            )
        }
    }

    fun unreadCount(): Long = notifications.countByRecipientMemberObjectIdAndReadAtIsNull(memberService.current().objectId!!)

    @Transactional
    fun markRead(notificationId: UUID) {
        val meId = memberService.current().objectId!!
        val n = notifications.findByObjectId(notificationId) ?: throw NotFoundException("通知不存在")
        if (n.recipientMemberObjectId != meId) throw NotFoundException("通知不存在")
        if (n.readAt == null) notifications.save(n.copy(readAt = Instant.now()))
    }

    @Transactional
    fun readAll() {
        // YPJ-590(spec 0353 §4-5):一条批量 UPDATE 替掉「拉全量 + 逐条 save」;效果态等价(未读才置 read_at)
        notifications.markAllRead(memberService.current().objectId!!, Instant.now())
    }
}
