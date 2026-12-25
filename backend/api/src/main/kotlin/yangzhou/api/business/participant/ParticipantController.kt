package yangzhou.api.business.participant

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** spec 0424(YPJ-657):票参与者端点(GET 读门/PUT 写门=项目成员,service 内校验)。 */
@RestController
@RequestMapping("/api")
class ParticipantController(
    private val service: ParticipantService,
) {
    @GetMapping("/items/{itemId}/participants")
    fun list(
        @PathVariable itemId: UUID,
    ): List<ParticipantService.ParticipantDto> = service.list(itemId)

    @PutMapping("/items/{itemId}/participants")
    fun replace(
        @PathVariable itemId: UUID,
        @Valid @RequestBody request: ReplaceParticipantsRequest,
    ): List<ParticipantService.ParticipantDto> = service.replace(
        itemId,
        request.participants.map { ParticipantService.ParticipantEntry(it.memberId!!, it.roleKey!!.trim()) },
    )
}

data class ParticipantEntryRequest(
    @field:NotNull val memberId: UUID? = null,
    @field:NotBlank val roleKey: String? = null,
)

data class ReplaceParticipantsRequest(
    @field:NotNull @field:Valid val participants: List<ParticipantEntryRequest> = emptyList(),
)
