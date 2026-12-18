package yangzhou.api.business.item

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Nested
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemsApiTest : AbstractApiTest() {
    @Test
    fun `编号项目内递增,带 key 前缀`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        createSkillAttribute(authed, "React")

        val first = createItem(authed, "CHE", "auth baseline", listOf(mapOf("attribute" to "React", "minLevel" to 2)))
        val second = createItem(authed, "CHE", "websocket draw")

        assertEquals("CHE-1", first["number"].asText())
        assertEquals("CHE-2", second["number"].asText())
        assertEquals("To Do", first["status"].asText())
        // YPJ-572(spec 0338 方案 A):创建响应为精简返回体,requirements 恒空;真值走 GET 详情
        assertEquals(0, first["requirements"].size())
        val detail =
            json.readTree(
                authed.get().uri("/api/items/${first["itemId"].asText()}").exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )
        assertEquals("React", detail["requirements"][0]["attribute"].asText())
        assertEquals(2, detail["requirements"][0]["minLevel"].asInt())
    }

    @Test
    fun `并发创建编号不重不漏`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")

        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val numbers = java.util.Collections.synchronizedList(mutableListOf<Int>())

        repeat(threads) {
            pool.submit {
                ready.countDown()
                go.await()
                val item = createItem(authed, "CHE", "并发 $it")
                numbers += item["number"].asText().removePrefix("CHE-").toInt()
            }
        }
        ready.await()
        go.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS))

        assertEquals((1..threads).toList(), numbers.sorted())
    }

    @Test
    fun `把祖先挂到后代下被拒绝(防环)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val parent = createItem(authed, "CHE", "父")
        val child = createItem(authed, "CHE", "子")

        // 正常:child.parent = parent
        authed
            .patch()
            .uri("/api/items/${child["itemId"].asText()}")
            .body(mapOf("parentItemId" to parent["itemId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()

        // 非法:parent.parent = child → 环
        authed
            .patch()
            .uri("/api/items/${parent["itemId"].asText()}")
            .body(mapOf("parentItemId" to child["itemId"].asText()))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `已指派 item 自由迁移(V4 起点须有主)`() {
        val authed = bootstrapAndAuth()
        val project = createProject(authed, "CHE")
        val item = createItem(authed, "CHE", "x")
        // 指派"我"(登录成员),满足开工须有主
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
            .uri("/api/items/${item["itemId"].asText()}/assignee")
            .body(mapOf("assigneeItemId" to meId))
            .exchange()
            .expectStatus()
            .isOk()
        val done = project["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()

        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to done))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!
            .let { assertEquals("Done", json.readTree(it)["status"].asText()) }
    }

    @Test
    fun `需求整表替换——增删改一次落库`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        createSkillAttribute(authed, "Java")
        createSkillAttribute(authed, "架构")
        val item = createItem(authed, "CHE", "x", listOf(mapOf("attribute" to "Java", "minLevel" to 3)))

        // 替换:Java 改门槛 + 新增架构 presence + 移除(整表替换语义)
        val updated =
            json.readTree(
                authed
                    .put()
                    .uri("/api/items/${item["itemId"].asText()}/requirements")
                    .body(
                        mapOf(
                            "requirements" to
                                listOf(
                                    mapOf("attribute" to "Java", "minLevel" to 4),
                                    mapOf("attribute" to "架构", "minLevel" to null),
                                ),
                        ),
                    ).exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val reqs =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/${item["itemId"].asText()}")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["requirements"].map { it["attribute"].asText() to if (it["minLevel"].isNull) null else it["minLevel"].asInt() }
        assertEquals(listOf("Java" to 4, "架构" to null), reqs)

        // 再替换为空 = 清空
        authed
            .put()
            .uri("/api/items/${item["itemId"].asText()}/requirements")
            .body(mapOf("requirements" to emptyList<String>()))
            .exchange()
            .expectStatus()
            .isOk()
        val cleared =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/${item["itemId"].asText()}")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(0, cleared["requirements"].size())
    }

    @Test
    fun `externalRef 创建带出且同 ref 重复创建被约束拒绝`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")

        val first =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/CHE/items")
                    .body(mapOf("title" to "x", "externalRef" to "linear:JCW-30"))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("linear:JCW-30", first["externalRef"].asText())

        authed
            .post()
            .uri("/api/projects/CHE/items")
            .body(mapOf("title" to "dup", "externalRef" to "linear:JCW-30"))
            .exchange()
            .expectStatus()
            .isEqualTo(409)
    }

    @Test
    fun `未知属性的需求 400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        authed
            .post()
            .uri("/api/projects/CHE/items")
            .body(mapOf("title" to "x", "requirements" to listOf(mapOf("attribute" to "幽灵", "minLevel" to 1))))
            .exchange()
            .expectStatus()
            .isBadRequest()
    }

    @Test
    fun `隐式认领——未指派离开起点自动 assign 给操作人,起点内移动不认领(spec 0291)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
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
        val toDo = project["statuses"][0]["statusId"].asText()
        val dev = project["statuses"][1]["statusId"].asText()
        val item = createItem(authed, "CHE", "无主 item") // 未指派

        // 起点内移动:不认领
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to toDo))
            .exchange()
            .expectStatus()
            .isOk()
        val dtoInStart =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/${item["itemId"].asText()}")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertNull(dtoInStart["assignee"].textValue())

        // 离开起点去进行态:隐式认领 assignee=操作人(spec 0291 替代原 409)
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to dev))
            .exchange()
            .expectStatus()
            .isOk()
        val dtoActive =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/${item["itemId"].asText()}")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("me", dtoActive["assignee"].asText())
    }

    @Test
    fun `负责人停用禁启动——去进行态 409 文案透传,回起点与终态放行,复职即解(YPJ-311)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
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
        val toDo = project["statuses"][0]["statusId"].asText()
        val dev = project["statuses"][1]["statusId"].asText()
        val done = project["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()
        // 负责人用非当前会话人:禁用会进黑名单,踢的是被禁者 token,当前 admin 不受影响
        val assignee =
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
        val item = createItem(authed, "CHE", "停用负责人票")
        // 0047:池=合法指派范围,指派前先入池
        addPoolMember(authed, "CHE", assignee)
        authed
            .put()
            .uri("/api/items/${item["itemId"].asText()}/assignee")
            .body(mapOf("assigneeItemId" to assignee))
            .exchange()
            .expectStatus()
            .isOk()
        // 负责人启用中:启动放行
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to dev))
            .exchange()
            .expectStatus()
            .isOk()
        // 禁用后:回起点放行
        authed
            .put()
            .uri("/api/members/$assignee/status")
            .body(mapOf("status" to "disabled"))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to toDo))
            .exchange()
            .expectStatus()
            .isOk()
        // 再启动:409 文案透传
        val blocked =
            authed
                .patch()
                .uri("/api/items/${item["itemId"].asText()}")
                .body(mapOf("statusItemId" to dev))
                .exchange()
                .expectStatus()
                .isEqualTo(409)
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue(json.readTree(blocked)["message"].asText().contains("负责人已停用"))
        // 终态放行;复职后启动放行
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to done))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .put()
            .uri("/api/members/$assignee/status")
            .body(mapOf("status" to "active"))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("statusItemId" to dev))
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `删除 item——V9 软删连子树,回收站可恢复,物理删后 404`() {
        val authed = bootstrapAndAuth()
        createSkillAttribute(authed, "Java")
        createProject(authed, "CHE")
        val parent = createItem(authed, "CHE", "父")
        val child =
            json.readTree(
                authed
                    .post()
                    .uri("/api/projects/CHE/items")
                    .body(
                        mapOf(
                            "title" to "子",
                            "parentItemId" to parent["itemId"].asText(),
                            "requirements" to listOf(mapOf("attribute" to "Java", "minLevel" to null)),
                        ),
                    ).exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val parentId = parent["itemId"].asText()
        val childId = child["itemId"].asText()

        // 删父 → 软删连子树:看板不含两者;详情仍可达(回收站预览语义)
        val del =
            authed
                .delete()
                .uri("/api/items/$parentId")
                .exchange()
        println("DEBUG_DEL=" + del.expectBody(String::class.java).returnResult().responseBody)
        // 打印服务端日志中最近的约束错误
        println("DEBUG_HINT=查看 bootRun 日志的 DataIntegrityViolation 详情")
        del.expectStatus().isNoContent()
        val board =
            authed
                .get()
                .uri("/api/projects/CHE/items")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue(!board.contains("父"))
        assertTrue(!board.contains("子"))
        authed
            .get()
            .uri("/api/items/$childId")
            .exchange()
            .expectStatus()
            .isOk()

        // 回收站列出父
        val bin =
            json.readTree(
                authed
                    .get()
                    .uri("/api/recycle-bin")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(1, bin.size())
        assertEquals("CHE-1", bin[0]["number"].asText())

        // 恢复父 → 子树全恢复(看板重现)
        authed
            .post()
            .uri("/api/recycle-bin/$parentId/restore")
            .exchange()
            .expectStatus()
            .isNoContent()
        assertTrue(
            authed
                .get()
                .uri("/api/projects/CHE/items")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
                .contains("父"),
        )

        // 再删 + 物理删 → 详情 404(真删,需求级联清)
        authed
            .delete()
            .uri("/api/items/$parentId")
            .exchange()
            .expectStatus()
            .isNoContent()
        authed
            .delete()
            .uri("/api/recycle-bin/$parentId")
            .exchange()
            .expectStatus()
            .isNoContent()
        authed
            .get()
            .uri("/api/items/$parentId")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `PATCH type 修改生效,非法值 400`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val item = createItem(authed, "CHE", "x")

        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("type" to "bug"))
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/items/${item["itemId"].asText()}")
            .body(mapOf("type" to "not-a-type"))
            .exchange()
            .expectStatus()
            .isBadRequest()
    }

    // ===== YPJ-56:看板创建归属(spec 0040)=====

    private fun createSprint56(
        authed: RestTestClient,
        key: String,
        name: String,
    ): JsonNode = json.readTree(
        authed
            .post()
            .uri("/api/projects/$key/groups")
            .body(mapOf("typeKey" to "sprint", "name" to name, "startDate" to "2026-10-01", "endDate" to "2026-10-15"))
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun setSprintStatus56(
        authed: RestTestClient,
        key: String,
        sprintId: String,
        status: String,
    ) {
        // spec 0097 S2:状态变更走动作端点(planned→active=start,→completed=complete)
        val function = if (status == "active") "start" else "complete"
        authed
            .post()
            .uri("/api/projects/$key/groups/$sprintId/actions/$function")
            .exchange()
            .expectBody(String::class.java)
            .returnResult()
    }

    private fun countItems56(
        authed: RestTestClient,
        key: String,
    ): Int = json
        .readTree(
            authed
                .get()
                .uri("/api/projects/$key/items")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        ).size()

    /** 建 item 并置为 FINAL:先指派 me,再 PATCH 到 Done */
    private fun finalize56(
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
        val project = json.readTree(authed.get().uri("/api/projects/$key").exchange().expectStatus().isOk.expectBody(String::class.java).returnResult().responseBody!!)
        val done = project["statuses"].first { it["name"].asText() == "Done" }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to done))
            .exchange()
            .expectStatus()
            .isOk
    }

    private fun createWithSprint56(
        authed: RestTestClient,
        key: String,
        title: String,
        sprintId: String?,
    ) = authed
        .post()
        .uri("/api/projects/$key/items")
        .body(
            mapOf(
                "title" to title,
                "sprintId" to sprintId,
                // YPJ-216(spec 0164):拉入 sprint 需预估硬校验
                "estimateValue" to "3",
                "estimateUnit" to "hour",
            ),
        )
        .exchange()
        .expectBody(String::class.java)
        .returnResult()

    @Test
    fun `创建带 sprintId 归入 sprint(YPJ-56)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "KBO")
        val s = createSprint56(authed, "KBO", "S1")
        val sid = s["groupId"].asText()
        setSprintStatus56(authed, "KBO", sid, "active")
        val r = createWithSprint56(authed, "KBO", "t1", sid)
        assertEquals(201, r.status.value(), r.responseBody)
        val itemId = json.readTree(r.responseBody!!)["itemId"].asText()
        val members =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/KBO/groups/$sid/items")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertTrue(members.any { it["itemId"].asText() == itemId })
        val backlog =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/KBO/backlog")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertTrue(backlog.none { it["itemId"].asText() == itemId })
    }

    @Test
    fun `创建不带 sprintId 落 backlog(YPJ-56)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "KBB")
        val r = createWithSprint56(authed, "KBB", "t2", null)
        assertEquals(201, r.status.value(), r.responseBody)
        val itemId = json.readTree(r.responseBody!!)["itemId"].asText()
        val backlog =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/KBB/backlog")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertTrue(backlog.any { it["itemId"].asText() == itemId })
    }

    @Test
    fun `创建带 completed sprint 被拒且 item 不落库(YPJ-56)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "KBC")
        val s = createSprint56(authed, "KBC", "S1")
        val sid = s["groupId"].asText()
        setSprintStatus56(authed, "KBC", sid, "active")
        setSprintStatus56(authed, "KBC", sid, "completed")
        val before = countItems56(authed, "KBC")
        val r = createWithSprint56(authed, "KBC", "t3", sid)
        assertEquals(409, r.status.value(), r.responseBody)
        assertEquals(before, countItems56(authed, "KBC"))
    }

    @Test
    fun `创建带外项目 sprint 被拒且 item 不落库(YPJ-56)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "KBD")
        createProject(authed, "KDE")
        val s = createSprint56(authed, "KDE", "Other")
        val before = countItems56(authed, "KBD")
        val r = createWithSprint56(authed, "KBD", "t4", s["groupId"].asText())
        assertEquals(404, r.status.value(), r.responseBody)
        assertEquals(before, countItems56(authed, "KBD"))
    }

    @Test
    fun `创建带未知 sprint 被拒且 item 不落库(YPJ-56)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "KBF")
        val before = countItems56(authed, "KBF")
        val r = createWithSprint56(authed, "KBF", "t5", "00000000-0000-0000-0000-000000000000")
        assertEquals(404, r.status.value(), r.responseBody)
        assertEquals(before, countItems56(authed, "KBF"))
    }

    @Test
    fun `列表与详情返回父编号前缀(YPJ-84)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PRE")
        val parent = createItem(authed, "PRE", "父条目")
        val child = createItem(authed, "PRE", "子条目")
        authed
            .patch()
            .uri("/api/items/${child["itemId"].asText()}")
            .body(mapOf("parentItemId" to parent["itemId"].asText()))
            .exchange()
            .expectStatus()
            .isOk()
        val listBody =
            authed
                .get()
                .uri("/api/projects/PRE/items")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val childRow = json.readTree(listBody).first { it["itemId"].asText() == child["itemId"].asText() }
        assertEquals("PRE-1", childRow["parentNumber"].asText())
        val gotBody =
            authed
                .get()
                .uri("/api/items/${child["itemId"].asText()}")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertEquals("PRE-1", json.readTree(gotBody)["parentNumber"].asText())
    }

    @Test
    fun `get() 单票化——blockedBy 字典序且软删前置不算阻塞(YPJ-572 spec 0338)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val x = createItem(authed, "CHE", "依赖方")
        val y = createItem(authed, "CHE", "前置二")
        val z = createItem(authed, "CHE", "前置三")
        val xId = x["itemId"].asText()
        val yId = y["itemId"].asText()
        val zId = z["itemId"].asText()
        // 依赖行序 = z→y;字典序应得 CHE-2,CHE-3(非行序 CHE-3,CHE-2)
        authed.post().uri("/api/items/$xId/dependencies").body(mapOf("dependsOnItemId" to zId)).exchange().expectStatus().isCreated()
        authed.post().uri("/api/items/$xId/dependencies").body(mapOf("dependsOnItemId" to yId)).exchange().expectStatus().isCreated()
        assertEquals(listOf("CHE-2", "CHE-3"), detail(authed, xId)["blockedBy"].map { it.asText() })
        // 软删 CHE-2 → 不再计入阻塞(D1 口径对齐)
        authed.delete().uri("/api/items/$yId").exchange().expectStatus().isNoContent()
        assertEquals(listOf("CHE-3"), detail(authed, xId)["blockedBy"].map { it.asText() })
    }

    @Test
    fun `写路径精简返回体——派生段恒空,核心字段保真(YPJ-572 spec 0338 方案 A)`() {
        val authed = bootstrapAndAuth()
        createSkillAttribute(authed, "Java")
        createProject(authed, "CHE")
        val created = createItem(authed, "CHE", "原题", listOf(mapOf("attribute" to "Java", "minLevel" to 2)))
        val id = created["itemId"].asText()
        val patched =
            json.readTree(
                authed.patch().uri("/api/items/$id").body(mapOf("title" to "新题")).exchange().expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            )
        assertEquals("新题", patched["title"].asText())
        assertEquals("CHE-1", patched["number"].asText())
        assertTrue(patched.has("warnings")) // 契约形状不变
        assertEquals(0, patched["requirements"].size())
        assertEquals(0, patched["labels"].size())
        assertEquals(0, patched["gitRefs"].size())
    }

    private fun detail(
        authed: RestTestClient,
        itemId: String,
    ): JsonNode = json.readTree(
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

    private fun assignSprint(
        authed: RestTestClient,
        itemId: String,
        sprintId: String,
    ) {
        authed.patch().uri("/api/items/$itemId") // YPJ-216 拉入需预估
            .body(mapOf("estimateValue" to "3", "estimateUnit" to "hour"))
            .exchange().expectStatus().isOk()
        authed
            .put()
            .uri("/api/items/$itemId/group-membership")
            .body(mapOf("groupId" to sprintId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `sprint 完成后 Done 成员详情仍显示归属_非终态成员由处置回 backlog（YPJ-62 + 0261）`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "HIS")
        val doneId = createItem(authed, "HIS", "ypj62-done")["itemId"].asText()
        val openId = createItem(authed, "HIS", "ypj62-open")["itemId"].asText()
        val gid = createSprint56(authed, "HIS", "S1")["groupId"].asText()
        assignSprint(authed, doneId, gid)
        assignSprint(authed, openId, gid)
        setSprintStatus56(authed, "HIS", gid, "active")
        finalize56(authed, "HIS", doneId)
        // spec 0261:完成组只容终态行——非终态成员由处置迁出
        authed
            .post()
            .uri("/api/projects/HIS/groups/$gid/actions/complete")
            .body(mapOf("dispositions" to listOf(mapOf("itemId" to openId, "targetGroupId" to null))))
            .exchange()
            .expectStatus()
            .isOk()

        // 成员行已 completed:详情不丢 sprint(spec 0118 真值表第二行,Done 成员留组)
        val d = detail(authed, doneId)
        assertEquals(gid, d["sprintId"].asText())
        assertEquals("S1", d["sprintName"].asText())
        assertTrue(detail(authed, openId)["sprintId"].isNull)

        // backlog 谓词零改动:被处置的非终态 item 回 backlog
        assertEquals(
            1,
            json.readTree(
                authed.get().uri("/api/projects/HIS/backlog").exchange()
                    .expectStatus().isOk().expectBody(String::class.java).returnResult().responseBody!!,
            ).size(),
        )
    }

    @Test
    fun `活 sprint 优先于历史 completed 行（YPJ-62）`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "PRI")
        val itemId = createItem(authed, "PRI", "x")["itemId"].asText()
        val s1 = createSprint56(authed, "PRI", "S1")["groupId"].asText()
        val s2 = createSprint56(authed, "PRI", "S2")["groupId"].asText()
        assignSprint(authed, itemId, s1)
        setSprintStatus56(authed, "PRI", s1, "active")
        setSprintStatus56(authed, "PRI", s1, "completed")
        // S1 完成后再挂 S2(planned,非 completed)→ 显示 S2,不是历史 S1
        assignSprint(authed, itemId, s2)

        val d = detail(authed, itemId)
        assertEquals(s2, d["sprintId"].asText())
        assertEquals("S2", d["sprintName"].asText())
    }

    private fun body(client: RestTestClient): String = client
        .get()
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!

    @Nested
    inner class list {

        @Test
        fun `list 的 startedAt completedAt totalMinutes 与详情旧口径双算一致(YPJ-575 下推对照)`() {
            val authed = bootstrapAndAuth()
            val project = createProject(authed, "CNP")
            fun statusId(name: String) = project["statuses"].first { it["name"].asText() == name }["statusId"].asText()
            val toDo = statusId("To Do")
            val dev = statusId("In Progress")
            val done = statusId("Done")
            fun move(id: String, status: String) {
                authed
                    .patch()
                    .uri("/api/items/$id")
                    .body(mapOf("statusItemId" to status))
                    .exchange()
                    .expectStatus()
                    .isOk()
            }

            val a = createItem(authed, "CNP", "进行中")
            val b = createItem(authed, "CNP", "已完成")
            val c = createItem(authed, "CNP", "停在起点")
            val d2 = createItem(authed, "CNP", "重开回待办")
            move(a["itemId"].asText(), dev)
            move(b["itemId"].asText(), done)
            move(d2["itemId"].asText(), done)
            move(d2["itemId"].asText(), toDo)
            // 确定性工时:显式 minutes 30 + 起止补录 150min(避开进行中折算 now 的不确定项)
            val aid = a["itemId"].asText()
            authed
                .post()
                .uri("/api/items/$aid/time-entries")
                .body(mapOf("minutes" to 30))
                .exchange()
                .expectStatus()
                .is2xxSuccessful()
            authed
                .post()
                .uri("/api/items/$aid/time-entries")
                .body(mapOf("minutes" to null, "startedAt" to "2026-12-18T01:00:00Z", "endedAt" to "2026-12-18T03:30:00Z"))
                .exchange()
                .expectStatus()
                .is2xxSuccessful()

            val list =
                json
                    .readTree(
                        authed
                            .get()
                            .uri("/api/projects/CNP/items")
                            .exchange()
                            .expectStatus()
                            .isOk()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!, // YPJ-575:新 SQL 下推口径
                    )
            val byId = list.associate { it["itemId"].asText() to it }
            for (item in listOf(a, b, c, d2)) {
                val id = item["itemId"].asText()
                // 旧口径 = get() 单票 LifecycleTimes 内存派生;下推后两路必须逐字一致
                val detail =
                    json.readTree(
                        authed
                            .get()
                            .uri("/api/items/$id")
                            .exchange()
                            .expectStatus()
                            .isOk()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!, // YPJ-575:旧内存口径对照
                    )
                assertEquals(detail["startedAt"].asText(), byId[id]!!["startedAt"].asText(), "startedAt 不一致 item=$id")
                assertEquals(detail["completedAt"].asText(), byId[id]!!["completedAt"].asText(), "completedAt 不一致 item=$id")
            }
            assertNull(byId[c["itemId"].asText()]!!["startedAt"].asTextOrNull()) // 停在起点 → null
            assertNull(byId[d2["itemId"].asText()]!!["startedAt"].asTextOrNull()) // 回退待办 → null(0262 轮次口径,不退回首轮)
            assertEquals("Done", byId[b["itemId"].asText()]!!["status"].asText())
            assertEquals(180L, byId[aid]!!["totalMinutes"].asLong())
        }
    }

    private fun JsonNode.asTextOrNull(): String? = if (isNull || isMissingNode) null else asText()

    @Nested
    inner class listByParent {
        /** YPJ-580(spec 0344 S1):`?parentId=` 只回该父的子条目(契约加法,缺省仍全量)。 */
        @Test
        fun `parentId 过滤只回子条目,缺省不带参数行为不变`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "PRN")
            val parent =
                json.readTree(
                    authed
                        .post()
                        .uri("/api/projects/PRN/items")
                        .body(mapOf("title" to "父票", "container" to true))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["itemId"].asText()
            val kids =
                listOf("子甲", "子乙").map { title ->
                    json.readTree(
                        authed
                            .post()
                            .uri("/api/projects/PRN/items")
                            .body(mapOf("title" to title, "parentItemId" to parent))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["itemId"].asText()
                }
            createItem(authed, "PRN", "无父子项") // 对照组:不得混入

            val children =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/PRN/items?parentId=$parent")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            assertEquals(kids.toSet(), children.map { it["itemId"].asText() }.toSet())
            assertTrue(children.all { it["parentItemId"].asText() == parent })

            // 缺省不带 parentId:全量(父 + 两子 + 对照 = 4 张)行为不变
            val all =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/PRN/items")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            assertEquals(4, all.size())
        }
    }

    @Nested
    inner class listNav {

        @Test
        fun `view=nav 只回 NavItem 6 字段,缺省仍全量(YPJ-575 D3 契约加法)`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "NAV")
            val item = createItem(authed, "NAV", "侧栏票")
            val nav =
                json.readTree(
                    authed
                        .get()
                        .uri("/api/projects/NAV/items?view=nav")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!, // YPJ-575:侧栏轻量投影
                )
            assertEquals(1, nav.size())
            val row = nav[0]
            assertEquals(
                listOf("feasSignal", "itemId", "number", "parentItemId", "title", "type"),
                row.fieldNames().asSequence().toList().sorted(),
            )
            assertEquals(item["itemId"].asText(), row["itemId"].asText())
            assertEquals("NAV-1", row["number"].asText())
            assertEquals("侧栏票", row["title"].asText())
            // 缺省不带 view:全量行为不变
            val full =
                json
                    .readTree(
                        authed
                            .get()
                            .uri("/api/projects/NAV/items")
                            .exchange()
                            .expectStatus()
                            .isOk()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!, // YPJ-575:缺省全量对照
                    )
            assertTrue(full[0].has("description"))
            assertTrue(full[0].has("attributes"))
        }
    }
}
