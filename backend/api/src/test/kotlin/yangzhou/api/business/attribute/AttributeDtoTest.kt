package yangzhou.api.business.attribute

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class AttributeDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `缺省构造 AttributeDto 取默认值`() {
        val x = AttributeService.AttributeDto(attributeId = sampleId, name = "s", kind = "s", leveled = true)
        assertEquals(sampleId, x.attributeId)
        assertEquals("s", x.name)
        assertEquals("s", x.kind)
        assertEquals(true, x.leveled)
        assertNull(x.parentObjectId)
        assertNull(x.categoryName)
    }

    @Test
    fun `全量构造 AttributeDto 逐字段赋值`() {
        val x = AttributeService.AttributeDto(
            attributeId = sampleId,
            name = "s",
            kind = "s",
            leveled = true,
            parentObjectId = sampleId,
            categoryName = "s",
        )
        assertEquals(sampleId, x.attributeId)
        assertEquals("s", x.name)
        assertEquals("s", x.kind)
        assertEquals(true, x.leveled)
        assertEquals(sampleId, x.parentObjectId)
        assertEquals("s", x.categoryName)
    }

    @Test
    fun `缺省构造 CreateAttributeRequest 取默认值`() {
        val x = CreateAttributeRequest(name = "s")
        assertEquals("s", x.name)
        assertEquals("skill", x.kind)
        assertFalse(x.leveled)
        assertNull(x.parentId)
    }

    @Test
    fun `全量构造 CreateAttributeRequest 逐字段赋值`() {
        val x = CreateAttributeRequest(
            name = "s",
            kind = "s",
            leveled = true,
            parentId = sampleId,
        )
        assertEquals("s", x.name)
        assertEquals("s", x.kind)
        assertEquals(true, x.leveled)
        assertEquals(sampleId, x.parentId)
    }

    @Test
    fun `CreateAttributeRequest 全量合法值通过校验`() {
        val x = CreateAttributeRequest(
            name = "s",
            kind = "s",
            leveled = true,
            parentId = sampleId,
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateAttributeRequest 的 name 被 NotBlank 拒`() {
        val x = CreateAttributeRequest(
            name = " ",
            kind = "s",
            leveled = true,
            parentId = sampleId,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `缺省构造 UpdateAttributeRequest 取默认值`() {
        val x = UpdateAttributeRequest()
        assertNull(x.kind)
        assertNull(x.leveled)
        assertNull(x.parentObjectId)
        assertFalse(x.unassign)
    }

    @Test
    fun `全量构造 UpdateAttributeRequest 逐字段赋值`() {
        val x = UpdateAttributeRequest(
            kind = "s",
            leveled = true,
            parentObjectId = sampleId,
            unassign = true,
        )
        assertEquals("s", x.kind)
        assertEquals(true, x.leveled)
        assertEquals(sampleId, x.parentObjectId)
        assertEquals(true, x.unassign)
    }
}
