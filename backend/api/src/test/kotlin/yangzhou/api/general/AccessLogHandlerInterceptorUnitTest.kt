package yangzhou.api.general

import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.method.HandlerMethod
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-336:AccessLogHandlerInterceptor 单测。此前零单测(仅集成间接跑)。 */
class AccessLogHandlerInterceptorUnitTest {
    private val interceptor = AccessLogHandlerInterceptor()

    private class DemoController {
        @Suppress("unused")
        fun handle() = Unit
    }

    @Test
    fun `HandlerMethod——写 handler 属性`() {
        val request = MockHttpServletRequest("POST", "/api/auth/bootstrap")
        val handler = HandlerMethod(DemoController(), DemoController::class.java.getDeclaredMethod("handle"))

        interceptor.preHandle(request, org.springframework.mock.web.MockHttpServletResponse(), handler)

        assertEquals("DemoController#handle", request.getAttribute(AccessLogFilter.ATTR))
    }

    @Test
    fun `非 HandlerMethod(静态资源等)——不写属性`() {
        val request = MockHttpServletRequest("GET", "/favicon.ico")

        interceptor.preHandle(request, org.springframework.mock.web.MockHttpServletResponse(), "resource")

        assertNull(request.getAttribute(AccessLogFilter.ATTR))
    }
}
