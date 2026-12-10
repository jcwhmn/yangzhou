package yangzhou.api.business.relation

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** spec 0278(YPJ-389):关联黑盒(建/双向/幂等/自关联/跨项目/拒软删/软删过滤/删边)。 */
class RelationApiTest : AbstractApiTest() {
    private fun relations(
        authed: RestTestClient,
        itemId: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId/relations")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun addRelation(
        authed: RestTestClient,
        itemId: String,
        relatedItemId: String,
    ) = authed
        .post()
        .uri("/api/items/$itemId/relations")
        .body(mapOf("relatedItemId" to relatedItemId))
        .exchange()

    @Test
    fun `建边双向可见幂等可删`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x")["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y")["itemId"].asText()

        addRelation(authed, i1, i2).expectStatus().isCreated()

        // 双向
        assertEquals(1, relations(authed, i1)["relations"].size())
        assertEquals(1, relations(authed, i2)["relations"].size())
        assertEquals("CHE-2", relations(authed, i1)["relations"][0]["number"].asText())

        // 幂等:同对重复建返回 201 但不增行
        addRelation(authed, i1, i2).expectStatus().isCreated()
        assertEquals(1, relations(authed, i1)["relations"].size())

        // 删边:取行 object_id
        val rowId = relations(authed, i1)["relations"][0]["relationItemId"].asText()
        authed.delete().uri("/api/relations/$rowId").exchange().expectStatus().isNoContent()
        assertEquals(0, relations(authed, i1)["relations"].size())
        assertEquals(0, relations(authed, i2)["relations"].size())
    }

    @Test
    fun `自关联与跨项目被拒`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        createProject(authed, "YZ")
        val i1 = createItem(authed, "CHE", "x")["itemId"].asText()
        val other = createItem(authed, "YZ", "z")["itemId"].asText()

        addRelation(authed, i1, i1).expectStatus().isBadRequest()

        addRelation(authed, i1, other).expectStatus().isBadRequest()
    }

    @Test
    fun `软删对端建边被拒且列表过滤恢复后重现`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x")["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y")["itemId"].asText()

        addRelation(authed, i1, i2).expectStatus().isCreated()

        // 软删对端 → 列表过滤;再建新边被拒
        authed.delete().uri("/api/items/$i2").exchange().expectStatus().is2xxSuccessful()
        assertEquals(0, relations(authed, i1)["relations"].size())
        val i3 = createItem(authed, "CHE", "z")["itemId"].asText()
        addRelation(authed, i3, i2).expectStatus().isBadRequest()

        // 恢复 → 边自然重现
        authed.post().uri("/api/recycle-bin/$i2/restore").exchange().expectStatus().is2xxSuccessful()
        assertEquals(1, relations(authed, i1)["relations"].size())
    }
}
