package yangzhou.api.business.item

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-474(spec 0291 §4.1):人 WIP——每人并行上限默认 2,超限开工 409;终态/回 START 释放;assign 豁免;跨项目不累计。 */
class PersonWipApiTest : AbstractApiTest() {
    private data class Ctx(
        val authed: org.springframework.test.web.servlet.client.RestTestClient,
        val meId: String,
        val statuses: com.fasterxml.jackson.databind.JsonNode,
        val projectKey: String,
    )

    /** 独享项目(并行安全);返回认证客户端 + meId + statuses + key。 */
    private fun setup(key: String): Ctx {
        val authed = bootstrapAndAuth()
        createProject(authed, key)
        val meId = meMemberId(authed)
        val statuses =
            json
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
                )["statuses"]
        return Ctx(authed, meId, statuses, key)
    }

    /** 建票 + 指派 + 迁到指定状态(statuses 索引:0=To Do 1=In Progress 2=In Review 3=QA 4=Done)。 */
    private fun startItem(
        ctx: Ctx,
        title: String,
        statusIndex: Int = 1,
    ): String {
        val itemId = createItem(ctx.authed, ctx.projectKey, title)["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        ctx.authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to ctx.statuses[statusIndex]["statusId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
        return itemId
    }

    private fun moveTo(
        ctx: Ctx,
        itemId: String,
        statusIndex: Int,
    ): org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec = ctx.authed
        .patch()
        .uri("/api/items/$itemId")
        .body(mapOf("statusItemId" to ctx.statuses[statusIndex]["statusId"].asText()))
        .exchange()

    @Test
    fun `开2张后再开第3张 409 点名上限`() {
        val ctx = setup("PW1")
        startItem(ctx, "PW1 一")
        startItem(ctx, "PW1 二")
        val third = createItem(ctx.authed, "PW1", "PW1 三")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        val result =
            ctx.authed
                .patch()
                .uri("/api/items/$third")
                .body(mapOf("statusItemId" to ctx.statuses[1]["statusId"].asText()))
                .exchange()
                .expectStatus()
                .isEqualTo(409)
        val body = json.readTree(result.expectBody(String::class.java).returnResult().responseBody!!)
        assertTrue(body["message"].asText().contains("上限:2"))
    }

    @Test
    fun `完成一张释放额度`() {
        val ctx = setup("PW2")
        val one = startItem(ctx, "PW2 一")
        startItem(ctx, "PW2 二")
        val third = createItem(ctx.authed, "PW2", "PW2 三")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        moveTo(ctx, third, 1).expectStatus().isEqualTo(409)
        // 完成一张 → 额度释放
        moveTo(ctx, one, 4).expectStatus().isOk()
        moveTo(ctx, third, 1).expectStatus().isOk()
    }

    @Test
    fun `列间挪动不新增额度——已在ACTIVE不拦`() {
        val ctx = setup("PW3")
        val one = startItem(ctx, "PW3 一")
        startItem(ctx, "PW3 二")
        // 一 已 ACTIVE,挪到 In Review(也是 ACTIVE)→ 不算新增
        moveTo(ctx, one, 2).expectStatus().isOk()
    }

    @Test
    fun `回START释放后再开工`() {
        val ctx = setup("PW4")
        val one = startItem(ctx, "PW4 一")
        startItem(ctx, "PW4 二")
        val third = createItem(ctx.authed, "PW4", "PW4 三")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        moveTo(ctx, third, 1).expectStatus().isEqualTo(409)
        // 一 退回 To Do(START 不计进行中)→ 释放
        moveTo(ctx, one, 0).expectStatus().isOk()
        moveTo(ctx, third, 1).expectStatus().isOk()
    }

    @Test
    fun `assign不受人WIP——满额人可再被指派`() {
        val ctx = setup("PW5")
        startItem(ctx, "PW5 一")
        startItem(ctx, "PW5 二")
        val third = createItem(ctx.authed, "PW5", "PW5 三")["itemId"].asText()
        // 改派本身不拦(改派≠开工;该人后续开工才被拦)
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `跨项目不累计——A满额B照常开工`() {
        val ctx = setup("PW6")
        startItem(ctx, "PW6 一")
        startItem(ctx, "PW6 二")
        // 另一项目
        val key2 = ctx.projectKey + "B"
        createProject(ctx.authed, key2)
        val statuses2 =
            json
                .readTree(
                    ctx.authed
                        .get()
                        .uri("/api/projects/$key2")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["statuses"]
        val other = createItem(ctx.authed, key2, "PW6 B项目票")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$other/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        ctx.authed
            .patch()
            .uri("/api/items/$other")
            .body(mapOf("statusItemId" to statuses2[1]["statusId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `列WIP语义不变——共存各判各的`() {
        val ctx = setup("PW7")
        // 列 wipLimit 是 Status 属性,默认无上限;这里只验人 WIP 上限 2 生效且错误信息是「每人并行」而非「列 WIP」
        startItem(ctx, "PW7 一")
        startItem(ctx, "PW7 二")
        val third = createItem(ctx.authed, "PW7", "PW7 三")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        val result =
            moveTo(ctx, third, 1)
                .expectStatus()
                .isEqualTo(409)
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val msg = json.readTree(result)["message"].asText()
        assertTrue(msg.contains("每人并行"))
        assertTrue(!msg.contains("该列 WIP"))
    }

    /** YPJ-525(用户 2026-12-18 拍板):伞票(有未删子票的父票)无实现,不计额度。 */
    @Test
    fun `伞票不占额度——父票+子票在ACTIVE 仍可再开叶票`() {
        val ctx = setup("PW9")
        val parentId = createItem(ctx.authed, ctx.projectKey, "PW9 父")["itemId"].asText()
        val childId = createItem(ctx.authed, ctx.projectKey, "PW9 子", parentItemId = parentId)["itemId"].asText()
        listOf(parentId, childId).forEach { id ->
            ctx.authed
                .put()
                .uri("/api/items/$id/assignee")
                .body(mapOf("assigneeItemId" to ctx.meId))
                .exchange()
                .expectStatus()
                .isOk()
            moveTo(ctx, id, 1).expectStatus().isOk()
        }
        // 父票不计数 → 第 3 张(叶)开工放行(叶满 2:子 + 这张)
        val third = createItem(ctx.authed, ctx.projectKey, "PW9 叶一")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$third/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        moveTo(ctx, third, 1).expectStatus().isOk()
        // 第 4 张(叶)被拦:两张叶已满额
        val fourth = createItem(ctx.authed, ctx.projectKey, "PW9 叶二")["itemId"].asText()
        ctx.authed
            .put()
            .uri("/api/items/$fourth/assignee")
            .body(mapOf("assigneeItemId" to ctx.meId))
            .exchange()
            .expectStatus()
            .isOk()
        moveTo(ctx, fourth, 1).expectStatus().isEqualTo(409)
    }

    @Test
    fun `额度内正常开工不受影响`() {
        val ctx = setup("PW8")
        startItem(ctx, "PW8 一")
        startItem(ctx, "PW8 二")
        assertEquals(2, 2) // 两张都在上限内,上面 startItem 已断言 200
    }
}
