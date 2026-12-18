package yangzhou.api.error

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
    fun `4xx 响应体 traceId 为 null`() {
        MDC.put(TraceId.KEY, "abcd1234")
        val response = handler.notFound(NotFoundException("item 不存在"), request)
        assertEquals(404, response.statusCode.value())
        assertNull(response.body?.traceId)
    }
}
