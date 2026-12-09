package yangzhou.api.activity

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 活动日志:每种变更路径自动留痕,一条变更一行。 */
class ActivityApiTest : AbstractApiTest() {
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

    private fun activityKinds(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        itemId: String,
    ): List<String> {
        val body = activityRows(authed, itemId)
        return body.map { it["kind"].asText() }
    }

    private fun seed(): Pair<org.springframework.test.web.servlet.client.RestTestClient, String> {
        val authed = bootstrapAndAuth()
        createSkillAttribute(authed, "Java")
        createProject(authed, "CHE")
        val item = createItem(authed, "CHE", "初始标题", listOf(mapOf("attribute" to "Java", "minLevel" to 3)))
        return authed to item["itemId"].asText()
    }

    @Test
    fun `创建即留痕 created`() {
        val (authed, itemId) = seed()
        assertEquals(listOf("created"), activityKinds(authed, itemId))
    }

    @Test
    fun `标题与描述变更各留一行`() {
        val (authed, itemId) = seed()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("title" to "新标题", "description" to "新描述"))
            .exchange()
            .expectStatus()
            .isOk()

        val kinds = activityKinds(authed, itemId)
        assertTrue("title_changed" in kinds && "description_changed" in kinds)
    }

    @Test
    fun `状态变更留痕并记录新旧状态名`() {
        val (authed, itemId) = seed()
        // 指派"我"以满足开工须有主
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
        val project =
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
            )
        val dev = project["statuses"].first { it["name"].asText() == "In Progress" }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to dev))
            .exchange()
            .expectStatus()
            .isOk()

        val body =
            json.readTree(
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
        val sc = body.first { it["kind"].asText() == "status_changed" }
        assertEquals("To Do", sc["oldValue"].asText())
        assertEquals("In Progress", sc["newValue"].asText())
    }

    @Test
    fun `指派与取消留痕 assigned 和 unassigned`() {
        val (authed, itemId) = seed()
        val xiaoli =
            json
                .readTree(
                    authed
                        .post()
                        .uri("/api/members")
                        .body(mapOf("displayName" to "小李"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["memberId"]
                .asText()
        addPoolMember(authed, "CHE", xiaoli) // 0047:池外不可指派

        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to xiaoli))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to null))
            .exchange()
            .expectStatus()
            .isOk()

        val kinds = activityKinds(authed, itemId)
        assertTrue("assigned" in kinds && "unassigned" in kinds)
    }

    @Test
    fun `需求整表替换留痕 requirement_changed 带摘要`() {
        val (authed, itemId) = seed()
        authed
            .put()
            .uri("/api/items/$itemId/requirements")
            .body(
                mapOf(
                    "requirements" to
                        listOf(
                            mapOf("attribute" to "Java", "minLevel" to 4),
                        ),
                ),
            ).exchange()
            .expectStatus()
            .isOk()

        val body =
            json.readTree(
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
        val rc = body.first { it["kind"].asText() == "requirement_changed" }
        assertEquals("Java>=4", rc["newValue"].asText())
        assertEquals("Java>=3", rc["oldValue"].asText()) // spec 0271:old 不再是 null,可看出增删
    }

    @Test
    fun `类型与优先级变更各留一行,同值不写`() {
        val (authed, itemId) = seed()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("type" to "bug", "priority" to "P1"))
            .exchange()
            .expectStatus()
            .isOk()

        val rows = activityRows(authed, itemId)
        val t = rows.first { it["kind"].asText() == "type_changed" }
        assertEquals("Task", t["oldValue"].asText()) // 显示名,不是 typeKey
        assertEquals("Bug", t["newValue"].asText())
        val p = rows.first { it["kind"].asText() == "priority_changed" }
        assertEquals("无", p["oldValue"].asText())
        assertEquals("P1", p["newValue"].asText())

        // 同值:type 不变、priority 空串 = 清除(原本已 null)→ 零新行
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("type" to "bug", "priority" to "P1"))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(1, activityRows(authed, itemId).count { it["kind"].asText() == "type_changed" })
        assertEquals(1, activityRows(authed, itemId).count { it["kind"].asText() == "priority_changed" })
    }

    @Test
    fun `删除与恢复只在根条目留一行汇总,子条目不留行`() {
        val authed = bootstrapAndAuth()
        createSkillAttribute(authed, "Java")
        createProject(authed, "CHE")
        val parentId = createItem(authed, "CHE", "父")["itemId"].asText()
        val childId = createItem(authed, "CHE", "子", parentItemId = parentId)["itemId"].asText()

        authed.delete().uri("/api/items/$parentId").exchange().expectStatus().isNoContent()
        val del = activityRows(authed, parentId).first { it["kind"].asText() == "deleted" }
        assertTrue(del["oldValue"].isNull)
        assertEquals("含 1 个子条目", del["newValue"].asText())
        assertTrue(activityRows(authed, childId).none { it["kind"].asText() == "deleted" }, "子条目不留行")

        authed.post().uri("/api/recycle-bin/$parentId/restore").exchange().expectStatus().isNoContent()
        val restored = activityRows(authed, parentId).first { it["kind"].asText() == "restored" }
        assertEquals("含 1 个子条目", restored["newValue"].asText())

        // 叶子:无子条目 → new = null(渲染成纯「删除」无箭头)
        val leafId = createItem(authed, "CHE", "叶子")["itemId"].asText()
        authed.delete().uri("/api/items/$leafId").exchange().expectStatus().isNoContent()
        val leaf = activityRows(authed, leafId).first { it["kind"].asText() == "deleted" }
        assertTrue(leaf["newValue"].isNull)
    }

    @Test
    fun `标签与属性整表替换留下改前快照`() {
        val (authed, itemId) = seed()
        authed.post().uri("/api/attributes").body(mapOf("name" to "perf", "kind" to "label")).exchange().expectStatus().isCreated()
        authed.put().uri("/api/items/$itemId/labels").body(mapOf("labels" to listOf("perf"))).exchange().expectStatus().isOk()
        authed.post().uri("/api/attributes").body(mapOf("name" to "模块", "kind" to "custom")).exchange().expectStatus().isCreated()
        authed.put().uri("/api/items/$itemId/attributes").body(mapOf("values" to listOf(mapOf("attribute" to "模块", "value" to "V1")))).exchange().expectStatus().isOk()

        // 换一次 → old = 替换前快照(第二次替换的前态)
        authed.put().uri("/api/items/$itemId/labels").body(mapOf("labels" to listOf("perf"))).exchange().expectStatus().isOk()
        authed.put().uri("/api/items/$itemId/attributes").body(mapOf("values" to listOf(mapOf("attribute" to "模块", "value" to "V2")))).exchange().expectStatus().isOk()

        val rows = activityRows(authed, itemId)
        val labels = rows.filter { it["kind"].asText() == "label_changed" }
        assertEquals("(清空)", labels.last()["oldValue"].asText()) // 第一次:原本无标签
        assertEquals("perf", labels.first()["oldValue"].asText()) // 第二次(DESC):旧快照
        val attrs = rows.filter { it["kind"].asText() == "attribute_changed" }
        assertEquals("模块=V1", attrs.first()["oldValue"].asText())
        assertEquals("模块=V2", attrs.first()["newValue"].asText())
    }

    @Test
    fun `无变更路径不产生多余日志`() {
        val (authed, itemId) = seed()
        // 不做任何变更,直接读
        assertEquals(listOf("created"), activityKinds(authed, itemId))
    }
}
