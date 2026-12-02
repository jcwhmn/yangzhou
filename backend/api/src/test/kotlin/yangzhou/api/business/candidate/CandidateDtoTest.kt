package yangzhou.api.business.candidate

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class CandidateDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `缺省构造 VerdictDto 取默认值`() {
        val x = CandidateService.VerdictDto(kind = "s", attribute = "s")
        assertEquals("s", x.kind)
        assertEquals("s", x.attribute)
        assertNull(x.delta)
        assertNull(x.required)
        assertNull(x.actual)
    }

    @Test
    fun `全量构造 VerdictDto 逐字段赋值`() {
        val x = CandidateService.VerdictDto(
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
    fun `全量构造 CandidateDto 逐字段赋值`() {
        val x = CandidateService.CandidateDto(
            rank = 7,
            memberId = sampleId,
            displayName = "s",
            virtual = true,
            signal = "s",
            missingCount = 7,
            totalDelta = 7,
            verdicts = emptyList(),
        )
        assertEquals(7, x.rank)
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals(true, x.virtual)
        assertEquals("s", x.signal)
        assertEquals(7, x.missingCount)
        assertEquals(7, x.totalDelta)
        assertEquals(0, x.verdicts.size)
    }
}
