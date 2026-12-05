package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * spec 0247(YPJ-161):父 item 转终态时,含非终态项的子树必须确认升为顶层;
 * 缺省 409、确认后同事务落库、全终态子树不误伤、非终态目标忽略字段、已终态不再校验、失败回滚。
 */
class ParentDispositionApiTest : AbstractApiTest() {
    private class Tree(
        val parent: String,
        val doneChild: String,
        val openChild: String,
        val grandchildDone: String,
        val grandchildOpen: String,
    )

    /** A(To Do) ← 1 Done;← 2 To Do;← 3 To Do ← 3.1 Done / 3.2 To Do */
    private fun createTree(
        authed: RestTestClient,
        key: String,
    ): Tree {
        val parent = createItem(authed, key, "父")["itemId"].asText()
        val doneChild = createItem(authed, key, "子-1 完成", parentItemId = parent)["itemId"].asText()
        patch(authed, doneChild, mapOf("statusItemId" to doneStatus(authed, key)))
        val openChild = createItem(authed, key, "子-2 开放", parentItemId = parent)["itemId"].asText()
        val grandchildDone = createItem(authed, key, "孙-1 完成", parentItemId = openChild)["itemId"].asText()
        patch(authed, grandchildDone, mapOf("statusItemId" to doneStatus(authed, key)))
        val grandchildOpen = createItem(authed, key, "孙-2 开放", parentItemId = openChild)["itemId"].asText()
        return Tree(parent, doneChild, openChild, grandchildDone, grandchildOpen)
    }

    private fun statusId(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String = json
        .readTree(
            authed.get().uri("/api/projects/$key").exchange()
                .expectStatus().isOk()
                .expectBody(String::class.java).returnResult().responseBody!!,
        )["statuses"].first { it["name"].asText() == name }["statusId"].asText()

    private fun doneStatus(
        authed: RestTestClient,
        key: String,
    ) = statusId(authed, key, "Done")

    private fun patch(
        authed: RestTestClient,
        itemId: String,
        body: Map<String, Any?>,
    ) = authed.patch().uri("/api/items/$itemId").body(body).exchange()

    private fun item(
        authed: RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed.get().uri("/api/items/$itemId").exchange()
            .expectStatus().isOk()
            .expectBody(String::class.java).returnResult().responseBody!!,
    )

    private fun parentOf(
        authed: RestTestClient,
        itemId: String,
    ): String? = item(authed, itemId)["parentItemId"]?.takeUnless { it.isNull }?.asText()

    private fun kinds(
        authed: RestTestClient,
        itemId: String,
    ): List<String> = json.readTree(
        authed.get().uri("/api/items/$itemId/activity").exchange()
            .expectStatus().isOk()
            .expectBody(String::class.java).returnResult().responseBody!!,
    ).map { it["kind"].asText() }

    @Test
    fun `缺省完成父 item 被拒且零改动`() {
        val authed = bootstrapAndAuth()
        val key = "PD1"
        createProject(authed, key)
        val t = createTree(authed, key)

        patch(authed, t.parent, mapOf("statusItemId" to doneStatus(authed, key)))
            .expectStatus().isEqualTo(409)

        assertEquals("To Do", item(authed, t.parent)["status"].asText())
        assertEquals(t.parent, parentOf(authed, t.openChild))
        assertEquals(t.openChild, parentOf(authed, t.grandchildOpen))
    }

    @Test
    fun `确认升为顶层：父终态、阻塞子树连根上移、孙辈不动、Done 子留父下`() {
        val authed = bootstrapAndAuth()
        val key = "PD2"
        createProject(authed, key)
        val t = createTree(authed, key)

        patch(authed, t.parent, mapOf("statusItemId" to doneStatus(authed, key), "promoteOpenChildren" to true))
            .expectStatus().isOk()

        assertEquals("Done", item(authed, t.parent)["status"].asText())
        assertNull(parentOf(authed, t.openChild), "阻塞直接子应升为顶层")
        assertEquals(t.openChild, parentOf(authed, t.grandchildOpen), "孙辈随子树,不单独上移")
        assertEquals(t.openChild, parentOf(authed, t.grandchildDone))
        assertEquals(t.parent, parentOf(authed, t.doneChild), "Done 直接子留父下作历史")
        assertEquals("To Do", item(authed, t.openChild)["status"].asText(), "升顶层不改状态")
        assertTrue(kinds(authed, t.parent).contains("children_promoted"))
        assertTrue(kinds(authed, t.openChild).contains("parent_promoted"))
    }

    @Test
    fun `全终态子树与无子条目照常完成，不升任何条目`() {
        val authed = bootstrapAndAuth()
        val key = "PD3"
        createProject(authed, key)
        val parent = createItem(authed, key, "父-全终态")["itemId"].asText()
        val child = createItem(authed, key, "子-完成", parentItemId = parent)["itemId"].asText()
        patch(authed, child, mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()
        val lonely = createItem(authed, key, "无子")["itemId"].asText()

        patch(authed, parent, mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()
        patch(authed, lonely, mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()

        assertEquals(parent, parentOf(authed, child))
        assertTrue(kinds(authed, parent).none { it == "children_promoted" })
    }

    @Test
    fun `非终态目标忽略 promoteOpenChildren`() {
        val authed = bootstrapAndAuth()
        val key = "PD4"
        createProject(authed, key)
        val t = createTree(authed, key)
        val inProgress = statusId(authed, key, "In Progress")

        // 开工须有主:先自指派再离开起点
        authed.put().uri("/api/items/${t.parent}/assignee")
            .body(mapOf("assigneeItemId" to meMemberId(authed)))
            .exchange().expectStatus().isOk()
        patch(authed, t.parent, mapOf("statusItemId" to inProgress, "promoteOpenChildren" to true))
            .expectStatus().isOk()

        assertEquals(t.parent, parentOf(authed, t.openChild), "非终态目标不该动子树")
    }

    @Test
    fun `已终态再改理由不再校验子树`() {
        val authed = bootstrapAndAuth()
        val key = "PD5"
        createProject(authed, key)
        val t = createTree(authed, key)
        patch(authed, t.parent, mapOf("statusItemId" to doneStatus(authed, key), "promoteOpenChildren" to true))
            .expectStatus().isOk()
        // 回挂一个开放子条目,模拟存量失真;再改理由不应被拦
        patch(authed, t.grandchildOpen, mapOf("parentItemId" to t.parent)).expectStatus().isOk()

        patch(authed, t.parent, mapOf("closeReason" to "wontfix")).expectStatus().isOk()

        assertEquals("wontfix", item(authed, t.parent)["closeReason"].asText())
        assertEquals(t.parent, parentOf(authed, t.grandchildOpen))
    }

    @Test
    fun `被升为顶层的子条目只通知负责人，未指派不惊动`() {
        val authed = bootstrapAndAuth()
        val key = "PD7"
        createProject(authed, key)
        val t = createTree(authed, key)
        authed.post().uri("/api/members").body(mapOf("displayName" to "小李"))
            .exchange().expectStatus().isCreated()
        val xiaoLi = jdbc.queryForList("select object_id from member where display_name = '小李'")
            .first()["object_id"].toString()
        addPoolMember(authed, key, xiaoLi)
        authed.put().uri("/api/items/${t.openChild}/assignee")
            .body(mapOf("assigneeItemId" to xiaoLi))
            .exchange().expectStatus().isOk()

        patch(authed, t.parent, mapOf("statusItemId" to doneStatus(authed, key), "promoteOpenChildren" to true))
            .expectStatus().isOk()

        val rows = jdbc.queryForList("select kind, item_object_id from notification where recipient_member_object_id = '$xiaoLi'::uuid")
        assertEquals(1, rows.count { it["kind"] == "parent_promoted" })
        assertEquals(
            0,
            jdbc.queryForList(
                "select count(*) as c from notification where kind = 'parent_promoted' and item_object_id = '${t.grandchildOpen}'::uuid",
            ).first().let { (it["c"] as Number).toInt() },
            "未指派的孙辈不该收通知",
        )
    }

    @Test
    fun `重新挂父留下 parent_changed 留痕，允许挂到已完成父下`() {
        val authed = bootstrapAndAuth()
        val key = "PD8"
        createProject(authed, key)
        val doneParent = createItem(authed, key, "已完成的父")["itemId"].asText()
        patch(authed, doneParent, mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()
        val loose = createItem(authed, key, "待挂")["itemId"].asText()

        // D5(2026-12-06 拍板):允许挂到已完成父下,但必须留痕
        patch(authed, loose, mapOf("parentItemId" to doneParent)).expectStatus().isOk()

        assertEquals(doneParent, parentOf(authed, loose))
        val row = json.readTree(
            authed.get().uri("/api/items/$loose/activity").exchange()
                .expectStatus().isOk()
                .expectBody(String::class.java).returnResult().responseBody!!,
        ).first { it["kind"].asText() == "parent_changed" }
        assertEquals(item(authed, doneParent)["number"].asText(), row["newValue"].asText())
        assertTrue(row["oldValue"].isNull, "原本无父 → old 应为 null")
    }

    @Test
    fun `恢复的子条目挂在已完成父下时自动升为顶层`() {
        val authed = bootstrapAndAuth()
        val key = "PD9"
        createProject(authed, key)
        val parent = createItem(authed, key, "父")["itemId"].asText()
        val child = createItem(authed, key, "子-待恢复", parentItemId = parent)["itemId"].asText()
        // 子条目先删掉 → 父完成时无阻塞(判定按 deletedAt 过滤)
        authed.delete().uri("/api/items/$child").exchange().expectStatus().isNoContent()
        patch(authed, parent, mapOf("statusItemId" to doneStatus(authed, key))).expectStatus().isOk()
        assertEquals("Done", item(authed, parent)["status"].asText())

        // D2(2026-12-06 拍板):恢复时原父已完成 → 升为顶层,不得造出 Done 父 + 非终态子
        authed.post().uri("/api/recycle-bin/$child/restore").exchange().expectStatus().isNoContent()

        assertNull(parentOf(authed, child), "应升为顶层")
        assertEquals("To Do", item(authed, child)["status"].asText(), "恢复不改状态")
        assertTrue(kinds(authed, child).contains("parent_promoted"))
    }

    @Test
    fun `同一事务后续失败则升顶层整体回滚`() {
        val authed = bootstrapAndAuth()
        val key = "PD6"
        createProject(authed, key)
        val t = createTree(authed, key)

        patch(
            authed,
            t.parent,
            mapOf(
                "statusItemId" to doneStatus(authed, key),
                "promoteOpenChildren" to true,
                "startDate" to "not-a-date",
            ),
        ).expectStatus().isEqualTo(400)

        assertEquals("To Do", item(authed, t.parent)["status"].asText(), "状态应回滚")
        assertEquals(t.parent, parentOf(authed, t.openChild), "升顶层应回滚")
    }
}
