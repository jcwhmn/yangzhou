package yangzhou.api.general

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import yangzhou.api.AbstractApiTest
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-33:访问日志黑盒——每 call 一行、写操作 INFO、密码脱敏、GET 默认不落。
 * 级别在 @BeforeEach 直接钉 logback(JVM 全局)——context properties 在缓存 context 复用时不重放,
 * 顺序依赖偶发(YPJ-72 会话实锤:DebugLevel 变体先行则 INFO 用例偶发抓不到行)
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["logging.level.yangzhou.api.access=INFO"],
)
@ExtendWith(OutputCaptureExtension::class)
class AccessLogFilterTest : AbstractApiTest() {
    @org.junit.jupiter.api.BeforeEach
    fun pinLogLevel() {
        (org.slf4j.LoggerFactory.getLogger("yangzhou.api.access") as ch.qos.logback.classic.Logger).level =
            ch.qos.logback.classic.Level.INFO
    }

    @Test
    fun `bootstrap(写操作)落 INFO 一行——密码字段 mask 原文不落`(captured: CapturedOutput) {
        rest
            .post()
            .uri("/api/auth/bootstrap")
            .body(mapOf("username" to "me", "password" to "pw-plain-123"))
            .exchange()
            .expectStatus()
            .isCreated()

        val logs = captured.toString()
        assertTrue("method=POST path=/api/auth/bootstrap status=201" in logs, logs)
        assertTrue("handler=AuthController#bootstrap" in logs, logs)
        assertTrue("\"password\":\"***\"" in logs, logs)
        assertFalse("pw-plain-123" in logs, logs)
    }

    @Test
    fun `GET 默认级别不落——写操作 INFO 存在`(captured: CapturedOutput) {
        val authed = bootstrapAndAuth()
        authed
            .get()
            .uri("/api/projects")
            .exchange()
            .expectStatus()
            .isOk()

        val logs = captured.toString()
        assertTrue("method=POST path=/api/auth" in logs, logs)
        assertFalse("method=GET path=/api/projects" in logs, logs)
    }

    @Test
    fun `401 短路也留痕——无 token 访问受保护端点`(captured: CapturedOutput) {
        rest
            .post()
            .uri("/api/projects")
            .body(mapOf("key" to "X1", "name" to "x"))
            .exchange()
            .expectStatus()
            .isUnauthorized()

        // 访问日志在 servlet finally 写:客户端拿到 401 时日志可能还差几毫秒 → 轮询等行,不赌调度(YPJ-602/A94)
        val logs = waitForLog(captured, "method=POST path=/api/projects status=401")
        // 按本用例自己那一行做 absent 断言:同 JVM 先前用例的日志可能残留在累计缓冲里(A94)
        val line = logs.lines().first { "method=POST path=/api/projects status=401" in it }
        assertFalse("handler=" in line, line) // JWT 短路在 interceptor 之前 → 无 handler 段
        assertFalse("body=" in line, line) // body 未被下游消费 → 不落 body 段
    }

    /** 轮询等日志行落地(客户端比 servlet finally 快,见 YPJ-602 spec 0361 §3.1);超时回最后一次快照。 */
    private fun waitForLog(
        captured: CapturedOutput,
        needle: String,
    ): String {
        val deadline = System.currentTimeMillis() + 2_000
        var logs = captured.toString()
        while (needle !in logs && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
            logs = captured.toString()
        }
        return logs
    }
}

/** DEBUG 变体:GET 落行(properties 覆盖 yml,验收「yml 可调」)。 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["logging.level.yangzhou.api.access=DEBUG"],
)
@ExtendWith(OutputCaptureExtension::class)
class AccessLogFilterDebugLevelTest : AbstractApiTest() {
    @org.junit.jupiter.api.BeforeEach
    fun pinLogLevel() {
        (org.slf4j.LoggerFactory.getLogger("yangzhou.api.access") as ch.qos.logback.classic.Logger).level =
            ch.qos.logback.classic.Level.DEBUG
    }

    @Test
    fun `GET 在 DEBUG 级别落行`(captured: CapturedOutput) {
        val authed = bootstrapAndAuth()
        authed
            .get()
            .uri("/api/projects")
            .exchange()
            .expectStatus()
            .isOk()

        val logs = captured.toString()
        assertTrue("method=GET path=/api/projects status=200" in logs, logs)
    }
}
