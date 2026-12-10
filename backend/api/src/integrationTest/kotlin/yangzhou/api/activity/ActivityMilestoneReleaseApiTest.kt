package yangzhou.api.activity

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0274(YPJ-419):里程碑全量替换按差集逐 item、release 挂/摘各留一行;幂等与 409 路径零行。 */
class ActivityMilestoneReleaseApiTest : AbstractApiTest() {
    private fun activityRows(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
    ) = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId/activity")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun ofKind(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
        kind: String,
    ) = activityRows(authed, itemId).filter { it["kind"].asText() == kind }

    private fun createMilestone(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        key: String,
        name: String,
    ): String = json.readTree(
        authed
            .post()
            .uri("/api/projects/$key/milestones")
            .body(mapOf("name" to name))
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )["milestoneId"].asText()

    private fun setMilestoneItems(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        key: String,
        mid: String,
        ids: List<String>,
    ) {
        authed
            .put()
            .uri("/api/projects/$key/milestones/$mid/items")
            .body(mapOf("itemIds" to ids))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun attachRelease(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
        releaseId: String?,
    ): Int = authed
        .put()
        .uri("/api/items/$itemId/release-membership")
        .body(mapOf("releaseId" to releaseId))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()
        .status
        .value()

    @Test
    fun `里程碑全量替换——按差集逐 item 留一行,同集合重放零行`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "GATE")
        val a = createItem(authed, "GATE", "A")["itemId"].asText()
        val b = createItem(authed, "GATE", "B")["itemId"].asText()
        val c = createItem(authed, "GATE", "C")["itemId"].asText()
        val mid = createMilestone(authed, "GATE", "MVP")

        // T1:从空设为 [A,B] → A/B 各一行,new = 里程碑名
        setMilestoneItems(authed, "GATE", mid, listOf(a, b))
        val ra = ofKind(authed, a, "milestone_changed")
        assertEquals(1, ra.size)
        assertTrue(ra[0]["oldValue"].isNull)
        assertEquals("MVP", ra[0]["newValue"].asText())
        assertEquals(1, ofKind(authed, b, "milestone_changed").size)

        // T2:同集合重放 → 零新行
        setMilestoneItems(authed, "GATE", mid, listOf(a, b))
        assertEquals(1, ofKind(authed, a, "milestone_changed").size)
        assertEquals(1, ofKind(authed, b, "milestone_changed").size)

        // T3:改为 [B,C] → A 一行移出,B 无行,C 一行加入
        setMilestoneItems(authed, "GATE", mid, listOf(b, c))
        val ra2 = ofKind(authed, a, "milestone_changed")
        assertEquals(2, ra2.size)
        val removed = ra2.first { !it["oldValue"].isNull }
        assertEquals("MVP", removed["oldValue"].asText())
        assertTrue(removed["newValue"].isNull)
        assertEquals(1, ofKind(authed, b, "milestone_changed").size)
        val rc = ofKind(authed, c, "milestone_changed")
        assertEquals(1, rc.size)
        assertEquals("MVP", rc[0]["newValue"].asText())
    }

    @Test
    fun `release 挂与摘各一行——幂等与 409 路径零新行`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "REL")
        val itemId = createItem(authed, "REL", "x")["itemId"].asText()
        val r1 =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/REL/releases")
                    .body(mapOf("name" to "v1.0"))
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["releaseId"].asText()
        val r2 =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/REL/releases")
                    .body(mapOf("name" to "v1.1"))
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["releaseId"].asText()

        // T4:挂 → old null,new = release 名
        assertEquals(200, attachRelease(authed, itemId, r1))
        val rows = ofKind(authed, itemId, "release_changed")
        assertEquals(1, rows.size)
        assertTrue(rows[0]["oldValue"].isNull)
        assertEquals("v1.0", rows[0]["newValue"].asText())

        // T5:同 release 重挂(幂等早退)→ 零新行
        assertEquals(200, attachRelease(authed, itemId, r1))
        assertEquals(1, ofKind(authed, itemId, "release_changed").size)

        // T7:已属 planned r1 再挂 r2 → 409,零新行
        assertEquals(409, attachRelease(authed, itemId, r2))
        assertEquals(1, ofKind(authed, itemId, "release_changed").size)

        // T6:摘 → old = release 名,new null
        assertEquals(200, attachRelease(authed, itemId, null))
        val rows2 = ofKind(authed, itemId, "release_changed")
        assertEquals(2, rows2.size)
        val detached = rows2.first { !it["oldValue"].isNull }
        assertEquals("v1.0", detached["oldValue"].asText())
        assertTrue(detached["newValue"].isNull)
    }
}
