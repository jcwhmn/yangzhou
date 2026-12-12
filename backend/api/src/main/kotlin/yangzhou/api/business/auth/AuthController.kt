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
            clientIpOf(httpRequest),
            ClientType.from(request.clientType),
        ),
    )
}
