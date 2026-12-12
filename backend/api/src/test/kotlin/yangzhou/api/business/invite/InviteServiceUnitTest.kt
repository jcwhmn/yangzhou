package yangzhou.api.business.invite

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Nested
import yangzhou.api.business.auth.RateLimiter
import yangzhou.api.error.ConflictException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Invite
import yangzhou.persistence.Project
import yangzhou.persistence.repository.InviteRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-292(spec 0248):InviteService 业务分支单测(集成走 InviteApiTest 全链)。 */
class InviteServiceUnitTest {
    private val invites = mockk<InviteRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val guard = mockk<ProjectGuard>(relaxed = true)
    private val rateLimiter = mockk<RateLimiter>(relaxed = true)
    private val fixed = Instant.parse("2026-12-06T00:00:00Z")
    private val service =
        InviteService(invites, projects, guard, rateLimiter, Clock.fixed(fixed, ZoneOffset.UTC))

    private val project = Project(id = 1L, objectId = UUID(0, 2), key = "INV", name = "邀请", workspaceObjectId = UUID(0, 9))

    init {
        every { projects.findByKey("INV") } returns project
        every { projects.findByKey("404") } returns null
        every { invites.save(any()) } answers { firstArg<Invite>().copy(id = 1L) }
    }

    private fun asLead(principal: String = UUID(0, 1).toString()) {
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication =
            org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal, null)
    }

    @Nested
    inner class create {
        @Test
        fun `should persist hash only and return one-time url`() {
            asLead()
            val result = service.create("INV", "http://localhost:3000")
            verify {
                invites.save(
                    withArg {
                        assertEquals(64, it.tokenHash.length)
                        assertTrue(it.tokenHash.none { c -> c == '-' || c == '_' }, "hex 不含 base64url 字符")
                        assertEquals(project.objectId, it.projectObjectId)
                        assertEquals(fixed.plusSeconds(48 * 3600), it.expiresAt)
                    },
                )
            }
            assertTrue(result.url.startsWith("http://localhost:3000/register#token="))
            // YPJ-467:每个 lead 的邀请创建独立计数
            verify {
                rateLimiter.check("invite|${UUID(0, 1)}", RateLimiter.INVITE_CREATE)
                rateLimiter.record("invite|${UUID(0, 1)}")
            }
        }

        @Test
        fun `should reject with 429 when lead hits quota`() {
            // YPJ-467:20 次/小时用尽后,在落库/生成 token 之前就拒
            asLead()
            every { rateLimiter.check("invite|${UUID(0, 1)}", RateLimiter.INVITE_CREATE) } throws
                yangzhou.api.error.TooManyRequestsException(RateLimiter.MESSAGE)
            assertFailsWith<yangzhou.api.error.TooManyRequestsException> { service.create("INV", "http://x") }
            verify(exactly = 0) { invites.save(any()) }
        }

        @Test
        fun `should reject unknown project with 404`() {
            asLead()
            assertFailsWith<NotFoundException> { service.create("404", "http://x") }
        }

        @Test
        fun `should propagate guard denial`() {
            every { guard.requireEditor("INV") } throws ForbiddenException("无权")
            asLead()
            assertFailsWith<ForbiddenException> { service.create("INV", "http://x") }
        }
    }

    @Nested
    inner class list {
        @Test
        fun `should return unused invites of project`() {
            asLead()
            val invite = Invite(projectObjectId = project.objectId!!, tokenHash = "h".repeat(64), createdBy = UUID(0, 1), expiresAt = fixed)
            every { invites.findByProjectObjectIdAndUsedAtIsNull(project.objectId!!) } returns listOf(invite)
            val views = service.list("INV")
            assertEquals(1, views.size)
            assertEquals(invite.objectId.toString(), views[0].inviteId)
        }
    }

    @Nested
    inner class revoke {
        @Test
        fun `should physically delete unused invite`() {
            asLead()
            val invite = Invite(id = 5L, projectObjectId = project.objectId!!, tokenHash = "h".repeat(64), createdBy = UUID(0, 1), expiresAt = fixed)
            every { invites.findByObjectId(invite.objectId) } returns invite
            service.revoke("INV", invite.objectId.toString())
            verify { invites.deleteById(5L) }
        }

        @Test
        fun `should reject used invite with 409`() {
            asLead()
            val invite =
                Invite(id = 5L, projectObjectId = project.objectId!!, tokenHash = "h".repeat(64), createdBy = UUID(0, 1), expiresAt = fixed, usedAt = fixed, usedBy = UUID(0, 3))
            every { invites.findByObjectId(invite.objectId) } returns invite
            assertFailsWith<ConflictException> { service.revoke("INV", invite.objectId.toString()) }
        }

        @Test
        fun `should reject unknown invite with 404`() {
            asLead()
            assertFailsWith<NotFoundException> { service.revoke("INV", UUID(0, 7).toString()) }
        }
    }

    @Nested
    inner class sha256Hex {
        @Test
        fun `should hash deterministically to 64 hex chars`() {
            assertEquals(64, service.sha256Hex("abc").length)
            assertEquals(service.sha256Hex("abc"), service.sha256Hex("abc"))
            assertTrue(service.sha256Hex("abc").all { it in "0123456789abcdef" })
        }
    }
}
