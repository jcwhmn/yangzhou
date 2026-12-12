package yangzhou.api.business.invite

import jakarta.validation.Validation
import jakarta.validation.Validator
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-292(spec 0248)测试矩阵。第二名凭据成员经 jdbc 造行(黑盒例外,同 ProjectAuthzApiTest 先例);
 * 过期场景经 jdbc 把 expires_at 改过去(API 无法触达时钟)。
 */
class InviteApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    private fun insertMember(
        username: String,
        password: String,
    ): String {
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            objectId,
            workspaceId,
            username,
            encoder.encode(password),
            username,
        )
        return objectId.toString()
    }

    private fun clientFor(
        username: String,
        password: String,
    ): org.springframework.test.web.servlet.client.RestTestClient {
        val token = login(username, password)["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    private fun grantLead(
        admin: org.springframework.test.web.servlet.client.RestTestClient,
        projectKey: String,
        memberId: String,
    ) = admin
        .put()
        .uri("/api/projects/$projectKey/members/$memberId/role")
        .body(mapOf("role" to "lead"))
        .exchange()
        .expectStatus()
        .isOk()

    /** lead 发邀请并返回响应 JSON(含一次性 url)。 */
    private fun createInvite(authed: org.springframework.test.web.servlet.client.RestTestClient, projectKey: String) = authed
        .post()
        .uri("/api/projects/$projectKey/invites")
        .exchange()

    private fun register(token: String, body: Map<String, Any?>) = rest
        .post()
        .uri("/api/auth/register")
        .body(mapOf("token" to token) + body)
        .exchange()

    private fun regBody(
        username: String = "newbie",
        password: String = "secret123",
        displayName: String = "新人",
    ) = mapOf("username" to username, "password" to password, "displayName" to displayName)

    /** 注册成功走完 invite→token 提取;返回 (memberToken, inviteId)。 */
    private fun inviteAndRegister(
        admin: org.springframework.test.web.servlet.client.RestTestClient,
        projectKey: String,
        username: String = "newbie",
    ): Pair<String, String> {
        val invite = json.readTree(createInvite(admin, projectKey).expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
        val token = invite["url"].asText().substringAfter("token=")
        val result = register(token, regBody(username = username)).expectStatus().isOk().expectBody(String::class.java).returnResult()
        return Pair(json.readTree(result.responseBody!!)["token"].asText(), invite["inviteId"].asText())
    }

    @Nested
    inner class create {
        @Test
        fun `should return 201 with one-time url containing token`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val result = createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult()
            val body = json.readTree(result.responseBody!!)
            assertTrue(body["url"].asText().contains("/register#token="))
            assertTrue(body["url"].asText().substringAfter("token=").length >= 40, "token 应 ≥256bit base64url")
            assertTrue(body.has("expiresAt"))
        }

        @Test
        fun `should reject pool member without lead role with 403`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val memberId = insertMember("bee", "secret123")
            admin.post().uri("/api/projects/INV/members").body(mapOf("memberId" to memberId)).exchange().expectStatus().isCreated()
            val bee = clientFor("bee", "secret123")
            createInvite(bee, "INV").expectStatus().isEqualTo(HttpStatus.FORBIDDEN)
        }

        @Test
        fun `should reject anonymous with 401`() {
            bootstrapOnly()
            createProject(bootstrapAndAuth(), "INV")
            rest.post().uri("/api/projects/INV/invites").exchange().expectStatus().isUnauthorized()
        }

        @Test
        fun `should record created_by of inviting lead`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val beeId = insertMember("bee", "secret123")
            admin.post().uri("/api/projects/INV/members").body(mapOf("memberId" to beeId)).exchange().expectStatus().isCreated()
            grantLead(admin, "INV", beeId)
            val bee = clientFor("bee", "secret123")
            createInvite(bee, "INV").expectStatus().isCreated()
            val createdBy = jdbc.queryForObject("select created_by from invite limit 1", UUID::class.java)
            assertEquals(beeId, createdBy.toString())
        }

        @Test
        fun `should rate limit same lead above 20 invites per hour`() {
            // YPJ-467:按 lead 的 key 限速,第 21 次 429(计数不跨用例:基类 cleanDatabase 清限流)
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            repeat(20) { createInvite(admin, "INV").expectStatus().isCreated() }
            val body = json.readTree(
                createInvite(admin, "INV").expectStatus().isEqualTo(429).expectBody(String::class.java).returnResult().responseBody!!,
            )
            assertEquals("TOO_MANY_REQUESTS", body["code"].asText())
            // 被限的请求不落库
            assertEquals(20, jdbc.queryForObject("select count(*) from invite", Int::class.java))
        }
    }

    @Nested
    inner class register {
        @Test
        fun `should create member and pool row and return usable token`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val (token, _) = inviteAndRegister(admin, "INV")
            val me = json.readTree(
                rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
                    .get().uri("/api/members/me").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )
            assertEquals("newbie", me["username"].asText())
            val pool = json.readTree(
                admin.get().uri("/api/projects/INV/members").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )
            assertTrue(pool.toString().contains("新人"), "新人应入池")
        }

        @Test
        fun `should rate limit register failures from same ip`() {
            // YPJ-467:泄露的邀请 token 不能被拿来无限撞用户名——同 IP 10 次失败后 429
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            inviteAndRegister(admin, "INV", username = "newbie")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val token = invite["url"].asText().substringAfter("token=")
            repeat(10) { register(token, regBody(username = "newbie")).expectStatus().isEqualTo(HttpStatus.CONFLICT) }
            val body = json.readTree(
                register(token, regBody(username = "other")).expectStatus().isEqualTo(429)
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )
            assertEquals("TOO_MANY_REQUESTS", body["code"].asText())
            assertTrue(body["message"].asText().isNotBlank())
        }

        @Test
        fun `should reject used token with 409`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val token = invite["url"].asText().substringAfter("token=")
            register(token, regBody()).expectStatus().isOk()
            register(token, regBody(username = "second")).expectStatus().isEqualTo(HttpStatus.CONFLICT)
        }

        @Test
        fun `should reject expired invite with 410`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            jdbc.update("update invite set expires_at = now() - interval '1 minute'")
            register(invite["url"].asText().substringAfter("token="), regBody()).expectStatus().isEqualTo(HttpStatus.GONE)
        }

        @Test
        fun `should reject forged token with 404`() {
            bootstrapAndAuth()
            register("forged-token-value", regBody()).expectStatus().isNotFound()
        }

        @Test
        fun `should reject revoked invite with 404`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            admin.delete().uri("/api/projects/INV/invites/${invite["inviteId"].asText()}").exchange().expectStatus().isNoContent()
            register(invite["url"].asText().substringAfter("token="), regBody()).expectStatus().isNotFound()
        }

        @Test
        fun `should let only one concurrent registration win`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val token = invite["url"].asText().substringAfter("token=")
            // 两线程同 token 并发注册(原子置位实锤:恰一 200)
            val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val futures =
                    (0..1).map { i ->
                        executor.submit<String> {
                            register(token, regBody(username = "race$i"))
                                .expectBody(String::class.java)
                                .returnResult()
                                .status!!.value().toString()
                        }
                    }
                val statuses = futures.map { it.get() }
                assertEquals(listOf("200", "409").sorted(), statuses.sorted(), "恰一成功")
            } finally {
                executor.shutdownNow()
            }
            assertEquals(1, jdbc.queryForObject("select count(*) from member where username like 'race%'", Int::class.java))
        }

        @Test
        fun `should reject colliding username and display name with 409`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            inviteAndRegister(admin, "INV", username = "newbie") // 先注册一个真人
            val invite2 = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            register(invite2["url"].asText().substringAfter("token="), regBody(username = "newbie", displayName = "别人")).expectStatus().isEqualTo(HttpStatus.CONFLICT) // 撞真人 username
            // 撞虚拟成员 displayName
            val invite3 = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            admin.post().uri("/api/members").body(mapOf("displayName" to "幽灵")).exchange().expectStatus().isCreated()
            register(invite3["url"].asText().substringAfter("token="), regBody(username = "newer", displayName = "幽灵")).expectStatus().isEqualTo(HttpStatus.CONFLICT)
        }

        @Test
        fun `should reject invalid request body fields`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val token = invite["url"].asText().substringAfter("token=")
            register(token, regBody(username = "x")).expectStatus().isBadRequest() // username 过短
            register(token, regBody(password = "short")).expectStatus().isBadRequest() // password <8
        }

        @Test
        fun `should store only hash of token in database`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val rawToken = invite["url"].asText().substringAfter("token=")
            val hashes = jdbc.queryForList("select token_hash from invite", String::class.java)
            assertEquals(1, hashes.size)
            assertEquals(64, hashes[0].length)
            assertTrue(!hashes[0].contains(rawToken), "库内不得出现 token 原文")
            // 反向:原文 hash 后应与库内一致
            val expected = java.security.MessageDigest.getInstance("SHA-256").digest(rawToken.toByteArray()).joinToString("") { "%02x".format(it) }
            assertEquals(expected, hashes[0])
        }
    }

    @Nested
    inner class revoke {
        @Test
        fun `should let lead revoke unused invite and list only unused`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val i1 = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val i2 = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            admin.delete().uri("/api/projects/INV/invites/${i1["inviteId"].asText()}").exchange().expectStatus().isNoContent()
            val list = json.readTree(
                admin.get().uri("/api/projects/INV/invites").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )
            assertEquals(1, list.size(), "撤销后列表只剩未用")
            assertEquals(i2["inviteId"].asText(), list[0]["inviteId"].asText())
            assertTrue(!list.toString().contains("url"), "列表不得含 token 原文")
        }

        @Test
        fun `should reject pool member revoking with 403`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val invite = json.readTree(createInvite(admin, "INV").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val beeId = insertMember("bee", "secret123")
            admin.post().uri("/api/projects/INV/members").body(mapOf("memberId" to beeId)).exchange().expectStatus().isCreated()
            clientFor("bee", "secret123")
                .delete().uri("/api/projects/INV/invites/${invite["inviteId"].asText()}").exchange()
                .expectStatus().isEqualTo(HttpStatus.FORBIDDEN)
        }

        @Test
        fun `should reject revoking used invite with 409`() {
            val admin = bootstrapAndAuth()
            createProject(admin, "INV")
            val (_, inviteId) = inviteAndRegister(admin, "INV")
            admin.delete().uri("/api/projects/INV/invites/$inviteId").exchange().expectStatus().isEqualTo(HttpStatus.CONFLICT)
        }
    }

    @Nested
    inner class validation {
        @Test
        fun `register request bean validation should match contract`() {
            val violations = { r: RegisterRequest -> validator.validate(r).map { it.propertyPath.toString() } }
            assertEquals(emptyList(), violations(RegisterRequest("tok", "abc", "longenough8", "名")))
            assertTrue(violations(RegisterRequest("tok", "ab", "longenough8", "名")).contains("username"))
            assertTrue(violations(RegisterRequest("tok", "abc", "short", "名")).contains("password"))
            assertTrue(violations(RegisterRequest("", "abc", "longenough8", "名")).contains("token"))
            assertTrue(violations(RegisterRequest("tok", "abc", "longenough8", " ")).contains("displayName"))
        }
    }
}
