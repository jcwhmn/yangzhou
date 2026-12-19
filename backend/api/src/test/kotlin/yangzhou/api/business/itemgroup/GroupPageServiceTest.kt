package yangzhou.api.business.itemgroup

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.item.ItemService
import yangzhou.api.business.metrics.BurndownResponse
import yangzhou.api.business.metrics.MetricsService
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-582 S2(spec 0348)单测:组页聚合的「只组合 + 无日期返 null」两处判定。 */
class GroupPageServiceTest {
    private val groups = mockk<ItemGroupService>(relaxed = true)
    private val metrics = mockk<MetricsService>(relaxed = true)
    private val service = GroupPageService(groups, metrics)

    private val gid = UUID(0, 7)
    private fun group(start: String? = null, end: String? = null) = ItemGroupService.GroupDto(
        groupId = gid,
        typeKey = "sprint",
        name = "S-1",
        status = "active",
        startDate = start,
        endDate = end,
    )

    @BeforeEach
    fun setup() {
        clearMocks(groups, metrics)
        every { groups.getGroup(any(), any()) } returns group()
        every { groups.listTypes(any()) } returns
            listOf(ItemGroupService.GroupTypeDto("sprint", "Sprint", true, 1))
        every { groups.listGroups(any(), any()) } returns emptyList()
        every { groups.items(any(), any()) } returns emptyList()
        every { groups.workflow(any(), any()) } returns emptyList()
        every { groups.getGroupTimeline(any(), any()) } returns emptyList()
    }

    @Test
    fun `类型名与 level 取自组类型目录`() {
        val p = service.page("P", gid)
        assertEquals("S-1", p.group.name)
        assertEquals("Sprint", p.typeName)
        assertEquals(1, p.typeLevel)
    }

    @Test
    fun `组类型缺失 → typeName_typeLevel 均为 null`() {
        every { groups.listTypes(any()) } returns emptyList()
        val p = service.page("P", gid)
        assertNull(p.typeName)
        assertNull(p.typeLevel)
    }

    @Test
    fun `无起止日期 → burndown 为 null 且根本不调 metrics`() {
        val p = service.page("P", gid)
        assertNull(p.burndown)
        io.mockk.verify(exactly = 0) { metrics.burndown(any(), any()) }
    }

    @Test
    fun `有起止日期 → 透传 metrics 的燃尽结果`() {
        every { groups.getGroup(any(), any()) } returns group("2026-10-01", "2026-10-15")
        val bd =
            BurndownResponse(
                definitions = emptyMap(),
                groupId = gid,
                name = "S-1",
                startDate = "2026-10-01",
                endDate = "2026-10-15",
                total = 2,
                ideal = emptyList(),
                actual = emptyList(),
            )
        every { metrics.burndown("P", gid) } returns bd
        val p = service.page("P", gid)
        assertEquals(2, p.burndown?.total)
        assertTrue(p.burndown === bd)
    }

    @Test
    fun `有上层类型 → parentTypeName 与同类型候选透传(不再让前端自拉两条)`() {
        val epic = group().copy(groupId = UUID(0, 8), typeKey = "epic", name = "E-1")
        every { groups.listTypes(any()) } returns
            listOf(
                ItemGroupService.GroupTypeDto("epic", "Epic", true, 2),
                ItemGroupService.GroupTypeDto("sprint", "Sprint", true, 1),
            )
        every { groups.listGroups(any(), any()) } returns listOf(group(), epic)
        val p = service.page("P", gid)
        assertEquals("Epic", p.parentTypeName)
        assertEquals(listOf("E-1"), p.parentCandidates.map { it.name })
    }

    @Test
    fun `无上层类型 → parentTypeName null 且候选空`() {
        val p = service.page("P", gid)
        assertNull(p.parentTypeName)
        assertTrue(p.parentCandidates.isEmpty())
    }

    @Test
    fun `items_workflow_timeline 都来自既有 service 的投影`() {
        every { groups.items(any(), any()) } returns listOf(mockk<ItemService.ItemDto>(relaxed = true))
        val p = service.page("P", gid)
        assertEquals(1, p.items.size)
    }
}
