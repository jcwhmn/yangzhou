package yangzhou.api.business.item

import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals

/** YPJ-320 集成(spec 0197):item 标签挂载链(关键路径 + 契约边界);业务分支单测见 ItemServiceUnitTest。 */
class ItemLabelApiTest : AbstractApiTest() {
    private fun createLabel(
        authed: RestTestClient,
        name: String,
    ) {
        authed
            .post()
            .uri("/api/attributes")
            .body(mapOf("name" to name, "kind" to "label"))
            .exchange()
            .expectStatus()
            .isCreated()
    }

    private fun replaceLabels(
        client: RestTestClient,
        itemId: UUID,
        labels: List<String>,
    ) = client
        .put()
        .uri("/api/items/$itemId/labels")
        .body(mapOf("labels" to labels))
        .exchange()

    private fun getBody(client: RestTestClient, uri: String) = json.readTree(
        client
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult().responseBody!!,
    )

    @Test
    fun `挂载链——替换去重名序,详情与列表回带,库内行数一致`() {
        val a = bootstrapAndAuth()
        createProject(a, "LBL")
        createLabel(a, "performance")
        createLabel(a, "test")
        val itemId = createItem(a, "LBL", "列表页首屏提速")["itemId"].let { UUID.fromString(it.asText()) }

        replaceLabels(a, itemId, listOf("test", "performance", "test"))
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult().responseBody!!

        assertEquals(listOf("performance", "test"), getBody(a, "/api/items/$itemId")["labels"].map { it.asText() })
        assertEquals(listOf("performance", "test"), getBody(a, "/api/projects/LBL/items")[0]["labels"].map { it.asText() })
        assertEquals(2, jdbc.queryForObject("select count(*) from item_label where item_object_id = ?", Int::class.java, itemId))
        assertEquals(
            1,
            jdbc.queryForObject("select count(*) from item_activity where item_object_id = ? and kind = 'label_changed'", Int::class.java, itemId),
        )

        // 清空 → 0 行
        replaceLabels(a, itemId, emptyList()).expectStatus().isOk()
        assertEquals(0, getBody(a, "/api/items/$itemId")["labels"].size())
    }

    @Test
    fun `契约边界——未知名 400、非 label 词表 400、label 不得挂需求 400、被引用词表删 409`() {
        val a = bootstrapAndAuth()
        createProject(a, "LBL2")
        createLabel(a, "performance")
        a.post().uri("/api/attributes").body(mapOf("name" to "Kotlin", "kind" to "skill")).exchange().expectStatus().isCreated()
        val itemId = createItem(a, "LBL2", "边界")["itemId"].let { UUID.fromString(it.asText()) }

        val unknown =
            replaceLabels(a, itemId, listOf("nope")).expectStatus().isBadRequest()
                .expectBody(String::class.java).returnResult().responseBody!!
        assert(unknown.contains("先建标签")) { unknown }

        val notLabel =
            replaceLabels(a, itemId, listOf("Kotlin")).expectStatus().isBadRequest()
                .expectBody(String::class.java).returnResult().responseBody!!
        assert(notLabel.contains("不是标签类词表")) { notLabel }

        val asRequirement =
            a.put().uri("/api/items/$itemId/requirements").body(mapOf("requirements" to listOf(mapOf("attribute" to "performance"))))
                .exchange().expectStatus().isBadRequest()
                .expectBody(String::class.java).returnResult().responseBody!!
        assert(asRequirement.contains("标签类词表请走")) { asRequirement }

        replaceLabels(a, itemId, listOf("performance")).expectStatus().isOk()
        val perfId = getBody(a, "/api/attributes").first { it["name"].asText() == "performance" }["attributeId"].asText()
        a.delete().uri("/api/attributes/$perfId").exchange().expectStatus().isEqualTo(409)
    }
}
