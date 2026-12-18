package yangzhou.api.business.project

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-580 S2(spec 0344):`GET /api/projects/{key}/meta` 把详情页首屏的项目级 7 项合并成一次 GET。
 * 断言方式 = 与各自既有端点的响应逐段比对(纯聚合,不得裁剪/重排/改形状)。
 */
class ProjectMetaApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private fun getJson(
        authed: RestTestClient,
        uri: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun post(
        authed: RestTestClient,
        uri: String,
        body: Map<String, Any?>,
    ) {
        val r =
            authed
                .post()
                .uri(uri)
                .body(body)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
    }

    @Test
    fun `空项目的七段形状正确`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "MET")

        val meta = getJson(authed, "/api/projects/MET/meta")

        assertEquals("MET", meta["project"]["key"].asText())
        assertEquals(5, meta["project"]["statuses"].size())
        assertTrue(meta["attributes"].isArray)
        assertTrue(meta["milestones"].isArray)
        assertTrue(meta["itemTypes"].isArray)
        assertTrue(meta["labels"].isArray)
        assertEquals(0, meta["sprints"].size(), "新项目不种子 sprint")
        // 建项目即入池:成员池至少含创建者
        assertEquals(1, meta["members"].size())
    }

    @Test
    fun `有数据时七段与各自端点一致`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "MET")
        post(authed, "/api/attributes", mapOf("name" to "Kotlin", "kind" to "skill", "leveled" to true))
        post(authed, "/api/projects/MET/item-types", mapOf("typeKey" to "spike", "name" to "Spike"))
        post(authed, "/api/projects/MET/milestones", mapOf("name" to "M1"))
        post(authed, "/api/projects/MET/groups", mapOf("typeKey" to "sprint", "name" to "V40"))

        val meta = getJson(authed, "/api/projects/MET/meta")

        assertEquals(getJson(authed, "/api/projects/MET"), meta["project"])
        assertEquals(getJson(authed, "/api/attributes"), meta["attributes"])
        assertEquals(getJson(authed, "/api/projects/MET/groups?level=1"), meta["sprints"])
        assertEquals(getJson(authed, "/api/projects/MET/milestones"), meta["milestones"])
        assertEquals(getJson(authed, "/api/projects/MET/item-types"), meta["itemTypes"])
        assertEquals(getJson(authed, "/api/projects/MET/members"), meta["members"])
        assertEquals(getJson(authed, "/api/projects/MET/labels"), meta["labels"])
        assertEquals(1, meta["sprints"].size())
    }

    @Test
    fun `池外成员读 403`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "MET")
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", java.util.UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            objectId,
            workspaceId,
            "outsider",
            encoder.encode("pw-other"),
            "outsider",
        )
        val other = rest.mutate().defaultHeaders { it.setBearerAuth(login("outsider", "pw-other")["token"].asText()) }.build()

        other
            .get()
            .uri("/api/projects/MET/meta")
            .exchange()
            .expectStatus()
            .isForbidden()
    }
}
