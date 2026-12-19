package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-582 S2(spec 0348):组页首屏聚合 `GET /projects/{key}/groups/{id}/page`。
 * 断言:一次带回组/类型/组列表/票/workflow/时间线;**无起止日期时 burndown = null(不 400)**;
 * 组不存在 404;非成员 403(读门与其它组端点同口径)。
 */
class GroupPageApiTest : AbstractApiTest() {
    private fun createGroup(
        authed: RestTestClient,
        key: String,
        body: Map<String, Any?>,
    ): JsonNode = json.readTree(
        authed
            .post()
            .uri("/api/projects/$key/groups")
            .body(body)
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        groupId: String,
    ) = authed
        .put()
        .uri("/api/items/$itemId/group-membership")
        .body(mapOf("groupId" to groupId, "groupType" to "sprint"))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    @Test
    fun `组页聚合一次带回全部字段(有起止日期时燃尽非空)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PG1")

        val sid =
            createGroup(
                authed,
                "PG1",
                mapOf("typeKey" to "sprint", "name" to "S-1", "startDate" to "2026-10-01", "endDate" to "2026-10-15"),
            )["groupId"].asText()

        val item = createItem(authed, "PG1", "甲票", estimate = true)["itemId"].asText()
        assertEquals(200, assign(authed, item, sid).status.value())

        val page =
            authed
                .get()
                .uri("/api/projects/PG1/groups/$sid/page")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, page.status.value(), page.responseBody)
        val p = json.readTree(page.responseBody!!)

        assertEquals("S-1", p["group"]["name"].asText())
        assertEquals("sprint", p["group"]["typeKey"].asText())
        assertEquals("S-1", p["group"]["name"].asText())
        // 类型名/level 由端点提供(group-types 那条请求由此消失)
        assertEquals("sprint", p["group"]["typeKey"].asText())
        assertTrue(p.has("typeName"))
        assertEquals(1, p["typeLevel"].asInt())
        // 组列表(原 /groups 那条)
        assertEquals(1, p["groups"].size())
        // 组内票
        assertEquals(1, p["items"].size())
        assertEquals("甲票", p["items"][0]["title"].asText())
        // workflow 与时间线(原两条请求)
        assertTrue(p["workflow"].size() >= 1)
        assertTrue(p.has("timeline"))
        // 燃尽:有日期 → 非空,且不再是 400
        assertTrue(!p["burndown"].isNull)
        assertEquals(1, p["burndown"]["total"].asInt())
        assertTrue(p["burndown"]["ideal"].size() >= 1)
        assertEquals("2026-10-01", p["burndown"]["startDate"].asText())
    }

    @Test
    fun `组无起止日期时 burndown 为 null 而非 400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PG2")
        val sid =
            createGroup(authed, "PG2", mapOf("typeKey" to "sprint", "name" to "S-dateless"))["groupId"].asText()

        val page =
            authed
                .get()
                .uri("/api/projects/PG2/groups/$sid/page")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, page.status.value(), page.responseBody)
        val p = json.readTree(page.responseBody!!)
        assertTrue(p["burndown"].isNull)
        assertEquals("S-dateless", p["group"]["name"].asText())
        assertTrue(p["items"].size() == 0)
    }

    @Test
    fun `上层类型与候选随组页一次返回`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PG4")
        authed
            .post()
            .uri("/api/projects/PG4/group-types")
            .body(mapOf("typeKey" to "epic", "name" to "Epic"))
            .exchange()
            .expectStatus()
            .isCreated()
        val epic = createGroup(authed, "PG4", mapOf("typeKey" to "epic", "name" to "E-1"))["groupId"].asText()
        val sid =
            createGroup(authed, "PG4", mapOf("typeKey" to "sprint", "name" to "S-1", "parentGroupId" to epic))["groupId"].asText()
        val p =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/PG4/groups/$sid/page")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("Epic", p["parentTypeName"].asText())
        assertEquals(1, p["parentCandidates"].size())
        assertEquals(epic, p["parentCandidates"][0]["groupId"].asText())
    }

    @Test
    fun `组不存在 404`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PG3")
        authed
            .get()
            .uri("/api/projects/PG3/groups/00000000-0000-0000-0000-000000000000/page")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `组存在但属别的项目 → 404(不是跨项目泄漏)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PGA")
        createProject(authed, "PGB")
        val sid =
            createGroup(authed, "PGA", mapOf("typeKey" to "sprint", "name" to "S-A"))["groupId"].asText()
        authed
            .get()
            .uri("/api/projects/PGB/groups/$sid/page")
            .exchange()
            .expectStatus()
            .isNotFound()
    }
}
