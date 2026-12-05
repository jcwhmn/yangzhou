package yangzhou.api.security

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import yangzhou.persistence.Member
import yangzhou.persistence.MemberBlacklist
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.MemberToken
import yangzhou.persistence.repository.MemberBlacklistRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberTokenRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-336:JwtAuthFilter 单测。此前零单测(只在集成里跑过一次请求链),26 个分支无人守。 */
class JwtAuthFilterUnitTest {
    private val jwt = mockk<JwtService>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val blacklists = mockk<MemberBlacklistRepository>(relaxed = true)
    private val now = Instant.parse("2026-12-02T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val memberTokens = mockk<MemberTokenRepository>(relaxed = true)
    private val filter = JwtAuthFilter(jwt, members, blacklists, memberTokens, clock)

    private val meObjectId = UUID(0, 5)
    private val me =
        Member(
            id = 5L,
            objectId = meObjectId,
            workspaceObjectId = UUID(0, 9),
            username = "me",
            passwordHash = "h",
            displayName = "me",
            status = MemberStatus.ACTIVE,
        )
    private val issuedAt = now.minusSeconds(3600)

    @BeforeEach
    fun setup() {
        clearMocks(jwt, members, blacklists, memberTokens)
        SecurityContextHolder.clearContext()
        every { members.findByObjectId(meObjectId) } returns me
        every { memberTokens.findByMemberIdAndClientType(5L, any()) } returns null
        every { jwt.verify("good") } returns VerifiedToken(subject = meObjectId.toString(), issuedAt = issuedAt)
        every { blacklists.findByMemberId(5L) } returns null
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    private fun run(authorization: String? = null): MockHttpServletRequest {
        val request = MockHttpServletRequest("GET", "/api/projects")
        authorization?.let { request.addHeader("Authorization", it) }
        val response = MockHttpServletResponse()
        var chained = false
        filter.doFilter(request, response, jakarta.servlet.FilterChain { _, _ -> chained = true })
        assertTrue(chained, "链必须往下走(鉴权失败由 entry point 统一 401)")
        return request
    }

    private fun principal(): String? = SecurityContextHolder.getContext().authentication?.principal as? String

    @Nested
    inner class doFilterInternal {
        @Test
        fun `有效 token——置 principal 为 member objectId`() {
            run("Bearer good")
            assertEquals(meObjectId.toString(), principal())
        }

        @Test
        fun `无 Authorization 头——不置身份,链继续`() {
            run(null)
            assertNull(principal())
        }

        @Test
        fun `非 Bearer 前缀——忽略`() {
            run("Basic abc")
            assertNull(principal())
            verify(exactly = 0) { jwt.verify(any()) }
        }

        @Test
        fun `验签失败——不置身份`() {
            every { jwt.verify("bad") } returns null
            run("Bearer bad")
            assertNull(principal())
        }

        @Test
        fun `subject 不是 UUID——不置身份`() {
            every { jwt.verify("odd") } returns VerifiedToken(subject = "ghost", issuedAt = issuedAt)
            run("Bearer odd")
            assertNull(principal())
        }

        @Test
        fun `成员不存在——不置身份`() {
            every { members.findByObjectId(meObjectId) } returns null
            run("Bearer good")
            assertNull(principal())
        }

        @Test
        fun `成员已禁用——不置身份`() {
            every { members.findByObjectId(meObjectId) } returns me.copy(status = MemberStatus.DISABLED)
            run("Bearer good")
            assertNull(principal())
        }
    }

    @Nested
    inner class blacklisted {
        @Test
        fun `黑名单有效行且踢出晚于签发——拒`() {
            every { blacklists.findByMemberId(5L) } returns
                MemberBlacklist(
                    memberId = 5L,
                    expiresAt = now.plusSeconds(86400),
                    createdAt = issuedAt.plusSeconds(10),
                )
            run("Bearer good")
            assertNull(principal())
        }

        @Test
        fun `黑名单行已过期——放行并惰性删除`() {
            val expired = MemberBlacklist(memberId = 5L, expiresAt = now.minusSeconds(1), createdAt = issuedAt.plusSeconds(10))
            every { blacklists.findByMemberId(5L) } returns expired

            run("Bearer good")

            assertEquals(meObjectId.toString(), principal())
            verify { blacklists.delete(expired) }
        }

        @Test
        fun `同秒踢出——踢出秒等于签发秒,拒(方案 A fail-closed,YPJ-368)`() {
            every { blacklists.findByMemberId(5L) } returns
                MemberBlacklist(memberId = 5L, expiresAt = now.plusSeconds(86400), createdAt = issuedAt)
            run("Bearer good")
            assertNull(principal())
            verify(exactly = 0) { blacklists.delete(any()) }
        }
    }

    // ---------- spec 0240:单点登录 jti 注册表 ----------

    private val currentJti = UUID(9, 9)

    private fun token(jti: String?, clientType: String = "web"): VerifiedToken = VerifiedToken(subject = meObjectId.toString(), issuedAt = issuedAt, clientType = clientType, jti = jti)

    @Nested
    inner class singleSessionOk {
        @Test
        fun `jti 与注册行一致——放行`() {
            every { jwt.verify("good") } returns token(currentJti.toString())
            every { memberTokens.findByMemberIdAndClientType(5L, "WEB") } returns
                MemberToken(memberId = 5L, clientType = "WEB", jti = currentJti)

            run("Bearer good")

            assertEquals(meObjectId.toString(), principal())
        }

        @Test
        fun `jti 与注册行不一致——拒`() {
            every { jwt.verify("good") } returns token(UUID(7, 7).toString())
            every { memberTokens.findByMemberIdAndClientType(5L, "WEB") } returns
                MemberToken(memberId = 5L, clientType = "WEB", jti = currentJti)

            run("Bearer good")

            assertNull(principal())
        }

        @Test
        fun `single-session-enabled=false——jti 不匹配也放行(8082 测试实例)`() {
            val relaxed = JwtAuthFilter(jwt, members, blacklists, memberTokens, clock, singleSessionEnabled = false)
            every { jwt.verify("good") } returns token(UUID(7, 7).toString())
            every { memberTokens.findByMemberIdAndClientType(5L, "WEB") } returns
                MemberToken(memberId = 5L, clientType = "WEB", jti = currentJti)

            val request = MockHttpServletRequest("GET", "/api/projects")
            request.addHeader("Authorization", "Bearer good")
            var chained = false
            relaxed.doFilter(request, MockHttpServletResponse(), jakarta.servlet.FilterChain { _, _ -> chained = true })

            assertTrue(chained)
            assertEquals(meObjectId.toString(), SecurityContextHolder.getContext().authentication?.principal)
        }

        @Test
        fun `无 jti 的存量 token——放行至自然过期(fail-open,spec 0240 §4)`() {
            every { jwt.verify("good") } returns token(jti = null)

            run("Bearer good")

            assertEquals(meObjectId.toString(), principal())
        }

        @Test
        fun `无 clientType 的存量 token——放行(fail-open,spec 0240 §4 · YPJ-371)`() {
            every { jwt.verify("good") } returns
                VerifiedToken(subject = meObjectId.toString(), issuedAt = issuedAt, clientType = null, jti = currentJti.toString())

            run("Bearer good")

            assertEquals(meObjectId.toString(), principal())
        }

        @Test
        fun `无注册行——放行(fail-open,spec 0240 §4 · YPJ-371)`() {
            every { jwt.verify("good") } returns token(currentJti.toString())
            every { memberTokens.findByMemberIdAndClientType(5L, "WEB") } returns null

            run("Bearer good")

            assertEquals(meObjectId.toString(), principal())
        }
    }
}
