package yangzhou.api.business.item

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals

/**
 * YPJ-294 集成(spec 0182):viewer 作业语义 + 看板/归置门 + 项目数据读门。
 * 行 9-15 全分支:viewer 建 item 去向强制(带 sprintId 403/直落/无 sprint 409)、
 * 删除 editor+、拉入拉出/归组/归 release editor+、池成员读 200、池外存在项目无权 403(直访口径,NotFound 先行)。
 * 第二名凭据成员经 jdbc 造行后走 /api/auth/login(黑盒例外,随 ProjectAuthzApiTest 先例)。
 */
class ItemOpsAuthzApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private fun insertMember(
        username: String,
        password: String,
    ): String {
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", java.util.UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            objectId,
            workspaceId,
            username,
            encoder.encode(password),
            username,
        )
        return objectId.toString()
    }

    private fun clientFor(
        username: String,
        password: String,
    ): RestTestClient {
        val token = login(username, password)["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    /** 标准三人群:admin(bootstrap)+ editor + viewer + 池外人;项目带 sprint 类型与一个 planned sprint 组。 */
    private data class Stage(
        val admin: RestTestClient,
        val editor: RestTestClient,
        val viewer: RestTestClient,
        val outsider: RestTestClient,
        val key: String,
        val sprintGroupId: String,
        val editorMemberId: String,
        val viewerMemberId: String,
    )

    private fun stage(
        key: String,
        withSprint: Boolean = true,
    ): Stage {
        val admin = bootstrapAndAuth()
        createProject(admin, key)
        val editorId = insertMember("ed_$key", "secret123")
        val viewerId = insertMember("vi_$key", "secret123")
        val outsiderId = insertMember("out_$key", "secret123")
        addPoolMember(admin, key, editorId)
        addPoolMember(admin, key, viewerId)
        // outsider 不入池(读门反证:池外 404)
        admin
            .put()
            .uri("/api/projects/$key/members/$editorId/role")
            .body(mapOf("role" to "lead"))
            .exchange()
            .expectStatus()
            .isOk()
        admin
            .put()
            .uri("/api/projects/$key/members/$viewerId/role")
            .body(mapOf("role" to "member")) // YPJ-314:member = 池基础(原 viewer 授予已废,撤角色语义等价)
            .exchange()
            .expectStatus()
            .isOk()
        val sprintGroupId =
            if (withSprint) {
                json
                    .readTree(
                        admin
                            .post()
                            .uri("/api/projects/$key/groups")
                            .body(mapOf("typeKey" to "sprint", "name" to "S1"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["groupId"].asText()
            } else {
                ""
            }
        return Stage(
            admin = admin,
            editor = clientFor("ed_$key", "secret123"),
            viewer = clientFor("vi_$key", "secret123"),
            outsider = clientFor("out_$key", "secret123"),
            key = key,
            sprintGroupId = sprintGroupId,
            editorMemberId = editorId,
            viewerMemberId = viewerId,
        )
    }

    private fun post(
        client: RestTestClient,
        uri: String,
        body: Map<String, Any?>,
    ) = client.post().uri(uri).body(body).exchange()

    private fun put(
        client: RestTestClient,
        uri: String,
        body: Map<String, Any?>,
    ) = client.put().uri(uri).body(body).exchange()

    private fun patch(
        client: RestTestClient,
        uri: String,
        body: Map<String, Any?>,
    ) = client.patch().uri(uri).body(body).exchange()

    private fun getBody(
        client: RestTestClient,
        uri: String,
    ): String? = client
        .get()
        .uri(uri)
        .exchange()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody

    @Test
    fun `viewer建item带sprintId_403_editor任意去向`() {
        val s = stage("IOA")
        post(s.viewer, "/api/projects/${s.key}/items", mapOf("title" to "v票", "type" to "task", "sprintId" to s.sprintGroupId))
            .expectStatus()
            .isForbidden()
        // editor 对照:同一请求 201,且落指定 sprint
        val created =
            json.readTree(
                post(s.editor, "/api/projects/${s.key}/items", mapOf("title" to "e票", "type" to "task", "sprintId" to s.sprintGroupId))
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val inSprint = getBody(s.admin, "/api/projects/${s.key}/groups/${s.sprintGroupId}/items")!!
        assertEquals(true, inSprint.contains(created["itemId"].asText()))
    }

    @Test
    fun `viewer建item直落看板_挂sprint`() {
        val s = stage("IOB")
        val created =
            json.readTree(
                post(s.viewer, "/api/projects/${s.key}/items", mapOf("title" to "v票", "type" to "task"))
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val inSprint = getBody(s.admin, "/api/projects/${s.key}/groups/${s.sprintGroupId}/items")!!
        assertEquals(true, inSprint.contains(created["itemId"].asText()))
    }

    @Test
    fun `viewer建item_无sprint可挂_409_editor不受限`() {
        val s = stage("IOC", withSprint = false)
        post(s.viewer, "/api/projects/${s.key}/items", mapOf("title" to "v票", "type" to "task"))
            .expectStatus()
            .isEqualTo(409)
        post(s.editor, "/api/projects/${s.key}/items", mapOf("title" to "e票", "type" to "task"))
            .expectStatus()
            .isCreated()
    }

    @Test
    fun `viewer作业权_编辑评论工时放行`() {
        val s = stage("IOD")
        val a = createItem(s.editor, s.key, "甲")
        val itemId = a["itemId"].asText()
        patch(s.viewer, "/api/items/$itemId", mapOf("title" to "甲改"))
            .expectStatus()
            .isOk()
        post(s.viewer, "/api/items/$itemId/comments", mapOf("body" to "viewer 评论"))
            .expectStatus()
            .isCreated()
        post(s.viewer, "/api/items/$itemId/time-entries", mapOf("minutes" to 30))
            .expectStatus()
            .isCreated()
        s.viewer
            .get()
            .uri("/api/items/$itemId/activity")
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `viewer删item_403_editor删后进回收站`() {
        val s = stage("IOE")
        val a = createItem(s.editor, s.key, "可删")
        val itemId = a["itemId"].asText()
        s.viewer
            .delete()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isForbidden()
        s.editor
            .delete()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .is2xxSuccessful()
        val recycle = getBody(s.admin, "/api/recycle-bin")!!
        assertEquals(true, recycle.contains(itemId))
    }

    @Test
    fun `viewer拉入看板_403_editor拉入退回200_列间移动放行`() {
        val s = stage("IOF")
        val a = createItem(s.editor, s.key, "待拉入甲")
        val b = createItem(s.editor, s.key, "待拉入乙")
        val itemId = a["itemId"].asText()
        put(s.viewer, "/api/items/$itemId/board-membership", mapOf("onBoard" to true))
            .expectStatus()
            .isForbidden()
        put(s.editor, "/api/items/$itemId/board-membership", mapOf("onBoard" to true))
            .expectStatus()
            .isOk()
        put(s.editor, "/api/items/${b["itemId"].asText()}/board-membership", mapOf("onBoard" to true))
            .expectStatus()
            .isOk()
        // 行 13:两票同板后,viewer 列间移动放行
        post(s.viewer, "/api/projects/${s.key}/board-order/move", mapOf("itemId" to b["itemId"].asText(), "dir" to "up"))
            .expectStatus()
            .isOk()
        put(s.editor, "/api/items/$itemId/board-membership", mapOf("onBoard" to false))
            .expectStatus()
            .isOk()
    }

    @Test
    fun `viewer归组sprint_403_editor归置200`() {
        val s = stage("IOG")
        val a = createItem(s.editor, s.key, "归置对象")
        val itemId = a["itemId"].asText()
        put(s.viewer, "/api/items/$itemId/group-membership", mapOf("groupId" to s.sprintGroupId, "groupType" to "sprint"))
            .expectStatus()
            .isForbidden()
        put(s.editor, "/api/items/$itemId/group-membership", mapOf("groupId" to s.sprintGroupId, "groupType" to "sprint"))
            .expectStatus()
            .isOk()
    }

    @Test
    fun `读门_池成员可读_池外无权403`() {
        val s = stage("IOH")
        createItem(s.editor, s.key, "读我")
        for (uri in listOf("/api/projects/${s.key}/items", "/api/projects/${s.key}/board", "/api/projects/${s.key}/backlog")) {
            s.viewer
                .get()
                .uri(uri)
                .exchange()
                .expectStatus()
                .isOk()
            // 直访口径(S3 #278):项目不存在 404 先行;存在但无权 403 —— outsider 属后者
            s.outsider
                .get()
                .uri(uri)
                .exchange()
                .expectStatus()
                .isForbidden()
        }
    }

    @Test
    fun `全链路_viewer建号直落_editor归置sprint`() {
        val s = stage("IOI")
        val created =
            json.readTree(
                post(s.viewer, "/api/projects/${s.key}/items", mapOf("title" to "链路票", "type" to "task"))
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val itemId = created["itemId"].asText()
        val inS1 = getBody(s.admin, "/api/projects/${s.key}/groups/${s.sprintGroupId}/items")!!
        assertEquals(true, inS1.contains(itemId))
        // editor 评审归置:移出 sprint(退回 backlog)
        put(s.editor, "/api/items/$itemId/group-membership", mapOf("groupId" to null, "groupType" to "sprint"))
            .expectStatus()
            .isOk()
        val inS1After = getBody(s.admin, "/api/projects/${s.key}/groups/${s.sprintGroupId}/items")!!
        assertEquals(false, inS1After.contains(itemId))
    }
}
