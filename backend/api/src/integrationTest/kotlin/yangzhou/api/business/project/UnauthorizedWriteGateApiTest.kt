package yangzhou.api.business.project

import org.junit.jupiter.api.Nested
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test

/**
 * YPJ-446(spec 0284 §3.2.5):越权写门。settings/recompute = 项目 editor(W1/W4);
 * teams 写 = admin(W2,workspace 级分组,list 仍登录即可);/members/{id}/last-project = 本人 ∨ admin(W3)。
 * 404 先于 403:项目不存在一律 404(§3.2.6);last-project 403 先于成员存在性检查(防探测,同 444)。
 * 第二名凭据成员经 jdbc 造行后走 /api/auth/login(ProjectAuthzApiTest 先例)。
 */
class UnauthorizedWriteGateApiTest : AbstractApiTest() {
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

    private fun memberIdOf(client: RestTestClient): String = json
        .readTree(
            client
                .get()
                .uri("/api/members/me")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["memberId"]
        .asText()

    /** admin 建项目并造齐四角色;返回 (admin, lead, poolOnly, outsider) 四个客户端。 */
    private fun setupRoles(key: String): List<RestTestClient> {
        val admin = bootstrapAndAuth()
        createProject(admin, key)
        val leadId = insertMember("uwc-lead-$key", "uwcpass123")
        addPoolMember(admin, key, leadId)
        admin
            .put()
            .uri("/api/projects/$key/members/$leadId/role")
            .body(mapOf("role" to "lead"))
            .exchange()
            .expectStatus()
            .isOk()
        val poolOnlyId = insertMember("uwc-pool-$key", "uwcpass123")
        addPoolMember(admin, key, poolOnlyId)
        insertMember("uwc-out-$key", "uwcpass123") // 池外,不入任何项目
        return listOf(
            admin,
            clientFor("uwc-lead-$key", "uwcpass123"),
            clientFor("uwc-pool-$key", "uwcpass123"),
            clientFor("uwc-out-$key", "uwcpass123"),
        )
    }

    @Nested
    inner class updateSettings {
        @Test
        fun `should allow admin and lead, reject pool member and outsider with 403, unknown project 404`() {
            val (admin, lead, poolOnly, outsider) = setupRoles("UWA")
            val body = mapOf("releaseEnabled" to true)

            admin.patch().uri("/api/projects/UWA/settings").body(body).exchange().expectStatus().isOk()
            lead.patch().uri("/api/projects/UWA/settings").body(body).exchange().expectStatus().isOk()
            poolOnly.patch().uri("/api/projects/UWA/settings").body(body).exchange().expectStatus().isForbidden()
            outsider.patch().uri("/api/projects/UWA/settings").body(body).exchange().expectStatus().isForbidden()
            // 404 先于 403:项目不存在一律 404
            outsider.patch().uri("/api/projects/NOPE/settings").body(body).exchange().expectStatus().isNotFound()
        }
    }

    @Nested
    inner class teamWrites {
        @Test
        fun `should allow admin on all write endpoints, reject non-admin with 403, list stays open`() {
            val (admin, lead, poolOnly, outsider) = setupRoles("UWB")
            val outsiderMemberId = memberIdOf(outsider)

            val teamId =
                json
                    .readTree(
                        admin
                            .post()
                            .uri("/api/teams")
                            .body(mapOf("name" to "UWB 团"))
                            .exchange()
                            .expectStatus()
                            .isCreated()
                            .expectBody(String::class.java)
                            .returnResult()
                            .responseBody!!,
                    )["teamId"]
                    .asText()

            // list 无门(登录即可;审计只收紧「写端点」)
            lead.get().uri("/api/teams").exchange().expectStatus().isOk()

            // 写端点:非 admin 一律 403
            lead.post().uri("/api/teams").body(mapOf("name" to "x")).exchange().expectStatus().isForbidden()
            poolOnly.patch().uri("/api/teams/$teamId").body(mapOf("name" to "y")).exchange().expectStatus().isForbidden()
            poolOnly.delete().uri("/api/teams/$teamId").exchange().expectStatus().isForbidden()
            outsider
                .post()
                .uri("/api/teams/$teamId/members")
                .body(mapOf("memberId" to outsiderMemberId))
                .exchange()
                .expectStatus()
                .isForbidden()
            outsider.delete().uri("/api/teams/$teamId/members/${UUID.randomUUID()}").exchange().expectStatus().isForbidden()

            // admin 正路径不受影响
            admin
                .post()
                .uri("/api/teams/$teamId/members")
                .body(mapOf("memberId" to outsiderMemberId))
                .exchange()
                .expectStatus()
                .isOk()
            admin
                .delete()
                .uri("/api/teams/$teamId/members/$outsiderMemberId")
                .exchange()
                .expectStatus()
                .isNoContent()
            admin
                .patch()
                .uri("/api/teams/$teamId")
                .body(mapOf("name" to "UWB 团2"))
                .exchange()
                .expectStatus()
                .isOk()
        }
    }

    @Nested
    inner class setLastProject {
        @Test
        fun `should allow self and admin-for-other, reject non-admin-for-other with 403`() {
            val (admin, lead, poolOnly, _) = setupRoles("UWC")
            val poolOnlyMemberId = memberIdOf(poolOnly)
            val leadMemberId = memberIdOf(lead)

            // 本人恒可
            poolOnly
                .put()
                .uri("/api/members/$poolOnlyMemberId/last-project")
                .body(mapOf("key" to "UWC"))
                .exchange()
                .expectStatus()
                .isOk()
            // admin 可设他人
            admin
                .put()
                .uri("/api/members/$leadMemberId/last-project")
                .body(mapOf("key" to "UWC"))
                .exchange()
                .expectStatus()
                .isOk()
            // 非 admin 设他人 403(先于成员存在性检查,不泄露存在性)
            lead
                .put()
                .uri("/api/members/$poolOnlyMemberId/last-project")
                .body(mapOf("key" to "UWC"))
                .exchange()
                .expectStatus()
                .isForbidden()
            lead
                .put()
                .uri("/api/members/${UUID.randomUUID()}/last-project")
                .body(mapOf("key" to "UWC"))
                .exchange()
                .expectStatus()
                .isForbidden()
        }
    }

    @Nested
    inner class recompute {
        @Test
        fun `should allow admin and lead, reject pool member and outsider with 403, unknown project 404`() {
            val (admin, lead, poolOnly, outsider) = setupRoles("UWD")

            admin.post().uri("/api/projects/UWD/recompute").exchange().expectStatus().isOk()
            lead.post().uri("/api/projects/UWD/recompute").exchange().expectStatus().isOk()
            poolOnly.post().uri("/api/projects/UWD/recompute").exchange().expectStatus().isForbidden()
            outsider.post().uri("/api/projects/UWD/recompute").exchange().expectStatus().isForbidden()
            outsider.post().uri("/api/projects/NOPE/recompute").exchange().expectStatus().isNotFound()
        }
    }
}
