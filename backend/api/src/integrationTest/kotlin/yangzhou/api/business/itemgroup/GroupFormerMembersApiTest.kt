package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0203(YPJ-331):重开组「曾属本组」候选——完成处置散落票;正常/completed 组空段;拉回复用 group-membership 后现成员排除。 */
class GroupFormerMembersApiTest : AbstractApiTest() {
    private fun createGroup(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/groups")
                .body(mapOf("typeKey" to "sprint", "name" to name))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)["groupId"].asText()
    }

    private fun action(
        authed: RestTestClient,
        key: String,
        groupId: String,
        function: String,
        body: Map<String, Any?> = emptyMap(),
    ) = authed
        .post()
        .uri("/api/projects/$key/groups/$groupId/actions/$function")
        .body(body)
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        groupId: String?,
        groupType: String? = null,
    ) = authed
        .put()
        .uri("/api/items/$itemId/group-membership")
        .body(mapOf("groupId" to groupId, "groupType" to groupType))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun get(
        authed: RestTestClient,
        path: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(path)
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun former(
        authed: RestTestClient,
        key: String,
        groupId: String,
    ): JsonNode = get(authed, "/api/projects/$key/groups/$groupId/former-members")

    /** 主链:完成处置散落(1 回池、1 入它组、1 提前手工移出)→ 重开 → 段恰 2 行且现属标注正确。 */
    @Test
    fun `曾属本组段——完成处置后重开_回池与入它组各一_手工移出不入段`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "FMB")
        val a = createGroup(authed, "FMB", "A")
        val b = createGroup(authed, "FMB", "B")
        val i1 = createItem(authed, "FMB", "甲回池", estimate = true)["itemId"].asText()
        val i2 = createItem(authed, "FMB", "乙入B", estimate = true)["itemId"].asText()
        val i3 = createItem(authed, "FMB", "丙提前移出", estimate = true)["itemId"].asText()
        listOf(i1, i2, i3).forEach { assertEquals(200, assign(authed, it, a).status.value()) }

        // 未完成组(planned)→ 空段(正常组不显示)
        assertTrue(former(authed, "FMB", a).isEmpty(), "planned 组应空段")

        assertEquals(200, action(authed, "FMB", a, "start").status.value())
        // 丙完成前手工移出(removedAt 早于首次完成 → 非散落)
        assertEquals(200, assign(authed, i3, null, "sprint").status.value())
        // 完成处置同事务:甲回池、乙入 B
        val done =
            action(
                authed,
                "FMB",
                a,
                "complete",
                mapOf(
                    "dispositions" to
                        listOf(
                            mapOf("itemId" to i1),
                            mapOf("itemId" to i2, "targetGroupId" to b),
                        ),
                ),
            )
        assertEquals(200, done.status.value(), done.responseBody)

        // completed 组本身 → 空段(终态不可拉)
        assertTrue(former(authed, "FMB", a).isEmpty(), "completed 组应空段")

        assertEquals(200, action(authed, "FMB", a, "reopen").status.value())
        val rows = former(authed, "FMB", a)
        assertEquals(2, rows.size(), "应恰甲乙两行:$rows")
        val byId = rows.associate { it["itemId"].asText() to it }
        assertTrue(i3 !in byId, "提前移出的丙不应入段")
        assertTrue(byId[i1]!!["currentGroupName"].isNull, "甲回池应标 Backlog(null):${byId[i1]}")
        assertEquals("B", byId[i2]!!["currentGroupName"].asText(), "乙应标现属组名")
    }

    /** 拉回闭环:段内票经既有 PUT group-membership 拉回 → 段排除现成员、组成员落地。 */
    @Test
    fun `拉回闭环——group-membership 拉回后段排除现成员`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "FMB")
        val a = createGroup(authed, "FMB", "A")
        val item = createItem(authed, "FMB", "散落票", estimate = true)["itemId"].asText()
        assertEquals(200, assign(authed, item, a).status.value())
        action(authed, "FMB", a, "start")
        action(authed, "FMB", a, "complete", mapOf("dispositions" to listOf(mapOf("itemId" to item))))
        action(authed, "FMB", a, "reopen")

        assertEquals(1, former(authed, "FMB", a).size(), "重开后段应含散落票")
        // 拉回 = 既有写入口(reason=manual,0201 史行/0202 活动行既有链路,不在此重复断言)
        assertEquals(200, assign(authed, item, a).status.value())
        assertTrue(former(authed, "FMB", a).isEmpty(), "拉回后现成员应排除")
        val members = get(authed, "/api/projects/FMB/groups/$a/items")
        assertEquals(1, members.size())
        assertEquals(item, members[0]["itemId"].asText())
    }

    /** YPJ-341(spec 0231):散落票若已置终态,重开组「曾属本组」段不再出现(spec 0203 P2)。 */
    @Test
    fun `终态散落票不入段——回池后置 Done 只剩非终态票`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "FMB")
        val a = createGroup(authed, "FMB", "A")
        val i1 = createItem(authed, "FMB", "甲置终态", estimate = true)["itemId"].asText()
        val i2 = createItem(authed, "FMB", "乙保持", estimate = true)["itemId"].asText()
        listOf(i1, i2).forEach { assertEquals(200, assign(authed, it, a).status.value()) }
        assertEquals(200, action(authed, "FMB", a, "start").status.value())
        assertEquals(
            200,
            action(
                authed,
                "FMB",
                a,
                "complete",
                mapOf(
                    "dispositions" to
                        listOf(
                            mapOf("itemId" to i1),
                            mapOf("itemId" to i2),
                        ),
                ),
            ).status.value(),
        )
        assertEquals(200, action(authed, "FMB", a, "reopen").status.value())
        assertEquals(2, former(authed, "FMB", a).size(), "回池两票先都在段")

        val statusIds =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/projects/FMB")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["statuses"]
                .associate { it["name"].asText() to it["statusId"].asText() }
        authed.patch().uri("/api/items/$i1").body(mapOf("statusItemId" to statusIds["Done"])).exchange().expectStatus().isOk()

        val rows = former(authed, "FMB", a)
        assertEquals(1, rows.size(), "终态票应被滤:$rows")
        assertEquals(i2, rows[0]["itemId"].asText())
    }
}
