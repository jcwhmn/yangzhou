package yangzhou.api.general

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.client.EntityExchangeResult
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * YPJ-593(spec 0362 §5):条件 GET 黑盒——200 带 ETag / 命中 304 无体 / 写后换版本 / 投影隔离 / 弱比较。
 * 写后换版本每例覆盖 §3 一张表:item、item_attribute、time_entry、item_group_member、status、board_item_order。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConditionalGetApiTest : AbstractApiTest() {
    private fun fetch(
        authed: RestTestClient,
        uri: String,
        ifNoneMatch: String? = null,
    ): EntityExchangeResult<String> = authed
        .get()
        .uri(uri)
        .let { if (ifNoneMatch != null) it.header("If-None-Match", ifNoneMatch) else it }
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun etag(result: EntityExchangeResult<String>): String {
        val header = result.responseHeaders.getFirst("ETag")
        assertNotNull(header, "响应必须带 ETag")
        assertTrue(header.startsWith("W/\""), "弱校验格式,实际 $header")
        return header
    }

    /** YPJ-606(spec 0368 §1):无头不再回 ETag——占位头(必不命中)引导取新鲜 ETag。 */
    private fun freshEtag(
        authed: RestTestClient,
        uri: String,
    ): String = etag(fetch(authed, uri, "W/\"init\""))

    private fun projectStatuses(
        authed: RestTestClient,
        key: String,
    ) = json.readTree(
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

    @Nested
    inner class items {
        @Test
        fun `should 200 with etag then 304 with empty body`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EG1", seedSprint = false)
            createItem(authed, "EG1", "票一")

            val first = fetch(authed, "/api/projects/EG1/items", "W/\"init\"")
            assertEquals(200, first.status.value())
            assertTrue(first.responseBody!!.contains("票一"))
            assertTrue(first.responseHeaders.getFirst("Cache-Control")!!.contains("no-store"))
            val tag = etag(first)
            val second = fetch(authed, "/api/projects/EG1/items", tag)
            assertEquals(304, second.status.value())
            assertTrue(second.responseBody.isNullOrEmpty(), "304 必须无体")
            assertEquals(tag, etag(second))
        }

        @Test
        fun `should 200 without etag when headless`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EG6", seedSprint = false)
            createItem(authed, "EG6", "票一")
            val result = fetch(authed, "/api/projects/EG6/items")
            assertEquals(200, result.status.value())
            assertNull(result.responseHeaders.getFirst("ETag"), "无头 200 不带 ETag(spec 0368 契约变更)")
            assertTrue(result.responseBody!!.contains("票一"))
            assertTrue(result.responseHeaders.getFirst("Cache-Control")!!.contains("no-store"))

            val guided = fetch(authed, "/api/projects/EG6/items", "W/\"init\"")
            assertEquals(200, guided.status.value(), "占位头必不命中")
            assertTrue(guided.responseHeaders.getFirst("ETag")!!.startsWith("W/\""))
        }

        @Test
        fun `should change etag after item update`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EG2", seedSprint = false)
            createItem(authed, "EG2", "票一")
            val tag = freshEtag(authed, "/api/projects/EG2/items")
            val itemId =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/EG2/items")
                        .exchange()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )[0]["itemId"].asText()

            authed.patch().uri("/api/items/$itemId").body(mapOf("title" to "票一改名")).exchange().expectStatus().isOk()

            val after = fetch(authed, "/api/projects/EG2/items", tag)
            assertEquals(200, after.status.value(), "旧 ETag 不许命中")
            assertTrue(etag(after) != tag)
        }

        @Test
        fun `should change etag after attribute timeentry membership and status writes`() {
            val authed = bootstrapAndAuth()
            val project = createProject(authed, "EG3")
            val sprintGroupId =
                json
                    .readTree(
                        authed
                            .post()
                            .uri("/api/projects/EG3/groups")
                            .body(mapOf("typeKey" to "sprint", "name" to "冲刺一"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["groupId"].asText()
            val created = createItem(authed, "EG3", "票一")
            val itemId = created["itemId"].asText()

            var tag = freshEtag(authed, "/api/projects/EG3/items")

            authed
                .post()
                .uri("/api/attributes")
                .body(mapOf("name" to "模块", "kind" to "custom"))
                .exchange()
                .expectStatus()
                .isCreated()
            authed
                .put()
                .uri("/api/items/$itemId/attributes")
                .body(mapOf("values" to listOf(mapOf("attribute" to "模块", "value" to "值一"))))
                .exchange()
                .expectStatus()
                .isOk()
            var next = fetch(authed, "/api/projects/EG3/items", tag)
            assertEquals(200, next.status.value(), "属性写后旧 ETag 不该命中")
            tag = etag(next)

            authed
                .post()
                .uri("/api/items/$itemId/time-entries")
                .body(mapOf("minutes" to 90, "note" to "补录"))
                .exchange()
                .expectStatus()
                .isCreated()
            next = fetch(authed, "/api/projects/EG3/items", tag)
            assertEquals(200, next.status.value(), "工时写后旧 ETag 不该命中")
            tag = etag(next)

            authed
                .put()
                .uri("/api/items/$itemId/group-membership")
                .body(mapOf("groupId" to sprintGroupId, "groupType" to "sprint"))
                .exchange()
                .expectStatus()
                .isOk()
            next = fetch(authed, "/api/projects/EG3/items", tag)
            assertEquals(200, next.status.value(), "归属写后旧 ETag 不该命中")
            tag = etag(next)

            val statusId = projectStatuses(authed, "EG3")[0]["statusId"].asText()
            authed.patch().uri("/api/statuses/$statusId").body(mapOf("name" to "待办改名")).exchange().expectStatus().isOk()
            next = fetch(authed, "/api/projects/EG3/items", tag)
            assertEquals(200, next.status.value(), "状态改名后旧 ETag 不该命中")
            assertTrue(etag(next) != tag)
        }

        @Test
        fun `should isolate nav projection etag`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EG4", seedSprint = false)
            createItem(authed, "EG4", "票一")
            val navTag = freshEtag(authed, "/api/projects/EG4/items?view=nav")

            // 全量 ETag 打 nav → 不命中(投影标记不同)
            val fullTag = freshEtag(authed, "/api/projects/EG4/items")
            assertTrue(fullTag != navTag)
            assertEquals(200, fetch(authed, "/api/projects/EG4/items?view=nav", fullTag).status.value())
            assertEquals(304, fetch(authed, "/api/projects/EG4/items?view=nav", navTag).status.value())
        }

        @Test
        fun `should compare weakly and accept comma separated values`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EG5", seedSprint = false)
            createItem(authed, "EG5", "票一")
            val tag = freshEtag(authed, "/api/projects/EG5/items")
            val strong = tag.removePrefix("W/")

            assertEquals(304, fetch(authed, "/api/projects/EG5/items", strong).status.value(), "强格式也按弱比较命中")
            assertEquals(304, fetch(authed, "/api/projects/EG5/items", "\"other\", $tag").status.value(), "逗号多值任一命中")
            assertEquals(304, fetch(authed, "/api/projects/EG5/items", "*").status.value())
            assertEquals(200, fetch(authed, "/api/projects/EG5/items", "\"nomatch\"").status.value())
        }

        @Test
        fun `should not add etag to not found project`() {
            val authed = bootstrapAndAuth()
            val result = fetch(authed, "/api/projects/NOPE/items")
            assertEquals(404, result.status.value())
            assertNull(result.responseHeaders.getFirst("ETag"))
        }
    }

    @Nested
    inner class board {
        @Test
        fun `should 304 when unchanged and change after board order move`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "EGB")
            val groupId =
                json
                    .readTree(
                        authed
                            .post()
                            .uri("/api/projects/EGB/groups")
                            .body(mapOf("typeKey" to "sprint", "name" to "冲刺一"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["groupId"].asText()
            authed.post().uri("/api/projects/EGB/groups/$groupId/actions/start").exchange().expectStatus().isOk()
            val a = createItem(authed, "EGB", "票A", estimate = true)["itemId"].asText()
            createItem(authed, "EGB", "票B", estimate = true)["itemId"].asText()
            for (id in listOf(a, createItem(authed, "EGB", "票C", estimate = true)["itemId"].asText())) {
                authed
                    .put()
                    .uri("/api/items/$id/group-membership")
                    .body(mapOf("groupId" to groupId, "groupType" to "sprint"))
                    .exchange()
                    .expectStatus()
                    .isOk()
            }

            val first = fetch(authed, "/api/projects/EGB/board")
            assertEquals(200, first.status.value())
            assertNull(first.responseHeaders.getFirst("ETag"), "board 无头 200 同样无 ETag(spec 0368)")
            val tag = freshEtag(authed, "/api/projects/EGB/board")
            assertEquals(304, fetch(authed, "/api/projects/EGB/board", tag).status.value())

            authed
                .post()
                .uri("/api/projects/EGB/board-order/move")
                .body(mapOf("itemId" to a, "dir" to "down"))
                .exchange()
                .expectStatus()
                .isOk()

            val after = fetch(authed, "/api/projects/EGB/board", tag)
            assertEquals(200, after.status.value(), "挪板序后旧 ETag 不该命中")
            assertTrue(etag(after) != tag)
        }
    }
}
