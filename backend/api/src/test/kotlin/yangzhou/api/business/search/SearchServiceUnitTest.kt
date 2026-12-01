package yangzhou.api.business.search

import io.mockk.every
import io.mockk.mockk
import yangzhou.persistence.repository.SearchHitRow
import yangzhou.persistence.repository.SearchRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-335:SearchService 全行(委托 likePattern + 映射空状态)。 */
class SearchServiceUnitTest {
    private val repo = mockk<SearchRepository>()
    private val service = SearchService(repo)

    @Test
    fun `search——清洗查询后委托并映射空状态`() {
        every { repo.search("%abc\\%%") } returns
            listOf(
                SearchHitRow(itemId = UUID(0, 1), projectKey = "CHE", number = "CHE-1", title = "abc", status = "To Do"),
                SearchHitRow(itemId = UUID(0, 2), projectKey = "CHE", number = "CHE-2", title = "abc2", status = null),
            )

        val out = service.search("  abc%  ")

        assertEquals(2, out.size)
        assertEquals("To Do", out[0].status)
        assertEquals("", out[1].status)
    }
}
