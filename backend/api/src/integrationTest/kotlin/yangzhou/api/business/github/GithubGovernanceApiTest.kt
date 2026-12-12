package yangzhou.api.business.github

import org.junit.jupiter.api.Nested
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-445(spec 0284 §3.2.4):GitHub 治理面门。workspace PAT 三端点只允许 admin(H14);
 * 建分支/补挂 git-refs 需项目成员(H13);项目不存在一律 404 不泄露存在性(§3.2.6)。
 * 第二名凭据成员经 jdbc 造行后走 /api/auth/login(ProjectAuthzApiTest 先例)。
 */
@Import(FakeGatewayConfig::class)
class GithubGovernanceApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var encoder: PasswordEncoder

    @Autowired
    private lateinit var fake: FakeGithubGateway

    @org.junit.jupiter.api.BeforeEach
    fun resetFake() {
        fake.branches = mutableMapOf()
        fake.prs = mutableMapOf()
        fake.failWith = null
        fake.createError = null
        fake.created.clear()
    }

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

    /** admin 视角:建项目 + 挂仓 + 设 PAT,返回 repoId。 */
    private fun setupProject(
        authed: RestTestClient,
        key: String,
    ): String {
        authed
            .put()
            .uri("/api/workspace/github-token")
            .body(mapOf("token" to "test-token"))
            .exchange()
            .expectStatus()
            .isOk()
        createProject(authed, key)
        return json
            .readTree(
                authed
                    .post()
                    .uri("/api/projects/$key/repos")
                    .body(mapOf("repo" to "octo/r"))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )["repoId"]
            .asText()
    }

    private fun createBranch(
        authed: RestTestClient,
        itemId: String,
        repoId: String,
        name: String = "feat-branch",
    ) = authed
        .post()
        .uri("/api/items/$itemId/branches")
        .body(mapOf("repoId" to repoId, "baseBranch" to "main", "name" to name))
        .exchange()

    @Nested
    inner class tokenStatus {
        @Test
        fun `should allow admin, reject lead pool member and anonymous`() {
            val admin = bootstrapAndAuth()
            val projectKey = "GVA"
            setupProject(admin, projectKey)

            // lead(池内 + lead 行)
            val leadId = insertMember("gvalead", "gvapass123")
            addPoolMember(admin, projectKey, leadId)
            admin
                .put()
                .uri("/api/projects/$projectKey/members/$leadId/role")
                .body(mapOf("role" to "lead"))
                .exchange()
                .expectStatus()
                .isOk()
            val lead = clientFor("gvalead", "gvapass123")

            // 纯池成员(池行,无角色行)
            val poolOnlyId = insertMember("gvaboo", "gvapass123")
            addPoolMember(admin, projectKey, poolOnlyId)
            val poolOnly = clientFor("gvaboo", "gvapass123")

            admin.get().uri("/api/workspace/github-token").exchange().expectStatus().isOk()
            lead.get().uri("/api/workspace/github-token").exchange().expectStatus().isForbidden()
            poolOnly.get().uri("/api/workspace/github-token").exchange().expectStatus().isForbidden()
            rest.get().uri("/api/workspace/github-token").exchange().expectStatus().isUnauthorized()
        }
    }

    @Nested
    inner class setToken {
        @Test
        fun `should allow admin, reject non-admin without overwriting`() {
            val admin = bootstrapAndAuth()
            setupProject(admin, "GVB")
            val outsiderId = insertMember("gvout", "gvapass123")
            val outsider = clientFor("gvout", "gvapass123")

            admin
                .put()
                .uri("/api/workspace/github-token")
                .body(mapOf("token" to "admin-token"))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
                .let { assertTrue(json.readTree(it)["configured"].asBoolean()) }

            outsider
                .put()
                .uri("/api/workspace/github-token")
                .body(mapOf("token" to "pwn-token"))
                .exchange()
                .expectStatus()
                .isForbidden()

            // 覆盖被拒:PAT 仍为 admin 的(尾 4 位 hint 不变)
            val status =
                json.readTree(
                    admin
                        .get()
                        .uri("/api/workspace/github-token")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            assertEquals(true, status["configured"].asBoolean())
            assertEquals("…oken", status["tokenHint"].asText())
        }
    }

    @Nested
    inner class clearToken {
        @Test
        fun `should allow admin and reject non-admin`() {
            val admin = bootstrapAndAuth()
            setupProject(admin, "GVC")
            val poolOnlyId = insertMember("gvcat", "gvapass123")
            addPoolMember(admin, "GVC", poolOnlyId)
            val poolOnly = clientFor("gvcat", "gvapass123")

            poolOnly.delete().uri("/api/workspace/github-token").exchange().expectStatus().isForbidden()
            admin.delete().uri("/api/workspace/github-token").exchange().expectStatus().isNoContent()
            val status =
                json.readTree(
                    admin
                        .get()
                        .uri("/api/workspace/github-token")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                )
            assertFalse(status["configured"].asBoolean())
        }
    }

    @Nested
    inner class createBranch {
        @Test
        fun `should allow admin, project lead and pool member`() {
            val admin = bootstrapAndAuth()
            val repoId = setupProject(admin, "GVD")
            val leadId = insertMember("gvglead", "gvapass123")
            addPoolMember(admin, "GVD", leadId)
            admin
                .put()
                .uri("/api/projects/GVD/members/$leadId/role")
                .body(mapOf("role" to "lead"))
                .exchange()
                .expectStatus()
                .isOk()
            val lead = clientFor("gvglead", "gvapass123")
            val poolOnlyId = insertMember("gvgboo", "gvapass123")
            addPoolMember(admin, "GVD", poolOnlyId)
            val poolOnly = clientFor("gvgboo", "gvapass123")

            val adminItemId = createItem(admin, "GVD", "shared")[
                "itemId",
            ].asText()

            createBranch(admin, adminItemId, repoId, "feat-admin").expectStatus().isCreated()
            createBranch(lead, adminItemId, repoId, "feat-lead").expectStatus().isCreated()
            createBranch(poolOnly, adminItemId, repoId, "feat-pool").expectStatus().isCreated()
        }

        @Test
        fun `should reject non-member with 403 and unknown item with 404`() {
            val admin = bootstrapAndAuth()
            val repoId = setupProject(admin, "GVE")
            val outsiderId = insertMember("gveout", "gvapass123")
            val outsider = clientFor("gveout", "gvapass123")
            val itemId = createItem(admin, "GVE", "x")["itemId"].asText()

            createBranch(outsider, itemId, repoId).expectStatus().isForbidden()
            // 404 先于 403:非成员访问不存在 item → 404,不泄露存在性差异
            createBranch(outsider, UUID.randomUUID().toString(), repoId).expectStatus().isNotFound()
        }
    }

    @Nested
    inner class attachGitRef {
        @Test
        fun `should allow project member, reject outsider with 403 and unknown item with 404`() {
            val admin = bootstrapAndAuth()
            val repoId = setupProject(admin, "GVF")
            val itemId = createItem(admin, "GVF", "x")[
                "itemId",
            ].asText()
            createBranch(admin, itemId, repoId, "feat-gvf").expectStatus().isCreated()
            // 补挂 = 另一票挂同分支(同票重复挂是 409,YPJ-39 语义),建第二票
            val itemId2 = createItem(admin, "GVF", "second")[
                "itemId",
            ].asText()

            val poolOnlyId = insertMember("gvfboo", "gvapass123")
            addPoolMember(admin, "GVF", poolOnlyId)
            val poolOnly = clientFor("gvfboo", "gvapass123")
            val outsiderId = insertMember("gvfout", "gvapass123")
            val outsider = clientFor("gvfout", "gvapass123")

            // 纯池成员补挂已入册分支到第二票 → 200
            poolOnly
                .post()
                .uri("/api/items/$itemId2/git-refs")
                .body(mapOf("repo" to "octo/r", "ref" to "feat-gvf"))
                .exchange()
                .expectStatus()
                .isOk()

            // 池外账号 → 403;不存在 item → 404
            outsider
                .post()
                .uri("/api/items/$itemId/git-refs")
                .body(mapOf("repo" to "octo/r", "ref" to "feat-gvf"))
                .exchange()
                .expectStatus()
                .isForbidden()
            outsider
                .post()
                .uri("/api/items/${UUID.randomUUID()}/git-refs")
                .body(mapOf("repo" to "octo/r", "ref" to "feat-gvf"))
                .exchange()
                .expectStatus()
                .isNotFound()
        }
    }
}
