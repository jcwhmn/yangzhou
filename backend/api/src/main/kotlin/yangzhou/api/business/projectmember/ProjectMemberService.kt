package yangzhou.api.business.projectmember

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.ProjectMember
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/**
 * 项目成员池(V3.5-B → 0047 严格化):项目内「合法指派范围」。
 * 恒校验:池内成员可指派/进候选;空池 = 无人可指派/无候选。
 * 指派(ItemService)与候选(CandidateService)共用 [restrictedPool]。
 *
 * S3(YPJ-299,spec 0177 §3.2/§5):池表去角色化——池行只表成员资格(可见性+item 级门),
 * lead 授/收写 member_role(YPJ-314 改名 editor→lead,viewer 并入池基础 member);矩阵行 21。「最后 leader 保护」随 R2 废除删除(admin 兜底)。
 */
@Service
class ProjectMemberService(
    private val projectGuard: ProjectGuard,
    private val projects: ProjectRepository,
    private val members: MemberRepository,
    private val projectMembers: ProjectMemberRepository,
    private val memberRoles: MemberRoleRepository,
    private val adminGuard: AdminGuard,
    private val lookupCache: yangzhou.api.cache.LookupCache,
    // YPJ-154(spec 0342 §4.3):写路径留痕要 actor(同请求属性复用,零额外查库)
    private val memberService: MemberService,
    // spec 0428 §3(YPJ-660):移出项目 → 其在本项目的 pending 提名作废(reason=nominator_removed)
    private val nominationCleanup: yangzhou.api.business.nomination.NominationCleanup,

) {
    data class MemberDto(
        val memberId: UUID,
        val displayName: String,
        val virtual: Boolean,
        /** [Role.LEAD] 或 [Role.MEMBER](池基础,无角色行;item 级待遇,无管理权)(YPJ-314)。 */
        val role: String,
        /** YPJ-316(spec 0193):工作区禁用状态透出(additive);禁用=整体冻结(0177/0191),面板据此灰显。 */
        val disabled: Boolean,
        /** YPJ-317(spec 0195):workspace admin 透出(additive);admin 经 ProjectGuard 兜底已有全部 lead 权限,面板据此标注 + 隐藏授 lead。 */
        val admin: Boolean,
    )

    @Transactional
    fun add(
        projectKey: String,
        memberId: UUID,
    ): MemberDto {
        projectGuard.requireEditor(projectKey)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val member = members.findByObjectId(memberId) ?: throw NotFoundException("成员不存在")
        if (projectMembers.existsByProjectObjectIdAndMemberObjectId(project.objectId!!, member.objectId!!)) {
            throw ConflictException("该成员已在项目成员中")
        }
        projectMembers.save(ProjectMember(projectObjectId = project.objectId!!, memberObjectId = member.objectId!!))
        audit("add", projectKey, member, oldRole = null, newRole = Role.MEMBER.value)
        return member.toDto(admin = isAdmin(member))
    }

    /** 按加入顺序(id 自增即加入序)。行 3a:池列表读门 requireMember(池成员/lead/admin 可读)。 */
    fun list(projectKey: String): List<MemberDto> {
        projectGuard.requireMember(projectKey)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val adminIds = adminGuard.workspaceAdminMemberIds()
        val rows = projectMembers.findByProjectObjectIdOrderByIdAsc(project.objectId!!)
        // YPJ-590(spec 0353 §4-1):成员与角色各一次批量,替掉每成员 2 查(2N+1 → 3)
        val memberByObjectId = members.findAllByObjectIdIn(rows.map { it.memberObjectId }.toSet()).associateBy { it.objectId }
        val leadMemberIds =
            memberRoles
                .findByMemberIdInAndProjectId(memberByObjectId.values.mapNotNull { it.id }, project.id!!)
                .filter { it.role == Role.LEAD.value }
                .map { it.memberId }
                .toSet()
        return rows.map {
            val member = memberByObjectId[it.memberObjectId] ?: throw NoSuchElementException("No value present") // FK 保证成员在
            member.toDto(if (member.id!! in leadMemberIds) Role.LEAD.value else Role.MEMBER.value, member.id!! in adminIds)
        }
    }

    @Transactional
    fun remove(
        projectKey: String,
        memberId: UUID,
    ) {
        projectGuard.requireEditor(projectKey)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val member = members.findByObjectId(memberId) ?: throw NotFoundException("成员不存在")
        val row =
            projectMembers.findByProjectObjectIdAndMemberObjectId(project.objectId!!, member.objectId!!)
                ?: throw NotFoundException("该成员不在项目成员中")
        val oldRole = poolRoleOf(project.id!!, member.id!!)
        projectMembers.delete(row)
        // 出池即撤角色(旧模型池行=角色行,语义等价;角色行保留会孤立出「出池仍 lead」的怪态)
        memberRoles.findByMemberIdAndProjectId(member.id!!, project.id!!)
            .filter { it.role == Role.LEAD.value }
            .forEach { memberRoles.delete(it) }
        lookupCache.evictMemberRoles(member.id!!)
        // spec 0428 §3(YPJ-660):出池即作废其在本项目发起的 pending 提名(通知被提名者)
        nominationCleanup.cancelForNominatorInProject(member.objectId!!, project.objectId!!, memberService.current().objectId)
        audit("remove", projectKey, member, oldRole = oldRole, newRole = null)
    }

    /** S3 授/收角色:lead = upsert member_role 行(同项目唯一,先清后插);member = 撤角色(删行,池行保留)(YPJ-314)。 */
    @Transactional
    fun setRole(
        projectKey: String,
        memberId: UUID,
        role: String,
    ): MemberDto {
        projectGuard.requireEditor(projectKey)
        if (role != Role.LEAD.value && role != Role.MEMBER.value) {
            throw BadRequestException("role 只能是 lead 或 member")
        }
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val member = members.findByObjectId(memberId) ?: throw NotFoundException("成员不存在")
        projectMembers.findByProjectObjectIdAndMemberObjectId(project.objectId!!, member.objectId!!)
            ?: throw NotFoundException("该成员不在项目成员中")
        if (member.passwordHash == null && role != Role.MEMBER.value) {
            throw BadRequestException("虚拟成员只进池不进 role(Q19)") // 开放决策 3
        }
        // YPJ-316(spec 0193):禁用=整体冻结,授/收角色一并冻结;复职即恢复。判在虚拟 400 之后(虚拟成员无论状态永不可授 lead)
        if (member.status == MemberStatus.DISABLED) {
            throw ConflictException("成员已停用,不可变更角色")
        }
        val oldRole = poolRoleOf(project.id!!, member.id!!)
        memberRoles.findByMemberIdAndProjectId(member.id!!, project.id!!)
            .filter { it.role == Role.LEAD.value }
            .forEach { memberRoles.delete(it) }
        if (role != Role.MEMBER.value) {
            memberRoles.save(MemberRole(memberId = member.id!!, role = role, projectId = project.id!!))
        }
        lookupCache.evictMemberRoles(member.id!!)
        audit("set_role", projectKey, member, oldRole = oldRole, newRole = role)
        return member.toDto(role, isAdmin(member))
    }

    /** 池规则共用点(0047 严格化):恒返回池内成员 id;空池 = 无人可指派/无候选。 */
    fun restrictedPool(projectObjectId: UUID): Set<UUID> = projectMembers.findByProjectObjectId(projectObjectId).mapTo(HashSet()) { it.memberObjectId }

    /** 池外指派 fail-fast(409)。 */
    fun assertAssignable(
        projectObjectId: UUID,
        memberId: UUID,
    ) {
        if (memberId !in restrictedPool(projectObjectId)) throw ConflictException("该成员不在项目成员中")
    }

    /** spec 0291(YPJ-473):失效 assignee 判定用——仍在项目池?非断言查询。 */
    fun isInPool(projectObjectId: UUID, memberId: UUID): Boolean = memberId in restrictedPool(projectObjectId)

    private fun poolRoleOf(projectId: Long, memberId: Long): String = memberRoles.findByMemberIdAndProjectId(memberId, projectId)
        .firstOrNull { it.role == Role.LEAD.value }?.role ?: Role.MEMBER.value

    private fun isAdmin(member: Member): Boolean = member.id!! in adminGuard.workspaceAdminMemberIds()

    /** YPJ-154(spec 0342 §4.3):项目成员关系写操作留痕。表侧缺口(project_member 无历史行)先不补(schema 不可逆,见 spec §9)。 */
    private fun audit(
        action: String,
        projectKey: String,
        target: Member,
        oldRole: String?,
        newRole: String?,
    ) {
        AUDIT.info(auditLine(action, projectKey, actor = memberService.current(), target, oldRole, newRole))
    }

    private companion object {
        private val AUDIT = LoggerFactory.getLogger("yangzhou.audit")
    }

    private fun Member.toDto(
        role: String = Role.MEMBER.value,
        admin: Boolean,
    ) = MemberDto(objectId, displayName, virtual = passwordHash == null, role = role, disabled = status == MemberStatus.DISABLED, admin = admin)
}

/**
 * YPJ-154(spec 0342 §4.3):项目成员关系留痕行——`project_member` 无历史表(V34 只有 created_by/updated_by),
 * 此前只能靠 access log 的 body 反推。单行 key=value,与 access log 同风格,够回答「谁把谁从什么改成什么」;
 * 要按人 SQL 回溯就得建历史表(schema 不可逆,触发条件见 spec 0342 §9)。
 */
internal fun auditLine(
    action: String,
    projectKey: String,
    actor: Member,
    target: Member,
    oldRole: String?,
    newRole: String?,
): String = "action=project-member.$action project=$projectKey " +
    "actor=${actor.displayName}#${actor.objectId} target=${target.displayName}#${target.objectId} " +
    "old_role=${oldRole ?: "-"} new_role=${newRole ?: "-"}"
