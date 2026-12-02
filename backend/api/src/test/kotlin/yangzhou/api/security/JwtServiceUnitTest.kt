package yangzhou.api.security

import io.jsonwebtoken.Jwts
import org.springframework.mock.env.MockEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JwtServiceUnitTest {
    private fun env(vararg profiles: String): MockEnvironment = MockEnvironment().apply {
        setActiveProfiles(*profiles)
    }

    private fun service(
        webHours: Long = 8,
        cliHours: Long = 720,
    ): JwtService = JwtService(JwtService.DEFAULT_DEV_SECRET, webHours, cliHours, env("test"))

    @Test
    fun `默认密钥且非 test profile,启动即拒`() {
        val e =
            assertFailsWith<IllegalStateException> {
                JwtService(JwtService.DEFAULT_DEV_SECRET, 24, 720, env())
            }
        assertEquals(true, e.message!!.contains("YANGZHOU_JWT_SECRET"))
    }

    @Test
    fun `默认密钥但 test profile,放行`() {
        service()
    }

    @Test
    fun `自定义密钥,放行`() {
        JwtService("a".repeat(48), 24, 720, env())
    }

    // ---------- spec 0177(S1)§4.1:ct 分型与 TTL 分键 ----------

    private val key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(JwtService.DEFAULT_DEV_SECRET.toByteArray())

    private fun claims(token: String) = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).payload

    @Test
    fun `web token TTL 8h,ct=web`() {
        val token = service(webHours = 8).generate("sub-1", ClientType.WEB)
        val payload = claims(token)
        assertEquals("web", payload["ct"])
        assertEquals(8 * 3600, (payload.expiration.time - payload.issuedAt.time) / 1000)
    }

    @Test
    fun `cli token TTL 720h,ct=cli`() {
        val token = service(cliHours = 720).generate("sub-2", ClientType.CLI)
        val payload = claims(token)
        assertEquals("cli", payload["ct"])
        assertEquals(720 * 3600, (payload.expiration.time - payload.issuedAt.time) / 1000)
    }

    @Test
    fun `ClientType from——只有 cli 认 CLI,其余含 null 与非法值按 WEB`() {
        assertEquals(ClientType.CLI, ClientType.from("cli"))
        assertEquals(ClientType.WEB, ClientType.from("web"))
        assertEquals(ClientType.WEB, ClientType.from(null))
        assertEquals(ClientType.WEB, ClientType.from("CLI")) // 大小写不认
        assertEquals(ClientType.WEB, ClientType.from("ghost"))
    }

    @Test
    fun `dev profile 同样豁免默认密钥`() {
        // 不抛即通过(dev profile 与 test 同豁免)
        JwtService(JwtService.DEFAULT_DEV_SECRET, 8, 720, env("dev"))
    }

    @Test
    fun `verify 返回 subject+iat,无效 token 返回 null`() {
        val s = service()
        val v = s.verify(s.generate("sub-3", ClientType.WEB))
        assertEquals("sub-3", v?.subject)
        kotlin.test.assertNotNull(v?.issuedAt)
        kotlin.test.assertNull(s.verify("not-a-token"))
    }
}
