package yangzhou.api.business.nomination

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.participant.ParticipantService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.general.event.PostCommitEffects
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Nomination
import yangzhou.persistence.Role
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.NominationRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * spec 0422 §5.1/§6.1(YPJ-658):提名闭环——建提名 / accept / decline / cancel / 列表。
 * 流程状态只存 nomination 表;通知只是指针(kind=nomination,newValue=提名 objectId),断了不挡流程(§6.4)。
 */
@Service
class NominationService(
    private val nominations: NominationRepository,
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val definitions: AttributeDefinitionRepository,
    private val members: MemberRepository,
    private val memberRoles: MemberRoleRepository,
    private val projectMembers: ProjectMemberRepository,
    private val memberService: MemberService,
    private val projectGuard: ProjectGuard,
    private val attributeService: AttributeService,
    private val participants: ParticipantService,
    private val effects: PostCommitEffects,
    private val cleanup: NominationCleanup,
    private val clock: Clock,
    txManager: org.springframework.transaction.PlatformTransactionManager,
) {
    /** 惰性过期写库走 REQUIRES_NEW:外层事务随后以 409 回滚,不能吞掉 expired 状态(§6.4)。 */
    private val newTx = org.springframework.transaction.support.TransactionTemplate(txManager).apply {
        propagationBehavior = org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }
    companion object {
        const val TARGET_OWNER = "owner"
        const val TARGET_PARTICIPANT = "participant"
        const val DEFAULT_EXPIRY_HOURS = 48L // D42:默认 48h(工作时段折算后置 S4)
        const val REMIND_AFTER_WORK_HOURS = 24.0 // spec 0422 §5.4(YPJ-660):无 owner 兜底提醒阈值(工作时长)
    }

    data class NominationDto(
        val nominationId: UUID,
        val itemId: UUID,
        val nomineeId: UUID,
        val nomineeName: String,
        val nominatorId: UUID,
        val nominatorName: String,
        val roleKey: String,
        val target: String,
        val status: String,
        val reason: String?,
        val message: String?,
        val note: String?,
        val expiresAt: Instant?,
        val createdAt: Instant,
    )

    @Transactional(readOnly = true)
    fun list(
        mine: String?,
        status: String?,
    ): List<NominationDto> {
        val meId = memberService.current().objectId!!
        val rows =
            when (mine) {
                "nominator" ->
                    if (status != null) {
                        nominations.findByNominatorMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(meId, status)
                    } else {
                        nominations.findByNominatorMemberObjectIdOrderByCreatedAtDescIdDesc(meId)
                    }
                else ->
                    if (status != null) {
                        nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(meId, status)
                    } else {
                        nominations.findByNomineeMemberObjectIdOrderByCreatedAtDescIdDesc(meId)
                    }
            }
        return toDtos(withLazyExpiry(rows, meId, status))
    }

    @Transactional(readOnly = true)
    fun listByItem(
        itemId: UUID,
        status: String?,
    ): List<NominationDto> {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val rows =
            if (status != null) {
                nominations.findByItemObjectIdAndStatus(itemId, status)
            } else {
                nominations.findByItemObjectIdOrderByCreatedAtDescIdDesc(itemId)
            }
        return toDtos(withLazyExpiry(rows, memberService.current().objectId!!, status))
    }

    @Transactional(readOnly = true)
    fun listByProject(
        projectKey: String,
        status: String,
    ): List<NominationDto> {
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        projectGuard.requireMember(project.objectId!!)
        return toDtos(withLazyExpiry(nominations.findByProjectObjectIdAndStatus(project.objectId, status), memberService.current().objectId!!, status))
    }

    /** 提名;同 item+nominee+role 已有 pending → 幂等返回原提名(§5.1 行 1)。 */
    @Transactional
    fun create(
        itemId: UUID,
        nomineeMemberId: UUID,
        roleKey: String,
        target: String,
        replace: Boolean,
        message: String?,
        expiresInHours: Long?,
    ): NominationDto {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val project = projects.findByObjectId(item.projectObjectId) ?: throw NotFoundException("项目不存在")
        val actor = memberService.current()
        val actorId = actor.objectId!!
        if (target != TARGET_OWNER && target != TARGET_PARTICIPANT) throw BadRequestException("target 只能是 owner 或 participant")

        if (target == TARGET_OWNER && !projectGuard.isEditor(project)) {
            throw ForbiddenException("NOMINATE_OWNER_FORBIDDEN:仅 lead/admin 可提名 owner")
        }
        if (target == TARGET_OWNER && item.assigneeObjectId != null && item.assigneeObjectId != nomineeMemberId && !replace) {
            throw ConflictException("OWNER_EXISTS:票已有负责人,提名 owner 需显式 replace=true 改派")
        }

        attributeService.ensureDefaultRoles(project.workspaceObjectId)
        val role =
            definitions.findByWorkspaceObjectIdAndKindAndName(project.workspaceObjectId, "role", roleKey)
                ?: throw BadRequestException("ROLE_NOT_FOUND:角色不存在:$roleKey")
        val nominee = members.findByObjectId(nomineeMemberId) ?: throw BadRequestException("NOMINEE_NOT_MEMBER:成员不存在")
        if (!projectMembers.existsByProjectObjectIdAndMemberObjectId(project.objectId!!, nominee.objectId!!)) {
            throw BadRequestException("NOMINEE_NOT_MEMBER:成员不在项目成员中")
        }

        nominations
            .findByItemObjectIdAndStatus(itemId, "pending")
            .firstOrNull { it.nomineeMemberObjectId == nominee.objectId && it.roleObjectId == role.objectId }
            ?.let { return toDto(it) } // 幂等(200 返回原提名)

        val saved =
            nominations.save(
                Nomination(
                    itemObjectId = itemId,
                    nomineeMemberObjectId = nominee.objectId!!,
                    nominatorMemberObjectId = actorId,
                    roleObjectId = role.objectId,
                    target = target,
                    message = message,
                    expiresAt = clock.instant().plusSeconds((expiresInHours ?: DEFAULT_EXPIRY_HOURS) * 3600),
                    createdByObjectId = actorId,
                ),
            )
        val roleLabel = "${nominee.displayName}($roleKey)"
        effects.activity(item.objectId!!, "nominated", null, roleLabel, actorId)
        effects.nominationCreated(item, actorId, nominee.objectId, roleKey, saved.objectId)
        return toDto(saved)
    }

    /** 接受(仅 nominee);并发双 accept = 条件 UPDATE,一成功一幂等返回(spec §6.8 择幂等)。 */
    @Transactional
    fun accept(
        nominationId: UUID,
        note: String?,
    ): NominationDto {
        val (item, n) = loadForAction(nominationId)
        val actorId = memberService.current().objectId!!
        if (n.nomineeMemberObjectId != actorId) throw ForbiddenException("仅被提名者本人可接受")

        // 惰性过期:pending 且已过 expires_at → 写 expired + 通知提名者,409 NOMINATION_EXPIRED(§8)
        val expiresAt = n.expiresAt
        if (n.status == "pending" && expiresAt != null && expiresAt.isBefore(clock.instant())) {
            expireLazy(n, item, actorId)
            throw ConflictException(NominationStateMachine.ERR_EXPIRED)
        }

        // 原子条件迁移先行:并发双 accept 只有一个命中,败者重读后按状态幂等返回或 409(spec §6.8)
        if (nominations.transitionIfPending(nominationId, "accepted", note, clock.instant()) == 0) {
            val current = nominations.findByObjectId(nominationId)!!
            if (current.status == "accepted") return toDto(current) // 幂等
            // 竞态下过期 / 已被读路径惰性落 expired:回执一律报「过期」,提示重提(spec 0428 §2 / 票面验收)
            if (current.status == "pending" || current.status == "expired") throw ConflictException(NominationStateMachine.ERR_EXPIRED)
            throw ConflictException(NominationStateMachine.ERR_NOT_PENDING)
        }
        val accepted = nominations.findByObjectId(nominationId)!!
        effects.activity(item.objectId!!, "nomination_accepted", null, memberName(n.nomineeMemberObjectId), actorId)

        if (n.target == TARGET_OWNER) {
            val oldAssigneeId = item.assigneeObjectId
            if (oldAssigneeId != null && oldAssigneeId != n.nomineeMemberObjectId) {
                // 换主:旧 owner 降为 participant(developer),新 owner = nominee(§5.1 换主边界)
                val oldName = members.findByObjectId(oldAssigneeId)?.displayName
                effects.activity(item.objectId!!, "reassigned", oldName, memberName(n.nomineeMemberObjectId), actorId)
                effects.reassigned(item, actorId, oldAssigneeId, oldName, memberName(n.nomineeMemberObjectId))
                participants.materializeMember(item.objectId!!, item.projectObjectId, oldAssigneeId, "developer", actorId)
            }
            items.save(item.copy(assigneeObjectId = n.nomineeMemberObjectId))
        } else {
            participants.materializeMember(item.objectId!!, item.projectObjectId, n.nomineeMemberObjectId, roleKeyOf(n), actorId)
        }

        // 作废同票其它 pending + 逐条通知提名者(§5.1 accept 行)
        val others = nominations.findPendingByItem(item.objectId!!)
        if (others.isNotEmpty()) {
            nominations.cancelAllPendingByItem(item.objectId!!, "superseded", clock.instant())
            val roleKeys = roleKeys(others.map { it.roleObjectId })
            others.forEach {
                effects.activity(item.objectId!!, "nomination_cancelled", null, memberName(it.nomineeMemberObjectId), actorId, "superseded")
                effects.nominationCancelled(item, actorId, it.nominatorMemberObjectId, roleKeys[it.roleObjectId] ?: "?", it.objectId, "superseded")
            }
        }
        effects.nominationAccepted(item, actorId, n.nominatorMemberObjectId, roleKeyOf(n), n.objectId)
        return toDto(accepted)
    }

    @Transactional
    fun decline(
        nominationId: UUID,
        note: String?,
    ): NominationDto {
        val (item, n) = loadForAction(nominationId)
        val actorId = memberService.current().objectId!!
        if (n.nomineeMemberObjectId != actorId) throw ForbiddenException("仅被提名者本人可拒绝")
        if (n.status == "pending" && lazyExpired(n, item, actorId)) throw ConflictException(NominationStateMachine.ERR_EXPIRED)
        if (nominations.transitionIfPending(nominationId, "declined", note, clock.instant()) == 0) {
            val current = nominations.findByObjectId(nominationId)!!
            if (current.status == "declined") return toDto(current)
            // 同 accept:已被读路径惰性落 expired → 报「过期」而非「已结束」
            if (current.status == "pending" || current.status == "expired") throw ConflictException(NominationStateMachine.ERR_EXPIRED)
            throw ConflictException(NominationStateMachine.ERR_NOT_PENDING)
        }
        effects.activity(item.objectId!!, "nomination_declined", null, memberName(n.nomineeMemberObjectId), actorId)
        effects.nominationDeclined(item, actorId, n.nominatorMemberObjectId, roleKeyOf(n), n.objectId)
        return toDto(nominations.findByObjectId(nominationId)!!)
    }

    @Transactional
    fun cancel(
        nominationId: UUID,
        note: String?,
    ): NominationDto {
        val (item, n) = loadForAction(nominationId)
        val actorId = memberService.current().objectId!!
        if (n.nominatorMemberObjectId != actorId && !projectGuard.isEditor(projects.findByObjectId(item.projectObjectId)!!)) {
            throw ForbiddenException("仅提名者本人或 lead 可撤回提名")
        }
        if (n.status == "pending" && lazyExpired(n, item, actorId)) throw ConflictException(NominationStateMachine.ERR_EXPIRED)
        if (nominations.transitionIfPending(nominationId, "cancelled", note, clock.instant()) == 0) {
            val current = nominations.findByObjectId(nominationId)!!
            if (current.status == "cancelled") return toDto(current)
            throw ConflictException(NominationStateMachine.ERR_NOT_PENDING)
        }
        effects.activity(item.objectId!!, "nomination_cancelled", null, memberName(n.nomineeMemberObjectId), actorId)
        effects.nominationCancelled(item, actorId, n.nomineeMemberObjectId, roleKeyOf(n), n.objectId)
        return toDto(nominations.findByObjectId(nominationId)!!)
    }

    /** 认领/改派联动(spec §5.2):同票 pending 全作废 + 通知各提名者;ItemService 在认领/改派写路径调用。 */
    @Transactional
    fun cancelPendingForItem(
        item: yangzhou.persistence.Item,
        reason: String,
        actorId: UUID,
    ) {
        val rows = nominations.findPendingByItem(item.objectId!!)
        if (rows.isEmpty()) return
        nominations.cancelAllPendingByItem(item.objectId!!, reason, clock.instant())
        val roleKeys = roleKeys(rows.map { it.roleObjectId })
        rows.forEach {
            effects.activity(item.objectId!!, "nomination_cancelled", null, memberName(it.nomineeMemberObjectId), actorId, reason)
            effects.nominationCancelled(item, actorId, it.nominatorMemberObjectId, roleKeys[it.roleObjectId] ?: "?", it.objectId, reason)
        }
    }

    // ---------- 内部 ----------

    /** 票转终态/软删(子树)(spec 0422 §6.8):委托作废单点,保持对外入口不变。 */
    @Transactional
    fun cancelPendingForItems(
        itemObjectIds: Collection<UUID>,
        reason: String,
        actorId: UUID,
    ) = cleanup.cancelForItems(itemObjectIds, reason, actorId)

    /** spec 0422 §5.4(YPJ-660):无 owner 超 N 工作时长 → 提醒项目 lead 去提名(不自动提名;同票只提醒一次)。 */
    @Transactional
    fun remindUnowned(hours: Double = REMIND_AFTER_WORK_HOURS) {
        val now = clock.instant()
        // 工作时段 ≤ 自然时段,先用自然时段粗筛(避免全表扫),再按项目工作日历精算
        items.findUnownedForReminder(now.minusSeconds((hours * 3600).toLong())).forEach { item ->
            val project = projects.findByObjectId(item.projectObjectId) ?: return@forEach
            val (ws, we) = yangzhou.api.business.item.workdayBounds(project)
            val calc = yangzhou.api.business.item.workdayCalculator(project, ws, we, project.workMode == "work")
            val zone = ZoneId.systemDefault()
            val worked = calc.hoursBetween(LocalDateTime.ofInstant(item.createdAt, zone), LocalDateTime.ofInstant(now, zone))
            if (worked < hours) return@forEach
            val leadIds = memberRoles.findByProjectIdAndRole(project.id!!, Role.LEAD.value).map { it.memberId }
            val leads = members.findAllById(leadIds).mapNotNull { it.objectId }
            if (leads.isEmpty()) return@forEach // 无 lead 不提醒,也不落留痕(日后补 lead 仍可提醒)
            effects.activity(item.objectId!!, "nomination_reminder", null, null, null)
            leads.forEach { effects.nominationReminder(item, it) }
        }
    }

    /** 查询期惰性过期(spec 0422 §6.4):读路径把已过期 pending 落库为 expired,并按 status 过滤。 */
    private fun withLazyExpiry(
        rows: List<Nomination>,
        actorId: UUID,
        status: String?,
    ): List<Nomination> = rows
        .map { row ->
            if (row.status != "pending" || row.expiresAt?.isBefore(clock.instant()) != true) return@map row
            items.findByObjectId(row.itemObjectId)
                ?.takeIf { it.deletedAt == null }
                ?.let { expireLazy(row, it, actorId) }
            row.copy(status = "expired")
        }
        .filter { status == null || it.status == status }

    /** 惰性过期写库 + 留痕 + 通知提名者;返回是否过期。 */
    private fun lazyExpired(
        n: Nomination,
        item: yangzhou.persistence.Item,
        actorId: UUID,
    ): Boolean {
        val expiresAt = n.expiresAt ?: return false
        if (!expiresAt.isBefore(clock.instant())) return false
        expireLazy(n, item, actorId)
        return true
    }

    private fun expireLazy(
        n: Nomination,
        item: yangzhou.persistence.Item,
        actorId: UUID,
    ) {
        newTx.executeWithoutResult {
            if (nominations.transitionIfPending(n.objectId, "expired", null, clock.instant()) == 0) return@executeWithoutResult
            effects.activity(item.objectId!!, "nomination_expired", null, memberName(n.nomineeMemberObjectId), actorId)
            effects.nominationExpired(item, actorId, n.nominatorMemberObjectId, roleKeyOf(n), n.objectId)
        }
    }

    private fun loadForAction(nominationId: UUID): Pair<yangzhou.persistence.Item, Nomination> {
        val n = nominations.findByObjectId(nominationId) ?: throw NotFoundException("提名不存在")
        val item = items.findByObjectId(n.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        return item to n
    }

    private fun memberName(memberObjectId: UUID): String = members.findByObjectId(memberObjectId)?.displayName ?: memberObjectId.toString()

    private fun roleKeyOf(n: Nomination): String = roleKeys(listOf(n.roleObjectId))[n.roleObjectId] ?: "?"

    private fun roleKeys(roleIds: Collection<UUID>): Map<UUID, String> = if (roleIds.isEmpty()) emptyMap() else definitions.findAllByObjectIdIn(roleIds.toSet()).associate { it.objectId to it.name }

    private fun toDtos(rows: List<Nomination>): List<NominationDto> = rows.map { toDto(it) }

    private fun toDto(n: Nomination): NominationDto = NominationDto(
        nominationId = n.objectId,
        itemId = n.itemObjectId,
        nomineeId = n.nomineeMemberObjectId,
        nomineeName = memberName(n.nomineeMemberObjectId),
        nominatorId = n.nominatorMemberObjectId,
        nominatorName = memberName(n.nominatorMemberObjectId),
        roleKey = roleKeyOf(n),
        target = n.target,
        status = n.status,
        reason = n.reason,
        message = n.message,
        note = n.note,
        expiresAt = n.expiresAt,
        createdAt = n.createdAt,
    )
}
