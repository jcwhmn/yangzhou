package yangzhou.api.business.time

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * spec 0255(YPJ-272):工时修正/删除黑盒——PATCH 冻结语义、DELETE 墓碑抑制重建、404/409/400 边界。
 * auto 行布置同 WorkTimeEngineApiTest(直插 branch ref + 手动 reconcile)。
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["yangzhou.github.poll-enabled=false", "yangzhou.worktime.reconcile-enabled=false"],
)
class TimeEntryCorrectionApiTest : AbstractApiTest() {
    @Autowired
    lateinit var workTime: WorkTimeEngine

    private lateinit var authed: RestTestClient
    private lateinit var itemId: String

    private fun setup(): RestTestClient {
        authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        authed
            .patch()
            .uri("/api/projects/CHE/settings")
            .body(mapOf("workMode" to "wall"))
            .exchange()
            .expectStatus()
            .isOk()
        itemId = createItem(authed, "CHE", "x")["itemId"].asText()
        // reconcile 要求 assignee 非空(同 WorkTimeEngineApiTest)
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
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to meId))
            .exchange()
            .expectStatus()
            .isOk()
        // YPJ-396:计时只允许 In Progress 票——先迁 ACTIVE(spec 0255 As-built 补,merge 后首跑暴露)
        val inProgress =
            json
                .readTree(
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
                .first { it["name"].asText() == "In Progress" }["statusId"]
                .asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to inProgress))
            .exchange()
            .expectStatus()
            .isOk()
        return authed
    }

    private fun seedBranchRef() {
        jdbc.update(
            "insert into item_git_ref (object_id, item_object_id, kind, repo, ref, created_at) " +
                "values (md5(random()::text || clock_timestamp()::text)::uuid, ?::uuid, 'branch', 'octo/r', 'CHE-1-x', now() - interval '4 hours')",
            itemId,
        )
        workTime.reconcileItem(java.util.UUID.fromString(itemId))
    }

    private fun autoEntryIds(): List<String> = jdbc
        .queryForList("select object_id from time_entry where item_object_id = ?::uuid and source = 'auto'", itemId)
        .map { it["object_id"].toString() }

    private fun manualEntry(
        minutes: Int = 60,
        note: String? = null,
    ): String = json
        .readTree(
            authed
                .post()
                .uri("/api/items/$itemId/time-entries")
                .body(mapOf("minutes" to minutes, "note" to note))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["timeEntryId"]
        .asText()

    private fun patch(
        entryId: String,
        body: Map<String, Any?>,
    ): RestTestClient.ResponseSpec = authed
        .patch()
        .uri("/api/time-entries/$entryId")
        .body(body)
        .exchange()

    // ---------- PATCH ----------

    @Test
    fun `修正 manual 行——分钟与备注更新——source 保持 manual`() {
        setup()
        val id = manualEntry(60, "原")

        patch(id, mapOf("minutes" to 30, "note" to "改过"))
            .expectStatus()
            .isOk()

        val log =
            json.readTree(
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
        assertEquals(30, log["totalMinutes"].asLong())
        assertEquals(30, log["entries"][0]["minutes"].asLong())
        assertEquals("改过", log["entries"][0]["note"].asText())
        assertEquals("manual", log["entries"][0]["source"].asText())
    }

    @Test
    fun `修正 auto 行——冻结为 manual 且 source_key 保留`() {
        setup()
        seedBranchRef()
        val id = autoEntryIds().single()

        val body =
            json.readTree(
                patch(id, mapOf("minutes" to 45))
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("manual", body["source"].asText())

        val row = jdbc.queryForMap("select source, source_key from time_entry where object_id = ?::uuid", id)
        assertEquals("manual", row["source"])
        assertTrue(row["source_key"] != null, "冻结行必须保留 source_key")

        // 重算:冻结行是 manual,不被删重建
        workTime.reconcileItem(java.util.UUID.fromString(itemId))
        val frozen = jdbc.queryForMap("select minutes from time_entry where object_id = ?::uuid", id)
        assertEquals(45, frozen["minutes"])
    }

    @Test
    fun `confirm 无变化——冻结 manual 数值不动`() {
        setup()
        seedBranchRef()
        val id = autoEntryIds().single()
        val before = jdbc.queryForMap("select started_at, ended_at from time_entry where object_id = ?::uuid", id)

        val body =
            json.readTree(
                patch(id, mapOf<String, Any?>("confirm" to true))
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("manual", body["source"].asText())
        val after = jdbc.queryForMap("select started_at, ended_at from time_entry where object_id = ?::uuid", id)
        assertEquals(before["started_at"], after["started_at"])
        assertEquals(before["ended_at"], after["ended_at"])
    }

    @Test
    fun `空 body 400——minutes 非正 400`() {
        setup()
        val id = manualEntry()
        patch(id, mapOf<String, Any?>()).expectStatus().isBadRequest()
        patch(id, mapOf("minutes" to 0)).expectStatus().isBadRequest()
        patch(id, mapOf("minutes" to -3)).expectStatus().isBadRequest()
    }

    @Test
    fun `计时中修正与删除 409`() {
        setup()
        authed
            .post()
            .uri("/api/items/$itemId/time-entries")
            .body(mapOf<String, Any?>("minutes" to null))
            .exchange()
            .expectStatus()
            .isCreated()
        val id =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/items/$itemId/time-entries")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["entries"][0]["timeEntryId"]
                .asText()

        patch(id, mapOf("minutes" to 30)).expectStatus().isEqualTo(409)
        authed.delete().uri("/api/time-entries/$id").exchange().expectStatus().isEqualTo(409)
    }

    @Test
    fun `非本人与不存在 404`() {
        setup()
        authed
            .post()
            .uri("/api/members")
            .body(mapOf("displayName" to "小李"))
            .exchange()
            .expectStatus()
            .isCreated()
        val xiaoLi = jdbc.queryForList("select object_id from member where display_name = '小李'")[0]["object_id"]
        val itemOid = jdbc.queryForList("select object_id from item where title = 'x'")[0]["object_id"]
        jdbc.update(
            "insert into time_entry (object_id, item_object_id, member_object_id, started_at, ended_at, minutes) values (gen_random_uuid(), ?::uuid, ?::uuid, now(), now() + interval '30 minutes', 30)",
            itemOid,
            xiaoLi,
        )
        val id = jdbc.queryForList("select object_id from time_entry where member_object_id = ?::uuid", xiaoLi)[0]["object_id"].toString()

        patch(id, mapOf("minutes" to 30)).expectStatus().isNotFound()
        authed.delete().uri("/api/time-entries/$id").exchange().expectStatus().isNotFound()
        patch(java.util.UUID.randomUUID().toString(), mapOf("minutes" to 30)).expectStatus().isNotFound()
    }

    // ---------- DELETE ----------

    @Test
    fun `删除 manual 行——204 行消失`() {
        setup()
        val id = manualEntry()

        authed.delete().uri("/api/time-entries/$id").exchange().expectStatus().isNoContent()

        assertEquals(0, logCount())
    }

    @Test
    fun `删除 auto 行——墓碑落库——重算不重建该段——二次删除 404`() {
        setup()
        seedBranchRef()
        val ids = autoEntryIds()
        val deletedId = ids.first()
        val segment = jdbc.queryForMap("select started_at, ended_at, source_key from time_entry where object_id = ?::uuid", deletedId)

        authed.delete().uri("/api/time-entries/$deletedId").exchange().expectStatus().isNoContent()

        assertEquals(1, countDismissals(), "auto 段删除必须写墓碑")

        // 重算:该段不复活
        workTime.reconcileItem(java.util.UUID.fromString(itemId))
        val after = autoEntryIds()
        assertTrue(!after.contains(deletedId), "已删段不得重建")

        // 幂等:同一 source_key 二次 DELETE → 404,墓碑仍一行
        authed.delete().uri("/api/time-entries/$deletedId").exchange().expectStatus().isNotFound()
        assertEquals(1, countDismissals())
    }

    private fun logCount(): Int = json
        .readTree(
            authed
                .get()
                .uri("/api/items/$itemId/time-entries")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["entries"]
        .size()

    private fun countDismissals(): Long = jdbc.queryForObject("select count(*) from work_time_dismissal", Long::class.java)
}
