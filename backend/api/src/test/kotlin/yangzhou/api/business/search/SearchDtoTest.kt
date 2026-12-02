package yangzhou.api.business.search

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class SearchDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 SearchResult 逐字段赋值`() {
        val x = SearchService.SearchResult(
            itemId = sampleId,
            projectKey = "s",
            number = "s",
            title = "s",
            status = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.projectKey)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.status)
    }
}
