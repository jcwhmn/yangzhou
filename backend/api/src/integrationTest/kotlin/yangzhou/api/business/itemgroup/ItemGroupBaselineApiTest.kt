package yangzhou.api.business.itemgroup

import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-210(spec 0412):sprint 进 ACTIVE 定格计划基线,甘特行返回最近快照。 */
class ItemGroupBaselineApiTest : AbstractApiTest() {
    private fun createSprint(
        authed: RestTestClient,
        key: String,
        start: Boolean,
    ): String {
        val gid =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/$key/groups")
                    .body(mapOf("typeKey" to "sprint", "name" to "S1"))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["groupId"]
                .asText()
        if (start) {
            authed
                .post()
                .uri("/api/projects/$key/groups/$gid/actions/start")
                .exchange()
                .expectStatus()
                .isOk()
        }
        return gid
    }

    private fun assignGroup(
        authed: RestTestClient,
        itemId: String,
        groupId: String,
    ) {
        authed
            .put()
            .uri("/api/items/$itemId/group-membership")
            .body(mapOf("groupId" to groupId))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun patchDates(
        authed: RestTestClient,
        itemId: String,
        start: String,
        due: String,
    ) {
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("startDate" to start, "dueDate" to due))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun ganttRows(
        authed: RestTestClient,
        key: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/projects/$key/gantt?scope=all")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )["rows"]

    @Nested
    inner class `sprint 进入 ACTIVE` {
        @Test
        fun `should snapshot dual-date members and expose baseline in gantt`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "BLN")
            val sprint = createSprint(authed, "BLN", start = false)
            val dated = createItem(authed, "BLN", "双日期", estimate = true)["itemId"].asText()
            val noDates = createItem(authed, "BLN", "无日期")["itemId"].asText()
            patchDates(authed, dated, "2026-12-01", "2026-12-05")
            assignGroup(authed, dated, sprint)
            assignGroup(authed, noDates, sprint)

            // 开始 sprint → 只快照双日期成员
            authed
                .post()
                .uri("/api/projects/BLN/groups/$sprint/actions/start")
                .exchange()
                .expectStatus()
                .isOk()
            val cnt =
                jdbc.queryForObject(
                    "select count(*) from item_group_baseline where group_object_id = ?::uuid",
                    Long::class.java,
                    sprint,
                )
            assertEquals(1L, cnt)

            // 开始后改期:基线保持原值,计划条用新值
            patchDates(authed, dated, "2026-12-10", "2026-12-20")
            val rows = ganttRows(authed, "BLN")
            val row = rows.first { it["itemId"].asText() == dated }
            assertEquals("2026-12-10T00:00", row["startDate"].asText())
            assertEquals("2026-12-20T23:59:59", row["dueDate"].asText())
            assertEquals("2026-12-01T00:00", row["baselineStartDate"].asText())
            assertEquals("2026-12-05T23:59:59", row["baselineDueDate"].asText())

            // 中途拉入新 item 不补快照 → 无基线
            val late = createItem(authed, "BLN", "中途拉入", estimate = true)["itemId"].asText()
            patchDates(authed, late, "2026-12-02", "2026-12-03")
            assignGroup(authed, late, sprint)
            val lateRow = ganttRows(authed, "BLN").first { it["itemId"].asText() == late }
            assertTrue(lateRow["baselineStartDate"].isNull)
            assertTrue(lateRow["baselineDueDate"].isNull)
        }

        @Test
        fun `should return null baseline when no snapshot exists`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "BLZ")
            val item = createItem(authed, "BLZ", "计划中", estimate = true)["itemId"].asText()
            patchDates(authed, item, "2026-12-01", "2026-12-02")
            val row = ganttRows(authed, "BLZ").first { it["itemId"].asText() == item }
            assertTrue(row["baselineStartDate"].isNull)
            assertTrue(row["baselineDueDate"].isNull)
        }
    }
}
