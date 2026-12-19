package yangzhou.api.business.candidate

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CandidatesApiTest : AbstractApiTest() {
    private fun addMember(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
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
        authed: org.springframework.test.web.servlet.client.RestTestClient,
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

    /** fixture:小李(Java3/React3 全绿)、我(Java4/React1 差1)、小王(React1 差1);item 需 React≥2。 */
    private fun seed(): Pair<org.springframework.test.web.servlet.client.RestTestClient, String> {
        val authed = bootstrapAndAuth()
        createSkillAttribute(authed, "Java")
        createSkillAttribute(authed, "React")
        setCapability(authed, "Java", 4)
        setCapability(authed, "React", 1)

        val xiaoli = addMember(authed, "小李")
        setMemberCap(authed, xiaoli, "Java", 3)
        setMemberCap(authed, xiaoli, "React", 3)
        val xiaowang = addMember(authed, "小王")
        setMemberCap(authed, xiaowang, "React", 1)

        createProject(authed, "CHE")
        addPoolMember(authed, "CHE", xiaoli) // 0047:池=合法指派范围,显式入池
        addPoolMember(authed, "CHE", xiaowang)
        val item = createItem(authed, "CHE", "wire frontend", listOf(mapOf("attribute" to "React", "minLevel" to 2)))
        return authed to item["itemId"].asText()
    }

    @Test
    fun `候选含我与虚拟成员,排序=缺门少→差距小,无加权`() {
        val (authed, itemId) = seed()

        val list =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/candidates")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(3, list.size())

        val first = list[0]
        assertEquals(1, first["rank"].asInt())
        assertEquals("小李", first["displayName"].asText())
        assertEquals(true, first["virtual"].asBoolean())
        assertEquals("GREEN", first["signal"].asText())
        assertEquals(0, first["missingCount"].asInt())
        assertEquals("surplus", first["verdicts"][0]["kind"].asText()) // React 3 ≥ 2

        // 我与小王同为(YELLOW, delta=1)——都在,名次在 小李 之后。
        // 同分档内顺序不承诺(候选查询无 ORDER BY,实测全量执行下会 [小李,小王,me])→ 集合 + 档位断言(YPJ-602)
        val names = list.map { it["displayName"].asText() }
        assertEquals("小李", names.first()) // rank 1 固定
        assertEquals(setOf("小李", "me", "小王"), names.toSet())
        val me = list.first { it["displayName"].asText() == "me" }
        assertEquals("gap", me["verdicts"][0]["kind"].asText())
        assertEquals(1, me["verdicts"][0]["delta"].asInt())
        assertEquals(false, me["virtual"].asBoolean())
        val wang = list.first { it["displayName"].asText() == "小王" }
        assertEquals("gap", wang["verdicts"][0]["kind"].asText())
        assertEquals(1, wang["verdicts"][0]["delta"].asInt())
    }

    @Test
    fun `禁用成员不进候选,复职恢复(YPJ-311)`() {
        val (authed, itemId) = seed()
        val xiaowang =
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
                ).first { it["displayName"].asText() == "小王" }["memberId"]
                .asText()

        authed
            .put()
            .uri("/api/members/$xiaowang/status")
            .body(mapOf("status" to "disabled"))
            .exchange()
            .expectStatus()
            .isOk()
        val without =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/candidates")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(listOf("小李", "me"), without.map { it["displayName"].asText() })

        // 复职:候选恢复
        authed
            .put()
            .uri("/api/members/$xiaowang/status")
            .body(mapOf("status" to "active"))
            .exchange()
            .expectStatus()
            .isOk()
        val restored =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/candidates")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(listOf("小李", "me", "小王"), restored.map { it["displayName"].asText() })
    }

    @Test
    fun `指派与取消,item wire 带 assignee 显示名`() {
        val (authed, itemId) = seed()
        val xiaoli =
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
                ).first { it["displayName"].asText() == "小李" }["memberId"]
                .asText()

        val assigned =
            json.readTree(
                authed
                    .put()
                    .uri("/api/items/$itemId/assignee")
                    .body(mapOf("assigneeItemId" to xiaoli))
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("小李", assigned["assignee"].asText())

        val inList =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/projects/CHE/items")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                ).first { it["itemId"].asText() == itemId }
        assertEquals("小李", inList["assignee"].asText())

        // 取消
        val cleared =
            json.readTree(
                authed
                    .put()
                    .uri("/api/items/$itemId/assignee")
                    .body(mapOf("assigneeItemId" to null))
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertTrue(cleared["assignee"].isNull)

        // 不存在成员 404
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to "00000000-0000-0000-0000-000000000000"))
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `被指派成员删除 → assignee 置空(人走事在)`() {
        val (authed, itemId) = seed()
        val xiaoli =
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
                ).first { it["displayName"].asText() == "小李" }["memberId"]
                .asText()

        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to xiaoli))
            .exchange()
            .expectStatus()
            .isOk()

        // V10-Q9:成员有非终态 assignee item 时不可删,先完成 item 到终态
        val doneStatusId =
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
                .last { it["statusType"].asText() == "FINAL" }["statusId"]
                .asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to doneStatusId))
            .exchange()
            .expectStatus()
            .isOk()

        authed
            .delete()
            .uri("/api/members/$xiaoli")
            .exchange()
            .expectStatus()
            .isNoContent()

        val item =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertTrue(item["assignee"].isNull)
    }
}
