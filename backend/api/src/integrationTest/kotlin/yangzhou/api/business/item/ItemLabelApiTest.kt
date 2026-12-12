package yangzhou.api.business.item

import org.junit.jupiter.api.Nested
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
        assert(notLabel.contains("标签类")) { notLabel } // YPJ-451 文案通用化,兼容断言

        val asRequirement =
            a.put().uri("/api/items/$itemId/requirements").body(mapOf("requirements" to listOf(mapOf("attribute" to "performance"))))
                .exchange().expectStatus().isBadRequest()
                .expectBody(String::class.java).returnResult().responseBody!!
        assert(asRequirement.contains("标签类词表请走")) { asRequirement }

        replaceLabels(a, itemId, listOf("performance")).expectStatus().isOk()
        val perfId = getBody(a, "/api/attributes").first { it["name"].asText() == "performance" }["attributeId"].asText()
        a.delete().uri("/api/attributes/$perfId").exchange().expectStatus().isEqualTo(409)
    }

    @Nested
    inner class projectLabels {
        @Test
        fun `只含本项目在用标签,count 正确且在用降序名字升序,其它项目不计入`() {
            val a = bootstrapAndAuth()
            createProject(a, "LBL3")
            createProject(a, "LBL4")
            createLabel(a, "alpha")
            createLabel(a, "beta")
            createLabel(a, "gamma")
            val i1 = UUID.fromString(createItem(a, "LBL3", "甲")["itemId"].asText())
            val i2 = UUID.fromString(createItem(a, "LBL3", "乙")["itemId"].asText())
            replaceLabels(a, i1, listOf("beta", "alpha")).expectStatus().isOk()
            replaceLabels(a, i2, listOf("alpha")).expectStatus().isOk()
            val i4 = UUID.fromString(createItem(a, "LBL4", "别项目")["itemId"].asText())
            replaceLabels(a, i4, listOf("gamma")).expectStatus().isOk()

            val body = getBody(a, "/api/projects/LBL3/labels")
            assertEquals(
                listOf("alpha" to 2L, "beta" to 1L),
                body.map { it["name"].asText() to it["count"].asLong() },
            )
        }

        @Test
        fun `无在用标签的项目返回空数组`() {
            val a = bootstrapAndAuth()
            createProject(a, "LBL5")
            createLabel(a, "alpha")
            assertEquals(0, getBody(a, "/api/projects/LBL5/labels").size())
        }
    }

    @Nested
    inner class attributesListUsageCount {
        @Test
        fun `label 行带在用计数,未用为 0,非 label kind 为 null`() {
            val a = bootstrapAndAuth()
            createProject(a, "LBL6")
            createLabel(a, "used")
            createLabel(a, "unused")
            a.post().uri("/api/attributes").body(mapOf("name" to "Kotlin", "kind" to "skill")).exchange().expectStatus().isCreated()
            val itemId = UUID.fromString(createItem(a, "LBL6", "计数")["itemId"].asText())
            replaceLabels(a, itemId, listOf("used")).expectStatus().isOk()

            val rows = getBody(a, "/api/attributes").associateBy { it["name"].asText() }
            assertEquals(1, rows["used"]!!["usageCount"].asLong())
            assertEquals(0, rows["unused"]!!["usageCount"].asLong())
            assert(rows["Kotlin"]!!["usageCount"].isNull) { rows["Kotlin"]!!.toString() }
        }
    }
}
