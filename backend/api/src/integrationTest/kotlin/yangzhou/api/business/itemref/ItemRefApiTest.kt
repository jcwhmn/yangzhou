package yangzhou.api.business.itemref

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0395(YPJ-620)集成:批量解析命中可见项;不可见项目/已删静默不返回;未登录 401。 */
class ItemRefApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private fun insertMember(username: String): String {
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", java.util.UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            objectId,
            workspaceId,
            username,
            encoder.encode("secret123"),
            username,
        )
        return objectId.toString()
    }

    private fun clientFor(username: String): RestTestClient {
        val token = login(username, "secret123")["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    private fun resolve(
        client: RestTestClient,
        keys: List<String>,
    ) = client
        .post()
        .uri("/api/item-refs/resolve")
        .body(mapOf("keys" to keys))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }

    @Test
    fun `命中可见项返回 key 标题状态,非法键与不存在键不出现`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "IR1")
        createItem(authed, "IR1", "被引用条目")

        val out = resolve(authed, listOf("IR1-1", "IR1-999", "bad-key", "IR1-1"))

        assertEquals(1, out.size())
        assertEquals("IR1-1", out[0]["key"].asText())
        assertEquals("被引用条目", out[0]["title"].asText())
        assertEquals("To Do", out[0]["status"].asText())
    }

    @Test
    fun `已删条目不返回`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "IR2")
        val item = createItem(authed, "IR2", "将被删")
        authed.delete().uri("/api/items/${item["itemId"].asText()}").exchange().expectStatus().isNoContent()

        assertTrue(resolve(authed, listOf("IR2-1")).isEmpty)
    }

    @Test
    fun `非成员看不到他项目的条目(可见性下推)`() {
        val admin = bootstrapAndAuth()
        createProject(admin, "IR3")
        createItem(admin, "IR3", "内部条目")
        insertMember("ircat")
        val outsider = clientFor("ircat")

        assertTrue(resolve(outsider, listOf("IR3-1")).isEmpty)
    }

    @Test
    fun `未登录 401`() {
        rest
            .post()
            .uri("/api/item-refs/resolve")
            .body(mapOf("keys" to listOf("IR3-1")))
            .exchange()
            .expectStatus()
            .isUnauthorized
    }
}
