package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** spec 0290(YPJ-470):item 报告人——建票缺省/指定、改人、非法入参、通知收件人切换。 */
class ItemReporterApiTest : AbstractApiTest() {
    private fun createMember(
        authed: RestTestClient,
        displayName: String,
    ): String {
        authed
            .post()
            .uri("/api/members")
            .body(mapOf("displayName" to displayName))
            .exchange()
            .expectStatus()
            .isCreated()
        return jdbc
            .queryForList("select object_id from member where display_name = ?", displayName)
            .first()["object_id"]
            .toString()
    }

    private fun itemIdOf(created: com.fasterxml.jackson.databind.JsonNode) = created["itemId"].asText()

    private fun body(
        authed: RestTestClient,
        uri: String,
    ): String = authed.get().uri(uri).exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!

    private fun unreadCount(authed: RestTestClient): Int = json.readTree(body(authed, "/api/notifications/unread-count"))["count"].asInt()

    @Test
    fun `建票缺省报告人=当前用户`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")

        val created = createItem(authed, "CHE", "缺省报告人")
        val item = json.readTree(body(authed, "/api/items/${itemIdOf(created)}"))

        assertEquals("me", item["reporter"].asText())
        // 落库列 = 创建人
        val reporter = jdbc.queryForObject("select reporter_object_id from item where object_id = ?::uuid", String::class.java, itemIdOf(created))
        assertTrue(reporter != null && reporter.isNotBlank())
    }

    @Test
    fun `建票指定他人为报告人`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val xiaoLi = createMember(authed, "小李")
        addPoolMember(authed, "CHE", xiaoLi)

        val created: String =
            authed
                .post()
                .uri("/api/projects/CHE/items")
                .body(mapOf("title" to "代录", "reporterItemId" to xiaoLi))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val item = json.readTree(created)
        assertEquals("小李", item["reporter"].asText())
        assertFalse(item["reporterColor"].isNull)
    }

    @Test
    fun `建票报告人不在项目池 → 409`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val outsider = createMember(authed, "池外")

        authed
            .post()
            .uri("/api/projects/CHE/items")
            .body(mapOf("title" to "x", "reporterItemId" to outsider))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `改报告人 —— 回读新人与活动留痕`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val xiaoLi = createMember(authed, "小李")
        addPoolMember(authed, "CHE", xiaoLi)
        val itemId = itemIdOf(createItem(authed, "CHE", "改报告人"))

        authed
            .put()
            .uri("/api/items/$itemId/reporter")
            .body(mapOf("reporterItemId" to xiaoLi))
            .exchange()
            .expectStatus()
            .isOk()

        val item = json.readTree(body(authed, "/api/items/$itemId"))
        assertEquals("小李", item["reporter"].asText())

        // 活动表按内部 id 存 item_id,需经 item.object_id 换算
        val activity =
            jdbc.queryForList(
                "select kind, old_value, new_value from item_activity where item_object_id = ?::uuid and kind = 'reported'",
                itemId,
            )
        assertEquals(1, activity.size)
        assertEquals("me", activity[0]["old_value"])
        assertEquals("小李", activity[0]["new_value"])
    }

    @Test
    fun `改报告人传空 → 400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val itemId = itemIdOf(createItem(authed, "CHE", "x"))

        authed
            .put()
            .uri("/api/items/$itemId/reporter")
            .body(mapOf("reporterItemId" to null))
            .exchange()
            .expectStatus()
            .isBadRequest()
    }

    @Test
    fun `改报告人为池外成员 → 409`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val outsider = createMember(authed, "池外")
        val itemId = itemIdOf(createItem(authed, "CHE", "x"))

        authed
            .put()
            .uri("/api/items/$itemId/reporter")
            .body(mapOf("reporterItemId" to outsider))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `通知收件人 = 报告人,不再是创建人`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val xiaoLi = createMember(authed, "小李")
        val xiaoWang = createMember(authed, "小王")
        addPoolMember(authed, "CHE", xiaoLi)
        addPoolMember(authed, "CHE", xiaoWang)
        val created: String =
            authed
                .post()
                .uri("/api/projects/CHE/items")
                .body(mapOf("title" to "代录", "reporterItemId" to xiaoWang))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val itemId = json.readTree(created)["itemId"].asText()
        // 进 In Progress 需先指派(WIP 门禁),指派小李:收件人应为 reporter(小王)+ assignee(小李),不含创建人 me
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to xiaoLi))
            .exchange()
            .expectStatus()
            .isOk()

        val inProgress =
            json
                .readTree(body(authed, "/api/projects/CHE"))["statuses"][1]["statusId"]
                .asText()
        authed.patch().uri("/api/items/$itemId").body(mapOf("statusItemId" to inProgress)).exchange().expectStatus().isOk()

        val rows =
            jdbc.queryForList(
                "select m.display_name from notification n join member m on m.object_id = n.recipient_member_object_id where n.kind = 'status_changed'",
            )
        assertEquals(setOf("小李", "小王"), rows.map { it["display_name"] }.toSet())
        assertEquals(1, unreadCount(authed)) // spec 0291(YPJ-473):assign 需通知 actor,me 不再恒 0
    }

    @Test
    fun `报告人缺失(历史行)不阻断通知链路`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val xiaoLi = createMember(authed, "小李")
        addPoolMember(authed, "CHE", xiaoLi)
        val itemId = itemIdOf(createItem(authed, "CHE", "历史空报告人"))
        // 模拟历史行/报告人被删(NULL 只在 DB 侧出现)
        jdbc.execute("update item set reporter_object_id = null where object_id = '$itemId'")
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to xiaoLi))
            .exchange()
            .expectStatus()
            .isOk()

        val inProgress =
            json
                .readTree(body(authed, "/api/projects/CHE"))["statuses"][1]["statusId"]
                .asText()
        authed.patch().uri("/api/items/$itemId").body(mapOf("statusItemId" to inProgress)).exchange().expectStatus().isOk()

        // reporter 空 → 回落 createdBy(me)= actor 被排除;收件人只剩 assignee 小李。回读 DTO reporter 为 null
        assertNull(json.readTree(body(authed, "/api/items/$itemId"))["reporter"].textValue())
        assertEquals(1, unreadCount(authed)) // spec 0291(YPJ-473):assign 需通知 actor,me 不再恒 0
        val rows =
            jdbc.queryForList(
                "select m.display_name from notification n join member m on m.object_id = n.recipient_member_object_id where n.kind = 'status_changed'",
            )
        assertEquals(listOf("小李"), rows.map { it["display_name"] })
    }
}
