package yangzhou.api.business.itemgroup

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0110(YPJ-159):处置事务化——完成+成员处置同一事务;失败(400)整体回滚,组状态不变。 */
class GroupDispositionTransactionApiTest : AbstractApiTest() {
    private fun createGroup(
        authed: RestTestClient,
        key: String,
        body: Map<String, Any?>,
    ): JsonNode {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/groups")
                .body(body)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        assertEquals(201, r.status.value(), r.responseBody)
        return json.readTree(r.responseBody!!)
    }

    /** 0110:complete 可携处置计划(dispositions);无 body 兼容走 GroupReopenApiTest 的 action。 */
    private fun completeWith(
        authed: RestTestClient,
        key: String,
        groupId: String,
        dispositions: List<Map<String, String?>>,
    ) = authed
        .post()
        .uri("/api/projects/$key/groups/$groupId/actions/complete")
        .body(mapOf("dispositions" to dispositions))
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    private fun assign(
        authed: RestTestClient,
        itemId: String,
        groupId: String?,
        groupType: String? = null,
    ): JsonNode {
        // YPJ-216(spec 0164):拉入 sprint 需预估硬校验,先补预估
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange()
            .expectStatus()
            .isOk()
        return json.readTree(
            authed
                .put()
                .uri("/api/items/$itemId/group-membership")
                .body(mapOf("groupId" to groupId, "groupType" to groupType))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )
    }

    /** spec 0202(YPJ-330):item 活动归属行(DESC,首行 = 最新)。 */
    private fun membershipActivity(
        authed: RestTestClient,
        itemId: String,
    ): List<JsonNode> = get(authed, "/api/items/$itemId/activity").filter { it["kind"].asText() == "membership_changed" }

    private fun assertMembership(
        row: JsonNode,
        old: String,
        new: String,
    ) {
        assertEquals(old, row["oldValue"].asText(), "oldValue:$row")
        assertEquals(new, row["newValue"].asText(), "newValue:$row")
    }

    private fun get(
        authed: RestTestClient,
        path: String,
    ): JsonNode = json.readTree(
        authed
            .get()
            .uri(path)
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    /** 建 item 并置为 FINAL:先指派 me(开工须有主守卫),再 PATCH 到 Done(照 ItemsApiTest 惯例) */
    private fun finalize(
        authed: RestTestClient,
        key: String,
        itemId: String,
    ) {
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to meMemberId(authed)))
            .exchange()
            .expectStatus()
            .isOk
        val proj = get(authed, "/api/projects/$key")
        val finalId = proj["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to finalId))
            .exchange()
            .expectStatus()
            .is2xxSuccessful
            .expectBody(String::class.java)
            .returnResult()
    }

    private fun start(
        authed: RestTestClient,
        key: String,
        groupId: String,
    ): Int {
        val r =
            authed
                .post()
                .uri("/api/projects/$key/groups/$groupId/actions/start")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        return r.status.value()
    }

    private fun memberTitles(
        authed: RestTestClient,
        key: String,
        groupId: String,
    ): Set<String> = get(authed, "/api/projects/$key/groups/$groupId/items").map { it["title"].asText() }.toSet()

    @Test
    fun `完成+处置同事务——一次请求后组完成_非终态入目标组_完成组仅剩Done`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DTX")
        val done = createItem(authed, "DTX", "已完成成员")
        val moved = createItem(authed, "DTX", "被转成员")
        val s = createGroup(authed, "DTX", mapOf("typeKey" to "sprint", "name" to "A"))
        val gid = s["groupId"].asText()
        val t = createGroup(authed, "DTX", mapOf("typeKey" to "sprint", "name" to "B"))
        val tid = t["groupId"].asText()
        assign(authed, done["itemId"].asText(), gid)
        assign(authed, moved["itemId"].asText(), gid)
        finalize(authed, "DTX", done["itemId"].asText())
        assertEquals(200, start(authed, "DTX", gid))

        val r =
            completeWith(
                authed,
                "DTX",
                gid,
                listOf(mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to tid)),
            )
        assertEquals(200, r.status.value(), r.responseBody)
        assertEquals("completed", json.readTree(r.responseBody!!)["status"].asText())

        // 一次请求后:完成组仅 Done;被转 item 在目标组且仅此一行
        assertEquals(setOf("已完成成员"), memberTitles(authed, "DTX", gid))
        assertEquals(setOf("被转成员"), memberTitles(authed, "DTX", tid))
        val backlog = get(authed, "/api/projects/DTX/backlog").map { it["title"].asText() }.toSet()
        assertTrue("被转成员" !in backlog, "被转成员不应回池:$backlog")
    }

    /** spec 0201(YPJ-329):成员留痕来源/去向——处置 reason=disposition(join 带 from=A、leave 带 to=B / null=Backlog),手工 join reason=manual,直挂行三者空不炸。 */
    @Test
    fun `成员留痕来源去向——处置留from_to_reason_手工join标manual_直挂行空`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PRV")
        val moved = createItem(authed, "PRV", "转进B")
        val pooled = createItem(authed, "PRV", "回Backlog")
        val manual = createItem(authed, "PRV", "手工挪入")
        val aid = createGroup(authed, "PRV", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        val bid = createGroup(authed, "PRV", mapOf("typeKey" to "sprint", "name" to "B"))["groupId"].asText()
        // 真直挂:create 带 sprintId(ItemService 直写 recordAdd,不经 replaceMembership)→ join 行三者空;timed sprint 需预估(YPJ-216)
        val direct =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/PRV/items")
                    .body(mapOf("title" to "直挂成员", "sprintId" to aid, "estimateValue" to "3", "estimateUnit" to "hour"))
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("直挂成员", direct["title"].asText())
        // spec 0261:直挂成员置终态后留在组内(完成组只容终态行,无需处置)
        finalize(authed, "PRV", direct["itemId"].asText())
        assign(authed, moved["itemId"].asText(), aid)
        assign(authed, pooled["itemId"].asText(), aid)
        assertEquals(200, start(authed, "PRV", aid))
        val r =
            completeWith(
                authed,
                "PRV",
                aid,
                listOf(
                    mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to bid),
                    mapOf("itemId" to pooled["itemId"].asText(), "targetGroupId" to null),
                ),
            )
        assertEquals(200, r.status.value(), r.responseBody)

        fun memberRows(groupId: String): List<JsonNode> = get(authed, "/api/projects/PRV/groups/$groupId/timeline").filter { it["kind"].asText() == "member" }
        fun row(rows: List<JsonNode>, title: String, action: String): JsonNode = rows.single { it["itemTitle"].asText() == title && it["action"].asText() == action }
        fun JsonNode.blank(key: String): Boolean = this[key]?.isNull != false // 缺省或 null

        val aRows = memberRows(aid)
        val aLeaveMoved = row(aRows, "转进B", "leave")
        assertEquals("B", aLeaveMoved["to"].asText())
        assertEquals("disposition", aLeaveMoved["reason"].asText())
        val aLeavePooled = row(aRows, "回Backlog", "leave")
        assertTrue(aLeavePooled.blank("to"), "回 Backlog 的 leave 行 to 应空:$aLeavePooled")
        assertEquals("disposition", aLeavePooled["reason"].asText())
        // A 内经端点挂入的 join 行 = 手工指派(自 Backlog:from 空);直挂(create 带 sprintId)行 reason=created(from 空)
        val aJoinMoved = row(aRows, "转进B", "join")
        assertEquals("manual", aJoinMoved["reason"].asText())
        assertTrue(aJoinMoved.blank("from"), "自 Backlog 挂入 from 应空:$aJoinMoved")
        val directRow = row(aRows, "直挂成员", "join")
        assertEquals("created", directRow["reason"].asText()) // YPJ-387:新建直挂有明确原因
        assertTrue(directRow.blank("from"), "直挂 join 行无来源组:$directRow")

        val bJoinMoved = row(memberRows(bid), "转进B", "join")
        assertEquals("A", bJoinMoved["from"].asText())
        assertEquals("disposition", bJoinMoved["reason"].asText())

        // 手工挪(自 Backlog)→ join 行 reason=manual,from 空
        assign(authed, manual["itemId"].asText(), bid)
        val bJoinManual = row(memberRows(bid), "手工挪入", "join")
        assertEquals("manual", bJoinManual["reason"].asText())
        assertTrue(bJoinManual.blank("from"))

        // 库内实锤(development.md 七规 7:测试绿≠数据落了)
        val persisted =
            jdbc.queryForMap(
                "select h.from_group_object_id, h.added_reason from item_group_member_history h join item_group g on g.object_id = h.group_object_id " +
                    "where g.name = 'B' and h.added_reason = 'disposition' and h.removed_at is null",
            )
        assertEquals(UUID.fromString(aid), persisted["from_group_object_id"])
        assertEquals("disposition", persisted["added_reason"])

        // spec 0202(YPJ-330):item 活动归属行(DESC 首行最新;真值表全分支)
        val movedRows = membershipActivity(authed, moved["itemId"].asText())
        assertEquals(2, movedRows.size, "$movedRows") // 手工挂 A → 处置进 B
        assertMembership(movedRows[0], "A", "B(随组完成处置)")
        assertMembership(movedRows[1], "Backlog", "A")
        val pooledRows = membershipActivity(authed, pooled["itemId"].asText())
        assertEquals(2, pooledRows.size, "$pooledRows")
        assertMembership(pooledRows[0], "A", "Backlog(随组完成处置)")
        assertMembership(membershipActivity(authed, manual["itemId"].asText()).single(), "Backlog", "B")
        assertEquals(emptyList(), membershipActivity(authed, direct["itemId"].asText()), "新建直挂不写归属行")
    }

    @Test
    fun `看板拉入与退板——item 活动记 Backlog→组 与 组→Backlog`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "BD3")
        val id = createItem(authed, "BD3", "拉入退板")["itemId"].asText()
        authed // YPJ-216:timed sprint 拉入需预估
            .patch()
            .uri("/api/items/$id")
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange()
            .expectStatus()
            .isOk()
        val aid = createGroup(authed, "BD3", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        assertEquals(200, start(authed, "BD3", aid))
        assertEquals(emptyList(), membershipActivity(authed, id), "拉入前无归属行")

        authed
            .put()
            .uri("/api/items/$id/board-membership")
            .body(mapOf("onBoard" to true))
            .exchange()
            .expectStatus()
            .isOk()
        assertMembership(membershipActivity(authed, id).single(), "Backlog", "A")

        authed
            .put()
            .uri("/api/items/$id/board-membership")
            .body(mapOf("onBoard" to false))
            .exchange()
            .expectStatus()
            .isOk()
        val rows = membershipActivity(authed, id)
        assertEquals(2, rows.size, "$rows") // 退板经 replaceMembership(reason=manual)再写一行,前行保留
        assertMembership(rows[0], "A", "Backlog")
        assertMembership(rows[1], "Backlog", "A")

        // 库内实锤(development.md 七规 7)
        val n = jdbc.queryForObject("select count(*) from item_activity where item_object_id = ? and kind = 'membership_changed'", Int::class.java, UUID.fromString(id))
        assertEquals(2, n)
    }

    @Test
    fun `回池处置——targetGroupId null 入 Backlog_完成组旧行清`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DTY")
        val moved = createItem(authed, "DTY", "回池成员")
        val s = createGroup(authed, "DTY", mapOf("typeKey" to "sprint", "name" to "A"))
        val gid = s["groupId"].asText()
        assign(authed, moved["itemId"].asText(), gid)
        assertEquals(200, start(authed, "DTY", gid))

        val r =
            completeWith(
                authed,
                "DTY",
                gid,
                listOf(mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to null)),
            )
        assertEquals(200, r.status.value(), r.responseBody)
        val backlog = get(authed, "/api/projects/DTY/backlog").map { it["title"].asText() }.toSet()
        assertTrue("回池成员" in backlog, "回池成员应在 Backlog:$backlog")
        assertEquals(emptySet(), memberTitles(authed, "DTY", gid))
    }

    @Test
    fun `处置行非法——400 且组状态不变(原子性探针)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DTZ")
        val moved = createItem(authed, "DTZ", "应被回滚的成员")
        val s = createGroup(authed, "DTZ", mapOf("typeKey" to "sprint", "name" to "A"))
        val gid = s["groupId"].asText()
        assign(authed, moved["itemId"].asText(), gid)
        assertEquals(200, start(authed, "DTZ", gid))

        val r =
            completeWith(
                authed,
                "DTZ",
                gid,
                listOf(
                    mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to null),
                    mapOf("itemId" to "00000000-0000-0000-0000-000000000000", "targetGroupId" to null),
                ),
            )
        assertEquals(400, r.status.value(), r.responseBody)
        // 原子性:状态迁移随处置回滚,组仍 active 且成员行未动
        val g = get(authed, "/api/projects/DTZ/groups/$gid")
        assertEquals("active", g["status"].asText())
        assertEquals(setOf("应被回滚的成员"), memberTitles(authed, "DTZ", gid))
    }

    @Test
    fun `重复处置行——400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "DTR")
        val moved = createItem(authed, "DTR", "重复行成员")
        val s = createGroup(authed, "DTR", mapOf("typeKey" to "sprint", "name" to "A"))
        val gid = s["groupId"].asText()
        assign(authed, moved["itemId"].asText(), gid)
        assertEquals(200, start(authed, "DTR", gid))
        val line = mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to null)
        assertEquals(400, completeWith(authed, "DTR", gid, listOf(line, line)).status.value())
    }

    /** 指定 function 的动作端点(spec 0114:自定义工作流 fn=switch);dispositions 可空 */
    private fun actionFn(
        authed: RestTestClient,
        key: String,
        groupId: String,
        fn: String,
        dispositions: List<Map<String, String?>>? = null,
    ) = authed
        .post()
        .uri("/api/projects/$key/groups/$groupId/actions/$fn")
        .let { spec ->
            (if (dispositions != null) spec.body(mapOf("dispositions" to dispositions)) else spec)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        }

    @Test
    fun `自定义工作流switch完成携处置——完成判定按FINAL语义而非字面量`() {
        val authed = bootstrapAndAuth()
        // 直建项目(不经 createProject helper:其按 V48 存量形状补种 sprint 占 L1)——让 stage 恰为 L1 叶层(同 dev T163A 月类型形状)
        authed
            .post()
            .uri("/api/projects")
            .body(mapOf("key" to "DTW", "name" to "DTW"))
            .exchange()
            .expectStatus()
            .isCreated
            .expectBody(String::class.java)
            .returnResult()
        authed
            .post()
            .uri("/api/projects/DTW/group-types")
            .body(mapOf("typeKey" to "stage", "name" to "阶段", "timed" to false))
            .exchange()
            .expectStatus()
            .is2xxSuccessful
        // 叶层前提探针:stage 必须 L1(level>1 手动动作被 0114 守卫禁)
        val tsAll = get(authed, "/api/projects/DTW/group-types")
        assertEquals(1, tsAll.first { it["typeKey"].asText() == "stage" }["level"].asInt(), tsAll.toString())
        val a = createGroup(authed, "DTW", mapOf("typeKey" to "stage", "name" to "阶段A"))
        val b = createGroup(authed, "DTW", mapOf("typeKey" to "stage", "name" to "阶段B"))
        val gid = a["groupId"].asText()
        val tid = b["groupId"].asText()
        val moved = createItem(authed, "DTW", "switch成员")
        assign(authed, moved["itemId"].asText(), gid)
        // 自定义三态循环出边 fn=switch:激活与完成都不走 start/complete 字面量
        val act = actionFn(authed, "DTW", gid, "switch")
        assertEquals(200, act.status.value(), act.responseBody)
        val r =
            actionFn(
                authed,
                "DTW",
                gid,
                "switch",
                listOf(mapOf("itemId" to moved["itemId"].asText(), "targetGroupId" to tid)),
            )
        assertEquals(200, r.status.value(), r.responseBody)
        assertEquals("completed", json.readTree(r.responseBody!!)["status"].asText())
        assertEquals(emptySet(), memberTitles(authed, "DTW", gid))
        assertEquals(setOf("switch成员"), memberTitles(authed, "DTW", tid))
    }

    // ---------- spec 0261(YPJ-403):先驱离后 close + 门禁 ----------
    @Test
    fun `完成组不带处置且有非终态成员——409 组仍 active 成员未动`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CLM")
        val open = createItem(authed, "CLM", "未完成成员")
        val gid = createGroup(authed, "CLM", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        assign(authed, open["itemId"].asText(), gid)
        assertEquals(200, start(authed, "CLM", gid))

        val r = actionFn(authed, "CLM", gid, "complete")

        assertEquals(409, r.status.value(), r.responseBody)
        assertTrue(r.responseBody!!.contains("CLM-"), "门禁报错应列编号:${r.responseBody}")
        assertEquals("active", get(authed, "/api/projects/CLM/groups/$gid")["status"].asText())
        assertEquals(setOf("未完成成员"), memberTitles(authed, "CLM", gid))
    }

    @Test
    fun `部分覆盖处置——409 且已处置行随事务回滚`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CLP")
        val first = createItem(authed, "CLP", "处置甲")
        val second = createItem(authed, "CLP", "未处置乙")
        val gid = createGroup(authed, "CLP", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        listOf(first, second).forEach { assign(authed, it["itemId"].asText(), gid) }
        assertEquals(200, start(authed, "CLP", gid))

        val r = completeWith(authed, "CLP", gid, listOf(mapOf("itemId" to first["itemId"].asText(), "targetGroupId" to null)))

        assertEquals(409, r.status.value(), r.responseBody)
        assertEquals("active", get(authed, "/api/projects/CLP/groups/$gid")["status"].asText())
        assertEquals(setOf("处置甲", "未处置乙"), memberTitles(authed, "CLP", gid))
        val backlog = get(authed, "/api/projects/CLP/backlog").map { it["title"].asText() }.toSet()
        assertTrue("处置甲" !in backlog, "已处置行应随事务回滚,不得回池:$backlog")
    }

    @Test
    fun `处置目标指向被完成组自身——400 组仍 active`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CLS")
        val member = createItem(authed, "CLS", "自目标成员")
        val gid = createGroup(authed, "CLS", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        assign(authed, member["itemId"].asText(), gid)
        assertEquals(200, start(authed, "CLS", gid))

        val r = completeWith(authed, "CLS", gid, listOf(mapOf("itemId" to member["itemId"].asText(), "targetGroupId" to gid)))

        assertEquals(400, r.status.value(), r.responseBody)
        assertEquals("active", get(authed, "/api/projects/CLS/groups/$gid")["status"].asText())
        assertEquals(setOf("自目标成员"), memberTitles(authed, "CLS", gid))
    }

    /** spec 0261 B2:软删清组籍行(留 history deleted);恢复尽量回原组,组已终态则留 Backlog。 */
    @Test
    fun `软删清组籍行——门禁同口径——恢复回原组_原组已完成则留 Backlog`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CLR")
        val parent = createItem(authed, "CLR", "父")
        fun child(title: String): String = json.readTree(
            authed.post().uri("/api/projects/CLR/items")
                .body(mapOf("title" to title, "parentItemId" to parent["itemId"].asText()))
                .exchange().expectStatus().isCreated
                .expectBody(String::class.java).returnResult().responseBody!!,
        )["itemId"].asText()
        val c1 = child("软删子-回原组")
        val c2 = child("软删子-原组已完成")
        val gid = createGroup(authed, "CLR", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        val g2 = createGroup(authed, "CLR", mapOf("typeKey" to "sprint", "name" to "B"))["groupId"].asText()
        assign(authed, c1, gid)
        assign(authed, c2, g2)
        assertEquals(200, start(authed, "CLR", g2))
        fun recycle(id: String) = authed.delete().uri("/api/items/$id").exchange().expectStatus().is2xxSuccessful
        recycle(c1)
        recycle(c2)
        fun memberRows(id: String) = jdbc.queryForObject("select count(*) from item_group_member where item_object_id = ?", Int::class.java, UUID.fromString(id))
        assertEquals(0, memberRows(c1))
        assertEquals(0, memberRows(c2))
        val leave = jdbc.queryForObject(
            "select removed_reason from item_group_member_history where item_object_id = ? and removed_at is not null",
            String::class.java, UUID.fromString(c1),
        )
        assertEquals("deleted", leave)
        // B 组只剩已软删的 c2 → 现在可完成(门禁与列表同口径);完成后再恢复 c2 → 留 Backlog
        assertEquals(200, actionFn(authed, "CLR", g2, "complete").status.value())
        for (id in listOf(c1, c2)) authed.post().uri("/api/recycle-bin/$id/restore").exchange().expectStatus().isNoContent
        assertEquals(1, memberRows(c1))
        assertEquals(setOf("软删子-回原组"), memberTitles(authed, "CLR", gid))
        assertEquals(0, memberRows(c2))
        assertTrue(get(authed, "/api/projects/CLR/backlog").map { it["title"].asText() }.contains("软删子-原组已完成"))
    }

    @Test
    fun `非终态出边携处置——400 组仍 planned`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CLN")
        val member = createItem(authed, "CLN", "非终态出边成员")
        val gid = createGroup(authed, "CLN", mapOf("typeKey" to "sprint", "name" to "A"))["groupId"].asText()
        assign(authed, member["itemId"].asText(), gid)

        val r = actionFn(authed, "CLN", gid, "start", listOf(mapOf("itemId" to member["itemId"].asText(), "targetGroupId" to null)))

        assertEquals(400, r.status.value(), r.responseBody)
        assertEquals("planned", get(authed, "/api/projects/CLN/groups/$gid")["status"].asText())
    }
}
