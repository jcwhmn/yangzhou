package yangzhou.api.security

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
) {
    @Bean
    fun filterChain(http: HttpSecurity): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests {
            it
                .requestMatchers(
                    "/api/auth/bootstrap",
                    "/api/auth/login",
                    "/api/auth/register",
                    "/api/github/webhook",
                    "/api/version",
                    "/error",
                    "/scalar/**",
                    "/v3/api-docs/**",
                ).permitAll()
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
