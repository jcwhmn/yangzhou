package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * spec 0315(YPJ-464):主题/容量字段——**真实 DB 约束**覆盖(单测 mock 绕过 CHECK 曾漏
 * ck_group_activity_kind,dev 实测 409「数据约束冲突」;V104 扩值,本测防复发)。
 */
class GroupThemeCapacityApiTest : AbstractApiTest() {
    /** 建项目 + 补种 sprint 类型 + 登录,返回 authed。 */
    private fun newProj(key: String): RestTestClient {
        val authed = bootstrapAndAuth()
        createProject(authed, key)
        return authed
    }

    private fun createGroup(
        authed: RestTestClient,
        key: String,
        body: Map<String, Any?>,
    ): JsonNode {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/groups")
                .body(body)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)
    }

    private fun timeline(
        authed: RestTestClient,
        key: String,
        groupId: String,
    ): JsonNode {
        val r =
            authed
                .get()
                .uri("/api/projects/$key/groups/$groupId/timeline")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)
    }

    @Test
    fun `建组带主题与容量——回读一致`() {
        val authed = newProj("THEME")
        val g =
            createGroup(
                authed,
                "THEME",
                mapOf(
                    "typeKey" to "sprint",
                    "name" to "V1",
                    "theme" to "安全收口",
                    "capacityValue" to 120,
                    "capacityUnit" to "hour",
                ),
            )
        assertEquals("安全收口", g["theme"].asText())
        assertEquals(120.0, g["capacityValue"].asDouble())
        assertEquals("hour", g["capacityUnit"].asText())
    }

    @Test
    fun `start 动作带主题与容量——落库且时间线出现两条变更行`() {
        val authed = newProj("THEMES")
        val g = createGroup(authed, "THEMES", mapOf("typeKey" to "sprint", "name" to "V2"))
        assertTrue(g["theme"].isNull)

        val r =
            authed
                .post()
                .uri("/api/projects/THEMES/groups/${g["groupId"].asText()}/actions/start")
                .body(mapOf("closeActive" to false, "theme" to "test", "capacityValue" to 8, "capacityUnit" to "hour"))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, r.status.value(), r.responseBody)
        val started = json.readTree(r.responseBody!!)
        assertEquals("active", started["status"].asText())
        assertEquals("test", started["theme"].asText())
        assertEquals(8.0, started["capacityValue"].asDouble())

        val rows = timeline(authed, "THEMES", g["groupId"].asText())
        val kinds = rows.map { it["action"].asText() }.toSet()
        assertTrue("theme_changed" in kinds, "缺 theme_changed:$kinds")
        assertTrue("capacity_changed" in kinds, "缺 capacity_changed:$kinds")
    }

    @Test
    fun `非法容量单位——400`() {
        val authed = newProj("THEMEU")
        val r =
            authed
                .post()
                .uri("/api/projects/THEMEU/groups")
                .body(mapOf("typeKey" to "sprint", "name" to "V3", "capacityValue" to 1, "capacityUnit" to "week"))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(400, r.status.value(), r.responseBody)
    }

    @Test
    fun `PATCH 改主题——留 theme_changed 且容量不动`() {
        val authed = newProj("THEMEP")
        val g =
            createGroup(
                authed,
                "THEMEP",
                mapOf("typeKey" to "sprint", "name" to "V4", "theme" to "旧", "capacityValue" to 40, "capacityUnit" to "hour"),
            )
        val r =
            authed
                .patch()
                .uri("/api/projects/THEMEP/groups/${g["groupId"].asText()}")
                .body(mapOf("theme" to "新"))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, r.status.value(), r.responseBody)
        val patched = json.readTree(r.responseBody!!)
        assertEquals("新", patched["theme"].asText())
        assertEquals(40.0, patched["capacityValue"].asDouble())

        val rows = timeline(authed, "THEMEP", g["groupId"].asText())
        assertTrue(rows.any { it["action"].asText() == "theme_changed" && it["to"].asText() == "新" })
    }
}
