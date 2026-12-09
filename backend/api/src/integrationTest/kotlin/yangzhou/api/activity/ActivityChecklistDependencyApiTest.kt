package yangzhou.api.activity

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0273(YPJ-418):清单/依赖增删留痕;勾选、改文本、失败路径不留痕。 */
class ActivityChecklistDependencyApiTest : AbstractApiTest() {
    private fun activityRows(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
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

    private fun newRowCount(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
        kind: String,
    ) = activityRows(authed, itemId).count { it["kind"].asText() == kind }

    @Test
    fun `清单加删各留一行——勾选与改文本不留`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val itemId = createItem(authed, "CHE", "x")["itemId"].asText()

        authed
            .post()
            .uri("/api/items/$itemId/checklist")
            .body(mapOf("text" to "写集成测试"))
            .exchange()
            .expectStatus()
            .isCreated()
        val added = activityRows(authed, itemId).first { it["kind"].asText() == "checklist_added" }
        assertTrue(added["oldValue"].isNull)
        assertEquals("写集成测试", added["newValue"].asText())

        val entryId =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/items/$itemId/checklist")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["entries"][0]["checklistItemId"]
                .asText()

        // 勾选 + 改文本:活动行数不变
        authed.patch().uri("/api/checklist/$entryId").body(mapOf("done" to true)).exchange().expectStatus().isOk()
        authed.patch().uri("/api/checklist/$entryId").body(mapOf("text" to "改过")).exchange().expectStatus().isOk()
        assertEquals(1, newRowCount(authed, itemId, "checklist_added"))
        assertEquals(0, newRowCount(authed, itemId, "checklist_removed"))

        authed.delete().uri("/api/checklist/$entryId").exchange().expectStatus().isNoContent()
        val removed = activityRows(authed, itemId).first { it["kind"].asText() == "checklist_removed" }
        assertEquals("改过", removed["oldValue"].asText()) // 删前文本
        assertTrue(removed["newValue"].isNull)

        // 重复删(404)→ 不再留行
        authed.delete().uri("/api/checklist/$entryId").exchange().expectStatus().isNotFound()
        assertEquals(1, newRowCount(authed, itemId, "checklist_removed"))
    }

    @Test
    fun `依赖加删各留一行——环校验失败不留`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x")["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y")["itemId"].asText()

        authed.post().uri("/api/items/$i1/dependencies").body(mapOf("dependsOnItemId" to i2)).exchange().expectStatus().isCreated()
        val added = activityRows(authed, i1).first { it["kind"].asText() == "dependency_added" }
        assertTrue(added["oldValue"].isNull)
        assertEquals("CHE-2", added["newValue"].asText())
        assertTrue(activityRows(authed, i2).none { it["kind"].asText() == "dependency_added" }, "不双向写")

        // 成环 400 → 零新行
        authed.post().uri("/api/items/$i2/dependencies").body(mapOf("dependsOnItemId" to i1)).exchange().expectStatus().isBadRequest()
        assertEquals(0, newRowCount(authed, i2, "dependency_added"))

        val rowId =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/items/$i1/dependencies")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["dependencies"][0]["dependencyItemId"]
                .asText()
        authed.delete().uri("/api/dependencies/$rowId").exchange().expectStatus().isNoContent()
        val removed = activityRows(authed, i1).first { it["kind"].asText() == "dependency_removed" }
        assertEquals("CHE-2", removed["oldValue"].asText())
        assertTrue(removed["newValue"].isNull)
    }
}
