package yangzhou.api.business.attachment

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class AttachmentDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 RegisterRequest 逐字段赋值`() {
        val x = RegisterRequest(
            filename = "s",
            contentType = "s",
            sizeBytes = 7L,
        )
        assertEquals("s", x.filename)
        assertEquals("s", x.contentType)
        assertEquals(7L, x.sizeBytes)
    }

    @Test
    fun `RegisterRequest 全量合法值通过校验`() {
        val x = RegisterRequest(
            filename = "s",
            contentType = "s",
            sizeBytes = 7L,
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `RegisterRequest 的 filename 被 NotBlank 拒`() {
        val x = RegisterRequest(
            filename = " ",
            contentType = "s",
            sizeBytes = 7L,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "filename" })
    }

    @Test
    fun `RegisterRequest 的 contentType 被 NotBlank 拒`() {
        val x = RegisterRequest(
            filename = "s",
            contentType = " ",
            sizeBytes = 7L,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "contentType" })
    }

    @Test
    fun `RegisterRequest 的 sizeBytes 被 NotNull 拒`() {
        val x = RegisterRequest(
            filename = "s",
            contentType = "s",
            sizeBytes = null,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "sizeBytes" })
    }

    @Test
    fun `RegisterRequest 的 sizeBytes 被 Positive 拒`() {
        val x = RegisterRequest(
            filename = "s",
            contentType = "s",
            sizeBytes = -1,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "sizeBytes" })
    }

    @Test
    fun `全量构造 AttachmentResponse 逐字段赋值`() {
        val x = AttachmentResponse(
            attachmentId = sampleId,
            filename = "s",
            contentType = "s",
            sizeBytes = 7L,
        )
        assertEquals(sampleId, x.attachmentId)
        assertEquals("s", x.filename)
        assertEquals("s", x.contentType)
        assertEquals(7L, x.sizeBytes)
    }

    @Test
    fun `全量构造 AttachmentUploadedResponse 逐字段赋值`() {
        val x = AttachmentUploadedResponse(
            attachmentId = sampleId,
            filename = "s",
            contentType = "s",
            sizeBytes = 7L,
            uploadUrl = "s",
        )
        assertEquals(sampleId, x.attachmentId)
        assertEquals("s", x.filename)
        assertEquals("s", x.contentType)
        assertEquals(7L, x.sizeBytes)
        assertEquals("s", x.uploadUrl)
    }

    @Test
    fun `全量构造 AttachmentDownloadResponse 逐字段赋值`() {
        val x = AttachmentDownloadResponse(
            downloadUrl = "s",
        )
        assertEquals("s", x.downloadUrl)
    }
}
