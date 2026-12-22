package yangzhou.api.business.contenttemplate

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api")
class ContentTemplateController(
    private val service: ContentTemplateService,
) {
    @GetMapping("/content-templates")
    fun list(
        @RequestParam(defaultValue = "true") enabledOnly: Boolean,
    ): List<ContentTemplateService.TemplateDto> = service.list(enabledOnly)

    @PostMapping("/content-templates")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @Valid @RequestBody request: UpsertContentTemplateRequest,
    ): ContentTemplateService.TemplateDto = service.create(request)

    @PutMapping("/content-templates/{objectId}")
    fun update(
        @PathVariable objectId: UUID,
        @Valid @RequestBody request: UpsertContentTemplateRequest,
    ): ContentTemplateService.TemplateDto = service.update(objectId, request)

    @DeleteMapping("/content-templates/{objectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        @PathVariable objectId: UUID,
    ) = service.remove(objectId)
}

data class UpsertContentTemplateRequest(
    @field:NotBlank
    @field:Pattern(regexp = "^[a-z0-9][a-z0-9-]{0,63}$", message = "alias 只允许小写字母/数字/连字符,不以连字符开头")
    val alias: String,
    @field:NotBlank
    @field:Size(max = 128)
    val name: String,
    @field:NotBlank
    val content: String,
    val sortOrder: Int? = null,
    val enabled: Boolean? = null,
)
