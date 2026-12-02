package yangzhou.api.business.feasibility

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class FeasibilityDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `缺省构造 VerdictDto 取默认值`() {
        val x = FeasibilityService.VerdictDto(kind = "s", attribute = "s")
        assertEquals("s", x.kind)
        assertEquals("s", x.attribute)
        assertNull(x.delta)
        assertNull(x.required)
        assertNull(x.actual)
    }

    @Test
    fun `全量构造 VerdictDto 逐字段赋值`() {
        val x = FeasibilityService.VerdictDto(
            kind = "s",
            attribute = "s",
            delta = 7,
            required = 7,
            actual = 7,
        )
        assertEquals("s", x.kind)
        assertEquals("s", x.attribute)
        assertEquals(7, x.delta)
        assertEquals(7, x.required)
        assertEquals(7, x.actual)
    }

    @Test
    fun `全量构造 ItemResultDto 逐字段赋值`() {
        val x = FeasibilityService.ItemResultDto(
            itemId = sampleId,
            number = "s",
            title = "s",
            signal = "s",
            missingCount = 7,
            totalDelta = 7,
            verdicts = emptyList(),
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.signal)
        assertEquals(7, x.missingCount)
        assertEquals(7, x.totalDelta)
        assertEquals(0, x.verdicts.size)
    }

    @Test
    fun `全量构造 ProjectResultDto 逐字段赋值`() {
        val x = FeasibilityService.ProjectResultDto(
            projectKey = "s",
            signal = "s",
            missingCount = 7,
            totalDelta = 7,
            items = emptyList(),
        )
        assertEquals("s", x.projectKey)
        assertEquals("s", x.signal)
        assertEquals(7, x.missingCount)
        assertEquals(7, x.totalDelta)
        assertEquals(0, x.items.size)
    }

    @Test
    fun `全量构造 ShortfallItemDto 逐字段赋值`() {
        val x = FeasibilityService.ShortfallItemDto(
            projectKey = "s",
            itemId = sampleId,
            number = "s",
            title = "s",
        )
        assertEquals("s", x.projectKey)
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
    }

    @Test
    fun `全量构造 ShortfallDto 逐字段赋值`() {
        val x = FeasibilityService.ShortfallDto(
            attribute = "s",
            deltaSum = 7,
            missingCount = 7,
            unratedCount = 7,
            items = emptyList(),
        )
        assertEquals("s", x.attribute)
        assertEquals(7, x.deltaSum)
        assertEquals(7, x.missingCount)
        assertEquals(7, x.unratedCount)
        assertEquals(0, x.items.size)
    }
}
