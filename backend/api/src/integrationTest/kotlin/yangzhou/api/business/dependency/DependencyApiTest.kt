package yangzhou.api.business.dependency

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Nested
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** JCW-131:V9-S3 依赖黑盒(增删查/自依赖/成环/重复/blocked 标识)。 */
class DependencyApiTest : AbstractApiTest() {
    private fun setup(): Triple<org.springframework.test.web.servlet.client.RestTestClient, String, String> {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x")["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y")["itemId"].asText()
        return Triple(authed, i1, i2)
    }

    private fun deps(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId/dependencies")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Test
    fun `增删查——blocked 标识随终态翻转`() {
        val (authed, i1, i2) = setup()

        authed
            .post()
            .uri("/api/items/$i1/dependencies")
            .body(mapOf("dependsOnItemId" to i2))
            .exchange()
            .expectStatus()
            .isCreated()

        val list = deps(authed, i1)
        assertEquals(1, list["dependencies"].size())
        assertEquals("CHE-2", list["dependencies"][0]["number"].asText())
        assertTrue(list["blocked"].asBoolean()) // 依赖 y 未终态

        // y 到终态 → i1 不再被阻塞(先指派 y:开工须有主)
        val meId =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/members")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                ).first { !it["virtual"].asBoolean() }["memberId"]
                .asText()
        authed
            .put()
            .uri("/api/items/$i2/assignee")
            .body(mapOf("assigneeItemId" to meId))
            .exchange()
            .expectStatus()
            .isOk()
        val yStatuses =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/CHE")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["statuses"]
        authed
            .patch()
            .uri("/api/items/$i2")
            .body(mapOf("statusItemId" to yStatuses[4]["statusId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()

        val after = deps(authed, i1)
        assertTrue(after["dependencies"][0]["final"].asBoolean())
        assertTrue(!after["blocked"].asBoolean())

        // 删除
        val rowId = after["dependencies"][0]["dependencyItemId"].asText()
        authed
            .delete()
            .uri("/api/dependencies/$rowId")
            .exchange()
            .expectStatus()
            .isNoContent()
        assertEquals(0, deps(authed, i1)["dependencies"].size())
    }

    @Test
    fun `自依赖与跨项目 400——重复 409——成环 400`() {
        val (authed, i1, i2) = setup()

        // 自依赖
        authed
            .post()
            .uri("/api/items/$i1/dependencies")
            .body(mapOf("dependsOnItemId" to i1))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 跨项目
        createProject(authed, "SEC")
        val other = createItem(authed, "SEC", "z")["itemId"].asText()
        authed
            .post()
            .uri("/api/items/$i1/dependencies")
            .body(mapOf("dependsOnItemId" to other))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 正常 + 重复
        authed
            .post()
            .uri("/api/items/$i1/dependencies")
            .body(mapOf("dependsOnItemId" to i2))
            .exchange()
            .expectStatus()
            .isCreated()
        authed
            .post()
            .uri("/api/items/$i1/dependencies")
            .body(mapOf("dependsOnItemId" to i2))
            .exchange()
            .expectStatus()
            .isEqualTo(409)

        // 成环:i2 依赖 i1(此时 i1 已依赖 i2)→ 400
        authed
            .post()
            .uri("/api/items/$i2/dependencies")
            .body(mapOf("dependsOnItemId" to i1))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 看板 blocked 标识
        val board =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/CHE/items")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val x = board.first { it["title"].asText() == "x" }
        assertTrue(x["blocked"].asBoolean())
    }

    @Nested
    inner class blockedGate {
        // YPJ-472(spec 0290 §4.1):窄口径开工闸——拉入/迁非终态 409,迁终态/整理豁免,解锁零手工

        private fun setupBlocked(): Quadruple<org.springframework.test.web.servlet.client.RestTestClient, String, String, JsonNode> {
            val authed = bootstrapAndAuth()
            createProject(authed, "CHE")
            // 拉入需 active sprint(有组项目二元模型,spec 0117):建并激活一个
            val gid =
                json
                    .readTree(
                        authed
                            .post()
                            .uri("/api/projects/CHE/groups")
                            .body(mapOf("typeKey" to "sprint", "name" to "S1"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["groupId"]
                    .asText()
            authed
                .post()
                .uri("/api/projects/CHE/groups/$gid/actions/start")
                .exchange()
                .expectStatus()
                .isOk()
            val i1 = createItem(authed, "CHE", "依赖方 x")["itemId"].asText()
            val i2 = createItem(authed, "CHE", "前置 y")["itemId"].asText()
            authed
                .post()
                .uri("/api/items/$i1/dependencies")
                .body(mapOf("dependsOnItemId" to i2))
                .exchange()
                .expectStatus()
                .isCreated()
            val statuses =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/CHE")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["statuses"]
            return Quadruple(authed, i1, i2, statuses)
        }

        private fun pullOnBoard(
            authed: org.springframework.test.web.servlet.client.RestTestClient,
            itemId: String,
        ) = authed
            .put()
            .uri("/api/items/$itemId/board-membership")
            .body(mapOf("onBoard" to true))
            .exchange()

        @Test
        fun `无依赖拉入 200`() {
            val (authed, _, i2, _) = setupBlocked()
            // i2 无依赖:拉入放行
            pullOnBoard(authed, i2).expectStatus().isOk()
        }

        @Test
        fun `有未完成前置拉入 409 且 message 含前置编号`() {
            val (authed, i1, _, _) = setupBlocked()
            val result = pullOnBoard(authed, i1).expectStatus().isEqualTo(409)
            val body = json.readTree(result.expectBody(String::class.java).returnResult().responseBody!!)
            assertTrue(body["message"].asText().contains("CHE-2"))
        }

        @Test
        fun `有未完成前置迁非终态 409`() {
            val (authed, i1, _, statuses) = setupBlocked()
            authed
                .patch()
                .uri("/api/items/$i1")
                .body(mapOf("statusItemId" to statuses[1]["statusId"].asText())) // In Progress
                .exchange()
                .expectStatus()
                .isEqualTo(409)
        }

        @Test
        fun `有未完成前置迁终态放行——窄口径豁免`() {
            val (authed, i1, _, statuses) = setupBlocked()
            authed
                .patch()
                .uri("/api/items/$i1")
                .body(mapOf("statusItemId" to statuses[4]["statusId"].asText())) // Done
                .exchange()
                .expectStatus()
                .isOk()
        }

        @Test
        fun `前置完成后拉入与迁非终态解锁——零手工`() {
            val (authed, i1, i2, statuses) = setupBlocked()
            val meId = meMemberId(authed)
            // i1 与 y 都要先有主(开工须有主 V4-S3,既有规则)
            authed
                .put()
                .uri("/api/items/$i1/assignee")
                .body(mapOf("assigneeItemId" to meId))
                .exchange()
                .expectStatus()
                .isOk()
            authed
                .put()
                .uri("/api/items/$i2/assignee")
                .body(mapOf("assigneeItemId" to meId))
                .exchange()
                .expectStatus()
                .isOk()
            authed
                .patch()
                .uri("/api/items/$i2")
                .body(mapOf("statusItemId" to statuses[4]["statusId"].asText()))
                .exchange()
                .expectStatus()
                .isOk()
            pullOnBoard(authed, i1).expectStatus().isOk()
            authed
                .patch()
                .uri("/api/items/$i1")
                .body(mapOf("statusItemId" to statuses[1]["statusId"].asText()))
                .exchange()
                .expectStatus()
                .isOk()
        }

        @Test
        fun `删依赖后解锁`() {
            val (authed, i1, _, _) = setupBlocked()
            val rowId = deps(authed, i1)["dependencies"][0]["dependencyItemId"].asText()
            authed
                .delete()
                .uri("/api/dependencies/$rowId")
                .exchange()
                .expectStatus()
                .isNoContent()
            pullOnBoard(authed, i1).expectStatus().isOk()
        }

        @Test
        fun `blockedBy 批量返回前置编号——无阻塞行为空列表`() {
            val (authed, i1, _, _) = setupBlocked()
            val board =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/CHE/items")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            val x = board.first { it["title"].asText() == "依赖方 x" }
            val y = board.first { it["title"].asText() == "前置 y" }
            assertEquals(listOf("CHE-2"), x["blockedBy"].map { it.asText() })
            assertEquals(0, y["blockedBy"].size())
        }

        @Test
        fun `assign 不受门禁——窄口径`() {
            val (authed, i1, _, _) = setupBlocked()
            val meId =
                json
                    .readTree(
                        authed
                            .get()
                            .uri("/api/members")
                            .exchange()
                            .expectStatus()
                            .isOk()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    ).first { !it["virtual"].asBoolean() }["memberId"]
                    .asText()
            authed
                .put()
                .uri("/api/items/$i1/assignee")
                .body(mapOf("assigneeItemId" to meId))
                .exchange()
                .expectStatus()
                .isOk()
        }
    }
}

/** 测试内四元组(依赖场景 needs authed+i1+i2+statuses;仓内无现成 Pair4)。 */
private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
