package yangzhou.api.business.time

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** JCW-122:V8-S3 工时黑盒(计时器唯一自动停旧/补录/互斥 400/合计聚合/越权 404)。 */
class TimeEntryApiTest : AbstractApiTest() {
    /** YPJ-396:开计时须在 In Progress 票上;取项目 ACTIVE(position 最小)迁移。 */
    private fun activate(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
    ) {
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
        val target = statuses.filter { it["statusType"].asText() == "ACTIVE" }.minByOrNull { it["position"].asInt() }!!
        // 离 To Do 须有 assignee(开工须有主)
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to meMemberId(authed)))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to target["statusId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun setup(): Triple<org.springframework.test.web.servlet.client.RestTestClient, String, String> {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x", estimate = true)["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y", estimate = true)["itemId"].asText()
        return Triple(authed, i1, i2)
    }

    private fun log(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId/time-entries")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Test
    fun `计时——开新自动停旧——明细折算分钟——stop 幂等保护`() {
        val (authed, i1, i2) = setup()

        // 开计时(item1;先迁 In Progress,YPJ-396)
        activate(authed, i1)
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isCreated()
        // 直接再开(item2)→ item1 自动停旧
        activate(authed, i2)
        authed
            .post()
            .uri("/api/items/$i2/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isCreated()

        val log1 = log(authed, i1)
        assertEquals(1, log1["entries"].size())
        assertTrue(!log1["entries"][0]["endedAt"].isNull) // 被自动停旧

        // 停止 item2 计时
        val running = log(authed, i2)["entries"][0]["timeEntryId"].asText()
        authed
            .post()
            .uri("/api/time-entries/$running/stop")
            .exchange()
            .expectStatus()
            .isOk()
        // 重复 stop → 409
        authed
            .post()
            .uri("/api/time-entries/$running/stop")
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `计时只在 In Progress 票——To Do 与 Done 开计时 409——补录不受限——迁回后可计 YPJ-396`() {
        val (authed, i1, _) = setup()

        // To Do(新建默认)开计时 → 409
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isEqualTo(409)

        // To Do 补录不受限
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 30))
            .exchange()
            .expectStatus()
            .isCreated()

        // 迁 Done → 开计时仍 409,补录仍可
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
        val doneId = statuses.first { it["statusType"].asText() == "FINAL" }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$i1")
            .body(mapOf("statusItemId" to doneId))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 15))
            .exchange()
            .expectStatus()
            .isCreated()

        // 迁回 In Progress → 开计时恢复
        activate(authed, i1)
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isCreated()
    }

    @Test
    fun `补录 minutes——合计正确——互斥 400——非法分钟 400`() {
        val (authed, i1, i2) = setup()

        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 90, "note" to "补周一"))
            .exchange()
            .expectStatus()
            .isCreated()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 30))
            .exchange()
            .expectStatus()
            .isCreated()

        val log1 = log(authed, i1)
        assertEquals(120, log1["totalMinutes"].asLong())
        assertEquals(30, log1["entries"][0]["minutes"].asLong()) // 倒序:最近的在前
        assertEquals(90, log1["entries"][1]["minutes"].asLong())

        // 补录带 startedAt → 400(互斥)
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 10, "startedAt" to "2026-09-13T00:00:00Z"))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // minutes 非法 → 400
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 0))
            .exchange()
            .expectStatus()
            .isBadRequest()

        // item2 无工时 → 合计 0
        assertEquals(0, log(authed, i2)["totalMinutes"].asLong())
    }

    @Test
    fun `按人聚合——summary 含我并排序`() {
        val (authed, i1, _) = setup()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 90))
            .exchange()
            .expectStatus()
            .isCreated()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 30))
            .exchange()
            .expectStatus()
            .isCreated()

        val summary =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/CHE/time-summary")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(1, summary.size())
        assertEquals("me", summary[0]["displayName"].asText())
        assertEquals(120, summary[0]["totalMinutes"].asLong())
        assertEquals(2, summary[0]["entryCount"].asInt())
    }

    @Test
    fun `越权 stop 404——未知项目 summary 404`() {
        val (authed, _, _) = setup()

        // 小李名下一条计时(jdbc 直插,模拟他人计时)
        authed
            .post()
            .uri("/api/members")
            .body(mapOf("displayName" to "小李"))
            .exchange()
            .expectStatus()
            .isCreated()
        val xiaoLiId = jdbc.queryForList("select object_id from member where display_name = '小李'")[0]["object_id"]
        val itemId = jdbc.queryForList("select object_id from item where title = 'x'")[0]["object_id"]
        jdbc.update(
            "insert into time_entry (object_id, item_object_id, member_object_id, started_at) values (gen_random_uuid(), ?, ?, now())",
            itemId,
            xiaoLiId,
        )
        val entryId =
            jdbc
                .queryForList(
                    "select object_id from time_entry where member_object_id = ?",
                    xiaoLiId,
                )[0]["object_id"]
                .toString()

        // 我不能停小李的计时
        authed
            .post()
            .uri("/api/time-entries/$entryId/stop")
            .exchange()
            .expectStatus()
            .isNotFound()

        authed
            .get()
            .uri("/api/projects/NOPE/time-summary")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `起止补录——真实时间落库——分钟按段折算`() {
        val (authed, i1, _) = setup()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(
                mapOf<String, Any?>(
                    "minutes" to null,
                    "startedAt" to "2026-10-07T01:00:00Z",
                    "endedAt" to "2026-10-07T03:30:00Z",
                    "note" to "分支提交段",
                ),
            ).exchange()
            .expectStatus()
            .isCreated()

        val e = log(authed, i1)["entries"][0]
        assertEquals("2026-10-07T01:00:00Z", e["startedAt"].asText())
        assertEquals(150, e["minutes"].asLong())
        assertEquals("分支提交段", e["note"].asText())
    }

    @Test
    fun `起止补录负例——不成对 400——end 不晚于 start 400——与 minutes 互斥 400——坏格式 400`() {
        val (authed, i1, _) = setup()
        val post: (Map<String, Any?>) -> org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec =
            { b ->
                authed
                    .post()
                    .uri("/api/items/$i1/time-entries")
                    .body(b)
                    .exchange()
            }
        post(mapOf<String, Any?>("minutes" to null, "startedAt" to "2026-10-07T01:00:00Z")).expectStatus().isBadRequest()
        post(
            mapOf<String, Any?>("minutes" to null, "startedAt" to "2026-10-07T03:00:00Z", "endedAt" to "2026-10-07T01:00:00Z"),
        ).expectStatus().isBadRequest()
        post(
            mapOf<String, Any?>("minutes" to 30, "startedAt" to "2026-10-07T01:00:00Z", "endedAt" to "2026-10-07T02:00:00Z"),
        ).expectStatus().isBadRequest()
        post(
            mapOf<String, Any?>("minutes" to null, "startedAt" to "not-a-time", "endedAt" to "2026-10-07T02:00:00Z"),
        ).expectStatus().isBadRequest()
        assertEquals(0, log(authed, i1)["entries"].size())
    }

    // ---------- YPJ-179(spec 0124)time-report ----------

    private fun reportJson(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        key: String,
        query: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/projects/$key/time-report$query")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Test
    fun `报表——补录与起止计入——byType 显示名——byDay 含固定日——窗口过滤——空项目三空数组`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "x", estimate = true)["itemId"].asText()
        val i2 = createItem(authed, "CHE", "y", estimate = true)["itemId"].asText()
        // 类型定义改名(byType 显示名 join 定义表)
        authed
            .patch()
            .uri("/api/projects/CHE/item-types/task")
            .body(mapOf("name" to "杂活"))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 60))
            .exchange()
            .expectStatus()
            .isCreated()
        authed
            .post()
            .uri("/api/items/$i2/time-entries")
            .body(
                mapOf<String, Any?>(
                    "minutes" to null,
                    "startedAt" to "2026-11-06T01:00:00Z",
                    "endedAt" to "2026-11-06T03:00:00Z",
                ),
            ).exchange()
            .expectStatus()
            .isCreated()

        val rep = reportJson(authed, "CHE", "")
        assertEquals(180, rep["byMember"][0]["totalMinutes"].asLong())
        assertEquals(2, rep["byMember"][0]["entryCount"].asInt())
        assertEquals(1, rep["byType"].size()) // 两 item 同为 task → 单桶
        assertEquals("task", rep["byType"][0]["typeKey"].asText())
        assertEquals("杂活", rep["byType"][0]["typeName"].asText())
        assertEquals(180, rep["byType"][0]["minutes"].asLong())
        assertEquals(180, rep["byDay"].toList().sumOf { it["minutes"].asLong() })
        assertEquals(120, rep["byDay"].first { it["date"].asText() == "2026-11-06" }["minutes"].asLong())

        // 窗口过滤:只含固定日
        val win = reportJson(authed, "CHE", "?from=2026-11-06T00:00:00Z&to=2026-11-06T23:59:59Z")
        assertEquals(120, win["byMember"][0]["totalMinutes"].asLong())
        assertEquals(1, win["byDay"].size())

        // 闭区间边界(spec 0354):from/to 正好压在条目 startedAt 上 → 计入;跨月大区间(含 now 补录)→ 两笔都计入
        val edge = reportJson(authed, "CHE", "?from=2026-11-06T01:00:00Z&to=2026-11-06T01:00:00Z")
        assertEquals(120, edge["byMember"][0]["totalMinutes"].asLong())
        val span = reportJson(authed, "CHE", "?from=2026-10-01T00:00:00Z&to=2027-01-01T00:00:00Z")
        assertEquals(180, span["byMember"][0]["totalMinutes"].asLong())
        val nohit = reportJson(authed, "CHE", "?from=2026-11-07T00:00:00Z&to=2026-11-08T00:00:00Z")
        assertEquals(0, nohit["byMember"].size())

        // 空项目:三空数组
        createProject(authed, "CHE2")
        val empty = reportJson(authed, "CHE2", "")
        assertEquals(0, empty["byMember"].size())
        assertEquals(0, empty["byType"].size())
        assertEquals(0, empty["byDay"].size())
    }

    @Test
    fun `报表——groupId 过滤——未知组 404——窗口负例 400——未知项目 404`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val i1 = createItem(authed, "CHE", "in-sprint", estimate = true)["itemId"].asText()
        val i2 = createItem(authed, "CHE", "out", estimate = true)["itemId"].asText()
        val gid =
            json.readTree(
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
            )["groupId"].asText()
        authed
            .put()
            .uri("/api/items/$i1/group-membership")
            .body(mapOf("groupId" to gid, "groupType" to "sprint"))
            .exchange()
        authed
            .post()
            .uri("/api/items/$i1/time-entries")
            .body(mapOf("minutes" to 30))
            .exchange()
            .expectStatus()
            .isCreated()
        authed
            .post()
            .uri("/api/items/$i2/time-entries")
            .body(mapOf("minutes" to 40))
            .exchange()
            .expectStatus()
            .isCreated()

        val rep = reportJson(authed, "CHE", "?groupId=$gid")
        assertEquals(30, rep["byMember"][0]["totalMinutes"].asLong())
        assertEquals(1, rep["byMember"][0]["entryCount"].asInt())

        authed
            .get()
            .uri("/api/projects/CHE/time-report?groupId=${java.util.UUID.randomUUID()}")
            .exchange()
            .expectStatus()
            .isNotFound()
        authed
            .get()
            .uri("/api/projects/CHE/time-report?from=2026-11-14T00:00:00Z&to=2026-11-01T00:00:00Z")
            .exchange()
            .expectStatus()
            .isBadRequest()
        authed
            .get()
            .uri("/api/projects/CHE/time-report?from=not-a-time")
            .exchange()
            .expectStatus()
            .isBadRequest()
        authed
            .get()
            .uri("/api/projects/NOPE/time-report")
            .exchange()
            .expectStatus()
            .isNotFound()
    }
}
