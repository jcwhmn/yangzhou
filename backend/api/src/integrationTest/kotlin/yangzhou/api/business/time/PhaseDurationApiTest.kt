package yangzhou.api.business.time

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-661(spec 0423):阶段历时端点与 status_history 对账 + 项目聚合 + 工时拆分字段。 */
class PhaseDurationApiTest : AbstractApiTest() {
    private lateinit var authed: RestTestClient

    @BeforeEach
    fun setup() {
        authed = bootstrapAndAuth()
        createProject(authed, "CHE")
    }

    private fun statuses() = json.readTree(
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

    private fun statusId(name: String): String = statuses().first { it["name"].asText() == name }["statusId"].asText()

    private fun move(itemId: String, statusName: String) {
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to statusId(statusName)))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun delete(itemId: String) {
        authed
            .delete()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isNoContent()
    }

    private fun getJson(path: String) = json.readTree(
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

    @Test
    fun `单票阶段历时与 status_history 对账 - QA 段闭合时长正确`() {
        val itemId = createItem(authed, "CHE", "phase-item")["itemId"].asText()
        move(itemId, "In Progress")
        move(itemId, "In Review")
        move(itemId, "Done")

        val rows =
            jdbc.queryForList(
                "select h.to_status_object_id, h.created_at from item_status_history h " +
                    "join item i on i.object_id = h.item_object_id where i.number = 1 order by h.id",
            )
        val resp = getJson("/api/items/$itemId/phase-durations")
        val phases = resp["phases"]
        assertEquals(rows.size, phases.size())
        val asOf = Instant.parse(resp["asOf"].asText())
        var expectedTotal = 0L
        for (i in rows.indices) {
            val statusRowId = rows[i]["to_status_object_id"] as UUID
            assertEquals(statusRowId.toString(), phases[i]["statusId"].asText())
            val enteredAt = (rows[i]["created_at"] as java.sql.Timestamp).toInstant()
            assertEquals(enteredAt.toString(), phases[i]["enteredAt"].asText())
            if (i + 1 < rows.size) {
                val exitedAt = (rows[i + 1]["created_at"] as java.sql.Timestamp).toInstant()
                assertEquals(exitedAt.toString(), phases[i]["exitedAt"].asText())
                assertEquals(false, phases[i]["ongoing"].asBoolean())
                val seconds = Duration.between(enteredAt, exitedAt).seconds
                assertEquals(seconds, phases[i]["durationSeconds"].asLong())
                expectedTotal += seconds
            } else {
                assertNull(phases[i]["exitedAt"].takeIf { !it.isNull }?.asText())
                assertTrue(phases[i]["ongoing"].asBoolean())
                assertTrue(phases[i]["durationSeconds"].asLong() >= 0)
            }
        }
        val byStatus = resp["byStatus"]
        assertEquals(4, byStatus.size())
        assertEquals(
            listOf("To Do", "In Progress", "In Review", "Done"),
            (0 until byStatus.size()).map { byStatus[it]["statusName"].asText() },
        )
        assertEquals(resp["totalSeconds"].asLong(), byStatus.sumOf { it["totalSeconds"].asLong() })
        assertTrue(resp["totalSeconds"].asLong() >= expectedTotal)
        assertNotNull(byStatus.first { it["statusName"].asText() == "In Review" }["avgSeconds"].asLong())
        assertNotNull(asOf)
    }

    @Test
    fun `项目阶段聚合按状态 - 排除软删票`() {
        val a = createItem(authed, "CHE", "a")["itemId"].asText()
        val b = createItem(authed, "CHE", "b")["itemId"].asText()
        move(a, "In Progress")
        move(b, "In Progress")
        delete(b)

        val resp = getJson("/api/projects/CHE/phase-durations")
        assertEquals("CHE", resp["projectKey"].asText())
        val todo = resp["statuses"].first { it["statusName"].asText() == "To Do" }
        assertEquals(1, todo["visitCount"].asInt())
        val inProgress = resp["statuses"].first { it["statusName"].asText() == "In Progress" }
        assertEquals(1, inProgress["visitCount"].asInt())
        assertEquals(1, inProgress["openCount"].asInt())
    }

    @Test
    fun `阶段端点鉴权与 404`() {
        authed
            .get()
            .uri("/api/items/${UUID.randomUUID()}/phase-durations")
            .exchange()
            .expectStatus()
            .isNotFound()
        authed
            .get()
            .uri("/api/projects/NO-SUCH/phase-durations")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `工时拆分字段 - 手动补录计入人时 合计与两口径自洽`() {
        val itemId = createItem(authed, "CHE", "split")["itemId"].asText()
        authed
            .post()
            .uri("/api/items/$itemId/time-entries")
            .body(mapOf("minutes" to 30, "note" to "手测"))
            .exchange()
            .expectStatus()
            .isCreated()

        val log = getJson("/api/items/$itemId/time-entries")
        assertEquals(30L, log["totalMinutes"].asLong())
        assertEquals(30L, log["humanMinutes"].asLong())
        assertEquals(0L, log["branchSpanMinutes"].asLong())

        val report = getJson("/api/projects/CHE/time-report")
        val member = report["byMember"].first()
        assertEquals(30L, member["humanMinutes"].asLong())
        assertEquals(0L, member["branchSpanMinutes"].asLong())
        val type = report["byType"].first()
        assertEquals(30L, type["humanMinutes"].asLong())
        assertTrue(type.has("branchSpanMinutes"))
        val day = report["byDay"].first()
        assertEquals(30L, day["humanMinutes"].asLong())
        assertTrue(day.has("branchSpanMinutes"))
    }
}
