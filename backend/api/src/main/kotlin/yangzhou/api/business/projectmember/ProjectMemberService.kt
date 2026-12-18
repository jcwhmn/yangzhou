package yangzhou.api.business.projectmember

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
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
        return member.toDto(admin = isAdmin(member))
    }

    /** 按加入顺序(id 自增即加入序)。行 3a:池列表读门 requireMember(池成员/lead/admin 可读)。 */
    fun list(projectKey: String): List<MemberDto> {
        projectGuard.requireMember(projectKey)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val adminIds = adminGuard.workspaceAdminMemberIds()
        return projectMembers.findByProjectObjectIdOrderByIdAsc(project.objectId!!).map {
            val member =
                members.findByObjectId(it.memberObjectId) ?: throw NoSuchElementException("No value present")
            member.toDto(poolRoleOf(project.id!!, member.id!!), member.id!! in adminIds) // FK 保证成员在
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
        projectMembers.delete(row)
        // 出池即撤角色(旧模型池行=角色行,语义等价;角色行保留会孤立出「出池仍 lead」的怪态)
        memberRoles.findByMemberIdAndProjectId(member.id!!, project.id!!)
            .filter { it.role == Role.LEAD.value }
            .forEach { memberRoles.delete(it) }
        lookupCache.evictMemberRoles(member.id!!)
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
        memberRoles.findByMemberIdAndProjectId(member.id!!, project.id!!)
            .filter { it.role == Role.LEAD.value }
            .forEach { memberRoles.delete(it) }
        if (role != Role.MEMBER.value) {
            memberRoles.save(MemberRole(memberId = member.id!!, role = role, projectId = project.id!!))
        }
        lookupCache.evictMemberRoles(member.id!!)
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

    private fun Member.toDto(
        role: String = Role.MEMBER.value,
        admin: Boolean,
    ) = MemberDto(objectId, displayName, virtual = passwordHash == null, role = role, disabled = status == MemberStatus.DISABLED, admin = admin)
}
