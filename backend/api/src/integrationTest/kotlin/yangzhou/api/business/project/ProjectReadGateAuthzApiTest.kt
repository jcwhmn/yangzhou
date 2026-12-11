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
 * YPJ-442 集成(spec 0284 §3.2.1):项目级读门。
 * metrics×10 / feasibility / candidates / commits / repos / workflow-rules / deletion-preview:
 * 池成员 200、池外 403、不存在项目 404(NotFound 先于 403);shortfall 按可见性过滤。
 * 第二名凭据成员经 jdbc 造行后走 /api/auth/login(ProjectAuthzApiTest 先例)。
 */
class ProjectReadGateAuthzApiTest : AbstractApiTest() {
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
        val itemId: String,
        val groupId: String,
    )

    /** admin 建项目 + sprint 组 + item;member 入池;outsider 池外。 */
    private fun stage(): Stage {
        val admin = bootstrapAndAuth()
        createProject(admin, "RG42")
        val groupId =
            json
                .readTree(
                    admin
                        .post()
                        .uri("/api/projects/RG42/groups")
                        .body(mapOf("typeKey" to "sprint", "name" to "S1", "startDate" to "2026-12-01", "endDate" to "2026-12-31"))
                        .exchange()
                        .expectStatus()
                        .isCreated()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )["groupId"]
                .asText()
        val itemId = createItem(admin, "RG42", "读门票")["itemId"].asText()
        val memberId = insertMember("rgbee", "secret123")
        val outsiderId = insertMember("rgcat", "secret123")
        addPoolMember(admin, "RG42", memberId)
        return Stage(
            admin = admin,
            member = clientFor("rgbee", "secret123"),
            outsider = clientFor("rgcat", "secret123"),
            key = "RG42",
            itemId = itemId,
            groupId = groupId,
        )
    }

    private fun get(
        client: RestTestClient,
        uri: String,
    ) = client.get().uri(uri).exchange()

    @Nested
    inner class metrics {
        private val window = "from=2026-09-01T00:00:00Z&to=2026-12-31T00:00:00Z"
        private val plainUris =
            listOf(
                "/api/projects/RG42/metrics/workload",
                "/api/projects/RG42/metrics/aging",
                "/api/projects/RG42/metrics/velocity",
                "/api/projects/RG42/metrics/throughput?$window&bucket=week",
                "/api/projects/RG42/metrics/flow-times?$window",
                "/api/projects/RG42/metrics/cfd?$window",
                "/api/projects/RG42/metrics/reopen-rate?$window",
            )

        @Test
        fun `should allow pool member and reject outsider on all metrics endpoints`() {
            val s = stage()
            val all =
                plainUris +
                    listOf(
                        "/api/projects/RG42/metrics/burndown?groupId=${s.groupId}",
                        "/api/projects/RG42/metrics/burnup?groupId=${s.groupId}",
                        "/api/projects/RG42/metrics/scope-change?groupId=${s.groupId}",
                    )
            all.forEach { uri ->
                get(s.member, uri).expectStatus().isOk
                get(s.outsider, uri).expectStatus().isForbidden
            }
        }

        @Test
        fun `should return 404 before 403 when project missing`() {
            val s = stage()
            get(s.outsider, "/api/projects/NOPE42/metrics/workload").expectStatus().isNotFound
        }
    }

    @Nested
    inner class feasibility {
        @Test
        fun `should gate project and item reads and editor-only recompute`() {
            val s = stage()
            get(s.member, "/api/projects/RG42/feasibility").expectStatus().isOk
            get(s.outsider, "/api/projects/RG42/feasibility").expectStatus().isForbidden
            get(s.member, "/api/items/${s.itemId}/feasibility").expectStatus().isOk
            get(s.outsider, "/api/items/${s.itemId}/feasibility").expectStatus().isForbidden
            s.admin.post().uri("/api/projects/RG42/recompute").exchange().expectStatus().isOk
            s.outsider.post().uri("/api/projects/RG42/recompute").exchange().expectStatus().isForbidden
            get(s.outsider, "/api/projects/NOPE42/feasibility").expectStatus().isNotFound
            get(s.member, "/api/items/${UUID.randomUUID()}/feasibility").expectStatus().isNotFound
        }
    }

    @Nested
    inner class shortfall {
        @Test
        fun `should filter projects by visibility`() {
            val s = stage()
            createSkillAttribute(s.admin, "RGJava")
            setCapability(s.admin, "RGJava", 1)
            createItem(s.admin, "RG42", "差距票", listOf(mapOf("attribute" to "RGJava", "minLevel" to 2)))
            val adminBody =
                get(s.admin, "/api/shortfall")
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!
            val outsiderBody =
                get(s.outsider, "/api/shortfall")
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!
            assertTrue(adminBody.contains("RG42"))
            assertFalse(outsiderBody.contains("RG42"))
        }
    }

    @Nested
    inner class candidates {
        @Test
        fun `should allow pool member and reject outsider`() {
            val s = stage()
            get(s.member, "/api/items/${s.itemId}/candidates").expectStatus().isOk
            get(s.outsider, "/api/items/${s.itemId}/candidates").expectStatus().isForbidden
            get(s.member, "/api/items/${UUID.randomUUID()}/candidates").expectStatus().isNotFound
        }
    }

    @Nested
    inner class commits {
        @Test
        fun `should gate before repository validation`() {
            val s = stage()
            // 池成员已过门;项目未挂仓库 → 400 业务校验,证明门在业务之前
            get(s.member, "/api/items/${s.itemId}/commits").expectStatus().isBadRequest
            get(s.outsider, "/api/items/${s.itemId}/commits").expectStatus().isForbidden
            get(s.member, "/api/items/${UUID.randomUUID()}/commits").expectStatus().isNotFound
        }
    }

    @Nested
    inner class githubConfig {
        @Test
        fun `should gate repos and workflow rules reads`() {
            val s = stage()
            get(s.member, "/api/projects/RG42/repos").expectStatus().isOk
            get(s.outsider, "/api/projects/RG42/repos").expectStatus().isForbidden
            get(s.member, "/api/projects/RG42/workflow-rules").expectStatus().isOk
            get(s.outsider, "/api/projects/RG42/workflow-rules").expectStatus().isForbidden
            get(s.outsider, "/api/projects/NOPE42/repos").expectStatus().isNotFound
            get(s.outsider, "/api/projects/NOPE42/workflow-rules").expectStatus().isNotFound
        }
    }

    @Nested
    inner class deletionPreview {
        @Test
        fun `should allow pool member and reject outsider`() {
            val s = stage()
            get(s.member, "/api/projects/RG42/deletion-preview").expectStatus().isOk
            get(s.outsider, "/api/projects/RG42/deletion-preview").expectStatus().isForbidden
            get(s.outsider, "/api/projects/NOPE42/deletion-preview").expectStatus().isNotFound
        }
    }
}
