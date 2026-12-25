package yangzhou.api.business.auth

import jakarta.validation.constraints.NotBlank
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.ConflictException
import yangzhou.api.error.GoneException
import yangzhou.api.error.NotFoundException
import yangzhou.api.security.ClientType
import yangzhou.api.security.JwtService
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.ProjectMember
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.MemberTokenRepository
import yangzhou.persistence.repository.WorkspaceRepository
import java.security.MessageDigest
import java.util.UUID

@Service
class AuthService(
    private val members: MemberRepository,
    private val workspaces: WorkspaceRepository,
    private val workspaceService: WorkspaceService,
    private val encoder: PasswordEncoder,
    private val jwt: JwtService,
    private val memberRoles: MemberRoleRepository,
    private val memberTokens: MemberTokenRepository,
    private val invites: yangzhou.persistence.repository.InviteRepository,
    private val projects: yangzhou.persistence.repository.ProjectRepository,
    private val projectMembers: yangzhou.persistence.repository.ProjectMemberRepository,
    private val rateLimiter: RateLimiter,
    private val clock: java.time.Clock,
    private val attributeService: AttributeService,
) {
    companion object {
        /** YPJ-450(spec 0284 §3.5):用户名不存在时对固定 dummy hash 跑一次 BCrypt 消除时序差;强度与 SecurityConfig bean 同为默认 10。 */
        private const val DUMMY_PASSWORD = "yangzhou-login-timing-equalizer"
        private val DUMMY_HASH: String = BCryptPasswordEncoder().encode(DUMMY_PASSWORD)
    }

    data class TokenResponse(
        val token: String,
        val memberId: String,
        val username: String,
    )

    @Transactional
    fun bootstrap(
        username: String,
        password: String,
        clientType: ClientType = ClientType.WEB,
    ): TokenResponse {
        // D6(spec 0052):advisory 事务锁串行化并发 bootstrap,双请求不再能造出两个管理员
        workspaces.lockBootstrap()
        if (members.count() > 0) throw ConflictException("已初始化,请直接登录")
        val workspace = workspaceService.ensureDefault()
        attributeService.ensureDefaultRoles(workspace.objectId!!) // spec 0424:新 workspace 补种默认工作角色
        val member =
            members.save(
                Member(
                    workspaceObjectId = workspace.objectId!!,
                    username = username,
                    passwordHash = encoder.encode(password),
                    displayName = username,
                ),
            )
        // spec 0177(S1):首账号必然全权——同时落 (admin, NULL) 行(§2.3 A 表;R7 admin 兕底)
        memberRoles.save(MemberRole(memberId = member.id!!, role = Role.ADMIN.value))
        return tokenFor(member, clientType)
    }

    fun login(
        username: String,
        password: String,
        clientIp: String,
        clientType: ClientType = ClientType.WEB,
    ): TokenResponse {
        val key = "login|$clientIp|$username"
        rateLimiter.check(key, RateLimiter.LOGIN)
        val member = members.findByUsername(username)
        // YPJ-450(spec 0284 §3.5):两条路径都恰好跑一次 BCrypt matches(存在=真 hash / 不存在=dummy),结构上消除时序差;
        // 时序等价不做墙钟断言(集成墙钟=flake 温床),由 AuthServiceUnitTest verify 结构保证
        val hash = member?.passwordHash ?: DUMMY_HASH
        // member==null 且 matches 通过仅当 password 恰为 DUMMY_PASSWORD(理论边界),一并归入失败路径
        if (!encoder.matches(password, hash) || member == null) {
            rateLimiter.record(key)
            throw BadCredentialsException("用户名或密码错误")
        }
        // YPJ-450:disabled 与密码错误统一文案,不泄露账号状态(推翻 spec 0194 §2.3「密码对才暴露状态」旧语义);disabled 也计失败
        if (member.status == MemberStatus.DISABLED) {
            rateLimiter.record(key)
            throw BadCredentialsException("用户名或密码错误")
        }
        rateLimiter.reset(key)
        return tokenFor(member, clientType)
    }

    /**
     * YPJ-292(spec 0248):邀请注册。先验 token 再校字段;used_at 原子置位防并发双注册。
     * YPJ-467:同 IP 失败(邀请无效/过期/占用)按 [RateLimiter.REGISTER] 限流——泄露的邀请 token 不能被拿来无限撞用户名。
     */
    @Transactional
    fun register(
        inviteToken: String,
        username: String,
        password: String,
        displayName: String,
        clientIp: String,
        clientType: ClientType = ClientType.WEB,
    ): TokenResponse {
        val key = "register|$clientIp"
        rateLimiter.check(key, RateLimiter.REGISTER)
        fun reject(e: RuntimeException): Nothing {
            rateLimiter.record(key)
            throw e
        }
        val tokenHash =
            MessageDigest.getInstance("SHA-256").digest(inviteToken.toByteArray()).joinToString("") { "%02x".format(it) }
        val invite = invites.findByTokenHash(tokenHash) ?: reject(NotFoundException("邀请无效"))
        if (invite.usedAt != null) reject(ConflictException("邀请已使用"))
        if (invite.expiresAt.isBefore(clock.instant())) reject(yangzhou.api.error.GoneException("邀请已过期"))
        if (members.findByUsername(username) != null) reject(ConflictException("用户名已被占用,请联系 lead/admin"))
        val project = projects.findByObjectId(invite.projectObjectId) ?: reject(NotFoundException("邀请无效"))
        // displayName 工作区内唯一(同 MemberService.create 口径,含虚拟成员名)
        members.findByWorkspaceObjectId(project.workspaceObjectId)
            .firstOrNull { it.displayName == displayName }
            ?.let { reject(ConflictException("成员已存在:$displayName")) }
        val member =
            members.save(
                Member(
                    workspaceObjectId = project.workspaceObjectId,
                    username = username,
                    passwordHash = encoder.encode(password),
                    displayName = displayName,
                ),
            )
        projectMembers.save(ProjectMember(projectObjectId = invite.projectObjectId, memberObjectId = member.objectId))
        if (invites.markUsed(tokenHash, clock.instant(), member.objectId) == 0) {
            reject(ConflictException("邀请已使用"))
        }
        return tokenFor(member, clientType)
    }

    private fun tokenFor(
        member: Member,
        clientType: ClientType,
    ): TokenResponse {
        val jti = UUID.randomUUID()
        // 单条原子 UPSERT(spec 0240/YPJ-371):并发登录两请求都 200,仅后写 jti 有效;冲突路径行身份保持
        memberTokens.upsertCurrentJti(
            objectId = UUID.randomUUID(),
            memberId = member.id!!,
            clientType = clientType.name,
            jti = jti,
        )
        return TokenResponse(
            token = jwt.generate(member.objectId.toString(), clientType, jti.toString()),
            memberId = member.objectId.toString(),
            username = member.username ?: member.displayName,
        )
    }
}

data class BootstrapRequest(
    @field:NotBlank val username: String,
    @field:NotBlank val password: String,
    val clientType: String? = null,
)

/** 登录不复用 BootstrapRequest:密码长度策略只管创建,存量短密码也要能登录(401 而非 400)。 */
data class LoginRequest(
    @field:NotBlank val username: String,
    @field:NotBlank val password: String,
    val clientType: String? = null,
)
