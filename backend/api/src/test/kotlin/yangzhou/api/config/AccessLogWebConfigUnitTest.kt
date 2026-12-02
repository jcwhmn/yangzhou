package yangzhou.api.config

import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import yangzhou.api.general.AccessLogHandlerInterceptor
import yangzhou.api.general.AccessLogWebConfig

/** YPJ-336:AccessLogWebConfig 单测(拦截器注册)。此前零单测。 */
class AccessLogWebConfigUnitTest {
    @Test
    fun `注册 access log 拦截器一次`() {
        val registry = mockk<InterceptorRegistry>(relaxed = true)

        AccessLogWebConfig(AccessLogHandlerInterceptor()).addInterceptors(registry)

        verify(exactly = 1) { registry.addInterceptor(any<AccessLogHandlerInterceptor>()) }
    }
}
