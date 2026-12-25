package yangzhou.api.business.time

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * spec 0254 v2(YPJ-271):分支区间落账黑盒——分支→auto 行、幂等重算、Done 即时收口、补时只进总数。
 * 布置 git ref 直插(与 WorkActivityEventApiTest 同式);断言行数与库内起止。
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["yangzhou.github.poll-enabled=false", "yangzhou.worktime.reconcile-enabled=false"],
)
class WorkTimeEngineApiTest : AbstractApiTest() {
    @Autowired
    lateinit var workTime: WorkTimeEngine

    private lateinit var authed: RestTestClient

    private fun setup(): String {
        authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        // wall = 不跳周末:区间断言不随 UTC 星期漂移(spec 0254 v2-3 的裁剪另在纯函数单测覆盖)
        authed
            .patch()
            .uri("/api/projects/CHE/settings")
            .body(mapOf("workMode" to "wall"))
            .exchange()
            .expectStatus()
            .isOk()
        val itemId = createItem(authed, "CHE", "x")["itemId"].asText()
        assignMe(itemId)
        return itemId
    }

    @Test
    fun `分支 ref 存在时落 source=auto 行,重算幂等`() {
        val itemId = setup()
        seedBranchRef(itemId)

        workTime.reconcileItem(java.util.UUID.fromString(itemId))
        val first = autoRows(itemId)
        workTime.reconcileItem(java.util.UUID.fromString(itemId))
        val second = autoRows(itemId)

        assertTrue(first.isNotEmpty(), "应落 auto 行")
        assertEquals(first, second, "重算不得漂移")
        assertTrue(first.all { it.second == "auto" })
    }

    @Test
    fun `无分支 ref 时不落 auto 行`() {
        val itemId = setup()

        workTime.reconcileItem(java.util.UUID.fromString(itemId))

        assertTrue(autoRows(itemId).isEmpty())
    }

    @Test
    fun `补时只进总数,不进区间并集`() {
        val itemId = setup()
        seedBranchRef(itemId)
        authed
            .post()
            .uri("/api/items/$itemId/time-entries")
            .body(mapOf("minutes" to 60))
            .exchange()
            .expectStatus()
            .isCreated()

        workTime.reconcileItem(java.util.UUID.fromString(itemId))

        assertEquals(1, countRows(itemId, "manual"), "补时行保持手工来源")
        assertTrue(autoRows(itemId).isNotEmpty(), "补时不得吃掉分支区间")
    }

    @Test
    fun `工时三口径拆分 - 手动计时补录只进人时 auto 段只进分支跨度`() {
        val itemId = setup()
        seedBranchRef(itemId)
        authed
            .post()
            .uri("/api/items/$itemId/time-entries")
            .body(mapOf("minutes" to 60))
            .exchange()
            .expectStatus()
            .isCreated()
        workTime.reconcileItem(java.util.UUID.fromString(itemId))
        val log =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/time-entries")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val total = log["totalMinutes"].asLong()
        val human = log["humanMinutes"].asLong()
        val branch = log["branchSpanMinutes"].asLong()
        assertEquals(60L, human)
        assertTrue(branch > 0, "auto 段应计入分支跨度")
        assertEquals(total, human + branch)
        assertTrue(log["entries"].any { it["source"].asText() == "auto" })
    }

    @Test
    fun `item 进 Done 时分支区间立即收口`() {
        val itemId = setup()
        seedBranchRef(itemId)

        moveItem(itemId, "Done")

        val auto = autoRows(itemId)
        assertTrue(auto.isNotEmpty(), "FINAL 钩子应触发重算")
        assertTrue(auto.all { it.first <= Instant.now() }, "区间不得越过 now")
        assertEquals(auto, autoRows(itemId), "FINAL 后重复重算不漂移")
    }

    private fun seedBranchRef(itemId: String) {
        // 起点取 4 小时前(恒早于 now;区间非空)
        jdbc.update(
            "insert into item_git_ref (object_id, item_object_id, kind, repo, ref, created_at) " +
                "values (md5(random()::text || clock_timestamp()::text)::uuid, ?::uuid, 'branch', 'octo/r', 'CHE-1-x', now() - interval '4 hours')",
            itemId,
        )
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

    private fun autoRows(itemId: String): List<Pair<Instant, String>> = jdbc.query(
        "select started_at, source from time_entry where item_object_id = ?::uuid and source = 'auto' order by started_at",
        { rs, _ -> rs.getTimestamp("started_at").toInstant() to rs.getString("source") },
        itemId,
    )

    private fun countRows(
        itemId: String,
        source: String,
    ): Int = jdbc.queryForObject(
        "select count(*) from time_entry where item_object_id = ?::uuid and source = ?",
        Int::class.java,
        itemId,
        source,
    )!!
}
