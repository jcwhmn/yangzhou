package yangzhou.api.business.item

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-384(spec 0260):带父创建 → 组籍按父派生(请求 sprintId 忽略)/ member 不漂移 / 父组终态 409。 */
class ItemSubitemGroupApiTest : AbstractApiTest() {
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

    private data class Stage(
        val admin: RestTestClient,
        val member: RestTestClient,
        val key: String,
        val sprintId: String,
    )

    private fun stage(key: String): Stage {
        val admin = bootstrapAndAuth()
        createProject(admin, key)
        val memberId = insertMember("mb_$key", "secret123")
        addPoolMember(admin, key, memberId)
        val sprintId =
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
        return Stage(admin = admin, member = clientFor("mb_$key", "secret123"), key = key, sprintId = sprintId)
    }

    private fun createItem(
        client: RestTestClient,
        key: String,
        body: Map<String, Any>,
        expect: Int = 201,
    ): String = client
        .post()
        .uri("/api/projects/$key/items")
        .body(body)
        .exchange()
        .expectStatus()
        .isEqualTo(expect)
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!

    private fun detail(
        client: RestTestClient,
        itemId: String,
    ) = json.readTree(
        client
            .get()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    private fun action(
        client: RestTestClient,
        key: String,
        groupId: String,
        function: String,
    ): String = client
        .post()
        .uri("/api/projects/$key/groups/$groupId/actions/$function")
        .exchange()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody ?: ""

    @Test
    fun `带父创建——子落父组,请求 sprintId 被忽略`() {
        val s = stage("SUB1")
        val parent = json.readTree(createItem(s.admin, s.key, mapOf("title" to "父")))["itemId"].asText()
        // 父挂入 S1(组籍派生来源);另建 S2 作为「请求里的 sprintId」诱饵
        s.admin
            .put()
            .uri("/api/items/$parent/group-membership")
            .body(mapOf("groupId" to s.sprintId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()
        val other =
            json
                .readTree(
                    s.admin
                        .post()
                        .uri("/api/projects/${s.key}/groups")
                        .body(mapOf("typeKey" to "sprint", "name" to "S2"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["groupId"].asText()

        val child = json.readTree(createItem(s.admin, s.key, mapOf("title" to "子", "parentItemId" to parent, "sprintId" to other)))

        assertEquals(s.sprintId, detail(s.admin, child["itemId"].asText())["sprintId"].asText())
        assertEquals(parent, child["parentItemId"].asText())
    }

    @Test
    fun `member 建子——落父组,不再被拉进别的组`() {
        val s = stage("SUB2")
        val parent = json.readTree(createItem(s.admin, s.key, mapOf("title" to "父")))["itemId"].asText()
        s.admin
            .put()
            .uri("/api/items/$parent/group-membership")
            .body(mapOf("groupId" to s.sprintId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()

        val child = json.readTree(createItem(s.member, s.key, mapOf("title" to "子", "parentItemId" to parent)))

        assertEquals(s.sprintId, detail(s.admin, child["itemId"].asText())["sprintId"].asText())
    }

    @Test
    fun `父组 completed——加子 409`() {
        val s = stage("SUB3")
        val parent = json.readTree(createItem(s.admin, s.key, mapOf("title" to "父")))["itemId"].asText()
        s.admin
            .put()
            .uri("/api/items/$parent/group-membership")
            .body(mapOf("groupId" to s.sprintId, "groupType" to "sprint"))
            .exchange()
            .expectStatus()
            .isOk()
        // 0261 门禁:组内非终态不能 close——先把父 item 推到 Done 再 complete
        val statuses =
            json.readTree(
                s.admin
                    .get()
                    .uri("/api/projects/${s.key}")
                    .exchange()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["statuses"]
        val doneId = statuses.first { it["statusType"].asText() == "FINAL" }["statusId"].asText()
        s.admin
            .patch()
            .uri("/api/items/$parent")
            .body(mapOf("statusItemId" to doneId))
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals("active", json.readTree(action(s.admin, s.key, s.sprintId, "start")).path("status").asText())
        assertEquals("completed", json.readTree(action(s.admin, s.key, s.sprintId, "complete")).path("status").asText())

        val body = createItem(s.admin, s.key, mapOf("title" to "子", "parentItemId" to parent), expect = 409)
        assertTrue(json.readTree(body)["message"].asText().contains("不能加子条目"))
    }
}
