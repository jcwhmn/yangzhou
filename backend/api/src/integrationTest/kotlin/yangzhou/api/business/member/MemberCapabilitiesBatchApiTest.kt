package yangzhou.api.business.member

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.assertEquals

/**
 * YPJ-583 集成(spec 0349):`GET /api/members/capabilities` 成员能力批量目录。
 * 成员管理页首屏由「每成员一条」(N+1)改一条;跨成员数据面 → admin only(非 admin 403)。
 */
class MemberCapabilitiesBatchApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    private fun insertMember(username: String): String {
        val objectId = UUID.randomUUID()
        val workspaceId = jdbc.queryForObject("select object_id from workspace limit 1", java.util.UUID::class.java)!!
        jdbc.update(
            "insert into member (object_id, workspace_object_id, username, password_hash, display_name, created_at, updated_at) " +
                "values (?, ?, ?, ?, ?, now(), now())",
            objectId,
            workspaceId,
            username,
            encoder.encode("secret123"),
            username,
        )
        return objectId.toString()
    }

    private fun clientFor(username: String): RestTestClient = rest.mutate().defaultHeaders { it.setBearerAuth(login(username, "secret123")["token"].asText()) }.build()

    private fun virtualMember(
        authed: RestTestClient,
        name: String,
    ): String = authed
        .post()
        .uri("/api/members")
        .body(mapOf("displayName" to name))
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }["memberId"].asText()

    @Nested
    inner class listAllCapabilities {
        @Test
        fun `should return all members capabilities in one call`() {
            val admin = bootstrapAndAuth()
            createSkillAttribute(admin, "Java")
            createSkillAttribute(admin, "Kotlin")
            setCapability(admin, "Java", 4)
            val a = virtualMember(admin, "虚拟甲")
            val b = virtualMember(admin, "虚拟乙")
            admin.put().uri("/api/members/$a/capabilities").body(mapOf("attribute" to "Java", "level" to 3)).exchange().expectStatus().isOk
            admin.put().uri("/api/members/$b/capabilities").body(mapOf("attribute" to "Kotlin", "level" to 1)).exchange().expectStatus().isOk

            val rows =
                admin
                    .get()
                    .uri("/api/members/capabilities")
                    .exchange()
                    .expectStatus()
                    .isOk
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!
                    .let { json.readTree(it) }

            // 铺平三元组:顺序不承诺 → 按集合比
            assertEquals(
                setOf("Java=4", "Java=3", "Kotlin=1"),
                rows.map { "${it["attribute"].asText()}=${it["level"].asInt()}" }.toSet(),
            )
            assertEquals(3, rows.size(), "同成员同属性至多一条,不应出现重复行")
            // memberId 都在成员目录里(不泄露 workspace 外成员)
            val memberIds =
                admin.get().uri("/api/members").exchange().expectStatus().isOk
                    .expectBody(String::class.java).returnResult().responseBody!!
                    .let { json.readTree(it) }
                    .map { it["memberId"].asText() }.toSet()
            assertEquals(emptySet(), rows.map { it["memberId"].asText() }.toSet() - memberIds)
        }

        @Test
        fun `should reject non-admin`() {
            bootstrapAndAuth()
            val username = "mcp583"
            insertMember(username)
            clientFor(username).get().uri("/api/members/capabilities").exchange().expectStatus().isForbidden
        }

        @Test
        fun `should return empty array when no capabilities exist`() {
            val admin = bootstrapAndAuth()
            createSkillAttribute(admin, "Java")
            jdbc.update("delete from capability")
            val rows =
                admin
                    .get()
                    .uri("/api/members/capabilities")
                    .exchange()
                    .expectStatus()
                    .isOk
                    .expectBody(String::class.java).returnResult().responseBody!!
                    .let { json.readTree(it) }
            assertEquals(0, rows.size())
        }
    }
}
