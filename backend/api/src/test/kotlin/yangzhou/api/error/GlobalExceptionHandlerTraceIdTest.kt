package yangzhou.api.error

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.mock.web.MockHttpServletRequest
import yangzhou.api.general.TraceId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-428(spec 0344):`ApiError.traceId` 只给 5xx(0342 §4.5 不允许扩成所有响应)。 */
class GlobalExceptionHandlerTraceIdTest {
    private val handler = GlobalExceptionHandler()
    private val request = MockHttpServletRequest("GET", "/api/items")

    @AfterTest
    fun tearDown() = MDC.clear()

    @Test
    fun `5xx 响应体带当前请求的 traceId`() {
        MDC.put(TraceId.KEY, "abcd1234")
        val response = handler.internal(IllegalStateException("boom"), request)
        assertEquals(500, response.statusCode.value())
        assertEquals("abcd1234", response.body?.traceId)
    }

    @Test
    fun `5xx 的 ERROR 日志事件带同一 traceId(pattern 才能打出来)`() {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(GlobalExceptionHandler::class.java) as ch.qos.logback.classic.Logger
        logger.addAppender(appender)
        try {
            MDC.put(TraceId.KEY, "abcd1234")
            val response = handler.internal(IllegalStateException("boom"), request)
            val events = appender.list
            assertEquals(response.body?.traceId, events[events.size - 1].mdc[TraceId.KEY])
        } finally {
            logger.detachAppender(appender)
        }
    }

    @Test
    fun `4xx 响应体 traceId 为 null`() {
        MDC.put(TraceId.KEY, "abcd1234")
        val response = handler.notFound(NotFoundException("item 不存在"), request)
        assertEquals(404, response.statusCode.value())
        assertNull(response.body?.traceId)
    }
}
