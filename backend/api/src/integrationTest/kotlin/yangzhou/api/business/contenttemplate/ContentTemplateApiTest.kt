package yangzhou.api.business.contenttemplate

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0392(YPJ-647):模板 CRUD 全链路黑盒(8082/Testcontainers)。 */
class ContentTemplateApiTest : AbstractApiTest() {
    @Autowired
    lateinit var encoder: PasswordEncoder

    private fun create(
        authed: RestTestClient,
        alias: String = "standup",
        name: String = "站会纪要",
        content: String = "## 站会\n- 昨天\n- 今天\n- 阻塞",
        extra: Map<String, Any?> = emptyMap(),
    ) = authed
        .post()
        .uri("/api/content-templates")
        .body(mapOf("alias" to alias, "name" to name, "content" to content) + extra)
        .exchange()

    // 第二名凭据成员经 jdbc 造行后走 /api/auth/login(黑盒例外,随 CommentApiTest 先例)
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
    ): RestTestClient {
        val token = login(username, password)["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    @Nested
    inner class create {
        @Test
        fun `should create with admin and echo objectId`() {
            val admin = bootstrapAndAuth()
            val body = json.readTree(create(admin).expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            assertTrue(body.has("templateId") && !body.has("id"), "只暴露公共 ID")
            assertEquals("standup", body["alias"].asText())
        }

        @Test
        fun `should reject member without admin role with 403`() {
            bootstrapAndAuth()
            insertMember("bee", "secret123")
            val bee = clientFor("bee", "secret123")
            create(bee).expectStatus().isForbidden()
        }

        @Test
        fun `should reject duplicate alias`() {
            val admin = bootstrapAndAuth()
            create(admin, alias = "standup").expectStatus().isCreated()
            val result = create(admin, alias = "standup").expectStatus().isBadRequest().expectBody(String::class.java).returnResult()
            assertTrue(json.readTree(result.responseBody!!)["fields"]["alias"].asText().contains("占用"))
        }

        @Test
        fun `should reject reserved alias`() {
            val admin = bootstrapAndAuth()
            val result = create(admin, alias = "todo").expectStatus().isBadRequest().expectBody(String::class.java).returnResult()
            assertTrue(json.readTree(result.responseBody!!)["fields"]["alias"].asText().contains("内置"))
        }

        @Test
        fun `should reject malformed alias shape`() {
            val admin = bootstrapAndAuth()
            create(admin, alias = "Bad Alias!").expectStatus().isBadRequest()
        }
    }

    @Nested
    inner class list {
        @Test
        fun `should hide disabled by default and expose to admin with enabledOnly false`() {
            val admin = bootstrapAndAuth()
            create(admin, alias = "on", extra = mapOf("enabled" to true)).expectStatus().isCreated()
            create(admin, alias = "off", extra = mapOf("enabled" to false)).expectStatus().isCreated()
            assertEquals(1, json.readTree(admin.get().uri("/api/content-templates").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!).size())
            assertEquals(2, json.readTree(admin.get().uri("/api/content-templates?enabledOnly=false").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!).size())
        }

        @Test
        fun `should let member read enabled list`() {
            val admin = bootstrapAndAuth()
            create(admin, alias = "on").expectStatus().isCreated()
            insertMember("bee", "secret123")
            val bee = clientFor("bee", "secret123")
            assertEquals(1, json.readTree(bee.get().uri("/api/content-templates").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!).size())
        }
    }

    @Nested
    inner class update {
        @Test
        fun `should update fields and exclude self from alias uniqueness`() {
            val admin = bootstrapAndAuth()
            val body = json.readTree(create(admin, alias = "old").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val id = body["templateId"].asText()
            val updated =
                json.readTree(
                    admin.put().uri("/api/content-templates/$id")
                        .body(mapOf("alias" to "old", "name" to "改名", "content" to "# 新内容", "sortOrder" to 5))
                        .exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
                )
            assertEquals("old", updated["alias"].asText())
            assertEquals(5, updated["sortOrder"].asInt())
        }

        @Test
        fun `should reject alias taken by other template`() {
            val admin = bootstrapAndAuth()
            create(admin, alias = "one").expectStatus().isCreated()
            val other = json.readTree(create(admin, alias = "two").expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            admin.put().uri("/api/content-templates/${other["templateId"].asText()}")
                .body(mapOf("alias" to "one", "name" to "x", "content" to "y"))
                .exchange().expectStatus().isBadRequest()
        }
    }

    @Nested
    inner class remove {
        @Test
        fun `should delete then 404 on repeat`() {
            val admin = bootstrapAndAuth()
            val body = json.readTree(create(admin).expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!)
            val id = body["templateId"].asText()
            admin.delete().uri("/api/content-templates/$id").exchange().expectStatus().isNoContent()
            admin.delete().uri("/api/content-templates/$id").exchange().expectStatus().isNotFound()
        }
    }
}
