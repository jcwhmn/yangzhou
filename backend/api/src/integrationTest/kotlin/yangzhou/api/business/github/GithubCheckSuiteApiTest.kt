package yangzhou.api.business.github

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import yangzhou.persistence.repository.NotificationRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-484(spec 0294):CI check 失败 → 票面 comment + 指派回原开发 + 站内通知;**状态不动**。
 * 行为用例直接调 service(webhook 的 executor 是异步的,断言不可确定);webhook 层只测「白名单 + 载荷判定」。
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["yangzhou.github.webhook-secret=test-webhook-secret"],
)
@Import(FakeGatewayConfig::class)
class GithubCheckSuiteApiTest : AbstractApiTest() {
    @Autowired
    lateinit var fake: FakeGithubGateway

    @Autowired
    lateinit var syncService: GithubSyncService

    @Autowired
    lateinit var projects: ProjectRepository

    @Autowired
    lateinit var notifications: NotificationRepository

    @Autowired
    lateinit var mapper: tools.jackson.databind.ObjectMapper

    private lateinit var authed: RestTestClient

    private fun sign(body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("test-webhook-secret".toByteArray(), "HmacSHA256"))
        return "sha256=" + mac.doFinal(body.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** PAT + 项目 + 挂载 octo/r + 四槽映射(branch→In Progress / pr_open→In Review / merged→Done / closed→In Progress)。 */
    private fun setupProject(key: String = "CHE") {
        authed = bootstrapAndAuth()
        authed.put().uri("/api/workspace/github-token").body(mapOf("token" to "test-token")).exchange()
            .expectStatus().isOk()
        createProject(authed, key)
        authed.post().uri("/api/projects/$key/repos").body(mapOf("repo" to "octo/r")).exchange()
            .expectStatus().isCreated()
        val s = project(key)["statuses"]
        authed
            .put()
            .uri("/api/projects/$key/workflow-rules")
            .body(
                mapOf(
                    "rules" to
                        listOf(
                            mapOf("eventType" to "branch_created", "statusId" to s[1]["statusId"].asText()),
                            mapOf("eventType" to "pr_opened", "statusId" to s[2]["statusId"].asText()),
                            mapOf("eventType" to "pr_merged", "statusId" to s[4]["statusId"].asText()),
                            mapOf("eventType" to "pr_closed_unmerged", "statusId" to s[1]["statusId"].asText()),
                        ),
                ),
            ).exchange()
            .expectStatus()
            .isOk()
    }

    private fun member(displayName: String): String {
        val id =
            json.readTree(
                authed.post().uri("/api/members").body(mapOf("displayName" to displayName)).exchange()
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )["memberId"].asText()
        addPoolMember(authed, "CHE", id)
        return id
    }

    private fun assign(
        itemId: String,
        memberId: String,
    ) {
        authed.put().uri("/api/items/$itemId/assignee").body(mapOf("assigneeItemId" to memberId)).exchange()
            .expectStatus().isOk()
    }

    private fun body(uri: String): JsonNode = json.readTree(
        authed.get().uri(uri).exchange().expectStatus().isOk()
            .expectBody(String::class.java).returnResult().responseBody!!,
    )

    private fun project(key: String) = body("/api/projects/$key")
    private fun item(itemId: String) = body("/api/items/$itemId")
    private fun activities(itemId: String) = body("/api/items/$itemId/activity")
    private fun comments(itemId: String) = body("/api/items/$itemId/comments")
    private fun ciFails(itemId: String) = activities(itemId).filter { it["kind"].asText() == "ci_failed" }

    /** 票走真实路径:dev 名下 → 指派给 QA → PR opened 进 In Review。 */
    private fun readyForCi(): Triple<String, String, String> {
        setupProject()
        val itemId = createItem(authed, "CHE", "x")["itemId"].asText()
        val dev = member("dev 甲")
        val qa = member("QA 乙")
        assign(itemId, dev)
        assign(itemId, qa)
        fake.prs["octo/r"] = listOf(RepoPr(1, "CHE-1-x", "open", "https://github.com/octo/r/pull/1"))
        syncService.syncAll()
        assertEquals("In Review", item(itemId)["status"].asText())
        return Triple(itemId, dev, qa)
    }

    private fun suite(
        conclusion: String = "failure",
        branch: String? = "CHE-1-x",
    ) = GithubCheckSuitePayload.Parsed(
        action = "completed",
        conclusion = conclusion,
        headBranch = branch,
        headSha = "abc1234",
        suiteId = 99,
        repoUrl = "https://github.com/octo/r",
    )

    private fun handle(
        suite: GithubCheckSuitePayload.Parsed,
        projectKey: String = "CHE",
        repo: String = "octo/r",
    ) = syncService.handleCheckSuiteFailure(
        projects.findAll().first { it.key == projectKey },
        repo,
        suite,
        "test-token",
    )

    @Test
    fun `失败 suite → comment 带失败项与链接、指派回 dev、留痕、通知、状态不动`() {
        val (itemId, devId, qaId) = readyForCi()
        fake.checkRuns = listOf(RepoCheckRun("unit backend", "https://github.com/octo/r/actions/runs/1"))
        val before = notifications.findAll().map { it.objectId }.toSet() // 指派历史也会留通知行,只看本次新增

        handle(suite())

        val c = comments(itemId)
        assertEquals(1, c.size())
        assertTrue(c[0]["body"].asText().contains("unit backend"))
        assertTrue(c[0]["body"].asText().contains("abc1234/checks"))
        assertEquals("dev 甲", item(itemId)["assignee"].asText())
        assertEquals("In Review", item(itemId)["status"].asText())
        assertEquals(2, ciFails(itemId).size) // 指派留痕 + 失败留痕
        // 站内通知:本次新增里有一条 assigned 投给 dev,且没有投给 QA
        val fresh = notifications.findAll().filter { it.objectId !in before }
        assertTrue(fresh.any { it.kind == "assigned" && it.recipientMemberObjectId == UUID.fromString(devId) })
        assertFalse(fresh.any { it.recipientMemberObjectId == UUID.fromString(qaId) && it.kind == "assigned" })
    }

    @Test
    fun `非 failure 结论不进处理`() {
        val (itemId, _) = readyForCi()
        handle(suite(conclusion = "success"))
        assertEquals(0, comments(itemId).size())
        assertEquals(0, ciFails(itemId).size)
        assertEquals("QA 乙", item(itemId)["assignee"].asText())
    }

    @Test
    fun `票不在 In Review → 零动作`() {
        setupProject("CHE2")
        val itemId = createItem(authed, "CHE2", "y")["itemId"].asText()

        handle(suite(branch = "CHE2-1"), projectKey = "CHE2")

        assertEquals(0, comments(itemId).size())
        assertEquals(0, ciFails(itemId).size)
        assertEquals("To Do", item(itemId)["status"].asText())
    }

    @Test
    fun `分支无票号 → 零动作`() {
        val (itemId, _) = readyForCi()
        handle(suite(branch = "feature/x"))
        assertEquals(0, comments(itemId).size())
        assertEquals(0, ciFails(itemId).size)
    }

    @Test
    fun `无当前负责人 → 不改指派、有留痕、不写 comment(无可用作者)`() {
        setupProject()
        val itemId = createItem(authed, "CHE", "x")["itemId"].asText()
        fake.prs["octo/r"] = listOf(RepoPr(1, "CHE-1-x", "open", "https://github.com/octo/r/pull/1"))
        syncService.syncAll()
        assertEquals("In Review", item(itemId)["status"].asText())

        handle(suite())

        assertEquals(null, item(itemId)["assignee"].asText(null))
        assertEquals(0, comments(itemId).size())
        assertEquals(1, ciFails(itemId).size)
    }

    @Test
    fun `取 check 名抛错 → 降级文案,指派仍完成`() {
        val (itemId, _) = readyForCi()
        fake.checkRunsError = VcsApiException(403, "no permission")

        handle(suite())

        val c = comments(itemId)
        assertEquals(1, c.size())
        assertTrue(c[0]["body"].asText().contains("未取到明细"))
        assertEquals("dev 甲", item(itemId)["assignee"].asText())
        fake.checkRunsError = null
    }

    @Test
    fun `webhook 层 -check_suite 已进白名单,非 failure 立即 200 ignored`() {
        authed = bootstrapAndAuth()
        val raw = """{"action":"completed","check_suite":{"conclusion":"success"},"repository":{"full_name":"octo/r"}}"""
        authed
            .post()
            .uri("/api/github/webhook")
            .header("X-GitHub-Event", "check_suite")
            .header("X-Hub-Signature-256", sign(raw))
            .body(raw)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody()
            .json("""{"status":"ignored"}""")
    }

    @Test
    fun `载荷解析 -completed 且 failure 才可处理`() {
        val ok =
            GithubCheckSuitePayload.parse(
                """{"action":"completed","check_suite":{"conclusion":"failure","head_branch":"CHE-1-x","head_sha":"abc","id":"7"},"repository":{"html_url":"https://github.com/octo/r"}}""",
                mapper,
            )
        assertTrue(ok!!.isFailureCompleted)
        assertEquals("CHE-1-x", ok.headBranch)
        assertEquals(7L, ok.suiteId)
        assertEquals("https://github.com/octo/r", ok.repoUrl)

        assertFalse(GithubCheckSuitePayload.parse("""{"action":"requested","check_suite":{"conclusion":null}}""", mapper)!!.isFailureCompleted)
        assertFalse(GithubCheckSuitePayload.parse("""{"action":"completed","check_suite":{"conclusion":"success"}}""", mapper)!!.isFailureCompleted)
        assertEquals(null, GithubCheckSuitePayload.parse("not json", mapper))
    }
}
