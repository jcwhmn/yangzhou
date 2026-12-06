package yangzhou.api.business.github

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.repository.WorkActivityEventRepository
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FakeActivityGateway : VcsGateway {
    var branches: MutableMap<String, List<String>> = mutableMapOf()
    var prs: MutableMap<String, List<RepoPr>> = mutableMapOf()
    var commits: MutableMap<String, List<RepoCommit>> = mutableMapOf()

    override fun listBranches(
        repo: String,
        token: String,
    ): List<String> = branches[repo].orEmpty()

    override fun listPullRequests(
        repo: String,
        token: String,
    ): List<RepoPr> = prs[repo].orEmpty()

    override fun createBranch(
        repo: String,
        branch: String,
        fromBranch: String,
        token: String,
    ) {}

    override fun listCommits(
        repo: String,
        sha: String,
        since: Instant?,
        token: String,
    ): List<RepoCommit> = commits["$repo@$sha"].orEmpty()

    override fun listPullRequestCommits(
        repo: String,
        number: Int,
        token: String,
    ): List<RepoCommit> = emptyList()
}

@TestConfiguration(proxyBeanMethods = false)
class FakeActivityGatewayConfig {
    @Bean
    @Primary
    fun fakeActivityGateway(): FakeActivityGateway = FakeActivityGateway()
}

/**
 * YPJ-270(spec 0253):活动事件出口黑盒——PR 生命周期、push commits、
 * 读时/FINAL 采集、幂等与级联。
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["yangzhou.github.webhook-secret=test-webhook-secret", "yangzhou.github.poll-enabled=false"],
)
@Import(FakeActivityGatewayConfig::class)
class WorkActivityEventApiTest : AbstractApiTest() {
    @Autowired
    lateinit var fake: FakeActivityGateway

    @Autowired
    lateinit var syncService: GithubSyncService

    @Autowired
    lateinit var events: WorkActivityEventRepository

    private lateinit var authed: RestTestClient

    private fun setup(): String {
        fake.branches = mutableMapOf()
        fake.prs = mutableMapOf()
        fake.commits = mutableMapOf()
        authed = bootstrapAndAuth()
        authed
            .put()
            .uri("/api/workspace/github-token")
            .body(mapOf("token" to "test-token"))
            .exchange()
            .expectStatus()
            .isOk()
        createProject(authed, "CHE")
        authed
            .post()
            .uri("/api/projects/CHE/repos")
            .body(mapOf("repo" to "octo/r"))
            .exchange()
            .expectStatus()
            .isCreated()
        return createItem(authed, "CHE", "x")["itemId"].asText() // CHE-1
    }

    private fun seedBranchRef(
        itemId: String,
        ref: String = "CHE-1-x",
    ) {
        jdbc.update(
            "insert into item_git_ref (object_id, item_object_id, kind, repo, ref, created_at) " +
                "values (md5(random()::text || clock_timestamp()::text)::uuid, ?::uuid, 'branch', 'octo/r', ?, '2026-01-01T00:00:00Z')",
            itemId,
            ref,
        )
    }

    private fun moveItem(
        itemId: String,
        statusName: String,
    ) {
        val project =
            json.readTree(
                authed
                    .get()
                    .uri("/api/projects/CHE")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val sid = project["statuses"].first { it["name"].asText() == statusName }["statusId"].asText()
        authed
            .patch()
            .uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to sid))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun assignMe(itemId: String) {
        val meId =
            json
                .readTree(
                    authed
                        .get()
                        .uri("/api/members")
                        .exchange()
                        .expectStatus()
                        .isOk()
                        .expectBody(String::class.java)
                        .returnResult()
                        .responseBody!!,
                ).first { !it["virtual"].asBoolean() }["memberId"]
                .asText()
        authed
            .put()
            .uri("/api/items/$itemId/assignee")
            .body(mapOf("assigneeItemId" to meId))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun eventsOf(itemId: String): List<WorkActivityEvent> = events.findByItemObjectIdOrderByOccurredAt(java.util.UUID.fromString(itemId))

    private fun sign(body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("test-webhook-secret".toByteArray(), "HmacSHA256"))
        return "sha256=" + mac.doFinal(body.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun awaitCommitEvent(
        itemId: String,
        timeoutMs: Long = 5000,
    ): WorkActivityEvent {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            eventsOf(itemId).firstOrNull { it.kind == "commit" }?.let { return it }
            Thread.sleep(100)
        }
        error("等待 commit 事件超时")
    }

    @Test
    fun `PR 生命周期事件——kind source actor——重复轮询零新增`() {
        val itemId = setup()
        fake.prs["octo/r"] = listOf(RepoPr(7, "CHE-1-x", "open", "https://example/pull/7", "alice", "标题"))

        syncService.syncAll()
        val opened = eventsOf(itemId).single()
        assertEquals("pr_opened", opened.kind)
        assertEquals("sync", opened.source)
        assertEquals("alice", opened.actorLogin)
        assertEquals("pr:octo/r:#7:open:$itemId", opened.dedupeKey)

        syncService.syncAll()
        assertEquals(1, eventsOf(itemId).size)

        fake.prs["octo/r"] = listOf(RepoPr(7, "CHE-1-x", "merged", "https://example/pull/7", "alice", "标题"))
        syncService.syncAll()
        fake.prs["octo/r"] = listOf(RepoPr(7, "CHE-1-x", "closed", "https://example/pull/7", "alice", "标题"))
        syncService.syncAll()

        assertEquals(listOf("pr_opened", "pr_merged", "pr_closed"), eventsOf(itemId).map { it.kind })
    }

    @Test
    fun `push webhook 记 commit 事件——时间取载荷——重放幂等`() {
        val itemId = setup()
        fake.branches["octo/r"] = listOf("CHE-1-x")
        syncService.syncAll() // 先建 item_git_ref

        val body =
            """
            {"ref":"refs/heads/CHE-1-x","repository":{"full_name":"octo/r"},"commits":[
              {"id":"abc123","message":"YPJ-270: event","timestamp":"2026-12-07T10:00:00Z",
               "url":"https://github.com/octo/r/commit/abc123","author":{"username":"alice","name":"Alice"}}
            ]}
            """.trimIndent()
        rest
            .post()
            .uri("/api/github/webhook")
            .header("X-GitHub-Event", "push")
            .header("X-Hub-Signature-256", sign(body))
            .body(body)
            .exchange()
            .expectStatus()
            .isAccepted()

        val row = awaitCommitEvent(itemId)
        assertEquals("webhook", row.source)
        assertEquals(Instant.parse("2026-12-07T10:00:00Z"), row.occurredAt)
        assertEquals("alice", row.actorLogin)
        assertEquals("commit:octo/r:abc123:$itemId", row.dedupeKey)

        // 重复观测(webhook 重投 / 读时再拉)不新增
        syncService.recordPushedCommits(
            "octo/r",
            "CHE-1-x",
            listOf(RepoCommit("abc123", "YPJ-270: event", "alice", "2026-12-07T10:00:00Z", null)),
        )
        assertEquals(1, eventsOf(itemId).count { it.kind == "commit" })
    }

    @Test
    fun `读 commits 记 source=read 事件——重复读幂等——与 webhook 同 sha 去重`() {
        val itemId = setup()
        seedBranchRef(itemId)
        fake.commits["octo/r@CHE-1-x"] =
            listOf(
                RepoCommit("c1", "m1", "alice", "2026-12-07T09:00:00Z", null),
                RepoCommit("c2", "m2", "bob", "2026-12-07T11:00:00Z", null),
            )

        authed
            .get()
            .uri("/api/items/$itemId/commits")
            .exchange()
            .expectStatus()
            .isOk()

        val rows = eventsOf(itemId)
        assertEquals(2, rows.size)
        assertEquals(setOf("read"), rows.map { it.source }.toSet())
        assertEquals(Instant.parse("2026-12-07T09:00:00Z"), rows.first().occurredAt)

        authed
            .get()
            .uri("/api/items/$itemId/commits")
            .exchange()
            .expectStatus()
            .isOk()
        assertEquals(2, eventsOf(itemId).size)

        syncService.recordPushedCommits(
            "octo/r",
            "CHE-1-x",
            listOf(RepoCommit("c1", "m1", "alice", "2026-12-07T09:00:00Z", null)),
        )
        assertEquals(2, eventsOf(itemId).size)
    }

    @Test
    fun `FINAL 快照记 source=finalize 事件`() {
        val itemId = setup()
        seedBranchRef(itemId)
        fake.commits["octo/r@CHE-1-x"] =
            listOf(RepoCommit("c1", "m1", "alice", "2026-12-07T09:00:00Z", null))

        moveItem(itemId, "Done")

        val row = eventsOf(itemId).single()
        assertEquals("commit", row.kind)
        assertEquals("finalize", row.source)
    }

    @Test
    fun `状态迁移不复制进事件表——仍只落 item_status_history`() {
        val itemId = setup()
        assignMe(itemId)

        moveItem(itemId, "In Progress")

        assertTrue(eventsOf(itemId).isEmpty())
        val historyCount =
            jdbc.queryForObject(
                "select count(*) from item_status_history where item_object_id = ?::uuid",
                Long::class.java,
                itemId,
            )
        assertEquals(2L, historyCount) // created + manual
    }

    @Test
    fun `删 item 级联清事件`() {
        val itemId = setup()
        seedBranchRef(itemId)
        syncService.recordPushedCommits(
            "octo/r",
            "CHE-1-x",
            listOf(RepoCommit("c1", "m1", "alice", "2026-12-07T09:00:00Z", null)),
        )
        assertEquals(1, eventsOf(itemId).size)

        authed
            .delete()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isNoContent()
        authed
            .delete()
            .uri("/api/recycle-bin/$itemId")
            .exchange()
            .expectStatus()
            .isNoContent()

        assertTrue(eventsOf(itemId).isEmpty())
    }
}
