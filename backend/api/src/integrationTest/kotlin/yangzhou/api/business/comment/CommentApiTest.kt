package yangzhou.api.business.comment

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-456:评论面契约级覆盖(433 分析的 4 空白端点之一)——GET list 与 DELETE;POST 作 fixture 顺带断言。 */
class CommentApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    // 第二名凭据成员经 jdbc 造行后走 /api/auth/login(黑盒例外,随 ItemOpsAuthzApiTest 先例)
    private fun insertMember(
        username: String,
        password: String,
    ): String {
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", UUID::class.java)!!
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

    private fun createComment(
        authed: RestTestClient,
        itemId: String,
        body: String,
    ) = authed
        .post()
        .uri("/api/items/$itemId/comments")
        .body(mapOf("body" to body))
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }

    private fun listComments(
        authed: RestTestClient,
        itemId: String,
    ) = authed
        .get()
        .uri("/api/items/$itemId/comments")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }

    @Nested
    inner class list {
        @Test
        fun `should list created comments newest first with author`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CMA")
            val itemId = createItem(authed, "CMA", "有评论的票")["itemId"].asText()

            createComment(authed, itemId, "第一条")
            createComment(authed, itemId, "第二条")

            val list = listComments(authed, itemId)
            assertEquals(2, list.size())
            assertEquals("第二条", list[0]["body"].asText()) // OrderByCreatedAtDesc
            assertEquals("me", list[0]["author"].asText())
            assertTrue(list[0]["commentId"].asText().isNotEmpty())
            assertTrue(list[0]["createdAt"].asText().isNotEmpty())
        }

        @Test
        fun `should 404 unknown item`() {
            val authed = bootstrapAndAuth()
            authed
                .get()
                .uri("/api/items/${UUID.randomUUID()}/comments")
                .exchange()
                .expectStatus()
                .isNotFound()
        }
    }

    @Nested
    inner class delete {
        @Test
        fun `should delete then list empty and second delete 404`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CMD")
            val itemId = createItem(authed, "CMD", "待删评论的票")["itemId"].asText()
            val created = createComment(authed, itemId, "要删的")

            authed
                .delete()
                .uri("/api/comments/${created["commentId"].asText()}")
                .exchange()
                .expectStatus()
                .isNoContent()

            assertEquals(0, listComments(authed, itemId).size())

            // 再删同 id:404
            authed
                .delete()
                .uri("/api/comments/${created["commentId"].asText()}")
                .exchange()
                .expectStatus()
                .isNotFound()
        }

        @Test
        fun `should 404 unknown comment`() {
            val authed = bootstrapAndAuth()
            authed
                .delete()
                .uri("/api/comments/${UUID.randomUUID()}")
                .exchange()
                .expectStatus()
                .isNotFound()
        }

        @Test
        fun `should 403 outsider not in project pool`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CME")
            val itemId = createItem(authed, "CME", "池外人删不得")["itemId"].asText()
            val created = createComment(authed, itemId, "只许池内删")
            val outsiderId = insertMember("out_CME", "secret123")
            val outsider = clientFor("out_CME", "secret123")

            outsider
                .delete()
                .uri("/api/comments/${created["commentId"].asText()}")
                .exchange()
                .expectStatus()
                .isForbidden()
        }

        /** spec 0182 开放决策 3:删除为松读(项目成员皆可删,不设作者-only)——票面「他人 403」按现行为修正为 204。 */
        @Test
        fun `should allow same-project member to delete others comment per spec 0182 loose read`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CMF")
            val itemId = createItem(authed, "CMF", "池内互删")["itemId"].asText()
            val created = createComment(authed, itemId, "me 的评论")
            val otherId = insertMember("other_CMF", "secret123")
            addPoolMember(authed, "CMF", otherId)
            val other = clientFor("other_CMF", "secret123")

            other
                .delete()
                .uri("/api/comments/${created["commentId"].asText()}")
                .exchange()
                .expectStatus()
                .isNoContent()

            assertEquals(0, listComments(authed, itemId).size())
        }
    }
}
