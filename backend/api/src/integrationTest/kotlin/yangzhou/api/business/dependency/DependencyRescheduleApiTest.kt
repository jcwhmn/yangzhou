package yangzhou.api.business.dependency

import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-212(spec 0416):FS 依赖自动联动重排黑盒(差值平移/级联/占位跳过/留痕/通知)。 */
class DependencyRescheduleApiTest : AbstractApiTest() {
    private fun setup(): RestTestClient {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        authed
            .patch()
            .uri("/api/projects/CHE/settings")
            .body(mapOf("workMode" to "wall"))
            .exchange()
            .expectStatus()
            .isOk()
        return authed
    }

    private fun newItem(
        authed: RestTestClient,
        title: String,
        start: String? = null,
        due: String? = null,
    ): String {
        val itemId = createItem(authed, "CHE", title)["itemId"].asText()
        val body = mutableMapOf<String, String>()
        if (start != null) body["startDate"] = start
        if (due != null) body["dueDate"] = due
        if (body.isNotEmpty()) {
            authed
                .patch()
                .uri("/api/items/$itemId")
                .body(body)
                .exchange()
                .expectStatus()
                .isOk()
        }
        return itemId
    }

    private fun detail(
        authed: RestTestClient,
        itemId: String,
    ) = json.readTree(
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

    private fun patch(
        authed: RestTestClient,
        itemId: String,
        body: Map<String, String>,
    ) = json.readTree(
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(body)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun depend(
        authed: RestTestClient,
        itemId: String,
        dependsOnItemId: String,
    ) {
        authed
            .post()
            .uri("/api/items/$itemId/dependencies")
            .body(mapOf("dependsOnItemId" to dependsOnItemId))
            .exchange()
            .expectStatus()
            .isCreated()
    }

    private fun patchDue(authed: RestTestClient, itemId: String, due: String) = patch(authed, itemId, mapOf("dueDate" to due))

    @Nested
    inner class autoReschedule {
        @Test
        fun `真值表1——前置 due 后移 1 天后继 start 与 due 同平移`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            depend(authed, b, a)

            val resp = patchDue(authed, a, "2026-09-11")

            val bd = detail(authed, b)
            assertEquals("2026-09-12T00:00", bd["startDate"].asText())
            assertEquals("2026-09-13T23:59:59", bd["dueDate"].asText())
            assertTrue(resp["warnings"].any { it.asText().contains("后继联动") })
        }

        @Test
        fun `真值表2——due 前移为负差值后继前移`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            depend(authed, b, a)
            patchDue(authed, a, "2026-09-08")
            val bd = detail(authed, b)
            assertEquals("2026-09-09T00:00", bd["startDate"].asText())
            assertEquals("2026-09-10T23:59:59", bd["dueDate"].asText())
        }

        @Test
        fun `真值表3——A→B→C 级联连锁平移`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            val c = newItem(authed, "C", "2026-09-13", "2026-09-14")
            depend(authed, b, a)
            depend(authed, c, b)
            patchDue(authed, a, "2026-09-12")
            assertEquals("2026-09-13T00:00", detail(authed, b)["startDate"].asText())
            assertEquals("2026-09-14T23:59:59", detail(authed, b)["dueDate"].asText())
            assertEquals("2026-09-15T00:00", detail(authed, c)["startDate"].asText())
            assertEquals("2026-09-16T23:59:59", detail(authed, c)["dueDate"].asText())
        }

        @Test
        fun `真值表4——未排期占位后继跳过不炸`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B") // 无日期占位
            depend(authed, b, a)
            patchDue(authed, a, "2026-09-12")
            assertTrue(detail(authed, b)["startDate"].isNull())
            assertTrue(detail(authed, b)["dueDate"].isNull())
        }

        @Test
        fun `真值表6——无依赖的行不动`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            patchDue(authed, a, "2026-09-12")
            assertEquals("2026-09-11T00:00", detail(authed, b)["startDate"].asText())
        }

        @Test
        fun `真值表8——due 清除不触发联动`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            depend(authed, b, a)
            patch(authed, a, mapOf("dueDate" to ""))
            assertEquals("2026-09-11T00:00", detail(authed, b)["startDate"].asText())
        }

        @Test
        fun `真值表5——后继只有 due 无 start 仅平移 due`() {
            val authed = setup()
            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", due = "2026-09-12")
            depend(authed, b, a)
            patchDue(authed, a, "2026-09-12")
            val bd = detail(authed, b)
            assertTrue(bd["startDate"].isNull())
            assertEquals("2026-09-14T23:59:59", bd["dueDate"].asText())
        }

        @Test
        fun `留痕与通知——auto_rescheduled 活动落库、指派人收通知`() {
            val authed = setup()
            authed
                .post()
                .uri("/api/members")
                .body(mapOf("displayName" to "小李"))
                .exchange()
                .expectStatus()
                .isCreated()
            val members = jdbc.queryForList("select id, object_id, display_name, username from member")
            val xiaoLi = members.first { it["display_name"] == "小李" }
            addPoolMember(authed, "CHE", xiaoLi["object_id"].toString())

            val a = newItem(authed, "A", "2026-09-01", "2026-09-10")
            val b = newItem(authed, "B", "2026-09-11", "2026-09-12")
            authed
                .put()
                .uri("/api/items/$b/assignee")
                .body(mapOf("assigneeItemId" to xiaoLi["object_id"].toString()))
                .exchange()
                .expectStatus()
                .isOk()
            depend(authed, b, a)

            patchDue(authed, a, "2026-09-12")

            val acts =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/items/$b/activity")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            val kinds = acts.map { it["kind"].asText() }
            assertTrue(kinds.contains("auto_rescheduled"))

            val notifs =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/notifications")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            // 当前认证用户 = me(触发者,排除);通知落库以小李视角验证——直接查库
            val rows = jdbc.queryForList("select kind from notification where kind = 'auto_rescheduled'")
            assertEquals(1, rows.size)
        }
    }
}
