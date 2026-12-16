package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import yangzhou.api.error.BadRequestException
import yangzhou.persistence.GroupActivity
import yangzhou.persistence.StatusType
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** spec 0315(YPJ-464):sprint 主题与容量字段——create/update/start 落库 + 留痕 + 单位校验。 */
class ItemGroupThemeCapacityUnitTest : ItemGroupServiceFixture() {
    private fun stubBasics() {
        every { projects.findByKey("CHE") } returns project
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprintType)
        every { workflow.startStatusName(any()) } returns "planned"
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))
        every { groups.save(any()) } answers { firstArg() }
        every { groupActivities.save(any()) } answers { firstArg() }
    }

    @Test
    fun createStoresThemeAndCapacity() {
        stubBasics()
        val out =
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(
                    typeKey = "sprint",
                    name = "V40",
                    theme = "  安全收口  ",
                    capacityValue = 120.0,
                    capacityUnit = "hour",
                ),
            )
        assertEquals("安全收口", out.theme)
        assertEquals(120.0, out.capacityValue)
        assertEquals("hour", out.capacityUnit)
    }

    @Test
    fun createWithoutFieldsLeavesThemNull() {
        stubBasics()
        val out = service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "V41"))
        assertNull(out.theme)
        assertNull(out.capacityValue)
        assertNull(out.capacityUnit)
    }

    @Test
    fun createRejectsIllegalCapacityUnit() {
        stubBasics()
        assertFailsWith<BadRequestException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "V42", capacityValue = 1.0, capacityUnit = "week"),
            )
        }
    }

    @Test
    fun updatePatchesThemeAndKeepsCapacityWhenNull() {
        stubBasics()
        val g = group("S1").copy(theme = "旧主题", capacityValue = 40.0, capacityUnit = "hour", startDate = LocalDate.parse("2026-12-01"))
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        val out = service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(theme = " 新主题 "))
        assertEquals("新主题", out.theme)
        assertEquals(40.0, out.capacityValue)
        assertEquals("hour", out.capacityUnit)
        verify { groupActivities.save(match<GroupActivity> { it.kind == "theme_changed" && it.fromValue == "旧主题" && it.toValue == "新主题" }) }
    }

    @Test
    fun updateWithBlankThemeClearsIt() {
        stubBasics()
        val g = group("S1").copy(theme = "旧主题", capacityValue = 40.0, capacityUnit = "hour")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        val out = service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(theme = ""))
        assertNull(out.theme)
        verify { groupActivities.save(match<GroupActivity> { it.kind == "theme_changed" && it.toValue == null }) }
    }

    @Test
    fun updateCapacityRecordsActivity() {
        stubBasics()
        val g = group("S1").copy(capacityValue = 40.0, capacityUnit = "hour")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        val out = service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(capacityValue = 5.0, capacityUnit = "day"))
        assertEquals(5.0, out.capacityValue)
        assertEquals("day", out.capacityUnit)
        verify { groupActivities.save(match<GroupActivity> { it.kind == "capacity_changed" && it.fromValue == "40.0hour" && it.toValue == "5.0day" }) }
    }

    @Test
    fun updateRejectsIllegalCapacityUnit() {
        stubBasics()
        val g = group("S1")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(capacityUnit = "week"))
        }
    }

    @Test
    fun startActionRecordsThemeAndCapacity() {
        stubBasics()
        val g = group("S1", status = "planned")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(g)
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE

        val out =
            service.action(
                "CHE",
                g.objectId!!,
                "start",
                ItemGroupService.GroupActionRequest(theme = " 新主题 ", capacityValue = 120.0, capacityUnit = "hour"),
            )
        assertEquals("active", out.status)
        assertEquals("新主题", out.theme)
        assertEquals(120.0, out.capacityValue)
        verify { groupActivities.save(match<GroupActivity> { it.kind == "theme_changed" }) }
        verify { groupActivities.save(match<GroupActivity> { it.kind == "capacity_changed" && it.toValue == "120.0hour" }) }
    }

    @Test
    fun startActionWithoutFieldsWritesNoActivity() {
        stubBasics()
        val g = group("S1", status = "planned")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(g)
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE

        val out = service.action("CHE", g.objectId!!, "start", ItemGroupService.GroupActionRequest())
        assertNull(out.theme)
        assertNull(out.capacityValue)
        verify(exactly = 0) { groupActivities.save(match<GroupActivity> { it.kind == "theme_changed" || it.kind == "capacity_changed" }) }
        assertTrue(out.capacityUnit == null)
    }
}
