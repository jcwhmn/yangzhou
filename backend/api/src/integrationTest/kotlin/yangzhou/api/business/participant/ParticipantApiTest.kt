package yangzhou.api.business.participant

import org.junit.jupiter.api.Nested
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0424(YPJ-657):参与者与工作角色集成(关键路径 + 契约边界)。 */
class ParticipantApiTest : AbstractApiTest() {
    @Autowired
    lateinit var backfillService: ParticipantBackfillService

    private fun body(
        client: RestTestClient,
        uri: String,
    ) = json.readTree(
        client
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult().responseBody!!,
    )

    private fun addWorkspaceMember(
        authed: RestTestClient,
        displayName: String,
    ): String = json
        .readTree(
            authed
                .post()
                .uri("/api/members")
                .body(mapOf("displayName" to displayName))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult().responseBody!!,
        )["memberId"].asText()

    private fun statusId(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String = body(authed, "/api/projects/$key")["statuses"].first { it["name"].asText() == name }["statusId"].asText()

    private fun move(
        authed: RestTestClient,
        key: String,
        itemId: String,
        statusName: String,
    ) = authed
        .patch()
        .uri("/api/items/$itemId")
        .body(mapOf("statusItemId" to statusId(authed, key, statusName)))
        .exchange()

    private fun participants(
        client: RestTestClient,
        itemId: String,
    ) = json.readTree(
        client
            .get()
            .uri("/api/items/$itemId/participants")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult().responseBody!!,
    )

    private fun putParticipants(
        client: RestTestClient,
        itemId: String,
        entries: List<Map<String, Any?>>,
    ) = client
        .put()
        .uri("/api/items/$itemId/participants")
        .body(mapOf("participants" to entries))
        .exchange()

    @Nested
    inner class roles {
        @Test
        fun `bootstrap seeds six defaults, custom role joins list and kind role accepted`() {
            val a = bootstrapAndAuth()
            createProject(a, "ROL")

            val roles = body(a, "/api/projects/ROL/roles")
            assertEquals(listOf("developer", "frontend", "backend", "qa", "reviewer", "po"), roles.map { it["key"].asText() })
            assertTrue(roles.all { it.has("roleId") })

            a.post().uri("/api/attributes").body(mapOf("name" to "handtester", "kind" to "role")).exchange().expectStatus().isCreated()
            val after = body(a, "/api/projects/ROL/roles")
            assertEquals(7, after.size())
            assertTrue(after.any { it["key"].asText() == "handtester" })
            assertTrue(body(a, "/api/attributes").any { it["name"].asText() == "handtester" && it["kind"].asText() == "role" })
        }
    }

    @Nested
    inner class replaceAndList {
        @Test
        fun `put replaces active set, preserves source, soft removes and logs activity`() {
            val a = bootstrapAndAuth()
            createProject(a, "PAR")
            val itemId = createItem(a, "PAR", "参与者票")["itemId"].asText()
            val bob = addWorkspaceMember(a, "老二")
            addPoolMember(a, "PAR", bob)
            val me = meMemberId(a)

            assertTrue(participants(a, itemId).isEmpty())

            putParticipants(
                a,
                itemId,
                listOf(mapOf("memberId" to me, "roleKey" to "developer"), mapOf("memberId" to bob, "roleKey" to "qa")),
            ).expectStatus().isOk()

            val first = participants(a, itemId)
            assertEquals(2, first.size())
            assertEquals(setOf("me", "老二"), first.map { it["memberName"].asText() }.toSet())
            assertEquals(setOf("developer", "qa"), first.map { it["roleKey"].asText() }.toSet())
            assertTrue(first.all { it["source"].asText() == "manual" })
            assertEquals(
                2,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'participant_added'", Int::class.java, itemId),
            )
            // owner 未被写入/改动
            assertEquals(null, body(a, "/api/items/$itemId")["assignee"].textValue())

            // 幂等:同集合再 PUT,零新 activity、source 不变
            putParticipants(
                a,
                itemId,
                listOf(mapOf("memberId" to me, "roleKey" to "developer"), mapOf("memberId" to bob, "roleKey" to "qa")),
            ).expectStatus().isOk()
            assertEquals(
                2,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'participant_added'", Int::class.java, itemId),
            )

            // 移出 me → 软移出保留历史;再重加 = 新行
            putParticipants(a, itemId, listOf(mapOf("memberId" to bob, "roleKey" to "qa"))).expectStatus().isOk()
            assertEquals(1, participants(a, itemId).size())
            assertEquals(
                1,
                jdbc.queryForObject(
                    "select count(*) from item_participant where item_object_id = ?::uuid and member_object_id = ?::uuid and removed_at is not null",
                    Int::class.java, itemId, me,
                ),
            )
            putParticipants(
                a,
                itemId,
                listOf(mapOf("memberId" to me, "roleKey" to "developer"), mapOf("memberId" to bob, "roleKey" to "qa")),
            ).expectStatus().isOk()
            assertEquals(
                2,
                jdbc.queryForObject(
                    "select count(*) from item_participant where item_object_id = ?::uuid and member_object_id = ?::uuid and role_object_id = (select object_id from attribute_definition where kind='role' and name='developer')",
                    Int::class.java, itemId, me,
                ),
            )
            assertEquals(2, participants(a, itemId).size())

            // 空数组 → 全部软移出
            putParticipants(a, itemId, emptyList()).expectStatus().isOk()
            assertTrue(participants(a, itemId).isEmpty())
        }

        @Test
        fun `validation boundaries 400 and missing item 404`() {
            val a = bootstrapAndAuth()
            createProject(a, "PAR2")
            val itemId = createItem(a, "PAR2", "边界")["itemId"].asText()
            val bob = addWorkspaceMember(a, "老二")
            addPoolMember(a, "PAR2", bob)
            val stranger = addWorkspaceMember(a, "项目外")
            val me = meMemberId(a)

            putParticipants(a, itemId, listOf(mapOf("memberId" to me, "roleKey" to "nope"))).expectStatus().isBadRequest()
            putParticipants(a, itemId, listOf(mapOf("memberId" to stranger, "roleKey" to "developer"))).expectStatus().isBadRequest()
            putParticipants(a, itemId, listOf(mapOf("memberId" to UUID.randomUUID().toString(), "roleKey" to "developer"))).expectStatus().isBadRequest()
            putParticipants(
                a,
                itemId,
                listOf(mapOf("memberId" to me, "roleKey" to "developer"), mapOf("memberId" to me, "roleKey" to "developer")),
            ).expectStatus().isBadRequest()
            a.get().uri("/api/items/${UUID.randomUUID()}/participants").exchange().expectStatus().isNotFound()
        }

        @Test
        fun `detail include participants returns same shape`() {
            val a = bootstrapAndAuth()
            createProject(a, "PAR3")
            val itemId = createItem(a, "PAR3", "详情")["itemId"].asText()
            val me = meMemberId(a)
            putParticipants(a, itemId, listOf(mapOf("memberId" to me, "roleKey" to "qa"))).expectStatus().isOk()

            val detail = body(a, "/api/items/$itemId/detail?include=participants")
            assertEquals(1, detail["participants"].size())
            assertEquals("qa", detail["participants"][0]["roleKey"].asText())
        }
    }

    @Nested
    inner class workflow {
        @Test
        fun `leaving start claims developer and entering QA adds qa`() {
            val a = bootstrapAndAuth()
            createProject(a, "WF")
            val itemId = createItem(a, "WF", "开工")["itemId"].asText()
            val me = meMemberId(a)

            move(a, "WF", itemId, "In Progress").expectStatus().isOk()
            val afterClaim = participants(a, itemId)
            assertEquals(1, afterClaim.size())
            assertEquals(me, afterClaim[0]["memberId"].asText())
            assertEquals("developer", afterClaim[0]["roleKey"].asText())
            assertEquals("workflow", afterClaim[0]["source"].asText())

            move(a, "WF", itemId, "QA").expectStatus().isOk()
            val afterQa = participants(a, itemId)
            assertEquals(setOf("developer", "qa"), afterQa.map { it["roleKey"].asText() }.toSet())
            assertTrue(afterQa.all { it["memberId"].asText() == me })
            assertEquals(
                2,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'participant_added'", Int::class.java, itemId),
            )
            // owner 仍唯一(assignee=认领人),参与者不改 assignee
            assertEquals(me, jdbc.queryForObject("select assignee_object_id::text from item where object_id = ?::uuid", String::class.java, itemId))
        }
    }

    @Nested
    inner class backfill {
        @Test
        fun `backfill derives from assignee, activity and time entries, is idempotent and does not resurrect removed rows`() {
            val a = bootstrapAndAuth()
            createProject(a, "BF")
            val bob = addWorkspaceMember(a, "老二")
            addPoolMember(a, "BF", bob)
            val me = meMemberId(a)

            val assigned = createItem(a, "BF", "被指派")["itemId"].asText()
            a.put().uri("/api/items/$assigned/assignee").body(mapOf("assigneeItemId" to bob)).exchange().expectStatus().isOk()

            val claimed = createItem(a, "BF", "自认领")["itemId"].asText()
            a.put().uri("/api/items/$claimed/assignee").body(mapOf("assigneeItemId" to me)).exchange().expectStatus().isOk()

            val timed = createItem(a, "BF", "记工时")["itemId"].asText()
            a.post().uri("/api/items/$timed/time-entries").body(mapOf("minutes" to 30)).exchange().expectStatus().isCreated()

            val firstRun = backfillService.run()
            assertTrue(firstRun >= 3, "first run inserted $firstRun")
            val totalAfterFirst = jdbc.queryForObject("select count(*) from item_participant", Int::class.java)!!
            assertEquals(0, backfillService.run())
            assertEquals(totalAfterFirst, jdbc.queryForObject("select count(*) from item_participant", Int::class.java))

            val sources = jdbc.queryForList("select source from item_participant", String::class.java)
            assertTrue(sources.all { it == "derived" })
            assertEquals(
                1,
                jdbc.queryForObject(
                    "select count(*) from item_participant where item_object_id = ?::uuid and member_object_id = ?::uuid and source = 'derived'",
                    Int::class.java, assigned, bob,
                ),
            )
            assertEquals(
                1,
                jdbc.queryForObject(
                    "select count(*) from item_participant where item_object_id = ?::uuid and member_object_id = ?::uuid and source = 'derived'",
                    Int::class.java, timed, me,
                ),
            )

            // 软移出后重跑不复活(已软移出三元组的全量 NOT EXISTS 判定)
            putParticipants(a, timed, emptyList()).expectStatus().isOk()
            assertEquals(0, backfillService.run())
            assertTrue(participants(a, timed).isEmpty())
        }
    }
}
