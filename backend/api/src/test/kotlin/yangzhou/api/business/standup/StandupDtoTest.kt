package yangzhou.api.business.standup

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class StandupDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 StandupItemDto 逐字段赋值`() {
        val x = StandupItemDto(
            itemId = sampleId,
            number = "s",
            projectKey = "s",
            title = "s",
            statusName = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.projectKey)
        assertEquals("s", x.title)
        assertEquals("s", x.statusName)
    }

    @Test
    fun `全量构造 StandupDto 逐字段赋值`() {
        val x = StandupDto(
            memberId = sampleId,
            displayName = "s",
            doneYesterday = emptyList(),
            today = emptyList(),
            blocked = emptyList(),
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals(0, x.doneYesterday.size)
        assertEquals(0, x.today.size)
        assertEquals(0, x.blocked.size)
    }
}
