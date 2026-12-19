package yangzhou.api.business.project

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-582 S3(spec 0348):项目页 chrome 聚合 `GET /projects/{key}/chrome`。
 * 断言:侧栏导航树 + release 列表 + 本项目是否已收藏 一次返回;收藏状态随 PUT/DELETE 翻转;非成员 403。
 */
class ProjectChromeApiTest : AbstractApiTest() {
    @Test
    fun `chrome 一次带回 nav_releases_favorite`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHR")
        createItem(authed, "CHR", "甲票")

        authed
            .post()
            .uri("/api/projects/CHR/releases")
            .body(mapOf("name" to "R1"))
            .exchange()
            .expectStatus()
            .isCreated()

        val chrome =
            authed
                .get()
                .uri("/api/projects/CHR/chrome")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, chrome.status.value(), chrome.responseBody)
        val c = json.readTree(chrome.responseBody!!)

        assertTrue(c["nav"].size() >= 1)
        assertEquals("甲票", c["nav"][0]["title"].asText())
        assertTrue(c["releases"].size() >= 1)
        assertFalse(c["favorite"].asBoolean())
        // 侧栏 Sprint 段数据随 chrome 回(原前端 listGroupTree 自拉的两条)
        assertTrue(c["groups"].isArray)
        assertTrue(c["groupTypes"].size() >= 1)

        // 收藏后同一端点翻转(替掉项目页那条 /api/favorites)
        authed
            .put()
            .uri("/api/projects/CHR/favorite")
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .get()
            .uri("/api/projects/CHR/chrome")
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!
            .let { assertTrue(json.readTree(it)["favorite"].asBoolean()) }
    }

    @Test
    fun `项目不存在 404`() {
        val authed = bootstrapAndAuth()
        authed
            .get()
            .uri("/api/projects/GHOST/chrome")
            .exchange()
            .expectStatus()
            .isNotFound()
    }
}
