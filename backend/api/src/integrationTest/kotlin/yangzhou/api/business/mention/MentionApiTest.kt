package yangzhou.api.business.mention

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0400(YPJ-619):`POST /api/mentions/resolve` —— `@{uuid}` → 当前显示名(改名安全)。 */
class MentionApiTest : AbstractApiTest() {
    private fun resolve(
        authed: org.springframework.test.web.servlet.client.RestTestClient,
        ids: List<String>,
    ) = json.readTree(
        authed
            .post()
            .uri("/api/mentions/resolve")
            .body(mapOf("ids" to ids))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )

    @Nested
    inner class resolve {
        @Test
        fun `should resolve id to current display name`() {
            val authed = bootstrapAndAuth()
            authed
                .post()
                .uri("/api/members")
                .body(mapOf("displayName" to "原名字"))
                .exchange()
                .expectStatus()
                .isCreated()
            val id = jdbc.queryForObject("select object_id::text from member where display_name = '原名字'", String::class.java)!!

            assertEquals("原名字", resolve(authed, listOf(id))[id].asText())
        }

        @Test
        fun `should follow rename - stable id keeps working`() {
            val authed = bootstrapAndAuth()
            authed
                .post()
                .uri("/api/members")
                .body(mapOf("displayName" to "旧显示名"))
                .exchange()
                .expectStatus()
                .isCreated()
            val memberId = jdbc.queryForObject("select object_id::text from member where display_name = '旧显示名'", String::class.java)!!
            // 改名:仓库暂未提供改名端点(票 619 不改成员面),按黑盒例外直接改库(ItemOpsAuthzApiTest 同先例)
            jdbc.update("update member set display_name = '新显示名' where object_id = ?", UUID.fromString(memberId))

            // 同一稳定 id 现在解析成新名(旧正文不用改)
            assertEquals("新显示名", resolve(authed, listOf(memberId))[memberId].asText())
        }

        @Test
        fun `should silently drop unknown and malformed ids`() {
            val authed = bootstrapAndAuth()
            val body = resolve(authed, listOf(UUID.randomUUID().toString(), "not-a-uuid", ""))
            assertEquals(0, body.size())
        }

        @Test
        fun `should ignore more than 100 ids instead of failing`() {
            val authed = bootstrapAndAuth()
            val ids = (1..150).map { UUID.randomUUID().toString() }
            assertTrue(resolve(authed, ids).isEmpty())
        }

        @Test
        fun `should 401 without login`() {
            rest
                .post()
                .uri("/api/mentions/resolve")
                .body(mapOf("ids" to listOf(UUID.randomUUID().toString())))
                .exchange()
                .expectStatus()
                .isUnauthorized()
        }
    }
}
