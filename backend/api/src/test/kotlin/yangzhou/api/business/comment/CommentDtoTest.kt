package yangzhou.api.business.comment

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class CommentDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 CommentDto 逐字段赋值`() {
        val x = CommentService.CommentDto(
            commentId = sampleId,
            body = "s",
            author = "s",
            createdAt = "s",
        )
        assertEquals(sampleId, x.commentId)
        assertEquals("s", x.body)
        assertEquals("s", x.author)
        assertEquals("s", x.createdAt)
    }

    @Test
    fun `全量构造 CreateCommentRequest 逐字段赋值`() {
        val x = CreateCommentRequest(
            body = "s",
        )
        assertEquals("s", x.body)
    }

    @Test
    fun `CreateCommentRequest 全量合法值通过校验`() {
        val x = CreateCommentRequest(
            body = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateCommentRequest 的 body 被 NotBlank 拒`() {
        val x = CreateCommentRequest(
            body = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "body" })
    }
}
