package yangzhou.api.business.time

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0281(YPJ-423):工时用户可达动作全留痕——黑盒走 REST,断言活动行 kind/old/new/actor。 */
class TimeEntryActivityApiTest : AbstractApiTest() {
    private fun setup(): Pair<RestTestClient, String> {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val itemId = createItem(authed, "CHE", "x", estimate = true)["itemId"].asText()
        return authed to itemId
    }

    /** YPJ-396:开计时须 In Progress(迁 ACTIVE + assignee,抄 TimeEntryApiTest)。 */
    private fun activate(
        authed: RestTestClient,
        itemId: String,
    ) {
        val statuses =
            json.readTree(
                authed.get().uri("/api/projects/CHE").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )["statuses"]
        val target = statuses.filter { it["statusType"].asText() == "ACTIVE" }.minByOrNull { it["position"].asInt() }!!
        authed.put().uri("/api/items/$itemId/assignee").body(mapOf("assigneeItemId" to meMemberId(authed))).exchange().expectStatus().isOk()
        authed.patch().uri("/api/items/$itemId").body(mapOf("statusItemId" to target["statusId"].asText())).exchange().expectStatus().isOk()
    }

    private fun activity(
        authed: RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed.get().uri("/api/items/$itemId/activity").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
    )

    private fun rowsOfKind(
        authed: RestTestClient,
        itemId: String,
        kind: String,
    ) = activity(authed, itemId).filter { it["kind"].asText() == kind }

    private fun createEntry(
        authed: RestTestClient,
        itemId: String,
        body: Map<String, Any?>,
    ): String = json
        .readTree(
            authed.post().uri("/api/items/$itemId/time-entries").body(body).exchange().expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!,
        )["timeEntryId"]
        .asText()

    @Test
    fun `minutes 补录——time_logged 一行,new 为分钟数`() {
        val (authed, itemId) = setup()
        createEntry(authed, itemId, mapOf("minutes" to 30, "note" to "补半天"))
        val rows = rowsOfKind(authed, itemId, "time_logged")
        assertEquals(1, rows.size)
        assertEquals("30 分钟", rows[0]["newValue"].asText())
        assertTrue(rows[0]["actorMemberId"].asText().isNotEmpty())
    }

    @Test
    fun `起止补录——time_logged 一行,new 为起止区间`() {
        val (authed, itemId) = setup()
        createEntry(authed, itemId, mapOf("minutes" to null, "startedAt" to "2026-12-12T09:00:00Z", "endedAt" to "2026-12-12T11:00:00Z"))
        val rows = rowsOfKind(authed, itemId, "time_logged")
        assertEquals(1, rows.size)
        assertEquals("2026-12-12T09:00:00Z ~ 2026-12-12T11:00:00Z", rows[0]["newValue"].asText())
    }

    @Test
    fun `开计时停止——time_started 与 time_stopped 各一行`() {
        val (authed, itemId) = setup()
        activate(authed, itemId)
        val entryId = createEntry(authed, itemId, mapOf("minutes" to null))
        authed.post().uri("/api/time-entries/$entryId/stop").exchange().expectStatus().isOk()
        assertEquals(1, rowsOfKind(authed, itemId, "time_started").size)
        val stopped = rowsOfKind(authed, itemId, "time_stopped")
        assertEquals(1, stopped.size)
        assertTrue(stopped[0]["oldValue"].asText().isNotEmpty())
        assertTrue(stopped[0]["newValue"].asText().isNotEmpty())
    }

    @Test
    fun `开新自动停旧——旧票留 time_stopped 行`() {
        val (authed, i1) = setup()
        val i2 = createItem(authed, "CHE", "y", estimate = true)["itemId"].asText()
        activate(authed, i1)
        createEntry(authed, i1, mapOf("minutes" to null))
        activate(authed, i2)
        createEntry(authed, i2, mapOf("minutes" to null))
        assertEquals(1, rowsOfKind(authed, i1, "time_stopped").size)
        assertEquals(1, rowsOfKind(authed, i2, "time_started").size)
    }

    @Test
    fun `编辑 minutes——time_edited 一行,old 为原值`() {
        val (authed, itemId) = setup()
        val entryId = createEntry(authed, itemId, mapOf("minutes" to 30))
        authed.patch().uri("/api/time-entries/$entryId").body(mapOf("minutes" to 60)).exchange().expectStatus().isOk()
        val rows = rowsOfKind(authed, itemId, "time_edited")
        assertEquals(1, rows.size)
        assertEquals("30 分钟", rows[0]["oldValue"].asText())
        assertEquals("60 分钟", rows[0]["newValue"].asText())
    }

    @Test
    fun `删除工时——time_deleted 一行,old 为被删区间`() {
        val (authed, itemId) = setup()
        val entryId = createEntry(authed, itemId, mapOf("minutes" to 30))
        authed.delete().uri("/api/time-entries/$entryId").exchange().expectStatus().isNoContent()
        val rows = rowsOfKind(authed, itemId, "time_deleted")
        assertEquals(1, rows.size)
        assertTrue(rows[0]["oldValue"].asText().contains("30 分钟"))
        assertTrue(rows[0]["newValue"].isNull)
    }

    @Test
    fun `confirm 冻结无值变化——不留痕`() {
        val (authed, itemId) = setup()
        val entryId = createEntry(authed, itemId, mapOf("minutes" to 30))
        authed.patch().uri("/api/time-entries/$entryId").body(mapOf("minutes" to 30, "confirm" to true)).exchange().expectStatus().isOk()
        assertEquals(0, rowsOfKind(authed, itemId, "time_edited").size)
    }
}
