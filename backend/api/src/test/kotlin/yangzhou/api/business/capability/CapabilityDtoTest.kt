package yangzhou.api.business.capability

import jakarta.validation.Validation
import jakarta.validation.Validator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class CapabilityDtoTest {
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 CapabilityDto 逐字段赋值`() {
        val x = CapabilityService.CapabilityDto(
            attribute = "s",
            level = 7,
        )
        assertEquals("s", x.attribute)
        assertEquals(7, x.level)
    }

    @Test
    fun `缺省构造 UpsertCapabilityRequest 取默认值`() {
        val x = UpsertCapabilityRequest(attribute = "s")
        assertEquals("s", x.attribute)
        assertNull(x.level)
    }

    @Test
    fun `全量构造 UpsertCapabilityRequest 逐字段赋值`() {
        val x = UpsertCapabilityRequest(
            attribute = "s",
            level = 7,
        )
        assertEquals("s", x.attribute)
        assertEquals(7, x.level)
    }

    @Test
    fun `UpsertCapabilityRequest 全量合法值通过校验`() {
        val x = UpsertCapabilityRequest(
            attribute = "s",
            level = 7,
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `UpsertCapabilityRequest 的 attribute 被 NotBlank 拒`() {
        val x = UpsertCapabilityRequest(
            attribute = " ",
            level = 7,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "attribute" })
    }
}
