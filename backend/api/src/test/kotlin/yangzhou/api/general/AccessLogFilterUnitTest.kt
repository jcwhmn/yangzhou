package yangzhou.api.general

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.slf4j.LoggerFactory
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import tools.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-336:AccessLogFilter 的单测(此前只有 integrationTest 覆盖,CI 跑不到)。
 * 补的是集成测试覆盖不到的分支:排除路径、非 JSON 体、嵌套/数组脱敏、超长截断、读请求不带 body。
 * 只验证日志文案与脱敏,不碰 Spring 容器。
 */
class AccessLogFilterUnitTest {
    private val filter = AccessLogFilter(ObjectMapper())
    private val logger = LoggerFactory.getLogger("yangzhou.api.access") as Logger
    private lateinit var appender: ListAppender<ILoggingEvent>
    private var originalLevel: Level? = null

    @BeforeEach
    fun attach() {
        originalLevel = logger.level
        logger.level = Level.DEBUG
        appender = ListAppender()
        appender.start()
        logger.addAppender(appender)
    }

    @AfterEach
    fun detach() {
        logger.detachAppender(appender)
        logger.level = originalLevel
    }

    private fun lines() = appender.list.map { it.formattedMessage }

    private fun run(
        method: String,
        uri: String,
        body: String? = null,
        status: Int = 200,
        handler: String? = null,
        consumeBody: Boolean = true,
    ): String {
        val request = MockHttpServletRequest(method, uri)
        body?.let { request.setContent(it.toByteArray()) }
        handler?.let { request.setAttribute(AccessLogFilter.ATTR, it) }
        val response = MockHttpServletResponse()
        response.status = status
        val chain =
            jakarta.servlet.FilterChain { req, res ->
                if (consumeBody) req.inputStream.readBytes()
                (res as MockHttpServletResponse).status = status
            }
        filter.doFilter(request, response, chain)
        return lines().lastOrNull().orEmpty()
    }

    @Test
    fun `排除路径不进过滤——scalar、api-docs、error 无日志`() {
        assertEquals("", run("GET", "/scalar"))
        assertEquals("", run("GET", "/v3/api-docs/swagger-config"))
        // /error 同样被跳过(用写方法,否则 GET 本就只在 debug 落行,断言区分不出)
        assertEquals("", run("POST", "/error"))
        // 对照:/api 路径在该方法下会落行
        assertTrue(run("POST", "/api/projects", """{"x":1}""").contains("path=/api/projects"))
    }

    @Test
    fun `写请求落 INFO——密码与嵌套敏感键脱敏,handler 透传`() {
        val line =
            run(
                "POST",
                "/api/auth/bootstrap",
                """{"username":"me","password":"pw","nested":{"token":"t"},"list":[{"secret":"s"}]}""",
                status = 201,
                handler = "AuthController#bootstrap",
            )

        assertTrue(line.contains("method=POST path=/api/auth/bootstrap status=201"), line)
        assertTrue(line.contains("handler=AuthController#bootstrap"), line)
        assertTrue(line.contains("\"password\":\"***\""), line)
        assertTrue(line.contains("\"token\":\"***\""), line)
        assertTrue(line.contains("\"secret\":\"***\""), line)
        assertFalse(line.contains("pw"), line)
    }

    @Test
    fun `非 JSON 体原样截断,不炸`() {
        val line = run("PUT", "/api/items/x", "form=1&x=2", status = 200)
        assertTrue(line.contains("body=form=1&x=2"), line)
        assertTrue(line.contains("status=200"), line)
    }

    @Test
    fun `超长体截到 500 字并标记截断`() {
        val body = """{"note":"${"a".repeat(900)}"}"""
        val line = run("PATCH", "/api/items/x", body)
        val logged = line.substringAfter("body=")
        assertEquals(500, logged.removeSuffix("…(truncated)").length)
        assertTrue(line.endsWith("…(truncated)"), line)
    }

    @Test
    fun `读请求不落 body,DEBUG 级别才出整行`() {
        val line = run("GET", "/api/projects", body = """{"x":1}""")
        assertTrue(line.contains("method=GET path=/api/projects status=200"), line)
        assertFalse(line.contains("body="), line)
        // 读请求走 debug;把级别抬到 INFO 即静默(先清掉本轮已收的行再做对照)
        appender.list.clear()
        logger.level = Level.INFO
        val silent = run("GET", "/api/projects", body = """{"x":1}""")
        assertEquals("", silent)
    }

    @Test
    fun `未消费体的短路请求不落 body 段`() {
        val line = run("POST", "/api/projects", """{"password":"pw"}""", status = 401, consumeBody = false)
        assertTrue(line.contains("status=401"), line)
        assertFalse(line.contains("body="), line)
    }

    @Test
    fun `复合敏感键按包含匹配脱敏——oldPassword、newPassword、passwordHash、accessToken`() {
        val body =
            """{"oldPassword":"oldpw","newPassword":"newpw","passwordHash":"h","accessToken":"a","nested":{"clientSecret":"c"}}"""
        val line = run("PUT", "/api/members/me/password", body)
        assertTrue(line.contains("path=/api/members/me/password"), line)
        assertFalse(line.contains("oldpw"), line)
        assertFalse(line.contains("newpw"), line)
        assertFalse(line.contains("body="), line)
    }

    @Test
    fun `普通写请求的复合敏感键脱敏为星号`() {
        val body =
            """{"oldPassword":"oldpw","newPassword":"newpw","passwordHash":"h","accessToken":"a","nested":{"clientSecret":"c"}}"""
        val line = run("PUT", "/api/members/other/credentials", body)
        assertTrue(line.contains("\"oldPassword\":\"***\""), line)
        assertTrue(line.contains("\"newPassword\":\"***\""), line)
        assertTrue(line.contains("\"passwordHash\":\"***\""), line)
        assertTrue(line.contains("\"accessToken\":\"***\""), line)
        assertTrue(line.contains("\"clientSecret\":\"***\""), line)
        assertFalse(line.contains("oldpw"), line)
        assertFalse(line.contains("newpw"), line)
    }
}
