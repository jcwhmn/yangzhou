package yangzhou.api.business.comment

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import yangzhou.api.business.attachment.FakeStorageConfig
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-456:评论面契约级覆盖(433 分析的 4 空白端点之一)——GET list 与 DELETE;POST 作 fixture 顺带断言。 */
@Import(FakeStorageConfig::class)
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
        attachmentIds: List<String> = emptyList(),
    ) = authed
        .post()
        .uri("/api/items/$itemId/comments")
        .body(
            if (attachmentIds.isEmpty()) {
                mapOf("body" to body)
            } else {
                mapOf("body" to body, "attachmentIds" to attachmentIds)
            },
        )
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }

    /** YPJ-500:注册附件取 id(fake storage,不走真 S3)。 */
    private fun registerAttachment(
        authed: RestTestClient,
        itemId: String,
    ): String = authed
        .post()
        .uri("/api/items/$itemId/attachments")
        .body(mapOf("filename" to "shot.png", "contentType" to "image/png", "sizeBytes" to 2048))
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }["attachmentId"].asText()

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

    @Nested
    inner class create {
        @Test
        fun `should create comment with attachments and list them back`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CGA")
            val itemId = createItem(authed, "CGA", "带图评论的票")["itemId"].asText()
            val attachmentId = registerAttachment(authed, itemId)

            val created = createComment(authed, itemId, "截图如下", attachmentIds = listOf(attachmentId))
            assertEquals(1, created["attachments"].size())
            assertEquals(attachmentId, created["attachments"][0]["attachmentId"].asText())

            // 库内链接回填
            val link =
                jdbc.queryForObject(
                    "select comment_object_id from attachment where object_id = ?",
                    UUID::class.java,
                    UUID.fromString(attachmentId),
                )
            assertEquals(UUID.fromString(created["commentId"].asText()), link)

            val list = listComments(authed, itemId)
            assertEquals(1, list[0]["attachments"].size())
        }

        @Test
        fun `should 400 unknown attachment id`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CGB")
            val itemId = createItem(authed, "CGB", "空附件 id")["itemId"].asText()

            authed
                .post()
                .uri("/api/items/$itemId/comments")
                .body(mapOf("body" to "x", "attachmentIds" to listOf(UUID.randomUUID().toString())))
                .exchange()
                .expectStatus()
                .isBadRequest()
        }

        @Test
        fun `should 400 when attachment belongs to another item`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CGC")
            val itemA = createItem(authed, "CGC", "票A")["itemId"].asText()
            val itemB = createItem(authed, "CGC", "票B")["itemId"].asText()
            val attachmentId = registerAttachment(authed, itemB)

            authed
                .post()
                .uri("/api/items/$itemA/comments")
                .body(mapOf("body" to "x", "attachmentIds" to listOf(attachmentId)))
                .exchange()
                .expectStatus()
                .isBadRequest()
        }

        @Test
        fun `should 400 when attachment already claimed`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CGD")
            val itemId = createItem(authed, "CGD", "重复挂")["itemId"].asText()
            val attachmentId = registerAttachment(authed, itemId)
            createComment(authed, itemId, "先挂", attachmentIds = listOf(attachmentId))

            authed
                .post()
                .uri("/api/items/$itemId/comments")
                .body(mapOf("body" to "后挂", "attachmentIds" to listOf(attachmentId)))
                .exchange()
                .expectStatus()
                .isBadRequest()
        }

        @Test
        fun `should keep attachment as item-level when comment deleted`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "CGE")
            val itemId = createItem(authed, "CGE", "删评论留附件")["itemId"].asText()
            val attachmentId = registerAttachment(authed, itemId)
            val created = createComment(authed, itemId, "要删的带图", attachmentIds = listOf(attachmentId))

            authed
                .delete()
                .uri("/api/comments/${created["commentId"].asText()}")
                .exchange()
                .expectStatus()
                .isNoContent()

            // D2:set null 留存为 item 级
            val link =
                jdbc.queryForObject(
                    "select comment_object_id from attachment where object_id = ?",
                    UUID::class.java,
                    UUID.fromString(attachmentId),
                )
            assertEquals(null, link)
            assertEquals(0, listComments(authed, itemId).size())
        }
    }
}
