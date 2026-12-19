package yangzhou.api.guard

import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/**
 * 项目级授权门(spec 0177 §5 三级守卫之二,YPJ-299 新立):
 * - requireMember = 池行∪(lead)角色行∪admin,item 级操作与项目直访的门(行 7/8;item 级全量接线归 S4);
 * - requireEditor = (me, lead, project) 行∪admin,管理门(行 16-22);
 * - requireEditorAnywhere = admin∨≥1 条 lead 行,全局目录/建项目门(行 3b/25);
 * - requirePoolEditor = admin∨我与目标池行项目的 lead 交集,他人能力档案编辑门(行 5,C1)。
 * admin 兜底单缝纪律:一律走 AdminGuard.isAdmin(),业务代码禁止散落 admin 判断。身份取 JWT principal
 * (LeaderGuard 先例,不用 MemberService.current()——那是「唯一凭据者」,多登录者时会身份错认)。
 * NotFound 先于 403:项目不存在一律 404,不泄露存在性(项目级 403 文案区分:read 门「无权访问该项目」/edit 门「需要项目 editor 权限」)。
 */
@Service
class ProjectGuard(
    private val projects: ProjectRepository,
    private val projectMembers: ProjectMemberRepository,
    private val memberRoles: MemberRoleRepository,
    private val adminGuard: AdminGuard,
    private val lookupCache: yangzhou.api.cache.LookupCache,
) {
    fun requireMember(projectKey: String) {
        val project = lookupCache.projectByKey(projectKey) ?: throw NotFoundException(MESSAGE_ACCESS)
        requireMember(project)
    }

    fun requireMember(projectObjectId: UUID) {
        val project = lookupCache.projectByObjectId(projectObjectId) ?: throw NotFoundException(MESSAGE_ACCESS)
        requireMember(project)
    }

    private fun requireMember(project: Project) {
        if (adminGuard.isAdmin()) return
        val me = currentMember()
        if (projectMembers.existsByProjectObjectIdAndMemberObjectId(project.objectId!!, me.objectId!!)) return
        if (hasProjectRole(project, me, Role.LEAD.value)) return
        throw ForbiddenException(MESSAGE_ACCESS)
    }

    fun requireEditor(projectKey: String) {
        val project = lookupCache.projectByKey(projectKey) ?: throw NotFoundException(MESSAGE_EDIT)
        requireEditor(project)
    }

    fun requireEditor(projectObjectId: UUID) {
        val project = lookupCache.projectByObjectId(projectObjectId) ?: throw NotFoundException(MESSAGE_EDIT)
        requireEditor(project)
    }

    private fun requireEditor(project: Project) {
        if (adminGuard.isAdmin()) return
        val me = currentMember()
        if (hasProjectRole(project, me, Role.LEAD.value)) return
        throw ForbiddenException(MESSAGE_EDIT)
    }

    /** 角色查询(非断言):当前用户在该项目是否 lead∨admin(admin 兑底仍在守卫内,单缝纪律)。viewer 去向强制(行 9/R7)用。 */
    fun isEditor(project: Project): Boolean {
        if (adminGuard.isAdmin()) return true
        return hasProjectRole(project, currentMember(), Role.LEAD.value)
    }

    /** 可见性(矩阵行 6):admin → null(全量);否则池行∪角色行的 project objectId 集。
     *  供聚合读(recycle-bin/search/dashboard)过滤使用;与 ProjectService.visibleProjectObjectIds() 同规则。 */
    fun visibleProjectObjectIds(): Set<UUID>? {
        if (adminGuard.isAdmin()) return null
        val me = currentMember()
        val poolIds = projectMembers.findByMemberObjectId(me.objectId!!).map { it.projectObjectId }
        val roleIds = lookupCache.memberRolesByMember(me.id!!).mapNotNull { it.projectId }
        return (poolIds + projects.findAllById(roleIds).mapNotNull { it.objectId }).toSet()
    }

    /** 全局成员目录/建项目门(行 3b/25):admin ∨ 持有 ≥1 条 (editor, project) 行。 */
    fun requireEditorAnywhere() {
        if (adminGuard.isAdmin()) return
        val me = currentMember()
        if (lookupCache.memberRolesByMember(me.id!!).any { it.role == Role.LEAD.value }) return
        throw ForbiddenException(MESSAGE_EDIT)
    }

    /** 他人能力档案/github-username 编辑门(行 5,C1):admin ∨ 目标池行与我 editor 行的项目交集非空。 */
    fun requirePoolEditor(targetMemberObjectId: UUID) {
        if (adminGuard.isAdmin()) return
        val me = currentMember()
        val myEditorProjectIds =
            lookupCache.memberRolesByMember(me.id!!)
                .filter { it.role == Role.LEAD.value && it.projectId != null }
                .mapNotNull { it.projectId }
        if (myEditorProjectIds.isEmpty()) throw ForbiddenException(MESSAGE_EDIT)
        val targetPoolProjectIds = projectMembers.findByMemberObjectId(targetMemberObjectId)
            .mapNotNull { projects.findByObjectId(it.projectObjectId)?.id }
            .toSet()
        if (myEditorProjectIds.intersect(targetPoolProjectIds).isNotEmpty()) return
        throw ForbiddenException(MESSAGE_EDIT)
    }

    private fun hasProjectRole(project: Project, member: Member, vararg roles: String): Boolean {
        val pid = project.id ?: return false
        // YPJ-574(spec 0340 §3.4):定向 exists 替代拉全量角色行;空 roles 与 any{} 同为 false
        return roles.isNotEmpty() && memberRoles.existsAnyRole(member.id!!, pid, roles.toList())
    }

    private fun currentMember(): Member {
        // YPJ-588(spec 0352):同请求复用 JwtAuthFilter 写入的成员(与 MemberService.current() 同源),缺省走缓存
        (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request?.let { req ->
            (req.getAttribute("yangzhou.member") as? Member)?.let { return it }
        }
        val principal =
            SecurityContextHolder.getContext().authentication?.principal as? String
                ?: throw ForbiddenException(MESSAGE_ACCESS)
        val objectId =
            runCatching { UUID.fromString(principal) }.getOrNull()
                ?: throw ForbiddenException(MESSAGE_ACCESS)
        return lookupCache.memberByObjectId(objectId)
            ?: throw ForbiddenException(MESSAGE_ACCESS)
    }

    private companion object {
        const val MESSAGE_ACCESS = "无权访问该项目"
        const val MESSAGE_EDIT = "需要项目 editor 权限"
    }
}
