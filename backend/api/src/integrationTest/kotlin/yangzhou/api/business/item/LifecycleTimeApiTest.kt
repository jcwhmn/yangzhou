package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** YPJ-132(spec 0171):生命周期时刻纯派生——startedAt=当前轮起点(0262 修订),completedAt=最近迁入 FINAL(甘特 0150 同口径);DTO 与甘特行同值。 */
class LifecycleTimeApiTest : AbstractApiTest() {
    private fun patchStatus(
        authed: RestTestClient,
        itemId: String,
        statusId: String,
    ): Int = authed
        .patch()
        .uri("/api/items/$itemId")
        .body(mapOf("statusItemId" to statusId))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()
        .status
        .value()

    /** 建一张已上板、已指派我的票(S0 项目),返回 itemId 与状态表 [startId, midId, finalId]。 */
    private fun seeded(
        authed: RestTestClient,
        key: String,
    ): Triple<String, String, Pair<String, String>> {
        val id = createItem(authed, key, "t-$key")["itemId"].asText()
        authed
            .put()
            .uri("/api/items/$id/assignee")
            .body(mapOf("assigneeItemId" to meMemberId(authed)))
            .exchange()
            .expectStatus()
            .isOk()
        val project =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/$key")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        return Triple(id, project["statuses"][0]["statusId"].asText(), project["statuses"][1]["statusId"].asText() to project["statuses"][4]["statusId"].asText())
    }

    private fun dto(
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

    @Test
    fun `B1B2_首次迁出START记startedAt_完成前completedAt为null`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC1", seedSprint = false)
        val (id, startId, pair) = seeded(authed, "LC1")

        // B6 前置:仍在 START 时两值均 null
        assertTrue(dto(authed, id)["startedAt"].isNull)
        assertTrue(dto(authed, id)["completedAt"].isNull)

        assertEquals(200, patchStatus(authed, id, pair.first))
        val d1 = dto(authed, id)
        assertNotNull(d1["startedAt"].takeIf { !it.isNull }?.asText())
        assertTrue(d1["completedAt"].isNull)
        // START 自身再迁 START 类不动(B2 的同列变体:再迁另一 ACTIVE)
        assertEquals(200, patchStatus(authed, id, pair.second))
        val d2 = dto(authed, id)
        assertEquals(d1["startedAt"].asText(), d2["startedAt"].asText()) // 同一轮:起点不变
    }

    @Test
    /** 0377(YPJ-635):重开未再完成 → completedAt null;再完成 → 新轮时刻。 */
    fun `B3B5_重开未再完成completedAt为null_再完成取新轮`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC2", seedSprint = false)
        val (id, _, pair) = seeded(authed, "LC2")
        val (midId, finalId) = pair

        patchStatus(authed, id, midId)
        patchStatus(authed, id, finalId)

        // 重开:上一轮完成时刻不再保留(0377,消除「实际完成早于实际开始」倒挂)
        patchStatus(authed, id, midId)
        val d = dto(authed, id)
        assertTrue(d["completedAt"].isNull, "重开未再完成 completedAt 应为 null")

        // 返工再完成:新轮时刻
        patchStatus(authed, id, finalId)
        val done2 = dto(authed, id)["completedAt"].asText()
        assertTrue(done2.isNotBlank())
    }

    @Test
    fun `B4_打回待办_startedAt为null_再开始重新打猎`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC3", seedSprint = false)
        val (id, startId, pair) = seeded(authed, "LC3")

        patchStatus(authed, id, pair.first)
        val first = dto(authed, id)["startedAt"].asText()
        patchStatus(authed, id, startId) // 打回待办
        // 0262(YPJ-377):回退后当前轮起点为 null(旧口径保留首次)
        assertTrue(dto(authed, id)["startedAt"].isNull)
        // 再开始 → 重新打戳,不是首次
        patchStatus(authed, id, pair.first)
        val again = dto(authed, id)["startedAt"].asText()
        assertTrue(Instant.parse(again).isAfter(Instant.parse(first)))
    }

    @Test
    fun `B7_前导轮prevSegments_逐段列明且不含当前轮`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC7", seedSprint = false)
        val (id, startId, pair) = seeded(authed, "LC7")

        patchStatus(authed, id, pair.first)
        patchStatus(authed, id, startId)
        patchStatus(authed, id, pair.first)
        patchStatus(authed, id, startId)
        patchStatus(authed, id, pair.first) // 当前轮仍开
        val row =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/LC7/gantt?scope=all")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["rows"].firstOrNull { it["itemId"].asText() == id }!!
        val segs = row["prevSegments"]
        assertEquals(2, segs.size())
        assertTrue(Instant.parse(segs[0]["startedAt"].asText()).isBefore(Instant.parse(segs[0]["endedAt"].asText())))
        assertTrue(Instant.parse(segs[0]["endedAt"].asText()).isBefore(Instant.parse(segs[1]["startedAt"].asText())))
        assertTrue(Instant.parse(segs[1]["endedAt"].asText()).isBefore(Instant.parse(row["actualStart"].asText())))
    }

    @Test
    fun `B6_始终START_两值均null`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC4", seedSprint = false)
        val (id, _, _) = seeded(authed, "LC4")
        val d = dto(authed, id)
        assertTrue(d["startedAt"].isNull)
        assertTrue(d["completedAt"].isNull)
    }

    @Test
    fun `甘特行与DTO同值_同数据两出口一致`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LC5", seedSprint = false)
        val (id, _, pair) = seeded(authed, "LC5")
        patchStatus(authed, id, pair.first)
        patchStatus(authed, id, pair.second)

        val d = dto(authed, id)
        val gantt =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/LC5/gantt")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val row = gantt["rows"].firstOrNull { it["itemId"].asText() == id }!!
        assertEquals(d["startedAt"].asText(), row["actualStart"].asText())
        assertEquals(d["completedAt"].asText(), row["actualEnd"].asText())
    }
}
