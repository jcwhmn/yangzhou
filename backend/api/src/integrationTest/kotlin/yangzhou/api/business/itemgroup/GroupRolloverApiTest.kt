package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * spec 0237(YPJ-116):一键开始并收尾——actions/start 携 {closeActive, carryOver} 单事务完成
 * 「新组激活 + 旧 active 同型组收尾 completed + 非终态成员迁移」;确认制(无 body 409)、rollover 留痕(timeline)。
 */
class GroupRolloverApiTest : AbstractApiTest() {

    private fun createSprint(
        authed: RestTestClient,
        key: String,
        name: String,
    ): JsonNode {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/groups")
                .body(mapOf("typeKey" to "sprint", "name" to name))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)
    }

    private fun start(
        authed: RestTestClient,
        key: String,
        groupId: String,
        body: Map<String, Any?>?,
    ) = authed
        .post()
        .uri("/api/projects/$key/groups/$groupId/actions/start")
        .let { if (body == null) it else it.body(body) }
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        groupId: String?,
        groupType: String? = null,
    ) = authed
        .put()
        .uri("/api/items/$itemId/group-membership")
        .body(mapOf("groupId" to groupId, "groupType" to groupType))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun get(
        authed: RestTestClient,
        path: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(path)
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun moveToDone(
        authed: RestTestClient,
        key: String,
        itemId: String,
    ) {
        val doneId = get(authed, "/api/projects/$key")["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()
        val r =
            authed
                .patch()
                .uri("/api/items/$itemId")
                .body(mapOf("statusItemId" to doneId))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, r.status.value(), r.responseBody)
    }

    /** 组成员编号集(成员归属断言用)。 */
    private fun memberNumbers(
        authed: RestTestClient,
        key: String,
        groupId: String,
    ): Set<String> = get(authed, "/api/projects/$key/groups/$groupId/items").map { it["number"].asText() }.toSet()

    @Nested
    inner class action {
        @Test
        fun `should ignore rollover body when no other active sprint exists`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            val r = start(authed, "ROL", s1["groupId"].asText(), mapOf("closeActive" to true, "carryOver" to "to-new"))
            assertEquals(200, r.status.value(), r.responseBody)
            assertEquals("active", json.readTree(r.responseBody!!)["status"].asText())
        }

        @Test
        fun `should 409 when other active sprint exists and body missing`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            assertEquals(200, start(authed, "ROL", s1["groupId"].asText(), null).status.value())
            val s2 = createSprint(authed, "ROL", "S2")
            val r = start(authed, "ROL", s2["groupId"].asText(), null)
            assertEquals(409, r.status.value(), r.responseBody)
            assertTrue(r.responseBody!!.contains("closeActive"), r.responseBody)
        }

        @Test
        fun `should close old sprint and move unfinished members into new sprint`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            val s1id = s1["groupId"].asText()
            assertEquals(200, start(authed, "ROL", s1id, null).status.value())
            val i1 = createItem(authed, "ROL", "未完成票", estimate = true)["itemId"].asText()
            val i2 = createItem(authed, "ROL", "已完成票", estimate = true)["itemId"].asText()
            assign(authed, i1, s1id, "sprint")
            assign(authed, i2, s1id, "sprint")
            moveToDone(authed, "ROL", i2)

            val s2 = createSprint(authed, "ROL", "S2")
            val s2id = s2["groupId"].asText()
            val r = start(authed, "ROL", s2id, mapOf("closeActive" to true, "carryOver" to "to-new"))
            assertEquals(200, r.status.value(), r.responseBody)
            assertEquals("active", json.readTree(r.responseBody!!)["status"].asText())
            assertEquals("completed", get(authed, "/api/projects/ROL/groups/$s1id")["status"].asText())
            assertEquals(setOf("ROL-1"), memberNumbers(authed, "ROL", s2id)) // 未完成迁入
            assertEquals(setOf("ROL-2"), memberNumbers(authed, "ROL", s1id)) // 已完成留历史段
            // 留痕:新旧组 timeline 各有成员行 + 旧组收尾史行
            val s2rows = get(authed, "/api/projects/ROL/groups/$s2id/timeline")
            assertTrue(s2rows.any { it["action"].asText() == "join" && it["itemTitle"].asText() == "未完成票" })
            val s1rows = get(authed, "/api/projects/ROL/groups/$s1id/timeline")
            assertTrue(s1rows.any { it["action"].asText() == "leave" && it["itemTitle"].asText() == "未完成票" })
            assertTrue(s1rows.any { it["kind"].asText() == "status" && it["to"].asText() == "completed" })
            // YPJ-387(spec 0270):收尾聚合行(携带 1 条 → S2)
            val closure =
                (0 until s1rows.size()).map { s1rows[it] }
                    .firstOrNull { it["kind"].asText() == "group" && it["action"].asText() == "closure" }
            assertEquals("1", closure?.get("from")?.asText())
            assertEquals("S2", closure?.get("to")?.asText())
            assertEquals("me", closure?.get("actor")?.asText())
        }

        @Test
        fun `should move unfinished members to backlog on to-backlog`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            val s1id = s1["groupId"].asText()
            assertEquals(200, start(authed, "ROL", s1id, null).status.value())
            val i1 = createItem(authed, "ROL", "回池票", estimate = true)["itemId"].asText()
            assign(authed, i1, s1id, "sprint")

            val s2 = createSprint(authed, "ROL", "S2")
            val r = start(authed, "ROL", s2["groupId"].asText(), mapOf("closeActive" to true, "carryOver" to "to-backlog"))
            assertEquals(200, r.status.value(), r.responseBody)
            assertEquals("completed", get(authed, "/api/projects/ROL/groups/$s1id")["status"].asText())
            assertTrue(memberNumbers(authed, "ROL", s1["groupId"].asText()).isEmpty())
            val backlog = get(authed, "/api/projects/ROL/backlog").map { it["number"].asText() }
            assertTrue("ROL-1" in backlog, backlog.toString())
        }

        @Test
        fun `should 400 on carryOver keep since completed sprint must be free of open members`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            val s1id = s1["groupId"].asText()
            assertEquals(200, start(authed, "ROL", s1id, null).status.value())
            val i1 = createItem(authed, "ROL", "留守票", estimate = true)["itemId"].asText()
            assign(authed, i1, s1id, "sprint")

            val s2 = createSprint(authed, "ROL", "S2")
            val s2id = s2["groupId"].asText()
            // spec 0261(YPJ-403):keep = 有意留非终态在已完成组 → 与不变量互斥,值作废
            val r = start(authed, "ROL", s2id, mapOf("closeActive" to true, "carryOver" to "keep"))
            assertEquals(400, r.status.value(), r.responseBody)
            assertEquals("active", get(authed, "/api/projects/ROL/groups/$s1id")["status"].asText())
            assertEquals("planned", get(authed, "/api/projects/ROL/groups/$s2id")["status"].asText())
            assertEquals(setOf("ROL-1"), memberNumbers(authed, "ROL", s1id))
        }

        @Test
        fun `should 400 when closeActive false with carryOver`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            val s1 = createSprint(authed, "ROL", "S1")
            assertEquals(200, start(authed, "ROL", s1["groupId"].asText(), null).status.value())
            val s2 = createSprint(authed, "ROL", "S2")
            val s2id = s2["groupId"].asText()
            val r = start(authed, "ROL", s2id, mapOf("closeActive" to false, "carryOver" to "to-new"))
            assertEquals(400, r.status.value(), r.responseBody)
            assertEquals("planned", get(authed, "/api/projects/ROL/groups/$s2id")["status"].asText())
            assertEquals("active", get(authed, "/api/projects/ROL/groups/${s1["groupId"].asText()}")["status"].asText())
        }

        @Test
        fun `should 409 when old sprint workflow has no final edge`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "ROL")
            // active 出边清空 → 旧组无收尾出边(0115 全量替换)
            val wf =
                authed
                    .put()
                    .uri("/api/projects/ROL/group-types/sprint/workflow")
                    .body(
                        listOf(
                            mapOf("name" to "planned", "transitions" to listOf(mapOf("function" to "start", "target" to "active"))),
                            mapOf("name" to "active", "transitions" to emptyList<Map<String, String>>()),
                            mapOf("name" to "completed", "transitions" to listOf(mapOf("function" to "reopen", "target" to "active"))),
                        ),
                    )
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
            assertEquals(200, wf.status.value(), wf.responseBody)
            val s1 = createSprint(authed, "ROL", "S1")
            assertEquals(200, start(authed, "ROL", s1["groupId"].asText(), null).status.value())
            val s2 = createSprint(authed, "ROL", "S2")
            val s2id = s2["groupId"].asText()
            val r = start(authed, "ROL", s2id, mapOf("closeActive" to true, "carryOver" to "to-new"))
            assertEquals(409, r.status.value(), r.responseBody)
            // 单事务回滚:新组不得已被激活,旧组保持 active
            assertEquals("planned", get(authed, "/api/projects/ROL/groups/$s2id")["status"].asText())
            assertEquals("active", get(authed, "/api/projects/ROL/groups/${s1["groupId"].asText()}")["status"].asText())
        }
    }
}
