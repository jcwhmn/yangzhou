package yangzhou.api.business.dashboard

import yangzhou.api.business.standup.StandupDto
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套。DashboardDto 引用 standup 包 DTO,与其余包不同批生成,手工补齐。 */
class DashboardDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 LiveSprintDto 逐字段赋值`() {
        val dto = LiveSprintDto(sprintId = sampleId, name = "V33", endDate = "2026-12-31")
        assertEquals(sampleId, dto.sprintId)
        assertEquals("V33", dto.name)
        assertEquals("2026-12-31", dto.endDate)
    }

    @Test
    fun `可空字段 LiveSprintDto endDate 接受 null`() {
        assertNull(LiveSprintDto(sprintId = sampleId, name = "V33", endDate = null).endDate)
    }

    @Test
    fun `缺省构造 LiveMilestoneDto 取默认值`() {
        val dto = LiveMilestoneDto(milestoneId = sampleId, name = "M1", targetDate = null)
        assertEquals(sampleId, dto.milestoneId)
        assertEquals("M1", dto.name)
        assertNull(dto.targetDate)
        assertNull(dto.daysToTarget)
        assertNull(dto.gateDone)
        assertNull(dto.gateTotal)
    }

    @Test
    fun `全量构造 LiveMilestoneDto 逐字段赋值`() {
        val dto =
            LiveMilestoneDto(
                milestoneId = sampleId,
                name = "M1",
                targetDate = "2026-12-31",
                daysToTarget = 28,
                gateDone = 3,
                gateTotal = 5,
            )
        assertEquals(sampleId, dto.milestoneId)
        assertEquals("M1", dto.name)
        assertEquals("2026-12-31", dto.targetDate)
        assertEquals(28, dto.daysToTarget)
        assertEquals(3, dto.gateDone)
        assertEquals(5, dto.gateTotal)
    }

    @Test
    fun `全量构造 LiveGroupDto 逐字段赋值`() {
        val sprint = LiveSprintDto(sprintId = sampleId, name = "V33", endDate = null)
        val milestone = LiveMilestoneDto(milestoneId = sampleId, name = "M1", targetDate = null)
        val dto = LiveGroupDto(projectKey = "YPJ", sprints = listOf(sprint), milestones = listOf(milestone))
        assertEquals("YPJ", dto.projectKey)
        assertEquals(listOf(sprint), dto.sprints)
        assertEquals(listOf(milestone), dto.milestones)
    }

    @Test
    fun `全量构造 DashboardDto 逐字段赋值`() {
        val standup = StandupDto(sampleId, "me", emptyList(), emptyList(), emptyList())
        val group = LiveGroupDto("YPJ", emptyList(), emptyList())
        val dto = DashboardDto(standup = standup, live = listOf(group))
        assertEquals(standup, dto.standup)
        assertEquals(listOf(group), dto.live)
        assertTrue(dto.live[0].sprints.isEmpty())
    }
}
