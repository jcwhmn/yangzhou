package yangzhou.api.config

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.springframework.security.core.context.SecurityContextHolder
import yangzhou.api.business.member.MemberService
import yangzhou.persistence.Member
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-336:AuditingConfig 单测(audit 四元组接管)。此前零单测。 */
class AuditingConfigUnitTest {
    private val config = AuditingConfig()

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `有登录成员——auditor 为成员 objectId`() {
        val me = Member(id = 5L, objectId = UUID(0, 5), workspaceObjectId = UUID(0, 9), username = "me", passwordHash = "h", displayName = "me")
        val members = mockk<MemberService> { every { current() } returns me }

        assertEquals(me.objectId, config.auditorProvider(members).currentAuditor.orElse(null))
    }

    @Test
    fun `无登录上下文——auditor 为空(系统任务列存 NULL)`() {
        val members = mockk<MemberService> { every { current() } throws IllegalStateException("未认证") }

        assertTrue(config.auditorProvider(members).currentAuditor.isEmpty)
    }

    @Test
    fun `时间经注入的 Clock——可钉死`() {
        val fixed = Instant.parse("2026-12-02T08:00:00Z")
        val provider = config.auditingDateTimeProvider(Clock.fixed(fixed, ZoneOffset.UTC))

        val now = java.time.OffsetDateTime.from(provider.now.orElseThrow())
        assertEquals(fixed, now.toInstant())
    }
}
