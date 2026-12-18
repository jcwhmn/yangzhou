package yangzhou.api.business.search

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.repository.SearchHitRow
import yangzhou.persistence.repository.SearchRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-335:SearchService 全行(委托 likePattern + 映射空状态);YPJ-443 增可见性过滤。 */
class SearchServiceUnitTest {
    private val repo = mockk<SearchRepository>()
    private val projectGuard = mockk<ProjectGuard>()
    private val service = SearchService(repo, projectGuard)

    private fun hit(
        id: Long,
        projectObjectId: Long,
        key: String,
        status: String?,
    ) = SearchHitRow(
        itemId = UUID(0, id),
        projectObjectId = UUID(0, projectObjectId),
        projectKey = key,
        number = "$key-$id",
        title = "abc$id",
        status = status,
    )

    @Test
    fun `search——清洗查询后委托并映射空状态`() {
        every { projectGuard.visibleProjectObjectIds() } returns null
        every { repo.search("%abc\\%%") } returns
            listOf(
                hit(1, 1, "CHE", "To Do"),
                hit(2, 1, "CHE", null),
            )

        val out = service.search("  abc%  ")

        assertEquals(2, out.size)
        assertEquals("To Do", out[0].status)
        assertEquals("", out[1].status)
    }

    @Test
    fun `search——可见集下推到仓库而非内存过滤`() {
        val visible = setOf(UUID(0, 1))
        every { projectGuard.visibleProjectObjectIds() } returns visible
        every { repo.searchVisible("%abc%", visible) } returns listOf(hit(1, 1, "CHE", "To Do"))

        val out = service.search("abc")

        assertEquals(listOf("CHE"), out.map { it.projectKey })
        verify(exactly = 0) { repo.search(any()) } // 旧路径(全量 + 内存过滤)不得再走
    }

    @Test
    fun `search——可见集为空不查库直接空结果`() {
        every { projectGuard.visibleProjectObjectIds() } returns emptySet()
        assertEquals(emptyList(), service.search("abc"))
        verify(exactly = 0) { repo.searchVisible(any(), any()) }
    }
}
