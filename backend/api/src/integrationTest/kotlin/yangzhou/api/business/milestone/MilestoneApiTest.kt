package yangzhou.api.business.milestone

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V14 Milestone(spec docs/spec/legacy/0011-v14-itemgroup-phase2.md)。
 * 黑盒走 REST:CRUD、状态机合法/非法迁移、0..1 in_progress、终态不可变、跨项目 404、排序。
 */
class MilestoneApiTest : AbstractApiTest() {
    private fun createMilestone(
        authed: RestTestClient,
        key: String,
        body: Map<String, Any?>,
    ): JsonNode {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/milestones")
                .body(body)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)
    }

    private fun patch(
        authed: RestTestClient,
        key: String,
        id: String,
        body: Map<String, Any?>,
    ) = authed
        .patch()
        .uri("/api/projects/$key/milestones/$id")
        .body(body)
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun list(
        authed: RestTestClient,
        key: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri("/api/projects/$key/milestones")
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Test
    fun `CRUD 与字段校验`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "MIL")

        val m = createMilestone(authed, "MIL", mapOf("name" to "MVP", "targetDate" to "2026-12-01"))
        assertEquals("MVP", m["name"].asText())
        assertEquals("planned", m["status"].asText())
        assertEquals("2026-12-01", m["targetDate"].asText())
        val mid = m["milestoneId"].asText()

        // 改名 + 清日期(空串 = null)
        val patched = json.readTree(patch(authed, "MIL", mid, mapOf("name" to "MVP 改", "targetDate" to "")).responseBody!!)
        assertEquals("MVP 改", patched["name"].asText())
        assertTrue(patched["targetDate"].isNull)

        // name 必填 / 日期格式
        authed
            .post()
            .uri("/api/projects/MIL/milestones")
            .body(mapOf("name" to " "))
            .exchange()
            .expectStatus()
            .isBadRequest()
        authed
            .post()
            .uri("/api/projects/MIL/milestones")
            .body(mapOf("name" to "X", "targetDate" to "12/01"))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 删除 → 204 + 列表消失
        authed
            .delete()
            .uri("/api/projects/MIL/milestones/$mid")
            .exchange()
            .expectStatus()
            .isNoContent()
        assertEquals(0, list(authed, "MIL").size())
        authed
            .delete()
            .uri("/api/projects/MIL/milestones/$mid")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `状态机 合法迁移与非法迁移`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "LIFE")
        val m = createMilestone(authed, "LIFE", mapOf("name" to "Beta"))["milestoneId"].asText()

        // 非法:planned → completed(跳级);非法值 400
        assertEquals(409, patch(authed, "LIFE", m, mapOf("status" to "completed")).status.value())
        authed
            .patch()
            .uri("/api/projects/LIFE/milestones/$m")
            .body(mapOf("status" to "doing"))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // 合法全链:planned → in_progress → completed
        assertEquals(
            "in_progress",
            json.readTree(patch(authed, "LIFE", m, mapOf("status" to "in_progress")).responseBody!!)["status"].asText(),
        )
        assertEquals("completed", json.readTree(patch(authed, "LIFE", m, mapOf("status" to "completed")).responseBody!!)["status"].asText())

        // 终态:再迁移 409、改名 409、历史仍可读
        assertEquals(409, patch(authed, "LIFE", m, mapOf("status" to "in_progress")).status.value())
        assertEquals(409, patch(authed, "LIFE", m, mapOf("name" to "Beta 改")).status.value())
        assertEquals("Beta", list(authed, "LIFE").first { it["milestoneId"].asText() == m }["name"].asText())

        // cancelled 从 planned 可达,同样终态
        val c = createMilestone(authed, "LIFE", mapOf("name" to "砍掉"))["milestoneId"].asText()
        assertEquals("cancelled", json.readTree(patch(authed, "LIFE", c, mapOf("status" to "cancelled")).responseBody!!)["status"].asText())
        assertEquals(409, patch(authed, "LIFE", c, mapOf("status" to "in_progress")).status.value())
    }

    @Test
    fun `同项目至多一个 in_progress 跨项目不受限`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CUR")
        createProject(authed, "CUR2")
        val a = createMilestone(authed, "CUR", mapOf("name" to "A"))["milestoneId"].asText()
        val b = createMilestone(authed, "CUR", mapOf("name" to "B"))["milestoneId"].asText()
        val other = createMilestone(authed, "CUR2", mapOf("name" to "其它项目"))["milestoneId"].asText()

        assertEquals(200, patch(authed, "CUR", a, mapOf("status" to "in_progress")).status.value())
        // 第二个 → 409(服务层预检;DB 部分唯一索引兜底)
        val r = patch(authed, "CUR", b, mapOf("status" to "in_progress"))
        assertEquals(409, r.status.value(), r.responseBody)
        // 其它项目不受影响
        assertEquals(200, patch(authed, "CUR2", other, mapOf("status" to "in_progress")).status.value())
        // 完成后可开下一个
        assertEquals(200, patch(authed, "CUR", a, mapOf("status" to "completed")).status.value())
        assertEquals(200, patch(authed, "CUR", b, mapOf("status" to "in_progress")).status.value())
    }

    @Test
    fun `排序 in_progress 优先 终态末尾 target_date 升序`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "SORT")
        val done = createMilestone(authed, "SORT", mapOf("name" to "已完", "targetDate" to "2026-01-01"))["milestoneId"].asText()
        // 先走完终态再建其余:YPJ-176 级联会自动启动排序第一的 planned,fixture 若先建后完成会挤占 single-current
        patch(authed, "SORT", done, mapOf("status" to "in_progress")).status.value()
        assertEquals(200, patch(authed, "SORT", done, mapOf("status" to "completed")).status.value())
        val futureFar = createMilestone(authed, "SORT", mapOf("name" to "远期", "targetDate" to "2027-06-01"))["milestoneId"].asText()
        val futureNear = createMilestone(authed, "SORT", mapOf("name" to "近期", "targetDate" to "2026-06-01"))["milestoneId"].asText()
        val noDate = createMilestone(authed, "SORT", mapOf("name" to "无日期"))["milestoneId"].asText()

        val started = createMilestone(authed, "SORT", mapOf("name" to "进行中"))["milestoneId"].asText()
        assertEquals(200, patch(authed, "SORT", started, mapOf("status" to "in_progress")).status.value())

        val names = list(authed, "SORT").map { it["name"].asText() }
        assertEquals(listOf("进行中", "近期", "远期", "无日期", "已完"), names)
        assertTrue(
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/projects/SORT/milestones")
                        .exchange()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )[0]["status"]
                .asText() == "in_progress",
        )
    }

    @Test
    fun `跨项目 milestoneId 404`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "X1")
        createProject(authed, "X2")
        val m = createMilestone(authed, "X1", mapOf("name" to "私有"))["milestoneId"].asText()

        authed
            .get()
            .uri("/api/projects/X2/milestones")
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(404, patch(authed, "X2", m, mapOf("name" to "偷改")).status.value())
        authed
            .delete()
            .uri("/api/projects/X2/milestones/$m")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    /** 票 1(YPJ-170,spec 0116 §四.6):description/owner 读写一致 + 徽标字段出网 + 终态删除 409。 */
    @Test
    fun `描述与负责人回读 徽标字段 终态删除守卫`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DO")
        val ownerId =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/members")
                        .exchange()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )[0]["memberId"]
                .asText()

        // create 带描述+负责人;昨天 targetDate → overdue=true(昨日必红)
        // 台账 #9 + YPJ-175 方案 A:服务 Clock=systemDefaultZone,集成测试与 Spring 同 JVM 同 zone——
        // LocalDate.now() 天然同钟(勿用 systemUTC/硬编码 zone:CI=UTC、本地=UTC+8,同 JVM 必对齐)
        val created =
            createMilestone(
                authed,
                "DO",
                mapOf("name" to "带描述", "targetDate" to java.time.LocalDate.now().minusDays(1).toString(), "description" to "验收口径", "owner" to ownerId),
            )
        assertEquals("验收口径", created["description"].asText())
        assertEquals(ownerId, created["owner"].asText())
        assertEquals(true, created["overdue"].asBoolean())
        assertEquals(false, created["dueSoon"].asBoolean())

        // patch 回读一致:null=不动 / 空串=清空
        val mid = created["milestoneId"].asText()
        val unchanged = json.readTree(patch(authed, "DO", mid, mapOf("name" to "带描述改")).responseBody!!)
        assertEquals("验收口径", unchanged["description"].asText())
        assertEquals(ownerId, unchanged["owner"].asText())
        val cleared = json.readTree(patch(authed, "DO", mid, mapOf("description" to "", "owner" to "")).responseBody!!)
        assertTrue(cleared["description"].isNull)
        assertTrue(cleared["owner"].isNull)

        // 终态后删除 409(§6 #1 拍板);非终态删除仍 204。完成需按状态机走:planned→in_progress→completed
        assertEquals(200, patch(authed, "DO", mid, mapOf("status" to "in_progress")).status.value())
        assertEquals(200, patch(authed, "DO", mid, mapOf("status" to "completed")).status.value())
        assertEquals(
            409,
            authed
                .delete()
                .uri("/api/projects/DO/milestones/$mid")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
                .status
                .value(),
        )
        val plain = createMilestone(authed, "DO", mapOf("name" to "可删"))["milestoneId"].asText()
        authed
            .delete()
            .uri("/api/projects/DO/milestones/$plain")
            .exchange()
            .expectStatus()
            .isNoContent()
    }

    @Test
    fun `票2 gate 挂接 回读 多归属 门禁`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GATE")
        val g1 = createItem(authed, "GATE", "支付联调")
        val g2 = createItem(authed, "GATE", "回归通过")
        val mid = createMilestone(authed, "GATE", mapOf("name" to "MVP"))["milestoneId"].asText()

        // PUT 全量替换 → 清单回读(number 按序,status/final 齐全)
        val put =
            authed
                .put()
                .uri("/api/projects/GATE/milestones/$mid/items")
                .body(mapOf("itemIds" to listOf(g1["itemId"].asText(), g2["itemId"].asText())))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(200, put.status.value(), put.responseBody)
        val gates = json.readTree(put.responseBody!!)
        assertEquals(2, gates.size())
        assertEquals("GATE-1", gates[0]["number"].asText())
        assertEquals("支付联调", gates[0]["title"].asText())
        assertEquals(false, gates[0]["final"].asBoolean())

        // GET 清单一致
        val got =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/GATE/milestones/$mid/items")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(2, got.size())

        // 多归属:同 item 挂两站;item 详情 milestoneIds 回显
        val mid2 = createMilestone(authed, "GATE", mapOf("name" to "GA"))["milestoneId"].asText()
        authed
            .put()
            .uri("/api/projects/GATE/milestones/$mid2/items")
            .body(mapOf("itemIds" to listOf(g1["itemId"].asText())))
            .exchange()
            .expectStatus()
            .isOk()
        val detail =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/${g1["itemId"].asText()}")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(2, detail["milestoneIds"].size())

        // 门禁:gates 未终态 → completed 409 + 未终态清单提示
        assertEquals(200, patch(authed, "GATE", mid, mapOf("status" to "in_progress")).status.value())
        val blocked = patch(authed, "GATE", mid, mapOf("status" to "completed"))
        assertEquals(409, blocked.status.value())
        assertTrue(blocked.responseBody!!.contains("GATE-1"))

        // 全终态后放行;就绪度随 DTO 回传
        val proj =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/GATE")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val done = proj["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()
        val memberId =
            json.readTree(
                authed
                    .get()
                    .uri("/api/members")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )[0]["memberId"].asText()
        listOf(g1, g2).forEach {
            // 开工须有主(V4-S3):先指派再推终态
            authed
                .put()
                .uri("/api/items/${it["itemId"].asText()}/assignee")
                .body(mapOf("assigneeItemId" to memberId))
                .exchange()
                .expectStatus()
                .isOk()
            authed
                .patch()
                .uri("/api/items/${it["itemId"].asText()}")
                .body(mapOf("statusItemId" to done))
                .exchange()
                .expectStatus()
                .isOk()
        }
        val completed = json.readTree(patch(authed, "GATE", mid, mapOf("status" to "completed")).responseBody!!)
        assertEquals("completed", completed["status"].asText())
        assertEquals(2, completed["gateDone"].asInt())
        assertEquals(2, completed["gateTotal"].asInt())
    }

    @Test
    fun `票2 零 gate 站直接完成 软删 gate 不拦`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "ZG")
        val mid = createMilestone(authed, "ZG", mapOf("name" to "MVP"))["milestoneId"].asText()
        // 零 gate:直接完成(完成 = 人确认)
        assertEquals(200, patch(authed, "ZG", mid, mapOf("status" to "in_progress")).status.value())
        assertEquals(200, patch(authed, "ZG", mid, mapOf("status" to "completed")).status.value())

        // 软删 gate 不拦门禁(回收站语义,与看板同源)
        createProject(authed, "ZG2")
        val g = createItem(authed, "ZG2", "验收项")
        val mid2 = createMilestone(authed, "ZG2", mapOf("name" to "GA"))["milestoneId"].asText()
        authed
            .put()
            .uri("/api/projects/ZG2/milestones/$mid2/items")
            .body(mapOf("itemIds" to listOf(g["itemId"].asText())))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(200, patch(authed, "ZG2", mid2, mapOf("status" to "in_progress")).status.value())
        assertEquals(409, patch(authed, "ZG2", mid2, mapOf("status" to "completed")).status.value())
        authed
            .delete()
            .uri("/api/items/${g["itemId"].asText()}")
            .exchange()
            .expectStatus()
            .isNoContent()
        assertEquals(200, patch(authed, "ZG2", mid2, mapOf("status" to "completed")).status.value())
    }

    // spec 0121 案 1-4
    @Test
    fun `接棒级联 排序 null 垫底 并列取早建 无 planned 静默`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CSC")
        val m1 = createMilestone(authed, "CSC", mapOf("name" to "M1", "targetDate" to "2026-03-02"))["milestoneId"].asText()
        val m2 = createMilestone(authed, "CSC", mapOf("name" to "M2", "targetDate" to "2026-03-01"))["milestoneId"].asText()
        val m3 = createMilestone(authed, "CSC", mapOf("name" to "M3", "targetDate" to "2026-03-03"))["milestoneId"].asText()
        val m4 = createMilestone(authed, "CSC", mapOf("name" to "M4"))["milestoneId"].asText() // null targetDate 垫底
        val m5 = createMilestone(authed, "CSC", mapOf("name" to "M5", "targetDate" to "2026-03-05"))["milestoneId"].asText()
        val m6 = createMilestone(authed, "CSC", mapOf("name" to "M6", "targetDate" to "2026-03-05"))["milestoneId"].asText()

        // 完成 M1 → 最早 planned(M2)自动接棒,其余仍 planned
        assertEquals(200, patch(authed, "CSC", m1, mapOf("status" to "in_progress")).status.value())
        assertEquals(200, patch(authed, "CSC", m1, mapOf("status" to "completed")).status.value())
        var rows = list(authed, "CSC")
        assertEquals("in_progress", rows.first { it["name"].asText() == "M2" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M3" }["status"].asText())

        // 依次完成 → 派生排序逐个接棒:null targetDate 垫底(完成 M3 后 planned={M4(null),M5,M6} → 启动 M5 非 M4)
        assertEquals(200, patch(authed, "CSC", m2, mapOf("status" to "completed")).status.value())
        rows = list(authed, "CSC")
        assertEquals("in_progress", rows.first { it["name"].asText() == "M3" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M4" }["status"].asText())
        assertEquals(200, patch(authed, "CSC", m3, mapOf("status" to "completed")).status.value())
        rows = list(authed, "CSC")
        // 同 targetDate 并列 → 先建者(M5)接棒;null 垫底(M4 仍 planned)
        assertEquals("in_progress", rows.first { it["name"].asText() == "M5" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M6" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M4" }["status"].asText())

        assertEquals(200, patch(authed, "CSC", m5, mapOf("status" to "completed")).status.value())
        rows = list(authed, "CSC")
        assertEquals("in_progress", rows.first { it["name"].asText() == "M6" }["status"].asText())

        // null 垫底最后被启动;完成后无 planned,静默成功无 current
        assertEquals(200, patch(authed, "CSC", m6, mapOf("status" to "completed")).status.value())
        rows = list(authed, "CSC")
        assertEquals("in_progress", rows.first { it["name"].asText() == "M4" }["status"].asText())
        assertEquals(200, patch(authed, "CSC", m4, mapOf("status" to "completed")).status.value())
        rows = list(authed, "CSC")
        assertTrue(rows.none { it["status"].asText() == "in_progress" })
    }

    // spec 0121 案 5,原子性关键证
    @Test
    fun `接棒级联 gate 未就绪 409 不级联`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CGB")
        val gate = createItem(authed, "CGB", "验收项")
        val m1 = createMilestone(authed, "CGB", mapOf("name" to "M1"))["milestoneId"].asText()
        val m2 = createMilestone(authed, "CGB", mapOf("name" to "M2", "targetDate" to "2026-03-01"))["milestoneId"].asText()
        authed
            .put()
            .uri("/api/projects/CGB/milestones/$m1/items")
            .body(mapOf("itemIds" to listOf(gate["itemId"].asText())))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(200, patch(authed, "CGB", m1, mapOf("status" to "in_progress")).status.value())

        // gate 未就绪 → 409,无级联:事务回滚,M1 仍 in_progress,M2 仍 planned
        assertEquals(409, patch(authed, "CGB", m1, mapOf("status" to "completed")).status.value())
        val rows = list(authed, "CGB")
        assertEquals("in_progress", rows.first { it["name"].asText() == "M1" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M2" }["status"].asText())
    }

    // spec 0121 案 6,锁默认拍板
    @Test
    fun `cancelled 不级联`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CCN")
        val m1 = createMilestone(authed, "CCN", mapOf("name" to "M1"))["milestoneId"].asText()
        val m2 = createMilestone(authed, "CCN", mapOf("name" to "M2", "targetDate" to "2026-03-01"))["milestoneId"].asText()
        assertEquals(200, patch(authed, "CCN", m1, mapOf("status" to "in_progress")).status.value())

        // in_progress → cancelled:仅 cancelled,下一个 planned 不被启动,current 空缺
        assertEquals(200, patch(authed, "CCN", m1, mapOf("status" to "cancelled")).status.value())
        val rows = list(authed, "CCN")
        assertEquals("cancelled", rows.first { it["name"].asText() == "M1" }["status"].asText())
        assertEquals("planned", rows.first { it["name"].asText() == "M2" }["status"].asText())
        assertTrue(rows.none { it["status"].asText() == "in_progress" })
    }
}
