package yangzhou.api.business.attachment

import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@Tag(name = "Attachment", description = "item 附件(presign 直传直取,字节不经后端)")
@RequestMapping("/api")
@RestController
class AttachmentController(
    private val service: AttachmentService,
) {
    @PostMapping("/items/{itemId}/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(
        @PathVariable itemId: UUID,
        @Valid @RequestBody request: RegisterRequest,
    ): AttachmentUploadedResponse = service.register(itemId, request.filename!!, request.contentType!!, request.sizeBytes!!)

    @GetMapping("/items/{itemId}/attachments")
    fun list(
        @PathVariable itemId: UUID,
    ): List<AttachmentResponse> = service.list(itemId)

    @GetMapping("/items/{itemId}/attachments/{objectId}/download-url")
    fun downloadUrl(
        @PathVariable itemId: UUID,
        @PathVariable objectId: UUID,
    ): AttachmentDownloadResponse = service.downloadUrl(itemId, objectId)

    /** YPJ-512(spec 0320):生成缩略图并返回 presigned URL(前端直传成功后调)。 */
    @PostMapping("/items/{itemId}/attachments/{objectId}/thumbnail")
    fun generateThumbnail(
        @PathVariable itemId: UUID,
        @PathVariable objectId: UUID,
    ): AttachmentThumbnailResponse = service.generateThumbnail(itemId, objectId)

    /** YPJ-512(spec 0320):取现成缩略图的 presigned URL;未生成 = 404。 */
    @GetMapping("/items/{itemId}/attachments/{objectId}/thumbnail-url")
    fun thumbnailUrl(
        @PathVariable itemId: UUID,
        @PathVariable objectId: UUID,
    ): AttachmentThumbnailResponse = service.thumbnailUrl(itemId, objectId)

    /** YPJ-515(spec 0324):稳定规范 URL——正文引用形态,302 到 presigned(临时签名永不进正文)。 */
    @GetMapping("/items/{itemId}/attachments/{objectId}")
    fun reference(
        @PathVariable itemId: UUID,
        @PathVariable objectId: UUID,
    ): ResponseEntity<Void> = ResponseEntity.status(HttpStatus.FOUND)
        .location(java.net.URI.create(service.downloadUrl(itemId, objectId).downloadUrl))
        .build<Void>()

    @DeleteMapping("/items/{itemId}/attachments/{objectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable itemId: UUID,
        @PathVariable objectId: UUID,
    ) = service.delete(itemId, objectId)
}

data class RegisterRequest(
    @field:NotBlank val filename: String?,
    @field:NotBlank val contentType: String?,
    // YPJ-563(spec 0327):不放 @Positive——0/负数由 service 细分文案(空文件 ≠ 超限),Bean Validation 笼统话兜底不了
    @field:NotNull val sizeBytes: Long?,
)
