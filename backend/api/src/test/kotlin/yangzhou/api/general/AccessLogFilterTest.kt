package yangzhou.api.general

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import jakarta.servlet.FilterChain
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import tools.jackson.databind.ObjectMapper
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-428(spec 0344):请求级 traceId 的建立、写入日志事件、finally 清理。 */
class AccessLogFilterTest {
    private val filter = AccessLogFilter(ObjectMapper())
    private val logAppender = ListAppender<ILoggingEvent>().apply { start() }

    // AccessLogFilter 用的是具名 logger("yangzhou.api.access"),不是类名 logger
    private val logger = LoggerFactory.getLogger("yangzhou.api.access") as ch.qos.logback.classic.Logger

    @AfterTest
    fun tearDown() {
        logger.detachAppender(logAppender)
        MDC.clear()
    }

    private fun runOnce(
        method: String,
        uri: String,
    ): String? {
        val seen = arrayOfNulls<String>(1)
        filter.doFilter(
            MockHttpServletRequest(method, uri),
            MockHttpServletResponse(),
            FilterChain { _, _ -> seen[0] = MDC.get(TraceId.KEY) },
        )
        return seen[0]
    }

    @Test
    fun `请求期间 MDC 是 8 位十六进制，且返回后已清理`() {
        MDC.put(TraceId.KEY, "stale999") // 模拟上个请求残留
        val inRequest = runOnce("GET", "/api/items")
        assertTrue(inRequest != null && Regex("^[0-9a-f]{8}$").matches(inRequest), "chain 内 traceId=$inRequest")
        assertTrue(inRequest != "stale999", "应覆盖上个请求的残留值")
        assertNull(MDC.get(TraceId.KEY), "请求结束后 MDC 必须清空(线程池复用不串号)")
    }

    @Test
    fun `连续两次请求拿到不同 id`() {
        val a = runOnce("GET", "/api/items")
        val b = runOnce("GET", "/api/items")
        assertTrue(a != null && b != null && a != b, "两个请求 id 相同:$a")
    }

    @Test
    fun `访问日志事件携带同一 traceId(pattern 的 %X 才拿得到)`() {
        logger.addAppender(logAppender)
        val inRequest = runOnce("POST", "/api/projects") // 写操作走 INFO,级别安全
        val events = logAppender.list
        assertEquals(inRequest, events[events.size - 1].mdc[TraceId.KEY])
    }
}
