package yangzhou.api.business.member

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** spec 0177(S1)YPJ-288:requireAdmin 收权 + 自助改密(踢会话)。 */
class MemberAuthFoundationApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    /** 直插第二个登录账号(S1 尚无建号端点,S2 才有);走 login 端点拿 token 保持黑盒。 */
    private fun seedLoginMember(
        username: String,
        password: String,
    ): RestTestClient {
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name) " +
                "values (cast(? as uuid), (select object_id from workspace limit 1), ?, ?, ?)",
            java.util.UUID.randomUUID().toString(),
            username,
            encoder.encode(password),
            username,
        )
        val token = login(username, password)["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    @Test
    fun `非 admin 建虚拟成员被拒 403,admin 放行`() {
        val admin = bootstrapAndAuth() // 先 bootstrap(workspace/member 基础数据)
        val dev2 = seedLoginMember("dev2", "secret123")
        dev2
            .post()
            .uri("/api/members")
            .body(mapOf("displayName" to "小李"))
            .exchange()
            .expectStatus()
            .isForbidden()

        admin
            .post()
            .uri("/api/members")
            .body(mapOf("displayName" to "小李"))
            .exchange()
            .expectStatus()
            .isCreated()
    }

    @Test
    fun `非 admin 删号被拒 403`() {
        val admin = bootstrapAndAuth()
        val virtualId =
            json
                .readTree(
                    admin
                        .post()
                        .uri("/api/members")
                        .body(mapOf("displayName" to "小李"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["memberId"]
                .asText()

        val dev2 = seedLoginMember("dev2", "secret123")
        dev2
            .delete()
            .uri("/api/members/$virtualId")
            .exchange()
            .expectStatus()
            .isForbidden()
    }

    @Test
    fun `自助改密成功踢所有会话,旧密码不能再用`() {
        val authed = bootstrapAndAuth()
        // spec 0240:同类型单点登录——oldToken 用 cli 槽,避免二次 web 登录踢掉 authed
        val oldToken = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()

        authed
            .put()
            .uri("/api/members/me/password")
            .body(mapOf("oldPassword" to "secret123", "newPassword" to "newpass456"))
            .exchange()
            .expectStatus()
            .isNoContent()

        // 黑名单 upsert(R7「踢」):旧 token 即刻失效——方案 A fail-closed 下恒确定性(踢发生在签发后,
        // iat ≤ 踢出秒恒成立,spec 0244;旧「同秒视为新」语义已废,前置越秒 sleep 已删)
        rest
            .get()
            .uri("/api/members")
            .header("Authorization", "Bearer $oldToken")
            .exchange()
            .expectStatus()
            .isUnauthorized()

        // 方案 A 同秒误拒:踢出同秒重登的新 token 同拒(宁误拒不放行,spec 0244;同秒边界由
        // JwtAuthFilterUnitTest 钉住)。此处越秒后重登,验证恢复路径(否则自助改密=自锁到行过期)
        Thread.sleep(1100)
        val freshToken = login("me", "newpass456")["token"].asText()
        rest
            .get()
            .uri("/api/members")
            .header("Authorization", "Bearer " + freshToken)
            .exchange()
            .expectStatus()
            .isOk()

        // 新密码可登(走 CLI 槽:freshToken 占 WEB 槽,spec 0240/YPJ-373),旧密码不可登
        assertEquals("me", login("me", "newpass456", mapOf("clientType" to "cli"))["username"].asText())
        rest
            .post()
            .uri("/api/auth/login")
            .body(mapOf("username" to "me", "password" to "secret123"))
            .exchange()
            .expectStatus()
            .isUnauthorized()
    }

    @Test
    fun `自助改密 old 错返回 401,new 短于 8 位返回 400`() {
        val authed = bootstrapAndAuth()

        authed
            .put()
            .uri("/api/members/me/password")
            .body(mapOf("oldPassword" to "wrong-old", "newPassword" to "newpass456"))
            .exchange()
            .expectStatus()
            .isUnauthorized()

        authed
            .put()
            .uri("/api/members/me/password")
            .body(mapOf("oldPassword" to "secret123", "newPassword" to "short"))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 密码未被改动(走 CLI 槽:authed 占 WEB 槽,spec 0240/YPJ-373)
        assertNotEquals(null, login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText())
    }

    @Test
    fun `改密旧密码连错 10 次后 429(通用文案)`() {
        // YPJ-467:已登录会话不能无限猜旧密码;计数在 BCrypt 之前拒
        val authed = bootstrapAndAuth()
        repeat(10) {
            authed
                .put()
                .uri("/api/members/me/password")
                .body(mapOf("oldPassword" to "wrong-old", "newPassword" to "newpass456"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
        }
        val body =
            json.readTree(
                authed
                    .put()
                    .uri("/api/members/me/password")
                    .body(mapOf("oldPassword" to "secret123", "newPassword" to "newpass456"))
                    .exchange()
                    .expectStatus()
                    .isEqualTo(429)
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("TOO_MANY_REQUESTS", body["code"].asText())
        assertNotEquals(null, login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText(), "限流不应改动密码")
    }

    @Test
    fun `改密旧密码错 9 次后正确旧密码仍可用`() {
        // YPJ-467 验收:超限前正确旧密码照旧改,计数成功后清零
        val authed = bootstrapAndAuth()
        repeat(9) {
            authed
                .put()
                .uri("/api/members/me/password")
                .body(mapOf("oldPassword" to "wrong-old", "newPassword" to "newpass456"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
        }
        authed
            .put()
            .uri("/api/members/me/password")
            .body(mapOf("oldPassword" to "secret123", "newPassword" to "newpass456"))
            .exchange()
            .expectStatus()
            .isNoContent()
    }
}
