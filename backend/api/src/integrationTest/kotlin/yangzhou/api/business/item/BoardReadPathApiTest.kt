package yangzhou.api.business.item

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-571(spec 0336):读路径重构(board 快照合并 / ListScope+onlyIds / level1Key 单查)的黑盒不变量锁。
 * 只锁「改前改后对外语义不变」:board/backlog 互补、组页含历史行、blocked 口径、字段完整。
 */
class BoardReadPathApiTest : AbstractApiTest() {
    private fun get(
        authed: RestTestClient,
        path: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(path)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun boardItems(authed: RestTestClient, key: String): List<String> = get(authed, "/api/projects/$key/board")["items"].map { it["itemId"].asText() }

    private fun backlogItems(authed: RestTestClient, key: String): List<String> = get(authed, "/api/projects/$key/backlog").map { it["itemId"].asText() }

    private fun assignSprint(
        authed: RestTestClient,
        itemId: String,
        groupId: String,
    ) {
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .put()
            .uri("/api/items/$itemId/group-membership")
            .body(mapOf("groupId" to groupId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun createActiveSprint(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String {
        val gid =
            json
                .readTree(
                    authed
                        .post()
                        .uri("/api/projects/$key/groups")
                        .body(mapOf("typeKey" to "sprint", "name" to name))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["groupId"].asText()
        authed
            .post()
            .uri("/api/projects/$key/groups/$gid/actions/start")
            .exchange()
            .expectStatus()
            .isOk()
        return gid
    }

    private fun finalize(
        authed: RestTestClient,
        key: String,
        itemId: String,
    ) {
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to meMemberId(authed)))
            .exchange()
            .expectStatus()
            .isOk()
        val done =
            get(authed, "/api/projects/$key")["statuses"]
                .first { it["name"].asText() == "Done" }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to done))
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `有 active sprint——board 只含成员且与 backlog 不交_软删两边都不出现`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "BRD")
        val gid = createActiveSprint(authed, "BRD", "S1")
        val inSprint = createItem(authed, "BRD", "in sprint")["itemId"].asText()
        val loose = createItem(authed, "BRD", "loose")["itemId"].asText()
        val dropped = createItem(authed, "BRD", "dropped")["itemId"].asText()
        assignSprint(authed, inSprint, gid)
        assignSprint(authed, dropped, gid)
        authed.delete().uri("/api/items/$dropped").exchange().expectStatus().isNoContent()

        val board = boardItems(authed, "BRD")
        assertEquals(listOf(inSprint), board)
        assertEquals(listOf(loose), backlogItems(authed, "BRD"))
        assertTrue(board.none { it == dropped })
        assertTrue(backlogItems(authed, "BRD").none { it == dropped })
    }

    @Test
    fun `无 active 组——board 为 backlog 补集且两者并集等于全部未删票`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "NBA")
        val done = createItem(authed, "NBA", "done")["itemId"].asText()
        val planned = createItem(authed, "NBA", "planned")["itemId"].asText()
        val loose = createItem(authed, "NBA", "loose")["itemId"].asText()
        finalize(authed, "NBA", done) // 终态
        // 补集第二支:planned sprint 成员(有组项目二元模型,spec 0117——不用 onBoard)
        val gid =
            json
                .readTree(
                    authed
                        .post()
                        .uri("/api/projects/NBA/groups")
                        .body(mapOf("typeKey" to "sprint", "name" to "S1"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["groupId"].asText()
        assignSprint(authed, planned, gid)

        val board = boardItems(authed, "NBA")
        val backlog = backlogItems(authed, "NBA")
        assertEquals(setOf(done, planned), board.toSet())
        assertEquals(listOf(loose), backlog)
        assertEquals(setOf(done, planned, loose), (board + backlog).toSet())
    }

    @Test
    fun `组页 items 含 completed 历史行_排除软删`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val gid = createActiveSprint(authed, "GRP", "S1")
        val stay = createItem(authed, "GRP", "stay")["itemId"].asText()
        val gone = createItem(authed, "GRP", "gone")["itemId"].asText()
        assignSprint(authed, stay, gid)
        assignSprint(authed, gone, gid)
        authed.delete().uri("/api/items/$gone").exchange().expectStatus().isNoContent()

        val members =
            get(authed, "/api/projects/GRP/groups/$gid/items").map { it["itemId"].asText() }
        assertEquals(listOf(stay), members)
        assertFalse(members.contains(gone))
    }

    @Test
    fun `blocked 口径——列表与详情一致_前置终态后解除`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DEP")
        val a = createItem(authed, "DEP", "依赖方 a")["itemId"].asText()
        val b = createItem(authed, "DEP", "前置 b")["itemId"].asText()
        authed
            .post()
            .uri("/api/items/$a/dependencies")
            .body(mapOf("dependsOnItemId" to b))
            .exchange()
            .expectStatus()
            .isCreated()

        fun blockedOf(items: JsonNode, id: String): JsonNode = items.first { it["itemId"].asText() == id }["blockedBy"]

        val listA = get(authed, "/api/projects/DEP/items")
        assertTrue(listA.first { it["itemId"].asText() == a }["blocked"].asBoolean())
        assertEquals("DEP-2", blockedOf(listA, a)[0].asText())
        assertFalse(listA.first { it["itemId"].asText() == b }["blocked"].asBoolean())
        assertTrue(blockedOf(listA, b).isEmpty)

        val detailA = get(authed, "/api/items/$a")
        assertTrue(detailA["blocked"].asBoolean())
        assertEquals(1, detailA["blockedBy"].size())

        finalize(authed, "DEP", b)
        val listAfter = get(authed, "/api/projects/DEP/items")
        assertFalse(listAfter.first { it["itemId"].asText() == a }["blocked"].asBoolean())
        assertTrue(blockedOf(listAfter, a).isEmpty())
        assertFalse(get(authed, "/api/items/$a")["blocked"].asBoolean())
    }

    @Test
    fun `字段集——board 恰为卡片投影 24 字段(YPJ-649 加 container),items 仍全量(spec 0359 §6-A)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "FLD")
        val gid = createActiveSprint(authed, "FLD", "S1")
        val item = createItem(authed, "FLD", "字段票")["itemId"].asText()
        assignSprint(authed, item, gid)

        val card =
            listOf(
                "itemId", "number", "title", "status", "assignee", "assigneeColor", "assigneeDisabled",
                "parentItemId", "parentNumber", "requirements", "labels", "feasSignal", "dueDate", "overdue",
                "dueSoon", "estimateValue", "estimateUnit", "boardOrder", "blocked", "blockedBy",
                // YPJ-649(spec 0396):看板「伞票」标记读 container,须进卡片投影
                "container", "sprintName", "closeReason", "closeNote",
            )
        val boardRow = boardItemsSource(authed, "FLD").first { it["itemId"].asText() == item }
        val boardKeys = boardRow.fieldNames().asSequence().toList().sorted()
        assertEquals(card.sorted(), boardKeys, "board 卡片字段集应恰为 24 字段")
        assertEquals("FLD-1", boardRow["number"].asText())
        assertEquals("S1", boardRow["sprintName"].asText())

        val listRow = get(authed, "/api/projects/FLD/items").first { it["itemId"].asText() == item }
        for (
        field in
        listOf(
            "itemId", "number", "title", "status", "blocked", "blockedBy", "requirements",
            "labels", "parentItemId", "sprintId", "sprintName", "boardOrder", "startedAt",
            "createdAt", "onBoard",
        )
        ) {
            assertTrue(listRow.has(field), "items 缺字段 $field")
        }
        assertEquals("FLD-1", listRow["number"].asText())
        assertEquals("S1", listRow["sprintName"].asText())
    }

    @Nested
    inner class board {
        /** YPJ-600(spec 0359):board 只装配看板集后,逐项派生值与 /items 同 id 行一致(前置票与父票不在看板也照常解析)。 */
        @Test
        fun `should match items row for board item set with off-board blocker and parent`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "PRJ")
            val gid = createActiveSprint(authed, "PRJ", "S1")
            val parent = createItem(authed, "PRJ", "父票")["itemId"].asText()
            val child = createItem(authed, "PRJ", "子票", parentItemId = parent)["itemId"].asText()
            val blocker = createItem(authed, "PRJ", "前置票(不在看板)")["itemId"].asText()
            assignSprint(authed, parent, gid)
            assignSprint(authed, child, gid)
            // 先入组再建依赖:blocked 票禁拉入(spec 0290 窄口径开工闸)
            authed
                .post()
                .uri("/api/items/$parent/dependencies")
                .body(mapOf("dependsOnItemId" to blocker))
                .exchange()
                .expectStatus()
                .isCreated()

            val board = boardItemsSource(authed, "PRJ")
            val all = get(authed, "/api/projects/PRJ/items")
            assertEquals(2, board.size())
            val cardKeys = board.first().fieldNames().asSequence().toList()
            for (row in board) {
                val id = row["itemId"].asText()
                val listRow = all.first { it["itemId"].asText() == id }
                val picked = json.createObjectNode()
                cardKeys.forEach { picked.set<JsonNode>(it, listRow[it]) }
                assertEquals(picked, row, "board 行与 items 行同字段不一致:$id")
            }
            val parentRow = board.first { it["itemId"].asText() == parent }
            assertTrue(parentRow["blocked"].asBoolean())
            assertEquals("PRJ-3", parentRow["blockedBy"][0].asText())
            assertEquals("PRJ-1", board.first { it["itemId"].asText() == child }["parentNumber"].asText())
        }
    }

    private fun boardItemsSource(authed: RestTestClient, key: String): JsonNode = get(authed, "/api/projects/$key/board")["items"]
}
