package yangzhou.api.security

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import yangzhou.api.general.AccessLogFilter

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthFilter,
    private val accessLogFilter: AccessLogFilter,
    // YPJ-451(spec 0284 §3.6):API 文档是否公开;prod(默认 yml)关闭,dev/test yml 打开
    @Value("\${yangzhou.security.docs-public:true}") private val docsPublic: Boolean,
) {
    companion object {
        /** 公开端点列表;docs 两项仅在 docsPublic 时包含(纯函数便于单测)。 */
        internal fun permitAllPaths(docsPublic: Boolean): List<String> = buildList {
            add("/api/auth/bootstrap")
            add("/api/auth/login")
            add("/api/auth/register")
            add("/api/github/webhook")
            add("/api/version")
            add("/error")
            // YPJ-430(spec 0346 §3.3):指标端点不经 JWT。Boot 4 下管理端口(9090/9091/9092)
            // 仍走本链(实测 401,不是文档说的「独立上下文不挂安全」)→ 必须显式开;
            // 业务端口无 actuator handler,开白后落到 404(票面验收的原意)
            add("/actuator/**")
            if (docsPublic) {
                add("/scalar/**")
                add("/v3/api-docs/**")
            }
        }
    }

    @Bean
    fun filterChain(http: HttpSecurity): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests {
            it
                .requestMatchers(*permitAllPaths(docsPublic).toTypedArray())
                .permitAll()
                .anyRequest()
                .authenticated()
        }.addFilterBefore(accessLogFilter, org.springframework.security.web.authentication.logout.LogoutFilter::class.java)
        .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter::class.java)
        .exceptionHandling { cfg ->
            cfg.authenticationEntryPoint { request, response, _ ->
                response.status = 401
                response.contentType = "application/json;charset=UTF-8"
                // YPJ-369(spec 0240 §8):被单点规则踢出 = 可区分 code;其余仍 UNAUTHORIZED
                val replaced = request.getAttribute("authRejectReason") == "session-replaced"
                val body =
                    if (replaced) {
                        """{"code":"SESSION_REPLACED","message":"该账号已在别处登录"}"""
                    } else {
                        """{"code":"UNAUTHORIZED","message":"未认证"}"""
                    }
                // 字节流直写:绕开 servlet writer 编码(Tomcat GBK 环境下 writer 会把中文变 ?)
                response.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }.build()

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()
}
