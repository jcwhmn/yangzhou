package yangzhou.api.business.participant

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.item.ItemActivityLogger
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.ItemParticipant
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemParticipantRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * spec 0424(YPJ-657):票参与者(人 × 工作角色)——人工全集替换 + 工作流物化(首次进 ACTIVE / 进 QA 列)。
 * owner 仍在 item.assignee_object_id,这里永不写它;参与者不影响 WIP/通知/泳道。
 */
@Service
class ParticipantService(
    private val participants: ItemParticipantRepository,
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val statuses: StatusRepository,
    private val history: ItemStatusHistoryRepository,
    private val definitions: AttributeDefinitionRepository,
    private val members: MemberRepository,
    private val projectMembers: ProjectMemberRepository,
    private val activityLogger: ItemActivityLogger,
    private val attributeService: AttributeService,
    private val memberService: MemberService,
    private val projectGuard: ProjectGuard,
    private val clock: Clock,
) {
    companion object {
        private val log = LoggerFactory.getLogger(ParticipantService::class.java)
        private const val QA_STATUS_NAME = "QA"
        private const val ROLE_DEVELOPER = "developer"
        private const val ROLE_QA = "qa"
    }

    data class ParticipantDto(
        val participantId: UUID,
        val memberId: UUID,
        val memberName: String,
        val roleId: UUID,
        val roleKey: String,
        val source: String,
        val addedAt: Instant,
    )

    data class ParticipantEntry(
        val memberId: UUID,
        val roleKey: String,
    )

    @Transactional(readOnly = true)
    fun list(itemId: UUID): List<ParticipantDto> {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        return toDtos(participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemId))
    }

    /** 人工全集替换(manual 增删;既有 active 行保持 source 不动;缺省 = 软移出)。 */
    @Transactional
    fun replace(itemId: UUID, entries: List<ParticipantEntry>): List<ParticipantDto> {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val project = projects.findByObjectId(item.projectObjectId) ?: throw NotFoundException("项目不存在")
        val projectObjectId = project.objectId!!
        val workspaceId = project.workspaceObjectId
        val actorId = memberService.current().objectId!!
        attributeService.ensureDefaultRoles(workspaceId)
        val roleByKey = definitions.findByWorkspaceObjectIdAndKind(workspaceId, "role").associateBy { it.name }

        val requested =
            entries.map { entry ->
                val role = roleByKey[entry.roleKey] ?: throw BadRequestException("角色不存在:${entry.roleKey}")
                if (members.findByObjectId(entry.memberId) == null) throw BadRequestException("成员不存在")
                if (!projectMembers.existsByProjectObjectIdAndMemberObjectId(projectObjectId, entry.memberId)) {
                    throw BadRequestException("成员不在项目成员中")
                }
                entry.memberId to role
            }
        if (requested.size != requested.map { it.first to it.second.objectId }.distinct().size) {
            throw BadRequestException("参与者重复")
        }

        val requestedKeys = requested.map { it.first to it.second.objectId }.toSet()
        val active = participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemId)
        val activeKeys = active.map { it.memberObjectId to it.roleObjectId }.toSet()
        val memberNames = memberNames(active.map { it.memberObjectId } + requested.map { it.first })
        val roleKeys = roleKeys(active.map { it.roleObjectId } + requested.map { it.second.objectId })
        val now = clock.instant()

        active.filter { (it.memberObjectId to it.roleObjectId) !in requestedKeys }.forEach { row ->
            participants.save(row.copy(removedAt = now))
            activityLogger.log(itemId, "participant_removed", label(row.memberObjectId, row.roleObjectId, memberNames, roleKeys), null, actorId)
        }
        requested.filter { (it.first to it.second.objectId) !in activeKeys }.forEach { (memberId, role) ->
            participants.save(
                ItemParticipant(
                    itemObjectId = itemId,
                    memberObjectId = memberId,
                    roleObjectId = role.objectId,
                    source = "manual",
                    addedAt = now,
                    createdByObjectId = actorId,
                ),
            )
            activityLogger.log(itemId, "participant_added", null, label(memberId, role.objectId, memberNames, roleKeys), actorId)
        }
        return toDtos(participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemId))
    }

    /**
     * spec 0424:工作流物化——首次进入 ACTIVE(assignee → developer;判定靠历史行,须在本次 history 落库前调)
     * 与进入 QA 列(actor → qa)。已 active 同三元组幂等跳过。
     */
    @Transactional
    fun materializeOnStatusChange(
        itemObjectId: UUID,
        projectObjectId: UUID,
        assigneeObjectId: UUID?,
        oldStatusObjectId: UUID?,
        newStatus: yangzhou.persistence.Status,
        actorId: UUID?,
    ) {
        if (oldStatusObjectId == newStatus.objectId) return
        val project = projects.findByObjectId(projectObjectId) ?: return
        if (newStatus.statusType == StatusType.ACTIVE) {
            val activeStatusIds =
                statuses.findByProjectObjectIdOrderByPosition(projectObjectId)
                    .filter { it.statusType == StatusType.ACTIVE }
                    .mapNotNull { it.objectId }
            val hadActive =
                activeStatusIds.isNotEmpty() &&
                    history.existsByItemObjectIdAndToStatusObjectIdIn(itemObjectId, activeStatusIds)
            if (!hadActive && assigneeObjectId != null) {
                addWorkflowParticipant(itemObjectId, project.workspaceObjectId, projectObjectId, assigneeObjectId, ROLE_DEVELOPER, actorId)
            }
        }
        if (newStatus.name == QA_STATUS_NAME && actorId != null) {
            addWorkflowParticipant(itemObjectId, project.workspaceObjectId, projectObjectId, actorId, ROLE_QA, actorId)
        }
    }

    /** spec 0422(YPJ-658):提名接受落位用——按角色 key 物化参与者(workflow 源);owner 换主时旧 owner 降参与者也走这里。 */
    @Transactional
    fun materializeMember(
        itemObjectId: UUID,
        projectObjectId: UUID,
        memberId: UUID,
        roleKey: String,
        actorId: UUID?,
    ) {
        val project = projects.findByObjectId(projectObjectId) ?: return
        addWorkflowParticipant(itemObjectId, project.workspaceObjectId, projectObjectId, memberId, roleKey, actorId)
    }

    private fun addWorkflowParticipant(
        itemObjectId: UUID,
        workspaceId: UUID,
        projectObjectId: UUID,
        memberId: UUID,
        roleKey: String,
        actorId: UUID?,
    ) {
        var role = definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", roleKey)
        if (role == null) {
            attributeService.ensureDefaultRoles(workspaceId)
            role = definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", roleKey)
        }
        if (role == null) {
            log.warn("工作角色 {} 不存在,跳过参与人物化 item={} project={}", roleKey, itemObjectId, projectObjectId)
            return
        }
        if (participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(itemObjectId, memberId, role.objectId)) return
        participants.save(
            ItemParticipant(
                itemObjectId = itemObjectId,
                memberObjectId = memberId,
                roleObjectId = role.objectId,
                source = "workflow",
                addedAt = clock.instant(),
                createdByObjectId = actorId,
            ),
        )
        val memberName = members.findByObjectId(memberId)?.displayName ?: memberId.toString()
        activityLogger.log(itemObjectId, "participant_added", null, "$memberName($roleKey)", actorId)
    }

    private fun toDtos(rows: List<ItemParticipant>): List<ParticipantDto> {
        if (rows.isEmpty()) return emptyList()
        val memberNames = memberNames(rows.map { it.memberObjectId })
        val roleKeys = roleKeys(rows.map { it.roleObjectId })
        return rows.map { row ->
            ParticipantDto(
                participantId = row.objectId,
                memberId = row.memberObjectId,
                memberName = memberNames[row.memberObjectId] ?: row.memberObjectId.toString(),
                roleId = row.roleObjectId,
                roleKey = roleKeys[row.roleObjectId] ?: row.roleObjectId.toString(),
                source = row.source,
                addedAt = row.addedAt,
            )
        }
    }

    private fun memberNames(ids: Collection<UUID>): Map<UUID, String> = if (ids.isEmpty()) emptyMap() else members.findAllByObjectIdIn(ids.toSet()).associate { it.objectId to it.displayName }

    private fun roleKeys(ids: Collection<UUID>): Map<UUID, String> = if (ids.isEmpty()) emptyMap() else definitions.findAllByObjectIdIn(ids.toSet()).associate { it.objectId to it.name }

    private fun label(
        memberId: UUID,
        roleId: UUID,
        memberNames: Map<UUID, String>,
        roleKeys: Map<UUID, String>,
    ): String = "${memberNames[memberId] ?: memberId}(${roleKeys[roleId] ?: roleId})"
}
