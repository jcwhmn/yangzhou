package yangzhou.api.business.nomination

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** spec 0422 §6.1(YPJ-658):提名端点;造/列按 item 归属,回执按提名 id。 */
@RestController
@RequestMapping("/api")
class NominationController(
    private val service: NominationService,
) {
    @PostMapping("/items/{itemId}/nominations")
    fun create(
        @PathVariable itemId: UUID,
        @Valid @RequestBody request: NominateRequest,
    ): NominationService.NominationDto = service.create(
        itemId,
        request.nomineeMemberId!!,
        request.roleKey!!.trim(),
        request.target ?: NominationService.TARGET_PARTICIPANT,
        request.replace ?: false,
        request.message,
        request.expiresInHours,
    )

    @GetMapping("/items/{itemId}/nominations")
    fun listByItem(
        @PathVariable itemId: UUID,
        @RequestParam(required = false) status: String?,
    ): List<NominationService.NominationDto> = service.listByItem(itemId, status)

    @GetMapping("/projects/{key}/nominations")
    fun listByProject(
        @PathVariable key: String,
        @RequestParam(defaultValue = "pending") status: String,
    ): List<NominationService.NominationDto> = service.listByProject(key, status)

    @GetMapping("/nominations")
    fun list(
        @RequestParam(required = false) mine: String?,
        @RequestParam(required = false) status: String?,
    ): List<NominationService.NominationDto> = service.list(mine, status)

    @PostMapping("/nominations/{nominationId}/accept")
    fun accept(
        @PathVariable nominationId: UUID,
        @Valid @RequestBody request: NominationNoteRequest,
    ): NominationService.NominationDto = service.accept(nominationId, request.note)

    @PostMapping("/nominations/{nominationId}/decline")
    fun decline(
        @PathVariable nominationId: UUID,
        @Valid @RequestBody request: NominationNoteRequest,
    ): NominationService.NominationDto = service.decline(nominationId, request.note)

    @PostMapping("/nominations/{nominationId}/cancel")
    fun cancel(
        @PathVariable nominationId: UUID,
        @Valid @RequestBody request: NominationNoteRequest,
    ): NominationService.NominationDto = service.cancel(nominationId, request.note)
}

data class NominateRequest(
    @field:NotNull val nomineeMemberId: UUID? = null,
    @field:NotBlank val roleKey: String? = null,
    val target: String? = null,
    val replace: Boolean? = null,
    val message: String? = null,
    val expiresInHours: Long? = null,
)

data class NominationNoteRequest(
    val note: String? = null,
)
