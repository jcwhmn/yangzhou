package yangzhou.api.business.auth

import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.security.ClientType

@RestController
@RequestMapping("/api")
class AuthController(
    private val authService: AuthService,
) {
    @PostMapping("/auth/bootstrap")
    fun bootstrap(
        @Valid @RequestBody request: BootstrapRequest,
    ): ResponseEntity<AuthService.TokenResponse> = ResponseEntity
        .status(HttpStatus.CREATED)
        .body(authService.bootstrap(request.username, request.password, ClientType.from(request.clientType)))

    @PostMapping("/auth/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        httpRequest: HttpServletRequest,
    ): ResponseEntity<AuthService.TokenResponse> = ResponseEntity.ok(
        authService.login(
            request.username,
            request.password,
            clientIp(httpRequest),
            ClientType.from(request.clientType),
        ),
    )

    /** YPJ-450:IP 取 X-Forwarded-For 首值,无则 remoteAddr——容器 NAT 下全体外部请求同网关 IP,不读 XFF 限流会退化成全局限流;XFF 可伪造,轻量版接受(spec 0284 §3.5)。 */
    private fun clientIp(req: HttpServletRequest): String = req.getHeader("X-Forwarded-For")
        ?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        ?: req.remoteAddr
}
