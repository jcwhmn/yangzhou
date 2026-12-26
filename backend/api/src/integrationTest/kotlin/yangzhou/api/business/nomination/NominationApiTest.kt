package yangzhou.api.business.nomination

import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** spec 0422(YPJ-658):提名闭环关键路径 + 契约边界(§5.1 真值表的链路侧由状态机单测锁全,这里锁 HTTP 语义)。 */
class NominationApiTest : AbstractApiTest() {
    private fun body(
        client: RestTestClient,
        uri: String,
    ): String = client.get().uri(uri).exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!

    private fun getJson(
        client: RestTestClient,
        uri: String,
    ) = json.readTree(body(client, uri))

    /** invite→register 造项目内普通成员(非 lead),返回已认证 client 与 memberId。 */
    private fun memberClient(
        lead: RestTestClient,
        projectKey: String,
        username: String,
    ): Pair<RestTestClient, String> {
        val invite =
            json.readTree(
                lead
                    .post()
                    .uri("/api/projects/$projectKey/invites")
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val token = invite["url"].asText().substringAfter("token=")
        rest
            .post()
            .uri("/api/auth/register")
            .body(mapOf("token" to token, "username" to username, "password" to "secret123", "displayName" to username))
            .exchange()
            .expectStatus()
            .isOk()
        val memberToken = login(username, "secret123")["token"].asText()
        val memberId = jdbc.queryForList("select object_id from member where username = ?", String::class.java, username).first().toString()
        return Pair(rest.mutate().defaultHeaders { it.setBearerAuth(memberToken) }.build(), memberId)
    }

    private fun nominate(
        client: RestTestClient,
        itemId: String,
        nomineeId: String,
        target: String = "participant",
        roleKey: String = "qa",
        extra: Map<String, Any?> = emptyMap(),
    ) = client
        .post()
        .uri("/api/items/$itemId/nominations")
        .body(mapOf("nomineeMemberId" to nomineeId, "roleKey" to roleKey, "target" to target) + extra)
        .exchange()

    private fun act(
        client: RestTestClient,
        nominationId: String,
        action: String,
        note: String? = null,
    ) = client
        .post()
        .uri("/api/nominations/$nominationId/$action")
        .body(mapOf("note" to note))
        .exchange()

    private fun assigneeOf(itemId: String): String? = jdbc.queryForObject("select assignee_object_id::text from item where object_id = ?::uuid", String::class.java, itemId)

    private fun nominationStatus(nominationId: String): String? = jdbc.queryForObject("select status from nomination where object_id = ?::uuid", String::class.java, nominationId)

    @Nested
    inner class create {
        @Test
        fun `pending created with activity and notification, duplicate is idempotent`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "NOM")
            val itemId = createItem(lead, "NOM", "待提名的票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "NOM", "bob")

            val res = nominate(lead, itemId, bobId).expectStatus().isOk()
            val dto = json.readTree(res.expectBody(String::class.java).returnResult().responseBody!!)
            assertEquals("pending", dto["status"].asText())
            assertEquals("qa", dto["roleKey"].asText())
            assertEquals(bobId, dto["nomineeId"].asText())
            assertTrue(dto.has("expiresAt"))

            assertEquals(1, jdbc.queryForObject("select count(*) from nomination where item_object_id = ?::uuid and status = 'pending'", Int::class.java, itemId))
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'nominated'", Int::class.java, itemId),
            )
            assertEquals(
                1,
                jdbc.queryForObject(
                    "select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination' and new_value = ?",
                    Int::class.java, bobId, dto["nominationId"].asText(),
                ),
            )
            // 幂等:同 item+nominee+role 再提 → 200 返回原提名
            val again = json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)
            assertEquals(dto["nominationId"].asText(), again["nominationId"].asText())
            assertEquals(1, jdbc.queryForObject("select count(*) from nomination", Int::class.java))
            assertTrue(getJson(bobClient, "/api/nominations?mine=nominee&status=pending").size() >= 1)
        }

        @Test
        fun `boundaries - nominee not member 400, missing role 400, missing item 404`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "NOM2")
            val itemId = createItem(lead, "NOM2", "边界票")["itemId"].asText()
            val stranger =
                json.readTree(
                    lead.post().uri("/api/members").body(mapOf("displayName" to "项目外")).exchange().expectStatus().isCreated().expectBody(String::class.java).returnResult().responseBody!!,
                )["memberId"].asText()
            nominate(lead, itemId, stranger).expectStatus().isBadRequest()
            nominate(lead, itemId, meMemberId(lead), roleKey = "nope").expectStatus().isBadRequest()
            nominate(lead, UUID.randomUUID().toString(), meMemberId(lead)).expectStatus().isNotFound()
        }

        @Test
        fun `nominate owner on owned ticket requires replace, non editor cannot nominate owner`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "NOM3")
            val itemId = createItem(lead, "NOM3", "有主票")["itemId"].asText()
            val me = meMemberId(lead)
            lead.put().uri("/api/items/$itemId/assignee").body(mapOf("assigneeItemId" to me)).exchange().expectStatus().isOk()
            val (bobClient, bobId) = memberClient(lead, "NOM3", "bob")
            val (carolClient, carolId) = memberClient(lead, "NOM3", "carol")

            // 非 editor 提 owner → 403
            nominate(bobClient, itemId, carolId, target = "owner").expectStatus().isForbidden()
            // 有主不声明改派 → 409
            nominate(lead, itemId, bobId, target = "owner").expectStatus().isEqualTo(409)
            // replace=true → 201 建立 pending
            nominate(lead, itemId, bobId, target = "owner", extra = mapOf("replace" to true)).expectStatus().isOk()
        }
    }

    @Nested
    inner class accept {
        @Test
        fun `nominee accepts owner target - assignee written, nominator notified, double accept idempotent`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "ACC")
            val itemId = createItem(lead, "ACC", "空票等提名")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "ACC", "bob")
            val nominationId =
                json.readTree(nominate(lead, itemId, bobId, target = "owner").expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()

            act(bobClient, nominationId, "accept").expectStatus().isOk()
            assertEquals(bobId, assigneeOf(itemId))
            assertEquals("accepted", nominationStatus(nominationId))
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'nomination_accepted'", Int::class.java, itemId),
            )
            val leadId = meMemberId(lead)
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination'", Int::class.java, leadId),
            )
            // 并发双 accept:第二次幂等 200
            act(bobClient, nominationId, "accept").expectStatus().isOk()
            // 非 pending 再 accept by他人 → 409 + 403 语义由 actor 校验先行
            act(lead, nominationId, "accept").expectStatus().isForbidden()
        }

        @Test
        fun `accept owner with previous owner demotes old owner to participant`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "ACC2")
            val itemId = createItem(lead, "ACC2", "换主票")["itemId"].asText()
            val me = meMemberId(lead)
            lead.put().uri("/api/items/$itemId/assignee").body(mapOf("assigneeItemId" to me)).exchange().expectStatus().isOk()
            val (bobClient, bobId) = memberClient(lead, "ACC2", "bob")
            val nominationId =
                json.readTree(
                    nominate(lead, itemId, bobId, target = "owner", extra = mapOf("replace" to true)).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
                )["nominationId"].asText()

            act(bobClient, nominationId, "accept").expectStatus().isOk()
            assertEquals(bobId, assigneeOf(itemId))
            // 旧 owner 降为 participant(developer)
            val participants = getJson(lead, "/api/items/$itemId/participants")
            assertTrue(participants.any { it["memberId"].asText() == me && it["roleKey"].asText() == "developer" && it["source"].asText() == "workflow" })
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'reassigned'", Int::class.java, itemId),
            )
        }

        @Test
        fun `accept participant target upserts participant and cancels sibling pendings`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "ACC3")
            val itemId = createItem(lead, "ACC3", "参与者票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "ACC3", "bob")
            val (carolClient, carolId) = memberClient(lead, "ACC3", "carol")
            val n1 =
                json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()
            val n2 =
                json.readTree(nominate(lead, itemId, carolId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()

            act(bobClient, n1, "accept").expectStatus().isOk()
            val participants = getJson(lead, "/api/items/$itemId/participants")
            assertTrue(participants.any { it["memberId"].asText() == bobId && it["roleKey"].asText() == "qa" })
            assertEquals("cancelled", nominationStatus(n2))
            assertNull(assigneeOf(itemId)) // participant 提名不动 assignee
        }

        @Test
        fun `accept by non nominee 403, missing nomination 404`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "ACC4")
            val itemId = createItem(lead, "ACC4", "权限票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "ACC4", "bob")
            val nominationId =
                json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()
            act(lead, nominationId, "accept").expectStatus().isForbidden()
            act(lead, UUID.randomUUID().toString(), "accept").expectStatus().isNotFound()
        }
    }

    @Nested
    inner class declineAndCancel {
        @Test
        fun `decline by nominee keeps status and notifies nominator, accept after declined 409`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "DEC")
            val itemId = createItem(lead, "DEC", "拒绝票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "DEC", "bob")
            val nominationId =
                json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()

            act(bobClient, nominationId, "decline", note = "排不开").expectStatus().isOk()
            assertEquals("declined", nominationStatus(nominationId))
            assertNull(assigneeOf(itemId))
            val leadId = meMemberId(lead)
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination'", Int::class.java, leadId),
            )
            // 非 pending → 409 NOMINATION_NOT_PENDING
            val e = act(bobClient, nominationId, "accept").expectStatus().isEqualTo(409).expectBody(String::class.java).returnResult().responseBody!!
            assertTrue(e.contains("NOMINATION_NOT_PENDING"))
        }

        @Test
        fun `cancel by nominator notifies nominee, second cancel idempotent`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "CAN")
            val itemId = createItem(lead, "CAN", "撤回票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "CAN", "bob")
            val nominationId =
                json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()

            act(lead, nominationId, "cancel").expectStatus().isOk()
            assertEquals("cancelled", nominationStatus(nominationId))
            // bob 收两条:提名邀请(created)+ 撤回(cancelled);actor 自己的不发
            assertEquals(
                2,
                jdbc.queryForObject("select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination'", Int::class.java, bobId),
            )
            act(lead, nominationId, "cancel").expectStatus().isOk() // 幂等
        }
    }

    @Nested
    inner class claimInteraction {
        @Test
        fun `claim cancels pending nominations and notifies nominators`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "CLM")
            val itemId = createItem(lead, "CLM", "认领作废票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "CLM", "bob")
            val nominationId =
                json.readTree(nominate(lead, itemId, bobId).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!)["nominationId"].asText()

            // bob 从看板认领(空票 assign 自己)
            bobClient.put().uri("/api/items/$itemId/assignee").body(mapOf("assigneeItemId" to bobId)).exchange().expectStatus().isOk()
            assertEquals(bobId, assigneeOf(itemId))
            val row = jdbc.queryForMap("select status, reason from nomination where object_id = ?::uuid", nominationId)
            assertEquals("cancelled", row["status"])
            assertEquals("claimed", row["reason"])
            val leadId = meMemberId(lead)
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination'", Int::class.java, leadId),
            )
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from item_activity where item_object_id = ?::uuid and kind = 'nomination_cancelled'", Int::class.java, itemId),
            )
        }
    }

    @Nested
    inner class expiry {
        @Test
        fun `lazy expiry on accept writes expired and returns 409 NOMINATION_EXPIRED`() {
            val lead = bootstrapAndAuth()
            createProject(lead, "EXP")
            val itemId = createItem(lead, "EXP", "过期票")["itemId"].asText()
            val (bobClient, bobId) = memberClient(lead, "EXP", "bob")
            val nominationId =
                json.readTree(
                    nominate(lead, itemId, bobId, extra = mapOf("expiresInHours" to -1)).expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
                )["nominationId"].asText()

            val e = act(bobClient, nominationId, "accept").expectStatus().isEqualTo(409).expectBody(String::class.java).returnResult().responseBody!!
            assertTrue(e.contains("NOMINATION_EXPIRED"))
            assertEquals("expired", nominationStatus(nominationId))
            val leadId = meMemberId(lead)
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification where recipient_member_object_id = ?::uuid and kind = 'nomination'", Int::class.java, leadId),
            )
            assertNotEquals(bobId, assigneeOf(itemId) ?: "")
        }
    }
}
