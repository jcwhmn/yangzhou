package yangzhou.api.business.notification

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.AbstractApiTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-576(spec 0341):搜索可见性下推 + 通知列表 SQL 下推。
 * 红线 = 通知排序「未读在前 → createdAt 降序 → id 降序」(YPJ-566 语义)SQL 化后逐字不变。
 */
class PushdownApiTest : AbstractApiTest() {
    @Nested
    inner class searchVisibilityPushdown {
        @Test
        fun `可见项目少时返回条数仍收满——旧实现先全局 LIMIT 50 再过滤`() {
            val authed = bootstrapAndAuth()
            val mine = createProject(authed, "PV1")
            val other = createProject(authed, "PV2")
            repeat(30) { createItem(authed, "PV1", "可见命中 $it") }
            repeat(30) { createItem(authed, "PV2", "不可见命中 $it") }

            // 受限账号:只入池 PV1(非 admin → visibleProjectObjectIds 只含 PV1)
            authed
                .post()
                .uri("/api/members")
                .body(
                    mapOf(
                        "displayName" to "受限甲",
                        "username" to "limited",
                        "password" to "secret123",
                        "projectIds" to listOf(mine["projectId"].asText()),
                    ),
                )
                .exchange()
                .expectStatus()
                .isCreated()
            // 受限账号不是 admin;other 项目其一并不可见(此处仅断言其 key 不出现,构建项目 B 的条目做噪声)
            assertTrue(other["key"].asText() == "PV2")

            val limited = rest.mutate().defaultHeaders { it.setBearerAuth(login("limited", "secret123")["token"].asText()) }.build()
            val hits =
                json.readTree(
                    limited
                        .get()
                        .uri("/api/search?q=命中")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            // 旧实现:全局取 50(PV1 30 + PV2 20)后内存过滤 → 只剩 30;新实现:过滤后取 50 → 收满可见侧 30
            assertEquals(30, hits.size(), "应只返回可见项目命中,且条数完整")
            assertTrue(hits.all { it["number"].asText().startsWith("PV1-") }, "不可见项目条目不得出现:$hits")
        }
    }

    @Nested
    inner class notificationSqlPushdown {
        @Test
        fun `未读在前——读一条后沉到未读组之后`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "NT")
            val memberId = meMemberId(authed)

            // dev2 动我的票 → 通知我(createdBy),排除操作者 dev2
            authed
                .post()
                .uri("/api/members")
                .body(
                    mapOf(
                        "displayName" to "dev2",
                        "username" to "dev2",
                        "password" to "secret123",
                        "projectIds" to listOf(projectIdOf(authed, "NT")),
                    ),
                )
                .exchange()
                .expectStatus()
                .isCreated()
            val dev2 = rest.mutate().defaultHeaders { it.setBearerAuth(login("dev2", "secret123")["token"].asText()) }.build()

            // 人 WIP 上限 2:dev2 同时最多在飞 2 张 → 第三条通知靠「把 item1 转 Done」产生
            val inProgress = statusIdOf(authed, "NT", 1)
            val done = statusIdOf(authed, "NT", 2)
            val item1 = createItem(authed, "NT", "通知样例 1")["itemId"].asText()
            Thread.sleep(20)
            val item2 = createItem(authed, "NT", "通知样例 2")["itemId"].asText()
            Thread.sleep(20)

            fun dev2Patch(itemId: String, statusId: String) = dev2
                .patch()
                .uri("/api/items/$itemId")
                .body(mapOf("statusItemId" to statusId))
                .exchange()
                .expectStatus()
                .isOk()

            dev2Patch(item1, inProgress) // n1(最早)
            dev2Patch(item2, inProgress) // n2
            dev2Patch(item1, done) // n3(最新)

            val first = notificationsOf(authed)
            assertEquals(3, first.size, "三条都应是 my 的通知")
            assertTrue(first.all { !it["read"].asBoolean() })
            // 未读组内按 createdAt 降序 = 后产生的在前(n3, n2, n1)
            val n = first.map { it["notificationId"].asText() }
            assertTrue(first.all { it["projectKey"].asText() == "NT" }, "project 批量装配后 key 仍正确")

            // 读中间那条(n2)→ 它沉到未读组之后:顺序变 n3, n1, n2
            authed
                .put()
                .uri("/api/notifications/${n[1]}/read")
                .exchange()
                .expectStatus()
                .isNoContent()
            val after = notificationsOf(authed)
            assertEquals(3, after.size, "LIMIT 50 内条数不变")
            assertEquals(listOf(n[0], n[2], n[1]), after.map { it["notificationId"].asText() }, "已读沉底,未读组内仍时间倒序")
            assertTrue(after[2]["read"].asBoolean(), "沉底那条 = 刚读的")
            assertTrue(!after[0]["read"].asBoolean() && !after[1]["read"].asBoolean())
            assertTrue(memberId.isNotEmpty())
        }
    }

    private fun notificationsOf(authed: org.springframework.test.web.servlet.client.RestTestClient) = json
        .readTree(
            authed
                .get()
                .uri("/api/notifications")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        ).toList()

    private fun projectIdOf(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        key: String,
    ) = json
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
        )["projectId"]
        .asText()

    private fun statusIdOf(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        key: String,
        index: Int,
    ) = json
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
        )["statuses"][index]["statusId"]
        .asText()
}
