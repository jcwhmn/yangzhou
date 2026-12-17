package yangzhou.api.business.item

import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Nested
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import yangzhou.api.business.github.FakeGatewayConfig
import yangzhou.api.business.github.FakeGithubGateway
import yangzhou.api.business.github.GithubSyncService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-553(spec 0320):子票开工父票联动——任意后代进入 ACTIVE,祖先链上仍处 START 的票随之 In Progress(向上单向;完成手动)。 */
@Import(FakeGatewayConfig::class)
class ParentActivePropagationApiTest : AbstractApiTest() {
    @Autowired
    lateinit var fake: FakeGithubGateway

    @Autowired
    lateinit var syncService: GithubSyncService

    private lateinit var authed: RestTestClient

    @org.junit.jupiter.api.BeforeEach
    fun resetFake() {
        fake.branches = mutableMapOf()
        fake.prs = mutableMapOf()
        fake.failWith = null
    }

    /** CHE 项目 + 祖票 G(To Do)→ 父票 P(To Do)→ 子票 C(To Do)。返回 三票 itemId。 */
    private fun setupTree(): Triple<String, String, String> {
        authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        val grandparent = createItem(authed, "CHE", "grand")
        val parent = createItem(authed, "CHE", "parent", parentItemId = grandparent["itemId"].asText())
        val child = createItem(authed, "CHE", "child", parentItemId = parent["itemId"].asText())
        return Triple(grandparent["itemId"].asText(), parent["itemId"].asText(), child["itemId"].asText())
    }

    private fun statuses(): JsonNode = json.readTree(
        authed
            .get()
            .uri("/api/projects/CHE")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )["statuses"]

    private fun statusId(name: String): String = statuses().first { it["name"].asText() == name }["statusId"].asText()

    private fun move(itemId: String, to: String) {
        val r =
            authed
                .patch()
                .uri("/api/items/$itemId")
                .body(mapOf("statusItemId" to statusId(to)))
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        if (r.status.value() != 200) println("MOVE_FAIL $itemId -> $to: " + r.responseBody)
        assertEquals(200, r.status.value())
    }

    private fun statusOf(itemId: String): String = json.readTree(
        authed
            .get()
            .uri("/api/items/$itemId")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String::class.java)
            .returnResult()
            .responseBody!!,
    )["status"].asText()

    private fun parentHistory(title: String): List<Map<String, Any?>> = jdbc.queryForList(
        "select h.source, h.from_status_object_id, h.to_status_object_id from item_status_history h " +
            "where h.item_object_id = (select object_id from item where title = ?) order by h.id",
        title,
    )

    @Nested
    inner class update {
        @Test
        fun `should propagate to parent when child enters active`() {
            val (_, parent, child) = setupTree()
            move(child, "In Progress")
            assertEquals("In Progress", statusOf(parent))
            val rows = parentHistory("parent")
            assertEquals(2, rows.size, "create + 联动两行")
            assertEquals("auto_child", rows[1]["source"])
        }

        @Test
        fun `should propagate up two levels to grandparent`() {
            val (grand, parent, child) = setupTree()
            move(child, "In Progress")
            assertEquals("In Progress", statusOf(parent))
            assertEquals("In Progress", statusOf(grand))
        }

        @Test
        fun `should not touch final parent`() {
            val (_, parent, child) = setupTree()
            // 父票进 Done 须先处置子树(0247):子先 Done → 父 Done → 子重新挂回父票 → 子复开
            move(child, "Done")
            move(parent, "Done")
            authed
                .patch()
                .uri("/api/items/$child")
                .body(mapOf("parentItemId" to parent))
                .exchange()
                .expectStatus()
                .isOk()
            move(child, "In Progress")
            assertEquals("Done", statusOf(parent), "父票终态是人拍板的完成,机器不得翻案")
            assertEquals(0, parentHistory("parent").filter { it["source"] == "auto_child" }.size)
        }

        @Test
        fun `should not duplicate when parent already active`() {
            val (_, parent, child) = setupTree()
            move(parent, "In Progress")
            move(child, "In Progress")
            assertEquals("In Progress", statusOf(parent))
            assertEquals(2, parentHistory("parent").size, "create + 父票自己那次手动迁移,无联动行")
        }

        @Test
        fun `should not move parent back when child leaves active`() {
            val (_, parent, child) = setupTree()
            move(child, "In Progress")
            assertEquals("In Progress", statusOf(parent))
            move(child, "Done")
            assertEquals("In Progress", statusOf(parent), "只进不退(R3):子票完成/打回不联动父票")
        }
    }

    @Nested
    inner class githubApplyEvent {
        @Test
        fun `should propagate on webhook auto transition to active`() {
            val (_, parent, child) = setupTree()
            authed
                .put()
                .uri("/api/workspace/github-token")
                .body(mapOf("token" to "test-token"))
                .exchange()
                .expectStatus()
                .isOk()
            authed
                .post()
                .uri("/api/projects/CHE/repos")
                .body(mapOf("repo" to "octo/r"))
                .exchange()
                .expectStatus()
                .isCreated()
            val statuses = statuses()
            authed
                .put()
                .uri("/api/projects/CHE/workflow-rules")
                .body(mapOf("rules" to listOf(mapOf("eventType" to "branch_created", "statusId" to statuses.first { it["name"].asText() == "In Progress" }["statusId"].asText()))))
                .exchange()
                .expectStatus()
                .isOk()

            fake.branches["octo/r"] = listOf("CHE-3-feat-x") // child 是本测试第 3 张建票(CHE-3)
            syncService.syncAll()

            assertEquals("In Progress", statusOf(child))
            assertEquals("In Progress", statusOf(parent), "webhook 自动开工同样联动")
            assertTrue(parentHistory("parent").any { it["source"] == "auto_child" })
        }
    }
}
