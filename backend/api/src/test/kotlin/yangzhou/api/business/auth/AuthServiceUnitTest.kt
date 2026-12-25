package yangzhou.api.business.auth

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.crypto.password.PasswordEncoder
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.ConflictException
import yangzhou.api.error.TooManyRequestsException
import yangzhou.api.security.ClientType
import yangzhou.api.security.JwtService
import yangzhou.persistence.Member
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.Role
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.MemberTokenRepository
import yangzhou.persistence.repository.WorkspaceRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-89 单测补齐:AuthService(bootstrap 一次性/登录凭据校验)。YPJ-288:disabled 拒登/bootstrap 落 admin 行/ct 分型。 */
class AuthServiceUnitTest {
    private val members = mockk<MemberRepository>(relaxed = true)
    private val workspaces = mockk<WorkspaceRepository>(relaxed = true)
    private val workspaceService = mockk<WorkspaceService>(relaxed = true)
    private val encoder = mockk<PasswordEncoder>(relaxed = true)
    private val jwt = mockk<JwtService>(relaxed = true)
    private val memberRoles = mockk<MemberRoleRepository>(relaxed = true)
    private val memberTokens = mockk<MemberTokenRepository>(relaxed = true)
    private val invites = mockk<yangzhou.persistence.repository.InviteRepository>(relaxed = true)
    private val projects = mockk<yangzhou.persistence.repository.ProjectRepository>(relaxed = true)
    private val projectMembers = mockk<yangzhou.persistence.repository.ProjectMemberRepository>(relaxed = true)
    private val rateLimiter = mockk<RateLimiter>(relaxed = true)
    private val attributeService = mockk<yangzhou.api.business.attribute.AttributeService>(relaxed = true)
    private val service =
        AuthService(members, workspaces, workspaceService, encoder, jwt, memberRoles, memberTokens, invites, projects, projectMembers, rateLimiter, java.time.Clock.systemUTC(), attributeService)

    private val me =
        Member(
            id = 1L,
            objectId = UUID(0, 1),
            workspaceObjectId = UUID(0, 9),
            username = "me",
            passwordHash = "hash",
            displayName = "me",
        )

    @BeforeEach
    fun setup() {
        clearMocks(members, workspaces, workspaceService, encoder, jwt, memberRoles, memberTokens, rateLimiter)
        every { workspaceService.ensureDefault() } returns Workspace(id = 9L)
        every { encoder.encode(any()) } returns "hash"
        every { jwt.generate(any(), any(), any()) } returns "token-xyz"
        every { members.save(any()) } answers { firstArg<Member>().copy(id = 1L) }
        every { memberRoles.save(any()) } answers { firstArg() }
        every { memberTokens.findByMemberIdAndClientType(any(), any()) } returns null
        every { memberTokens.save(any()) } answers { firstArg() }
    }

    @Nested
    inner class Bootstrap {
        @Test
        fun secondBootstrapRejected() {
            every { members.count() } returns 1L
            assertFailsWith<ConflictException> { service.bootstrap("me", "pw") }
        }

        @Test
        fun firstBootstrapLocksSavesAndIssuesToken() {
            every { members.count() } returns 0L
            val dto = service.bootstrap("me", "pw")
            assertEquals("me", dto.username)
            assertEquals("token-xyz", dto.token)
            verify { workspaces.lockBootstrap() } // spec 0052 advisory 锁
        }

        @Test
        fun firstBootstrapFallsAdminRoleRow() {
            // spec 0177(S1):首账号必然全权——同时落 (admin, NULL) 行(§2.3 A 表)
            every { members.count() } returns 0L
            service.bootstrap("me", "pw")
            verify {
                memberRoles.save(
                    withArg {
                        assertEquals(1L, it.memberId)
                        assertEquals(Role.ADMIN.value, it.role)
                        assertEquals(null, it.projectId)
                    },
                )
            }
        }

        @Test
        fun clientTypePassedToToken() {
            every { members.count() } returns 0L
            service.bootstrap("me", "pw", ClientType.CLI)
            verify { jwt.generate(any(), ClientType.CLI, any()) }
        }
    }

    @Nested
    inner class Login {
        private val ip = "1.2.3.4"

        @Test
        fun wrongPasswordRejected() {
            every { members.findByUsername("me") } returns me
            every { encoder.matches("bad", "hash") } returns false
            assertFailsWith<BadCredentialsException> { service.login("me", "bad", ip) }
            verify { rateLimiter.record("login|$ip|me") }
        }

        @Test
        fun unknownUserStillRunsOneBcryptMatch() {
            // YPJ-450(spec 0284 §3.5):时序等价由结构保证(存在与否都恒跑一次 matches),不做墙钟断言(集成墙钟=flake 温床)
            every { members.findByUsername("nope") } returns null
            assertFailsWith<BadCredentialsException> { service.login("nope", "pw", ip) }
            verify(exactly = 1) { encoder.matches(any(), any()) }
            verify { rateLimiter.record("login|$ip|nope") }
        }

        @Test
        fun disabledAccountRejectedWithGenericMessage() {
            // YPJ-450(spec 0284 §3.5):disabled 与密码错误统一文案,不泄露账号状态(推翻 spec 0194 §2.3 旧语义)
            val disabled = me.copy(status = MemberStatus.DISABLED)
            every { members.findByUsername("me") } returns disabled
            every { encoder.matches("pw", "hash") } returns true
            val e = assertFailsWith<BadCredentialsException> { service.login("me", "pw", ip) }
            assertEquals("用户名或密码错误", e.message)
            verify { rateLimiter.record("login|$ip|me") }
        }

        @Test
        fun disabledAccountWithWrongPasswordKeepsGenericMessage() {
            val disabled = me.copy(status = MemberStatus.DISABLED)
            every { members.findByUsername("me") } returns disabled
            every { encoder.matches("bad", "hash") } returns false
            val e = assertFailsWith<BadCredentialsException> { service.login("me", "bad", ip) }
            assertEquals("用户名或密码错误", e.message)
        }

        @Test
        fun propagatesRateLimitRejection() {
            // YPJ-450:限流检查在密码验证前,被 429 拒时吃不到 BCrypt 开销
            every { rateLimiter.check("login|$ip|me", RateLimiter.LOGIN) } throws TooManyRequestsException("尝试过于频繁,请稍后再试")
            assertFailsWith<TooManyRequestsException> { service.login("me", "pw", ip) }
            verify(exactly = 0) { encoder.matches(any(), any()) }
        }

        @Test
        fun successIssuesToken() {
            every { members.findByUsername("me") } returns me
            every { encoder.matches("pw", "hash") } returns true
            val dto = service.login("me", "pw", ip)
            assertEquals("token-xyz", dto.token)
            verify { jwt.generate(me.objectId.toString(), ClientType.WEB, any()) }
            verify { rateLimiter.reset("login|$ip|me") }
        }

        @Test
        fun cliClientTypePassedToToken() {
            every { members.findByUsername("me") } returns me
            every { encoder.matches("pw", "hash") } returns true
            service.login("me", "pw", ip, ClientType.CLI)
            verify { jwt.generate(me.objectId.toString(), ClientType.CLI, any()) }
        }
    }

    @Nested
    inner class Register {
        private val ip = "10.0.0.1"
        private val project = yangzhou.persistence.Project(id = 1L, objectId = UUID(0, 2), key = "INV", name = "P", workspaceObjectId = UUID(0, 9))

        private fun invite(usedAt: java.time.Instant? = null, expiresAt: java.time.Instant = java.time.Instant.parse("2027-01-01T00:00:00Z")) = yangzhou.persistence.Invite(
            id = 9L,
            objectId = UUID(0, 3),
            projectObjectId = UUID(0, 2),
            tokenHash = "h".repeat(64),
            createdBy = UUID(0, 1),
            expiresAt = expiresAt,
            usedAt = usedAt,
            usedBy = if (usedAt == null) null else UUID(0, 4),
        )

        private val tokenHash = java.security.MessageDigest.getInstance("SHA-256").digest("tok".toByteArray()).joinToString("") { "%02x".format(it) }

        private fun setup(inv: yangzhou.persistence.Invite) {
            every { invites.findByTokenHash(tokenHash) } returns inv
            every { projects.findByObjectId(UUID(0, 2)) } returns project
            every { members.findByUsername("newbie") } returns null
            every { members.findByWorkspaceObjectId(UUID(0, 9)) } returns listOf(me)
            every { members.save(any()) } answers { firstArg<Member>().copy(id = 2L) }
            every { projectMembers.save(any()) } answers { firstArg() }
            every { invites.markUsed(tokenHash, any(), any()) } returns 1
        }

        @Test
        fun happyPathCreatesMemberPoolRowAndMarksUsed() {
            setup(invite())
            val dto = service.register("tok", "newbie", "pw123456", "新人", ip)
            assertEquals("token-xyz", dto.token)
            verify {
                members.save(withArg { assertEquals("newbie", it.username) })
                projectMembers.save(
                    withArg {
                        assertEquals(UUID(0, 2), it.projectObjectId)
                    },
                )
                invites.markUsed(tokenHash, any(), any())
                rateLimiter.check("register|$ip", RateLimiter.REGISTER)
            }
            // YPJ-467:成功注册不烧失败额度
            verify(exactly = 0) { rateLimiter.record(any()) }
        }

        @Test
        fun rateLimitRejectsBeforeTokenLookup() {
            // YPJ-467:429 发生在查邀请/BCrypt 之前
            every { rateLimiter.check("register|$ip", RateLimiter.REGISTER) } throws TooManyRequestsException(RateLimiter.MESSAGE)
            assertFailsWith<TooManyRequestsException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
            verify(exactly = 0) { invites.findByTokenHash(any()) }
        }

        @Test
        fun everyRejectionCountsAsRegisterFailure() {
            // YPJ-467:邀请无效/已用/过期/占用都计入同 IP 失败次数
            every { invites.findByTokenHash(any()) } returns null
            assertFailsWith<yangzhou.api.error.NotFoundException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
            verify { rateLimiter.record("register|$ip") }
        }

        @Test
        fun unknownTokenRejected404() {
            every { invites.findByTokenHash(any()) } returns null
            assertFailsWith<yangzhou.api.error.NotFoundException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
        }

        @Test
        fun usedTokenRejected409() {
            setup(invite(usedAt = java.time.Instant.now()))
            assertFailsWith<ConflictException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
        }

        @Test
        fun expiredTokenRejected410() {
            setup(invite(expiresAt = java.time.Instant.parse("2020-01-01T00:00:00Z")))
            assertFailsWith<yangzhou.api.error.GoneException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
        }

        @Test
        fun collidingUsernameRejected409() {
            setup(invite())
            every { members.findByUsername("newbie") } returns me
            assertFailsWith<ConflictException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
        }

        @Test
        fun collidingDisplayNameRejected409() {
            setup(invite())
            assertFailsWith<ConflictException> { service.register("tok", "newbie", "pw123456", "me", ip) }
        }

        @Test
        fun concurrentLoserWhenMarkUsedAffectsZeroRows() {
            setup(invite())
            every { invites.markUsed(tokenHash, any(), any()) } returns 0
            assertFailsWith<ConflictException> { service.register("tok", "newbie", "pw123456", "新人", ip) }
        }
    }
}
