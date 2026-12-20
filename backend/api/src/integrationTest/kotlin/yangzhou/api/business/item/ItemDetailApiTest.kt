package yangzhou.api.business.item

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-580 S3(spec 0344):`GET /api/items/{id}/detail?include=…` 首屏聚合。
 * 断言 = 各段与同名既有端点的响应一致(纯聚合),缺省只返票本体,未知 include 400。
 */
class ItemDetailApiTest : AbstractApiTest() {
    private fun getJson(
        authed: RestTestClient,
        uri: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(uri)
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Test
    fun `缺省 include 为空只返票本体`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DET")
        val itemId = createItem(authed, "DET", "票")["itemId"].asText()

        val detail = getJson(authed, "/api/items/$itemId/detail")

        assertEquals(itemId, detail["item"]["itemId"].asText())
        assertEquals(getJson(authed, "/api/items/$itemId"), detail["item"])
        assertTrue(!detail.has("comments"), "未请求的段不得出现")
        assertTrue(!detail.has("nav"))
    }

    @Test
    fun `各段与既有端点一致`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DET")
        val itemId = createItem(authed, "DET", "票", estimate = true)["itemId"].asText()
        createItem(authed, "DET", "子票", parentItemId = itemId)
        authed
            .post()
            .uri("/api/items/$itemId/comments")
            .body(mapOf("body" to "一条评论"))
            .exchange()
            .expectStatus()
            .isCreated()

        val includes = "comments,attachments,checklist,dependencies,time,release,subitems,nav"
        val detail = getJson(authed, "/api/items/$itemId/detail?include=$includes")

        assertEquals(getJson(authed, "/api/items/$itemId/comments"), detail["comments"])
        assertEquals(getJson(authed, "/api/items/$itemId/attachments"), detail["attachments"])
        assertEquals(getJson(authed, "/api/items/$itemId/checklist"), detail["checklist"])
        assertEquals(getJson(authed, "/api/items/$itemId/dependencies"), detail["dependencies"])
        assertEquals(getJson(authed, "/api/items/$itemId/time-entries"), detail["time"])
        assertEquals(getJson(authed, "/api/items/$itemId/release-membership")["releaseId"], detail["release"]["releaseId"])
        assertEquals(getJson(authed, "/api/projects/DET/releases"), detail["release"]["releases"])
        assertEquals(1, detail["comments"].size())
    }

    @Test
    fun `subitems 是项目全量票的 6 字段轻量投影`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DET")
        val itemId = createItem(authed, "DET", "票")["itemId"].asText()
        val childId = createItem(authed, "DET", "子票", parentItemId = itemId)["itemId"].asText()
        createItem(authed, "DET", "无父子项") // 编号直达/子树处置要看全量,非只有直接子

        val index = getJson(authed, "/api/items/$itemId/detail?include=subitems")["subitems"]

        assertEquals(3, index.size())
        assertEquals(
            listOf("itemId", "number", "overdue", "parentItemId", "status", "title"),
            index[0].fieldNames().asSequence().toList().sorted(),
        )
        val child = index.first { it["itemId"].asText() == childId }
        assertEquals(itemId, child["parentItemId"].asText())
        assertEquals("子票", child["title"].asText())
    }

    @Test
    fun `nav 取 backlog 桶的数据（排序过滤留在客户端）`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DET", seedSprint = false)
        val itemId = createItem(authed, "DET", "票")["itemId"].asText()

        val nav = getJson(authed, "/api/items/$itemId/detail?include=nav")["nav"]

        assertEquals("backlog", nav["source"].asText())
        // YPJ-600(spec 0359):nav 桶与看板同为卡片投影(23 字段),与 backlog 全量同 id 同序
        val backlog = getJson(authed, "/api/projects/DET/backlog")
        assertEquals(backlog.map { it["itemId"].asText() }, nav["items"].map { it["itemId"].asText() })
        assertTrue(nav["items"].any { it["itemId"].asText() == itemId })
        assertTrue(!nav["items"][0].has("description"), "nav 桶应为卡片投影")
    }

    @Test
    fun `未知 include 400 并点名`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DET")
        val itemId = createItem(authed, "DET", "票")["itemId"].asText()

        val r =
            authed
                .get()
                .uri("/api/items/$itemId/detail?include=comments,bogus")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue("bogus" in r, r)
    }
}
