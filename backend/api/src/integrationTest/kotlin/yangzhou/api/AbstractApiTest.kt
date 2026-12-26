package yangzhou.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.client.RestTestClient
import org.testcontainers.containers.PostgreSQLContainer
import kotlin.test.assertEquals

/**
 * 唯一 seam = REST API 黑盒(Testcontainers 真 Postgres,不 mock 领域/仓储)。
 * 容器为 JVM 级单例,跨测试类复用;每测试自清全部表。
 */
@ActiveProfiles("test")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    // YPJ-427:test profile 故意放宽 SQL/安全到 DEBUG(供 8082 容器排障),集成测试不需要——
    // 不静音则全量单轮 stdout ≈ 90MB 纯 SQL 行,排障反被淹没。
    properties = [
        "logging.level.yangzhou=INFO",
        "logging.level.yangzhou.api.access=INFO",
        "logging.level.org.springframework.jdbc.core=INFO",
        "logging.level.org.springframework.data.jdbc.jdbc=INFO",
        "logging.level.org.springframework.security.web=INFO",
    ],
)
abstract class AbstractApiTest {
    companion object {
        private val postgres = PostgreSQLContainer("postgres:17-alpine")

        @JvmStatic
        @DynamicPropertySource
        fun datasource(registry: DynamicPropertyRegistry) {
            postgres.start()
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }

    @LocalServerPort
    protected var port: Int = 0

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var lookupCache: yangzhou.api.cache.LookupCache

    /** YPJ-467:限流计数是进程级内存,跨用例会串味(同 IP 的 register 尤其)——每测试清空。 */
    @Autowired
    protected lateinit var rateLimiter: yangzhou.api.business.auth.RateLimiter

    // Boot 4 = Jackson 3(tools.jackson);测试自读响应用独立的 Jackson 2 mapper,不依赖容器
    protected val json: ObjectMapper = ObjectMapper()

    protected lateinit var rest: RestTestClient

    @BeforeEach
    fun cleanDatabase() {
        // YPJ-574(spec 0340):缓存按 key/memberId 键,测试复用 key 会跨用例串味——随清库一并清
        lookupCache.clearAll()
        // YPJ-106:审计列升级为 FK(member)后与业务 FK 成环,先断审计引用再按序删
        // 仅 25 张带 created_by_object_id/updated_by_object_id 审计列的表(item 只有 updated_by_object_id)
        listOf(
            "project_workflow_rule",
            "project_view",
            "item_git_ref",
            "project_repo",
            "time_entry",
            "item_type",
            "item_group_type",
            "item_group",
            "milestone",
            "release",
            "item_status_history",
            "checklist_item",
            "comment",
            "attachment",
            "item_attribute",
            "item_label",
            "requirement",
            "status",
            "project_member",
            "project",
            "capability",
            "attribute_definition",
            "team_member",
            "team",
            "member",
            "workspace",
        ).forEach { jdbc.execute("update $it set created_by_object_id = null, updated_by_object_id = null") }
        jdbc.execute("update item set updated_by_object_id = null")
        listOf(
            "project_workflow_rule",
            "project_view",
            "item_git_ref",
            "item_commit_snapshot",
            "project_repo",
            "time_entry",
            "item_type",
            "group_activity",
            "group_status_history",
            "item_group_type",
            "item_group_member_history",
            "item_group_baseline",
            "item_group_member",
            "item_group",
            "milestone",
            "milestone_item",
            "release_item_history",
            "release",
            "release_item",
            "item_dependency",
            "item_relation",
            "item_participant",
            "nomination",
            "board_item_order",
            "work_activity_event",
            "work_time_dismissal",
            "item_activity",
            "item_status_history",
            "checklist_item",
            "comment",
            "favorite",
            "notification",
            "content_template",
            "attachment",
            "item_attribute",
            "item_label",
            "requirement",
            "item",
            "status",
            "invite",
            "project_member",
            "project",
            "capability",
            "attribute_definition",
            "team_member",
            "team",
            "member_role",
            "member_blacklist",
            "member_token",
            "member",
            "workspace",
        ).forEach { jdbc.execute("delete from $it") }
        rateLimiter.clear()
        rest = RestTestClient.bindToServer().baseUrl("http://localhost:$port").build()
    }

    // ---------- 测试助手(domain 语言,不暴露实现) ----------

    /** 只 bootstrap(workspace/member 基础数据),不占登录槽(spec 0240/YPJ-373)。 */
    protected fun bootstrapOnly() {
        rest
            .post()
            .uri("/api/auth/bootstrap")
            .body(mapOf("username" to "me", "password" to "secret123"))
            .exchange()
    }

    protected fun bootstrapAndAuth(): RestTestClient {
        bootstrapOnly()
        val token = login("me", "secret123")["token"].asText()
        return rest.mutate().defaultHeaders { it.setBearerAuth(token) }.build()
    }

    protected fun login(
        username: String,
        password: String,
        extra: Map<String, Any?> = emptyMap(),
    ): JsonNode = rest
        .post()
        .uri("/api/auth/login")
        .body(mapOf("username" to username, "password" to password) + extra)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String::class.java)
        .returnResult()
        .responseBody!!
        .let { json.readTree(it) }

    protected fun createSkillAttribute(
        authed: RestTestClient,
        name: String,
        leveled: Boolean = true,
    ): JsonNode = authed
        .post()
        .uri("/api/attributes")
        .body(mapOf("name" to name, "kind" to "skill", "leveled" to leveled))
        .exchange()
        .expectStatus()
        .isCreated()
        .expectBody(String::class.java)
        .returnResult()
        .let { r ->
            if (r.status.value() != 201) println("CREATE_FAIL=" + r.responseBody)
            json.readTree(r.responseBody!!)
        }

    protected fun setCapability(
        authed: RestTestClient,
        attribute: String,
        level: Int?,
    ) = authed
        .put()
        .uri("/api/capabilities")
        .body(mapOf("attribute" to attribute, "level" to level))
        .exchange()
        .expectStatus()
        .isOk()

    protected fun createProject(
        authed: RestTestClient,
        key: String,
        name: String = key,
        seedSprint: Boolean = true,
    ): JsonNode {
        val project =
            authed
                .post()
                .uri("/api/projects")
                .body(mapOf("key" to key, "name" to name))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
                .let { json.readTree(it) }
        // spec 0100 切片B:新项目不再种子 sprint;测试按 V48 存量形状补种 timed level-1 类型
        // spec 0117:S0(无组)用例传 seedSprint=false(YPJ-165 后新项目无任何 builtin 类型)
        if (seedSprint) {
            authed
                .post()
                .uri("/api/projects/$key/group-types")
                .body(mapOf("typeKey" to "sprint", "name" to "Sprint", "timed" to true))
                .exchange()
                .expectStatus()
                .isCreated()
        }
        return project
    }

    /** 0047:创建者(me)自动入池,测试常需要其 memberId。 */
    protected fun meMemberId(authed: RestTestClient): String = json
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

    /** 0047:池语义严格化后,指派虚拟成员的用例需先入池。memberId = workspace 成员 objectId。 */
    protected fun addPoolMember(
        authed: RestTestClient,
        projectKey: String,
        memberId: String,
    ) {
        authed
            .post()
            .uri("/api/projects/$projectKey/members")
            .body(mapOf("memberId" to memberId))
            .exchange()
            .expectStatus()
            .isCreated()
    }

    protected fun createItem(
        authed: RestTestClient,
        projectKey: String,
        title: String,
        requirements: List<Map<String, Any?>> = emptyList(),
        parentItemId: String? = null,
        estimate: Boolean = false, // YPJ-216(spec 0164):拉 sprint 成员的 fixture 传 true
    ): JsonNode {
        val body =
            mutableMapOf(
                "title" to title,
                "requirements" to
                    requirements.map { req ->
                        mapOf("attribute" to req["attribute"], "minLevel" to req["minLevel"])
                    },
            )
        if (parentItemId != null) body["parentItemId"] = parentItemId
        if (estimate) {
            body["estimateValue"] = "3"
            body["estimateUnit"] = "hour"
        }
        val r =
            authed
                .post()
                .uri("/api/projects/$projectKey/items")
                .body(body)
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
        if (r.status.value() != 201) println("CREATE_FAIL body=" + r.responseBody)
        assertEquals(201, r.status.value(), "create item failed: " + r.responseBody)
        return json.readTree(r.responseBody!!)
    }
}
