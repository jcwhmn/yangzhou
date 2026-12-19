package yangzhou.api.business.project

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import yangzhou.api.business.favorite.FavoriteService
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.release.ReleaseService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-582 S3(spec 0348)单测:chrome 只组合三条既有读,不改任何写路径。 */
class ProjectChromeServiceTest {
    private val items = mockk<ItemService>(relaxed = true)
    private val releases = mockk<ReleaseService>(relaxed = true)
    private val favorites = mockk<FavoriteService>(relaxed = true)
    private val groups = mockk<ItemGroupService>(relaxed = true)
    private val service = ProjectChromeService(items, releases, favorites, groups)

    @Test
    fun `nav 与 releases 透传,收藏取本项目布尔`() {
        every { items.listNav("P") } returns emptyList()
        every { releases.list("P") } returns emptyList()
        every { favorites.isFavorite("P") } returns true
        val c = service.get("P")
        assertEquals(0, c.nav.size)
        assertEquals(0, c.releases.size)
        assertTrue(c.favorite)
        verify(exactly = 1) { favorites.isFavorite("P") }
    }

    @Test
    fun `未收藏 → favorite=false`() {
        every { favorites.isFavorite("P") } returns false
        assertFalse(service.get("P").favorite)
    }

    @Test
    fun `侧栏 Sprint 段的 groups 与 groupTypes 随 chrome 一次透传`() {
        val g =
            ItemGroupService.GroupDto(groupId = java.util.UUID(0, 7), typeKey = "sprint", name = "S-1", status = "active")
        every { groups.listGroups("P", null) } returns listOf(g)
        every { groups.listTypes("P") } returns listOf(ItemGroupService.GroupTypeDto("sprint", "Sprint", true, 1))
        val c = service.get("P")
        assertEquals(listOf("S-1"), c.groups.map { it.name })
        assertEquals(listOf("Sprint"), c.groupTypes.map { it.name })
    }
}
