package yangzhou.api.business.itemref

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.repository.SearchHitRow
import yangzhou.persistence.repository.SearchRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** spec 0395(YPJ-620):引用批量解析——规范化、可见性两分支、单次查询(无 N+1)。 */
class ItemRefServiceUnitTest {
    private val repo = mockk<SearchRepository>()
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val service = ItemRefService(repo, projectGuard)

    private fun hit(n: Int, status: String? = "To Do") = SearchHitRow(
        itemId = UUID(0, n.toLong()),
        projectObjectId = UUID(0, 9),
        projectKey = "YPJ",
        number = "YPJ-$n",
        title = "题$n",
        status = status,
    )

    @Test
    fun `normalize——去空白、只留大写 KEY-编号、去重保序、上限 50`() {
        assertEquals(
            listOf("YPJ-1", "YPJ-2"),
            service.normalize(listOf(" YPJ-1 ", "YPJ-1", "YPJ-2", "ypj-3", "YPJ-", "A-01")),
        )
        val many = (1..60).map { "PP-${it + 1}" }
        assertEquals(50, service.normalize(many).size)
    }

    @Test
    fun `resolve——admin(可见 null)走全量查询,多键只查一次`() {
        every { projectGuard.visibleProjectObjectIds() } returns null
        every { repo.resolveRefs(any()) } returns listOf(hit(1), hit(2, null))

        val out = service.resolve(listOf("YPJ-1", "YPJ-2", "YPJ-1"))

        assertEquals(listOf("YPJ-1", "YPJ-2"), out.map { it.key })
        assertEquals("", out[1].status) // 空状态同 search 口径
        verify(exactly = 1) { repo.resolveRefs(listOf("YPJ-1", "YPJ-2")) }
    }

    @Test
    fun `resolve——非 admin 走可见集版,条件下推`() {
        val visible = setOf(UUID(0, 9))
        every { projectGuard.visibleProjectObjectIds() } returns visible
        every { repo.resolveRefsVisible(any(), visible) } returns listOf(hit(1))

        val out = service.resolve(listOf("YPJ-1"))

        assertEquals(1, out.size)
        verify(exactly = 1) { repo.resolveRefsVisible(listOf("YPJ-1"), visible) }
    }

    @Test
    fun `resolve——可见集为空不查库`() {
        every { projectGuard.visibleProjectObjectIds() } returns emptySet()

        assertEquals(emptyList(), service.resolve(listOf("YPJ-1")))
        verify(exactly = 0) { repo.resolveRefs(any()) }
        verify(exactly = 0) { repo.resolveRefsVisible(any(), any()) }
    }

    @Test
    fun `resolve——键全非法不查库`() {
        assertEquals(emptyList(), service.resolve(listOf("ypj-1", "不是键", "")))
        verify(exactly = 0) { repo.resolveRefs(any()) }
    }
}
