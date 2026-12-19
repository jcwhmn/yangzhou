package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0099 起步,0117 收窄:拉入=S0 置标记 / 有组挂 sprint(最早 active → planned 并激活);退回=清标记+移出非 completed sprint 成员行。 */
class BoardMembershipApiTest : AbstractApiTest() {
    private fun ensureEstimate(
        authed: RestTestClient,
        itemId: String,
    ) { // YPJ-216 拉入需预估
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun setBoard(
        authed: RestTestClient,
        itemId: String,
        on: Boolean,
    ): String {
        if (on) ensureEstimate(authed, itemId) // YPJ-216 拉入需预估
        return authed
            .put()
            .uri("/api/items/$itemId/board-membership")
            .body(mapOf("onBoard" to on))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!
    }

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
            .expectStatus()
            .isCreated()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        groupId: String,
    ) {
        ensureEstimate(authed, itemId) // YPJ-216 拉入需预估
        authed
            .put()
            .uri("/api/items/$itemId/group-membership")
            .body(mapOf("groupId" to groupId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()
    }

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

    @Test
    fun `无组S0——拉入置标记入看板_退回清标记`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP", seedSprint = false) // 真 S0:无任何组类型(YPJ-165 后 builtin 已废)
        val item = createItem(authed, "GRP", "板 item")["itemId"].asText()
        setBoard(authed, item, true)
        assertEquals(0, get(authed, "/api/projects/GRP/backlog").size())
        assertEquals(item, get(authed, "/api/projects/GRP/board")["items"][0]["itemId"].asText())
        // YPJ-600(spec 0359):board 卡片投影无 onBoard——标记语义改在 /items 全量行上断
        assertTrue(get(authed, "/api/projects/GRP/items").first { it["itemId"].asText() == item }["onBoard"].asBoolean())
        setBoard(authed, item, false)
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
        assertEquals(0, get(authed, "/api/projects/GRP/board")["items"].size()) // To Do 退回后既非终态也非标记
    }

    @Test
    fun `有 active sprint——拉入同时挂 sprint_退回清成员行`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "冲刺 item")["itemId"].asText()
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        authed
            .post()
            .uri("/api/projects/GRP/groups/${s1["groupId"].asText()}/actions/start")
            .exchange()
            .expectStatus()
            .isOk()
        setBoard(authed, item, true)
        // 拉入 = 同时挂最早 active sprint:成员行落库;0117 起有组不置标记
        assertEquals(1, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertTrue(!get(authed, "/api/projects/GRP/items").first { it["itemId"].asText() == item }["onBoard"].asBoolean())
        setBoard(authed, item, false)
        // 退回 = 成员行清(非 completed)+ 回 backlog
        assertEquals(0, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
    }

    @Test
    fun `planned 成员退回——成员行清`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "规划 item")["itemId"].asText()
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        assign(authed, item, s1["groupId"].asText())
        assertEquals(0, get(authed, "/api/projects/GRP/backlog").size()) // planned 成员不在 backlog
        setBoard(authed, item, false)
        assertEquals(0, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
    }

    // spec 0302(YPJ-496):多 active sprint 时显式 groupId 拉入——选所选组;缺省不传语义不变
    @Test
    fun `双active显式groupId——拉入挂所选组`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "双 sprint item")["itemId"].asText()
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        val s2 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S2"))
        // YPJ-116:已有 active 时并行开新需显式 closeActive=false
        authed
            .post()
            .uri("/api/projects/GRP/groups/${s2["groupId"].asText()}/actions/start")
            .body(mapOf("closeActive" to false))
            .exchange()
            .expectStatus()
            .isOk()
        // 缺省(不传 groupId)= 最早 active(回归口径;createdAt 并列时顺序不定,只断总数)
        setBoard(authed, item, true)
        val defaultTotal =
            get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size() +
                get(authed, "/api/projects/GRP/groups/${s2["groupId"].asText()}/items").size()
        assertEquals(1, defaultTotal)
        setBoard(authed, item, false)
        // 显式选 S2 → 挂 S2 而非缺省的 S1
        authed
            .put()
            .uri("/api/items/$item/board-membership")
            .body(mapOf("onBoard" to true, "groupId" to s2["groupId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(0, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertEquals(1, get(authed, "/api/projects/GRP/groups/${s2["groupId"].asText()}/items").size())
    }

    @Test
    fun `显式groupId非l1组——拉入400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "跨类型 item")["itemId"].asText()
        // sprint 已占 level-1,新建类型自动落在 level-2(spec 0114 层级自增);其组非 l1,显式拉入拒
        val epicType = json.readTree(
            authed
                .post()
                .uri("/api/projects/GRP/group-types")
                .body(mapOf("typeKey" to "epic", "name" to "Epic"))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )
        assertEquals(2, epicType["level"].asInt())
        val epic = createGroup(authed, "GRP", mapOf("typeKey" to "epic", "name" to "E1"))
        ensureEstimate(authed, item)
        authed
            .put()
            .uri("/api/items/$item/board-membership")
            .body(mapOf("onBoard" to true, "groupId" to epic["groupId"].asText()))
            .exchange()
            .expectStatus()
            .isBadRequest()
    }

    @Test
    fun `显式groupId不存在——拉入404`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "无组 item")["itemId"].asText()
        ensureEstimate(authed, item)
        authed
            .put()
            .uri("/api/items/$item/board-membership")
            .body(mapOf("onBoard" to true, "groupId" to "00000000-0000-0000-0000-000000000000"))
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `显式groupId_planned——拉入挂planned并激活`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "选 planned item")["itemId"].asText()
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        ensureEstimate(authed, item) // YPJ-216 拉入需预估
        authed
            .put()
            .uri("/api/items/$item/board-membership")
            .body(mapOf("onBoard" to true, "groupId" to s1["groupId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(1, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertEquals("active", get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}")["status"].asText())
    }

    @Test
    fun `幂等——重复拉入与退回`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "幂等 item")["itemId"].asText()
        authed.patch().uri("/api/items/$item")
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange().expectStatus().isOk() // YPJ-216 拉入需预估
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        authed
            .post()
            .uri("/api/projects/GRP/groups/${s1["groupId"].asText()}/actions/start")
            .exchange()
            .expectStatus()
            .isOk()
        setBoard(authed, item, true)
        setBoard(authed, item, true)
        assertEquals(1, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size()) // unique 不重
        setBoard(authed, item, false)
        setBoard(authed, item, false)
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
    }

    @Test
    fun `有组无active有planned——拉入挂planned并激活sprint`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP")
        val item = createItem(authed, "GRP", "空窗 item")["itemId"].asText()
        val s1 = createGroup(authed, "GRP", mapOf("typeKey" to "sprint", "name" to "S1"))
        setBoard(authed, item, true)
        // spec 0117 拍板:无 active 时挂最早 planned 并同事务激活(planned→active),空窗态不再存在
        assertEquals(1, get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}/items").size())
        assertEquals("active", get(authed, "/api/projects/GRP/groups/${s1["groupId"].asText()}")["status"].asText())
        val board = get(authed, "/api/projects/GRP/board")
        assertEquals(item, board["items"][0]["itemId"].asText())
        assertTrue(!get(authed, "/api/projects/GRP/items").first { it["itemId"].asText() == item }["onBoard"].asBoolean())
        assertEquals(0, get(authed, "/api/projects/GRP/backlog").size())
    }

    @Test
    fun `有组零sprint——拉入409`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP") // 种了 sprint 类型但零组
        val item = createItem(authed, "GRP", "孤 item")["itemId"].asText()
        authed
            .put()
            .uri("/api/items/$item/board-membership")
            .body(mapOf("onBoard" to true))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
    }

    @Test
    fun `S0建首个组类型——转换清标记票落backlog`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GRP", seedSprint = false)
        val item = createItem(authed, "GRP", "转换 item")["itemId"].asText()
        setBoard(authed, item, true)
        assertEquals(item, get(authed, "/api/projects/GRP/board")["items"][0]["itemId"].asText())
        // 转换点:创建首个组类型(必得 level-1)→ 清全项目标记
        authed
            .post()
            .uri("/api/projects/GRP/group-types")
            .body(mapOf("typeKey" to "sprint", "name" to "Sprint", "timed" to true))
            .exchange()
            .expectStatus()
            .isCreated()
        // 落 backlog = 标记已清(backlog 谓词排除标记);看板归零(无 sprint 成员无标记)
        assertEquals(1, get(authed, "/api/projects/GRP/backlog").size())
        assertEquals(0, get(authed, "/api/projects/GRP/board")["items"].size())
    }
}
