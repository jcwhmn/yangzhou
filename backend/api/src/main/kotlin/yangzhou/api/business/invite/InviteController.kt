package yangzhou.api.business.invite

import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import yangzhou.api.security.ClientType

@RestController
@RequestMapping("/api")
class InviteController(
    private val inviteService: InviteService,
    private val authService: yangzhou.api.business.auth.AuthService,
) {
    @PostMapping("/projects/{key}/invites")
    fun create(
        @PathVariable key: String,
    ): ResponseEntity<InviteService.InviteCreated> {
        val origin = ServletUriComponentsBuilder.fromCurrentContextPath().build().toString()
        return ResponseEntity.status(HttpStatus.CREATED).body(inviteService.create(key, origin))
    }

    @GetMapping("/projects/{key}/invites")
    fun list(
        @PathVariable key: String,
    ): List<InviteService.InviteView> = inviteService.list(key)

    @DeleteMapping("/projects/{key}/invites/{inviteId}")
    fun revoke(
        @PathVariable key: String,
        @PathVariable inviteId: String,
    ): ResponseEntity<Void> {
        inviteService.revoke(key, inviteId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/auth/register")
    fun register(
        @Valid @RequestBody request: RegisterRequest,
        httpRequest: HttpServletRequest,
    ): yangzhou.api.business.auth.AuthService.TokenResponse = authService.register(
        request.token,
        request.username,
        request.password,
        request.displayName,
        yangzhou.api.business.auth.clientIpOf(httpRequest),
        ClientType.from(request.clientType),
    )
}

data class RegisterRequest(
    @field:NotBlank val token: String,
    @field:Pattern(regexp = "^[a-zA-Z0-9_-]{3,32}$", message = "用户名格式不合法") val username: String,
    @field:Size(min = 8, message = "密码至少 8 位") val password: String,
    @field:NotBlank val displayName: String,
    val clientType: String? = null,
)
