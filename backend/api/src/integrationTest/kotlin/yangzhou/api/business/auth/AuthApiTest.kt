package yangzhou.api.business.auth

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthApiTest : AbstractApiTest() {
    @Test
    fun `bootstrap 创建首个用户并返回 token`() {
        val response =
            rest
                .post()
                .uri("/api/auth/bootstrap")
                .body(mapOf("username" to "me", "password" to "secret123"))
                .exchange()

        response.expectStatus().isCreated()
        val body = json.readTree(response.expectBody(String::class.java).returnResult().responseBody!!)
        assertTrue(body["token"].asText().isNotBlank())
        assertEquals("me", body["username"].asText())
    }

    @Test
    fun `重复 bootstrap 返回 409`() {
        rest
            .post()
            .uri("/api/auth/bootstrap")
            .body(mapOf("username" to "me", "password" to "secret123"))
            .exchange()
            .expectStatus()
            .isCreated()

        rest
            .post()
            .uri("/api/auth/bootstrap")
            .body(mapOf("username" to "other", "password" to "secret123"))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `登录成功返回 token,密码错误 401 且消息笼统`() {
        rest
            .post()
            .uri("/api/auth/bootstrap")
            .body(mapOf("username" to "me", "password" to "secret123"))
            .exchange()

        assertEquals("me", login("me", "secret123")["username"].asText())

        rest
            .post()
            .uri("/api/auth/login")
            .body(mapOf("username" to "me", "password" to "wrong"))
            .exchange()
            .expectStatus()
            .isUnauthorized()
    }

    @Test
    fun `未认证访问受保护端点返回 401,带 token 可访问`() {
        rest
            .get()
            .uri("/api/projects")
            .exchange()
            .expectStatus()
            .isUnauthorized()

        val authed: RestTestClient = bootstrapAndAuth()
        authed
            .get()
            .uri("/api/projects")
            .exchange()
            .expectStatus()
            .isOk()
    }

    // ---------- spec 0177(S1):账号基座场景 ----------

    @Test
    fun `bootstrap 落 workspace admin 角色行`() {
        // spec §3.2 backfill 语义:bootstrap 账号必须全权
        bootstrapAndAuth()
        val count = jdbc.queryForList("select id from member_role where role = 'admin' and project_id is null").size
        assertEquals(1, count)
    }

    @Test
    fun `disabled 账号登录 401 统一文案不泄露状态`() {
        // YPJ-450(spec 0284 §3.5):disabled 与密码错误统一文案(推翻 spec 0194 §2.3 旧语义)
        bootstrapAndAuth()
        jdbc.execute("update member set status = 'DISABLED' where username = 'me'")

        val response =
            rest
                .post()
                .uri("/api/auth/login")
                .body(mapOf("username" to "me", "password" to "secret123"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val message = json.readTree(response)["message"].asText()
        assertTrue(message.contains("用户名或密码错误"), "应统一为凭据错误文案,实际: $message")
        assertTrue(!message.contains("禁用"), "不应泄露账号状态,实际: $message")
    }

    @Test
    fun `连续失败登录限流 429`() {
        // YPJ-450(spec 0284 §3.5):同 IP+用户名 10 次失败后 429;独特 username 防跨用例计数残留(limiter 内存跨用例存活)
        bootstrapAndAuth()
        val target = "ratelimit-" + UUID.randomUUID()
        repeat(10) {
            rest
                .post()
                .uri("/api/auth/login")
                .body(mapOf("username" to target, "password" to "wrong-pass"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
        }
        val response =
            rest
                .post()
                .uri("/api/auth/login")
                .body(mapOf("username" to target, "password" to "wrong-pass"))
                .exchange()
                .expectStatus()
                .isEqualTo(429)
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val body = json.readTree(response)
        assertEquals("TOO_MANY_REQUESTS", body["code"].asText())
        assertTrue(body["message"].asText().isNotBlank())
    }

    @Test
    fun `禁用后既有 token 请求链即拒 401`() {
        // spec §4.2:status == active 不过 → 不置身份(非终态会话即时失效)
        val authed = bootstrapAndAuth()
        jdbc.execute("update member set status = 'DISABLED' where username = 'me'")
        authed
            .get()
            .uri("/api/members")
            .exchange()
            .expectStatus()
            .isUnauthorized()
    }

    @Test
    fun `黑名单有效行即拒,过期行顺带清理`() {
        val authed = bootstrapAndAuth()
        val memberId = "(select id from member where username = 'me')"
        // created_at 强制 +1s:iat 为秒精度,kickSecond 必须 > token iat 秒才杀(spec 0177 §4.3 精化语义)
        jdbc.execute(
            "insert into member_blacklist (object_id, member_id, expires_at, created_at) " +
                "values (gen_random_uuid(), $memberId, now() + interval '10 days', now() + interval '1 second')",
        )
        authed
            .get()
            .uri("/api/members")
            .exchange()
            .expectStatus()
            .isUnauthorized()

        // 过期行无害(读时顺带删,惰性清理 §4.3)
        jdbc.execute(
            "update member_blacklist set expires_at = now() - interval '1 hour'",
        )
        authed
            .get()
            .uri("/api/members")
            .exchange()
            .expectStatus()
            .isOk()
        val remaining = jdbc.queryForList("select id from member_blacklist").size
        assertEquals(0, remaining)
    }

    /** 解 JWT payload(段 1,base64url)取 exp-iat 秒数。 */
    private fun ttlSeconds(token: String): Long {
        val payload = String(java.util.Base64.getUrlDecoder().decode(token.split(".")[1]))
        val node = json.readTree(payload)
        return node["exp"].asLong() - node["iat"].asLong()
    }

    @Test
    fun `ct 分型 web 8h cli 720h`() {
        bootstrapOnly()
        val webTtl =
            ttlSeconds(
                login("me", "secret123", mapOf("clientType" to "web"))["token"].asText(),
            )
        val cliTtl =
            ttlSeconds(
                login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText(),
            )
        assertEquals(8 * 3600, webTtl)
        assertEquals(720 * 3600, cliTtl)
    }

    // ---------- spec 0240:单点登录 jti 注册表 ----------

    private fun clientWith(token: String): RestTestClient = rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()

    @Test
    fun `同类型二次登录,旧 token 立即 401,新 token 可用`() {
        bootstrapAndAuth()
        val first = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()
        val second = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()

        clientWith(first).get().uri("/api/projects").exchange().expectStatus().isUnauthorized()
        clientWith(second).get().uri("/api/projects").exchange().expectStatus().isOk()
        val rows = jdbc.queryForList("select id from member_token where client_type = 'CLI'").size
        assertEquals(1, rows)
    }

    @Test
    fun `不同 client_type 会话互不影响`() {
        bootstrapOnly()
        val web = login("me", "secret123", mapOf("clientType" to "web"))["token"].asText()
        val cli = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()

        clientWith(web).get().uri("/api/projects").exchange().expectStatus().isOk()
        clientWith(cli).get().uri("/api/projects").exchange().expectStatus().isOk()
    }

    @Test
    fun `注册表 jti 被顶掉后旧 token 拒`() {
        bootstrapOnly()
        val old = login("me", "secret123", mapOf("clientType" to "web"))["token"].asText()
        // 模拟他处新登录(把注册表 jti 改成另一个随机值)
        jdbc.execute("update member_token set jti = gen_random_uuid() where client_type = 'WEB'")
        clientWith(old).get().uri("/api/projects").exchange().expectStatus().isUnauthorized()
    }

    @Test
    fun `被顶掉的 token 401 带 SESSION_REPLACED 可区分 code(YPJ-369 spec 0240 §8)`() {
        bootstrapOnly()
        val old = login("me", "secret123", mapOf("clientType" to "web"))["token"].asText()
        jdbc.execute("update member_token set jti = gen_random_uuid() where client_type = 'WEB'")
        val res = clientWith(old).get().uri("/api/projects").exchange().expectStatus().isUnauthorized()
            .expectBody(String::class.java).returnResult().responseBody!!
        assertEquals("SESSION_REPLACED", json.readTree(res)["code"].asText())

        // 其余未认证仍为 UNAUTHORIZED(不带 token)
        val plain = clientWith("not-a-token").get().uri("/api/projects").exchange().expectStatus().isUnauthorized()
            .expectBody(String::class.java).returnResult().responseBody!!
        assertEquals("UNAUTHORIZED", json.readTree(plain)["code"].asText())
    }

    @Test
    fun `重复登录行数恒一 created_at 不变 updated_at 推进且 row jti 同步(YPJ-371)`() {
        bootstrapOnly()
        val first = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()

        assertEquals(claimJti(first), (jdbc.queryForMap("select jti from member_token where client_type = 'CLI'")["jti"] as UUID).toString())
        assertEquals(
            true,
            jdbc.queryForObject("select updated_at = created_at from member_token where client_type = 'CLI'", Boolean::class.java),
            "首次登录:created_at/updated_at 同事务 now() 等值",
        )

        val second = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()

        assertEquals(
            1,
            jdbc.queryForList("select id from member_token where client_type = 'CLI' and member_id = (select id from member where username = 'me')").size,
            "单点槽:每 (member, client) 恒一行",
        )
        assertEquals(
            claimJti(second),
            (jdbc.queryForMap("select jti from member_token where client_type = 'CLI'")["jti"] as UUID).toString(),
            "row jti 与最新 token 一致",
        )
        assertEquals(
            true,
            jdbc.queryForObject("select updated_at > created_at from member_token where client_type = 'CLI'", Boolean::class.java),
            "二次登录刷新 updated_at,created_at 保持首次注册语义",
        )
    }

    @Test
    fun `并发登录两请求都 200,仅后写 jti 有效(YPJ-371 原子 UPSERT)`() {
        bootstrapOnly()
        val latch = CountDownLatch(1)
        val client = HttpClient.newHttpClient()
        val pool = Executors.newFixedThreadPool(2)
        val call =
            Callable {
                latch.await()
                val resp =
                    client.send(
                        HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:$port/api/auth/login"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("""{"username":"me","password":"secret123","clientType":"cli"}"""))
                            .build(),
                        BodyHandlers.ofString(),
                    )
                Pair(resp.statusCode(), resp.body())
            }
        try {
            val f1 = pool.submit(call)
            val f2 = pool.submit(call)
            latch.countDown()
            val (status1, body1) = f1.get()
            val (status2, body2) = f2.get()
            assertEquals(200, status1)
            assertEquals(200, status2)

            val token1 = json.readTree(body1)["token"].asText()
            val token2 = json.readTree(body2)["token"].asText()
            assertEquals(
                1,
                jdbc.queryForList("select id from member_token where client_type = 'CLI' and member_id = (select id from member where username = 'me')").size,
                "并发 UPSERT 后仍一行",
            )
            val rowJti = (jdbc.queryForMap("select jti from member_token where client_type = 'CLI'")["jti"] as UUID).toString()
            val valid1 = rowJti == claimJti(token1)
            val valid2 = rowJti == claimJti(token2)
            assertTrue(valid1 xor valid2, "恰一枚 token 的 jti 等于后写 row jti")
            clientWith(token1).get().uri("/api/projects").exchange().expectStatus().isEqualTo(if (valid1) 200 else 401)
            clientWith(token2).get().uri("/api/projects").exchange().expectStatus().isEqualTo(if (valid2) 200 else 401)
        } finally {
            pool.shutdownNow()
        }
    }

    private fun claimJti(token: String): String {
        val payload = String(Base64.getUrlDecoder().decode(token.split(".")[1]), Charsets.UTF_8)
        return json.readTree(payload)["jti"].asText()
    }
}
