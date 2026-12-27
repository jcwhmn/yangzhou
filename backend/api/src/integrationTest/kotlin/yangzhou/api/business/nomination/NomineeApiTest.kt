package yangzhou.api.business.nomination

import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** spec 0427(YPJ-659):提名候选只读端点关键路径(排序一致 / WIP 预警 / 已提名 / 零写入)。 */
class NomineeApiTest : AbstractApiTest() {
    private fun body(
        client: RestTestClient,
        uri: String,
    ): String = client.get().uri(uri).exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!

    private fun addMember(
        authed: RestTestClient,
        name: String,
    ): String = json
        .readTree(
            authed
                .post()
                .uri("/api/members")
                .body(mapOf("displayName" to name))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["memberId"]
        .asText()

    private fun setMemberCap(
        authed: RestTestClient,
        memberId: String,
        attribute: String,
        level: Int?,
    ) {
        authed
            .put()
            .uri("/api/members/$memberId/capabilities")
            .body(mapOf("attribute" to attribute, "level" to level))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun statusId(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String {
        val statuses = json.readTree(body(authed, "/api/projects/$key"))["statuses"]
        return statuses.first { it["name"].asText() == name }["statusId"].asText()
    }

    private fun moveTo(
        authed: RestTestClient,
        itemId: String,
        status: String,
    ) {
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to status))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        memberId: String,
    ) {
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to memberId))
            .exchange()
            .expectStatus()
            .isOk()
    }

    /** 造一张成员已持有的 In Progress 票:先无主进 ACTIVE 再指派(绕开开工闸,测候选负载口径)。 */
    private fun activeTicketOf(
        authed: RestTestClient,
        key: String,
        title: String,
        memberId: String,
        inProgressStatusId: String,
    ): String {
        val itemId = createItem(authed, key, title)["itemId"].asText()
        moveTo(authed, itemId, inProgressStatusId)
        assign(authed, itemId, memberId)
        return itemId
    }

    private fun nominate(
        client: RestTestClient,
        itemId: String,
        nomineeId: String,
        roleKey: String,
    ) = client
        .post()
        .uri("/api/items/$itemId/nominations")
        .body(mapOf("nomineeMemberId" to nomineeId, "roleKey" to roleKey, "target" to "participant"))
        .exchange()

    @Nested
    inner class nominees {
        @Test
        fun `ordering matches candidates endpoint and GET writes nothing`() {
            val lead = bootstrapAndAuth()
            createSkillAttribute(lead, "Java")
            createSkillAttribute(lead, "React")
            setCapability(lead, "Java", 4)
            setCapability(lead, "React", 1)
            val xiaoli = addMember(lead, "小李")
            setMemberCap(lead, xiaoli, "Java", 3)
            setMemberCap(lead, xiaoli, "React", 3)
            createProject(lead, "NOMC")
            addPoolMember(lead, "NOMC", xiaoli)
            val itemId = createItem(lead, "NOMC", "候选票", listOf(mapOf("attribute" to "React", "minLevel" to 2)))["itemId"].asText()

            val candidates = json.readTree(body(lead, "/api/items/$itemId/candidates"))
            val nominees = json.readTree(body(lead, "/api/items/$itemId/nominees?role=developer"))

            assertEquals(candidates.map { it["memberId"].asText() }, nominees.map { it["memberId"].asText() })
            assertEquals(listOf(1, 2), nominees.map { it["rank"].asInt() }.sorted())
            val first = nominees[0]
            assertEquals("小李", first["displayName"].asText())
            assertEquals(0, first["missingCount"].asInt())
            assertEquals("GREEN", first["signal"].asText())
            assertTrue(first.has("verdicts"))
            assertFalse(first["alreadyNominated"].asBoolean())

            // 只读:再查一次,提名/活动/负责人行数不变
            val beforeNom = jdbc.queryForObject("select count(*) from nomination", Int::class.java)
            val beforeAct = jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid", Int::class.java, itemId)
            val beforeAssignee = jdbc.queryForObject("select assignee_object_id::text from item where object_id = ?::uuid", String::class.java, itemId)
            body(lead, "/api/items/$itemId/nominees?role=developer")
            assertEquals(beforeNom, jdbc.queryForObject("select count(*) from nomination", Int::class.java))
            assertEquals(beforeAct, jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid", Int::class.java, itemId))
            assertEquals(beforeAssignee, jdbc.queryForObject("select assignee_object_id::text from item where object_id = ?::uuid", String::class.java, itemId))
        }

        @Test
        fun `wipCount boundary 3 warns and 2 does not, alreadyNominated per role`() {
            val lead = bootstrapAndAuth()
            val bob = addMember(lead, "bob")
            createProject(lead, "NOMW")
            addPoolMember(lead, "NOMW", bob)
            val inProgress = statusId(lead, "NOMW", "In Progress")
            val done = statusId(lead, "NOMW", "Done")
            val targetId = createItem(lead, "NOMW", "待提名票")["itemId"].asText()

            val t1 = activeTicketOf(lead, "NOMW", "进行中1", bob, inProgress)
            activeTicketOf(lead, "NOMW", "进行中2", bob, inProgress)
            activeTicketOf(lead, "NOMW", "进行中3", bob, inProgress)

            fun bobRow(): com.fasterxml.jackson.databind.JsonNode = json.readTree(body(lead, "/api/items/$targetId/nominees?role=developer")).first { it["memberId"].asText() == bob }

            assertEquals(3, bobRow()["wipCount"].asInt())
            assertTrue(bobRow()["wipWarning"].asBoolean())

            moveTo(lead, t1, done)
            assertEquals(2, bobRow()["wipCount"].asInt())
            assertFalse(bobRow()["wipWarning"].asBoolean())

            // pending nomination for qa marks only qa role
            nominate(lead, targetId, bob, "qa").expectStatus().isOk()
            fun roleRow(role: String) = json.readTree(body(lead, "/api/items/$targetId/nominees?role=$role")).first { it["memberId"].asText() == bob }
            assertTrue(roleRow("qa")["alreadyNominated"].asBoolean())
            assertFalse(roleRow("developer")["alreadyNominated"].asBoolean())
        }

        @Test
        fun `bad role 400 and missing item 404`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "NOMB")
            val itemId = createItem(lead, "NOMB", "边界票")["itemId"].asText()

            lead.get().uri("/api/items/$itemId/nominees?role=nope").exchange().expectStatus().isBadRequest()
            lead.get().uri("/api/items/$itemId/nominees?role=").exchange().expectStatus().isBadRequest()
            lead.get().uri("/api/items/${UUID.randomUUID()}/nominees?role=developer").exchange().expectStatus().isNotFound()
        }
    }
}
