package yangzhou.api.business.project

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-443 集成(spec 0284 §3.2.2):聚合读按可见性过滤。
 * recycle-bin / search / dashboard(live) 只回可见项目;standup 仅本人∨admin;favorite 补 requireMember。
 * 第二名凭据成员经 jdbc 造行后走 /api/auth/login(ProjectAuthzApiTest 先例)。
 */
class AggregateReadVisibilityApiTest : AbstractApiTest() {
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
        val outsider: RestTestClient,
        val key: String,
        val memberId: String,
        val outsiderId: String,
    )

    private fun stage(): Stage {
        val admin = bootstrapAndAuth()
        createProject(admin, "AV43")
        val memberId = insertMember("avbee", "secret123")
        val outsiderId = insertMember("avcat", "secret123")
        addPoolMember(admin, "AV43", memberId)
        return Stage(
            admin = admin,
            member = clientFor("avbee", "secret123"),
            outsider = clientFor("avcat", "secret123"),
            key = "AV43",
            memberId = memberId,
            outsiderId = outsiderId,
        )
    }

    private fun get(
        client: RestTestClient,
        uri: String,
    ) = client.get().uri(uri).exchange()

    private fun body(
        client: RestTestClient,
        uri: String,
    ): String = client.get().uri(uri).exchange().expectStatus().isOk().expectBody(String::class.java)
        .returnResult().responseBody!!

    @Nested
    inner class recycleBin {
        @Test
        fun `should return soft-deleted items only to visible projects`() {
            val s = stage()
            val item = createItem(s.admin, "AV43", "回收站可见性票")
            s.admin.delete().uri("/api/items/${item["itemId"].asText()}").exchange().expectStatus().isNoContent
            assertTrue(body(s.member, "/api/recycle-bin").contains("AV43-"))
            assertFalse(body(s.outsider, "/api/recycle-bin").contains("AV43-"))
        }
    }

    @Nested
    inner class search {
        @Test
        fun `should return hits only from visible projects`() {
            val s = stage()
            createItem(s.admin, "AV43", "天津饭团唯一标记")
            assertTrue(body(s.member, "/api/search?q=天津饭团").contains("AV43-"))
            assertFalse(body(s.outsider, "/api/search?q=天津饭团").contains("AV43-"))
        }
    }

    @Nested
    inner class standup {
        @Test
        fun `should allow self and admin and reject cross member`() {
            val s = stage()
            get(s.member, "/api/standup").expectStatus().isOk // 本人
            get(s.admin, "/api/standup?member=${s.memberId}").expectStatus().isOk // admin 看任意
            get(s.member, "/api/standup?member=${s.outsiderId}").expectStatus().isForbidden // 跨人
            get(s.outsider, "/api/standup?member=${s.memberId}").expectStatus().isForbidden
        }
    }

    @Nested
    inner class dashboard {
        @Test
        fun `should aggregate live only from visible projects`() {
            val s = stage()
            // 建并启一个 active sprint,使 AV43 进入 live;outsider 不可见
            val group =
                json.readTree(
                    s.admin
                        .post()
                        .uri("/api/projects/AV43/groups")
                        .body(mapOf("typeKey" to "sprint", "name" to "S1", "startDate" to "2026-12-01", "endDate" to "2026-12-31"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            s.admin.post().uri("/api/projects/AV43/groups/${group["groupId"].asText()}/actions/start").exchange().expectStatus().isOk
            val adminLive = body(s.admin, "/api/dashboard")
            val outsiderLive = body(s.outsider, "/api/dashboard")
            assertTrue(adminLive.contains("AV43"))
            assertFalse(outsiderLive.contains("AV43"))
        }
    }

    @Nested
    inner class favorite {
        @Test
        fun `should allow member and reject outsider`() {
            val s = stage()
            s.member.put().uri("/api/projects/AV43/favorite").exchange().expectStatus().isOk
            s.outsider.put().uri("/api/projects/AV43/favorite").exchange().expectStatus().isForbidden
            s.outsider.put().uri("/api/projects/NOPE43/favorite").exchange().expectStatus().isNotFound
        }
    }
}
