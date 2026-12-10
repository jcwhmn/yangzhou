package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-417(spec 0275):升顶层原因结构化(reason 列)+ 父项侧留痕补齐(parent_attached/parent_detached)。真值表 T1–T5。 */
class ItemActivityReasonApiTest : AbstractApiTest() {
    private fun patch(
        authed: RestTestClient,
        itemId: String,
        body: Map<String, Any?>,
    ) = authed.patch().uri("/api/items/$itemId").body(body).exchange()

    private fun item(
        authed: RestTestClient,
        itemId: String,
    ): Map<String, String> {
        val node =
            json.readTree(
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
        return mapOf("itemId" to itemId, "number" to node["number"].asText())
    }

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

    private fun row(
        authed: RestTestClient,
        itemId: String,
        kind: String,
    ) = activity(authed, itemId).first { it["kind"].asText() == kind }

    private fun doneStatus(
        authed: RestTestClient,
        key: String,
    ): String = json
        .readTree(
            authed
                .get()
                .uri("/api/projects/$key")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()

    @Test
    fun `U1 手动移出——子侧 parent_promoted 加父侧 parent_detached 都带 detach_manual`() {
        val authed = bootstrapAndAuth()
        val key = "AR1"
        createProject(authed, key)
        val parent = item(authed, createItem(authed, key, "父")["itemId"].asText())
        val child = item(authed, createItem(authed, key, "子", parentItemId = parent.getValue("itemId"))["itemId"].asText())

        authed.delete().uri("/api/items/${child.getValue("itemId")}/parent").exchange().expectStatus().isNoContent()

        // 子侧(T1)
        val childRow = row(authed, child.getValue("itemId"), "parent_promoted")
        assertEquals(parent.getValue("number"), childRow["oldValue"].asText())
        assertTrue(childRow["newValue"].isNull, "newValue 文案废除改 null")
        assertEquals("detach_manual", childRow["reason"].asText())
        // 父侧(T1):一行一子
        val parentRow = row(authed, parent.getValue("itemId"), "parent_detached")
        assertEquals(child.getValue("number"), parentRow["oldValue"].asText())
        assertTrue(parentRow["newValue"].isNull)
        assertEquals("detach_manual", parentRow["reason"].asText())
    }

    @Test
    fun `U2 父完成——子侧 promote_auto 加父侧 children_promoted 照旧带 promote_auto`() {
        val authed = bootstrapAndAuth()
        val key = "AR2"
        createProject(authed, key)
        val parent = item(authed, createItem(authed, key, "父")["itemId"].asText())
        val child = item(authed, createItem(authed, key, "子", parentItemId = parent.getValue("itemId"))["itemId"].asText())

        patch(authed, parent.getValue("itemId"), mapOf("statusItemId" to doneStatus(authed, key), "promoteOpenChildren" to true))
            .expectStatus().isOk()

        assertEquals("promote_auto", row(authed, child.getValue("itemId"), "parent_promoted")["reason"].asText())
        val promoted = row(authed, parent.getValue("itemId"), "children_promoted")
        assertEquals("promote_auto", promoted["reason"].asText(), "T2:children_promoted 照旧文案 + reason")
    }

    @Test
    fun `U3 恢复脱离——双侧 promote_restore`() {
        val authed = bootstrapAndAuth()
        val key = "AR3"
        createProject(authed, key)
        val parent = item(authed, createItem(authed, key, "父")["itemId"].asText())
        val child = item(authed, createItem(authed, key, "子", parentItemId = parent.getValue("itemId"))["itemId"].asText())
        authed.delete().uri("/api/items/${child.getValue("itemId")}").exchange().expectStatus().isNoContent()
        patch(authed, parent.getValue("itemId"), mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()

        authed.post().uri("/api/recycle-bin/${child.getValue("itemId")}/restore").exchange().expectStatus().isNoContent()

        // T3
        assertEquals("promote_restore", row(authed, child.getValue("itemId"), "parent_promoted")["reason"].asText())
        val detached = row(authed, parent.getValue("itemId"), "parent_detached")
        assertEquals("promote_restore", detached["reason"].asText())
        assertEquals(child.getValue("number"), detached["oldValue"].asText())
    }

    @Test
    fun `U4 挂父——双侧留痕且同值重挂零新行`() {
        val authed = bootstrapAndAuth()
        val key = "AR4"
        createProject(authed, key)
        val parent = item(authed, createItem(authed, key, "父")["itemId"].asText())
        val child = item(authed, createItem(authed, key, "子")["itemId"].asText())

        patch(authed, child.getValue("itemId"), mapOf("parentItemId" to parent.getValue("itemId"))).expectStatus().isOk()

        // T4:子侧照旧
        val changed = row(authed, child.getValue("itemId"), "parent_changed")
        assertEquals(parent.getValue("number"), changed["newValue"].asText())
        assertTrue(changed["reason"].isNull, "parent_changed 不带 reason")
        // T4:父侧新行
        val attached = row(authed, parent.getValue("itemId"), "parent_attached")
        assertTrue(attached["oldValue"].isNull)
        assertEquals(child.getValue("number"), attached["newValue"].asText())
        assertEquals("attach_manual", attached["reason"].asText())

        // T5:同值重挂零新行
        patch(authed, child.getValue("itemId"), mapOf("parentItemId" to parent.getValue("itemId"))).expectStatus().isOk()
        assertEquals(1, activity(authed, parent.getValue("itemId")).count { it["kind"].asText() == "parent_attached" })
        assertEquals(1, activity(authed, child.getValue("itemId")).count { it["kind"].asText() == "parent_changed" })
    }

    @Test
    fun `U5 activity DTO 带 reason 字段且存量无 reason 行不炸`() {
        val authed = bootstrapAndAuth()
        val key = "AR5"
        createProject(authed, key)
        val parent = item(authed, createItem(authed, key, "父")["itemId"].asText())
        val child = item(authed, createItem(authed, key, "子", parentItemId = parent.getValue("itemId"))["itemId"].asText())

        val rows = activity(authed, child.getValue("itemId"))
        // created 行 = spec 0275 之前的存量形态:reason 字段存在且为 null
        assertTrue(rows.first { it["kind"].asText() == "created" }.has("reason"), "DTO 应带 reason 字段")
        assertTrue(rows.first { it["kind"].asText() == "created" }["reason"].isNull, "存量无 reason 行渲染不炸")
    }
}
