package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0291(YPJ-473):认领原子性——单端点分叉语义(认领/分配/改派/取消)+ 隐式认领。 */
class ItemClaimApiTest : AbstractApiTest() {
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

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        assigneeItemId: String?,
        force: Boolean = false,
    ) = authed
        .put()
        .uri("/api/items/$itemId/assignee")
        .body(if (force) mapOf("assigneeItemId" to assigneeItemId, "force" to true) else mapOf("assigneeItemId" to assigneeItemId))
        .exchange()

    private fun body(
        authed: RestTestClient,
        uri: String,
    ): String = authed.get().uri(uri).exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!

    private fun activityKinds(itemId: String): List<String> =
        jdbc.queryForList("select kind from item_activity where item_object_id = ?::uuid order by id", String::class.java, itemId)

    /** invite→register 造一个项目内普通成员(非 lead),返回其已认证 client 与 memberId。 */
    private fun memberClient(
        lead: RestTestClient,
        projectKey: String,
        username: String,
    ): Pair<RestTestClient, String> {
        val invite =
            json.readTree(
                lead
                    .post()
                    .uri("/api/projects/$projectKey/invites")
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val token = invite["url"].asText().substringAfter("token=")
        rest
            .post()
            .uri("/api/auth/register")
            .body(mapOf("token" to token, "username" to username, "password" to "secret123", "displayName" to username))
            .exchange()
            .expectStatus()
            .isOk()
        val memberToken = login(username, "secret123")["token"].asText()
        val memberId = jdbc.queryForList("select object_id from member where username = ?", String::class.java, username).first().toString()
        // invite 注册即入池(InviteApiTest 同款),无需再 addPoolMember
        return Pair(rest.mutate().defaultHeaders { it.setBearerAuth(memberToken) }.build(), memberId)
    }

    @Test
    fun `空票认领——200 且 claimed 留痕`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val item = createItem(authed, "CHE", "待认领")

        assign(authed, item["itemId"].asText(), meMemberId(authed)).expectStatus().isOk()

        val dto = json.readTree(body(authed, "/api/items/${item["itemId"].asText()}"))
        assertEquals("me", dto["assignee"].asText())
        assertTrue(activityKinds(item["itemId"].asText()).contains("claimed"))
    }

    @Test
    fun `重复认领自己——幂等 200 不留痕`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val itemId = createItem(authed, "CHE", "幂等")["itemId"].asText()
        val me = meMemberId(authed)
        assign(authed, itemId, me).expectStatus().isOk()
        val before = activityKinds(itemId).count { it == "claimed" }

        assign(authed, itemId, me).expectStatus().isOk()

        assertEquals(before, activityKinds(itemId).count { it == "claimed" })
    }

    @Test
    fun `在岗他人已认领——认领 409 带 name_lead force 改派 200`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val xiaoWang = createMember(authed, "小王")
        addPoolMember(authed, "CHE", xiaoWang)
        val itemId = createItem(authed, "CHE", "抢占")["itemId"].asText()
        assign(authed, itemId, xiaoWang).expectStatus().isOk()

        val me = meMemberId(authed)
        val conflict = assign(authed, itemId, me)
        conflict.expectStatus().isEqualTo(409)
        val raw = conflict.expectBody(String::class.java).returnResult().responseBody!!
        assertTrue(raw.contains("小王"), "message 应带现 assignee 名")

        assign(authed, itemId, me, force = true).expectStatus().isOk()
        assertEquals("me", json.readTree(body(authed, "/api/items/$itemId"))["assignee"].asText())
        assertTrue(activityKinds(itemId).contains("reassigned"))
    }

    @Test
    fun `失效 assignee 离池——认领接管 200`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val leaver = createMember(authed, "离场人")
        addPoolMember(authed, "CHE", leaver)
        val itemId = createItem(authed, "CHE", "接管")["itemId"].asText()
        assign(authed, itemId, leaver).expectStatus().isOk()
        authed.delete().uri("/api/projects/CHE/members/$leaver").exchange().expectStatus().isNoContent()

        assign(authed, itemId, meMemberId(authed)).expectStatus().isOk()
        assertEquals("me", json.readTree(body(authed, "/api/items/$itemId"))["assignee"].asText())
    }

    @Test
    fun `普通成员——认领空票 200_指派他人 403_取消他人 403_lead 改派在岗票 200`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val (member, memberId) = memberClient(authed, "CHE", "worker")
        val other = createMember(authed, "小王")
        addPoolMember(authed, "CHE", other)

        // 普通成员认领空票 → 200
        val emptyItem = createItem(authed, "CHE", "空票")["itemId"].asText()
        assign(member, emptyItem, memberId).expectStatus().isOk()

        // 普通成员指派他人 → 403
        assign(member, emptyItem, other).expectStatus().isForbidden()

        // 普通成员取消他人指派 → 403(item2 由 lead 指给小王,worker 去取消)
        val item2 = createItem(authed, "CHE", "小王的票")["itemId"].asText()
        assign(authed, item2, other).expectStatus().isOk()
        assign(member, item2, null).expectStatus().isForbidden()

        // lead 改派在岗票给他人 → 200 + reassigned
        assign(authed, emptyItem, other, force = true).expectStatus().isOk()
        assertTrue(activityKinds(emptyItem).contains("reassigned"))
    }

    @Test
    fun `隐式认领——空票移入非始非终态自动 assign 给操作人`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val itemId = createItem(authed, "CHE", "开工即认领")["itemId"].asText()
        val statuses = json.readTree(body(authed, "/api/projects/CHE"))["statuses"]
        val active = statuses.first { it["statusType"].asText() == "ACTIVE" }["statusId"].asText()

        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to active))
            .exchange()
            .expectStatus()
            .isOk()

        val dto = json.readTree(body(authed, "/api/items/$itemId"))
        assertEquals("me", dto["assignee"].asText())
        assertTrue(activityKinds(itemId).contains("claimed"))
    }
}
