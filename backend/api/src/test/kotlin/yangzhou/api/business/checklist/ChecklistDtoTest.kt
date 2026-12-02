package yangzhou.api.business.checklist

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ChecklistDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 EntryDto 逐字段赋值`() {
        val x = ChecklistService.EntryDto(
            checklistItemId = sampleId,
            text = "s",
            done = true,
        )
        assertEquals(sampleId, x.checklistItemId)
        assertEquals("s", x.text)
        assertEquals(true, x.done)
    }

    @Test
    fun `全量构造 ChecklistDto 逐字段赋值`() {
        val x = ChecklistService.ChecklistDto(
            entries = emptyList(),
            doneCount = 7,
            totalCount = 7,
        )
        assertEquals(0, x.entries.size)
        assertEquals(7, x.doneCount)
        assertEquals(7, x.totalCount)
    }

    @Test
    fun `全量构造 UpsertChecklistRequest 逐字段赋值`() {
        val x = UpsertChecklistRequest(
            text = "s",
        )
        assertEquals("s", x.text)
    }

    @Test
    fun `UpsertChecklistRequest 全量合法值通过校验`() {
        val x = UpsertChecklistRequest(
            text = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `UpsertChecklistRequest 的 text 被 NotBlank 拒`() {
        val x = UpsertChecklistRequest(
            text = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "text" })
    }

    @Test
    fun `缺省构造 PatchChecklistRequest 取默认值`() {
        val x = PatchChecklistRequest()
        assertNull(x.text)
        assertNull(x.done)
    }

    @Test
    fun `全量构造 PatchChecklistRequest 逐字段赋值`() {
        val x = PatchChecklistRequest(
            text = "s",
            done = true,
        )
        assertEquals("s", x.text)
        assertEquals(true, x.done)
    }
}
