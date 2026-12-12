package yangzhou.api.business.member

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID

/**
 * YPJ-444 集成(spec 0284 §3.2.3):成员能力读门。
 * GET /members/{id}/capabilities = 本人 ∨ admin ∨ 池交集 editor(与写门 requireSelfOrPoolEditor 对齐);
 * 池外/纯池成员读他人 403;不存在成员 404。第二名凭据成员经 jdbc 造行后走 /api/auth/login(ProjectAuthzApiTest 先例)。
 */
class MemberCapabilityReadGateApiTest : AbstractApiTest() {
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

    private fun virtualMember(authed: RestTestClient): String = authed
        .post()
        .uri("/api/members")
        .body(mapOf("displayName" to "虚拟小李"))
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }["memberId"].asText()

    @Nested
    inner class listCapabilities {
        @Test
        fun `should allow self admin and pool-intersection editor, reject outsider`() {
            val admin = bootstrapAndAuth()
            createSkillAttribute(admin, "Java")
            // 目标 = 虚拟成员(经 API 建);真账号本人分支在下方独立用例
            val target = virtualMember(admin)
            admin
                .put()
                .uri("/api/members/$target/capabilities")
                .body(mapOf("attribute" to "Java", "level" to 3))
                .exchange()
                .expectStatus()
                .isOk

            val outsiderId = insertMember("mcbear", "secret123")
            val outsider = clientFor("mcbear", "secret123")
            val poolOnlyId = insertMember("mcbee", "secret123")
            val poolOnly = clientFor("mcbee", "secret123")
            val editorId = insertMember("mccat", "secret123")
            val editor = clientFor("mccat", "secret123")

            // 造共享项目:poolOnly 纯池成员,editor lead(=editor),target/outsider 挂池
            createProject(admin, "MC44")
            addPoolMember(admin, "MC44", poolOnlyId)
            addPoolMember(admin, "MC44", editorId)
            addPoolMember(admin, "MC44", outsiderId)
            addPoolMember(admin, "MC44", target)
            admin.put().uri("/api/projects/MC44/members/$editorId/role").body(mapOf("role" to "lead")).exchange().expectStatus().isOk

            // admin 兜底 + editor 池交集 → 200
            admin.get().uri("/api/members/$target/capabilities").exchange().expectStatus().isOk
            editor.get().uri("/api/members/$target/capabilities").exchange().expectStatus().isOk

            // 纯池成员(非 editor)与池外账号读他人 → 403;池外读不存在成员 → 403(requireSelfOrPoolEditor 先于成员存在性检查,
            // 404 先于 403 是项目级约定;成员级门先行避免池外账号探测成员存在性)
            poolOnly.get().uri("/api/members/$target/capabilities").exchange().expectStatus().isForbidden
            outsider.get().uri("/api/members/$target/capabilities").exchange().expectStatus().isForbidden
            outsider.get().uri("/api/members/${UUID.randomUUID()}/capabilities").exchange().expectStatus().isForbidden
        }

        @Test
        fun `should allow self read for own member id`() {
            // 真账号经 API 建(建者自动挂一次性池),再用其凭据读本人能力
            val admin = bootstrapAndAuth()
            val projectId = createProject(admin, "MC45")["projectId"].asText()
            val selfId =
                admin
                    .post()
                    .uri("/api/members")
                    .body(mapOf("displayName" to "mcown", "username" to "mcown", "password" to "secret123", "projectIds" to listOf(projectId)))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!
                    .let { json.readTree(it) }["memberId"].asText()
            val self = clientFor("mcown", "secret123")
            self.get().uri("/api/members/$selfId/capabilities").exchange().expectStatus().isOk
        }
    }
}
