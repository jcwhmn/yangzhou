package yangzhou.api.business.item

import org.junit.jupiter.api.Nested
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-407(spec 0267):移出子条目——只清父指针、组籍/状态/排期不动、幂等、留痕。 */
class ItemParentDetachApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private fun detail(
        authed: RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun activity(
        authed: RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId/activity")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun insertMember(
        username: String,
        password: String,
    ) {
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            UUID.randomUUID(),
            workspaceId,
            username,
            encoder.encode(password),
            username,
        )
    }

    @Nested
    inner class detachParent {
        @Test
        fun `should clear parent only and keep group status schedule`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "DET")
            val sprintId =
                json
                    .readTree(
                        authed
                            .post()
                            .uri("/api/projects/DET/groups")
                            .body(mapOf("typeKey" to "sprint", "name" to "S1"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["groupId"].asText()
            val parent = createItem(authed, "DET", "父", estimate = true)["itemId"].asText()
            authed
                .put()
                .uri("/api/items/$parent/group-membership")
                .body(mapOf("groupId" to sprintId, "groupType" to "sprint"))
                .exchange()
                .expectStatus()
                .isOk()
            val child = createItem(authed, "DET", "子", parentItemId = parent)["itemId"].asText()
            val before = detail(authed, child)
            assertEquals(sprintId, before["sprintId"].asText(), "子应继承父组籍")

            authed
                .delete()
                .uri("/api/items/$child/parent")
                .exchange()
                .expectStatus()
                .isNoContent()

            val after = detail(authed, child)
            assertTrue(after["parentItemId"].isNull, "父指针应清空")
            assertEquals(sprintId, after["sprintId"].asText(), "组籍不应变")
            assertEquals(before["status"].asText(), after["status"].asText(), "状态不应变")
            assertEquals(before["startDate"], after["startDate"], "排期不应变")
            assertEquals(before["dueDate"], after["dueDate"], "排期不应变")
            assertEquals(before["estimateValue"], after["estimateValue"], "预估不应变")

            val rows = activity(authed, child).filter { it["kind"].asText() == "parent_promoted" }
            assertEquals(1, rows.size, "应有一行 parent_promoted")
            assertEquals(detail(authed, parent)["number"].asText(), rows[0]["oldValue"].asText())
            assertTrue(rows[0]["newValue"].isNull, "spec 0275:newValue 文案废除改 null")
            assertEquals("detach_manual", rows[0]["reason"].asText(), "spec 0275:原因结构化")
        }

        @Test
        fun `should be idempotent when item has no parent`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "DET2")
            val loose = createItem(authed, "DET2", "顶层票")["itemId"].asText()
            authed
                .delete()
                .uri("/api/items/$loose/parent")
                .exchange()
                .expectStatus()
                .isNoContent()
            assertTrue(detail(authed, loose)["parentItemId"].isNull)
            assertTrue(
                activity(authed, loose).none { it["kind"].asText() == "parent_promoted" },
                "幂等不应留痕",
            )
        }

        @Test
        fun `should reject outsider and unknown item`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "DET3")
            val parent = createItem(authed, "DET3", "父")["itemId"].asText()
            val child = createItem(authed, "DET3", "子", parentItemId = parent)["itemId"].asText()

            insertMember("det_out", "secret123")
            val outsider = rest.mutate().defaultHeaders { it.setBearerAuth(login("det_out", "secret123")["token"].asText()) }.build()
            outsider
                .delete()
                .uri("/api/items/$child/parent")
                .exchange()
                .expectStatus()
                .isForbidden()
            assertEquals(parent, detail(authed, child)["parentItemId"].asText(), "403 不应落库")

            authed
                .delete()
                .uri("/api/items/${UUID.randomUUID()}/parent")
                .exchange()
                .expectStatus()
                .isNotFound()
        }
    }
}
