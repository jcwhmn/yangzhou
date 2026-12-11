package yangzhou.api.business.dashboard

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.milestone.MilestoneService
import yangzhou.api.business.standup.StandupDto
import yangzhou.api.business.standup.StandupService
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-89 单测补齐:DashboardService(只含有途项目:active sprint 或 in_progress milestone)。 */
class DashboardServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val standupService = mockk<StandupService>(relaxed = true)
    private val groups = mockk<ItemGroupService>(relaxed = true)
    private val milestoneService = mockk<MilestoneService>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val service = DashboardService(projects, standupService, groups, milestoneService, projectGuard)

    private val live = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    private val archived =
        Project(
            id = 2L,
            objectId = UUID(0, 2),
            workspaceObjectId = UUID(0, 9),
            key = "OLD",
            name = "OLD",
            archivedAt = java.time.Instant.now(),
        )

    @BeforeEach
    fun setup() {
        clearMocks(projects, standupService, groups, milestoneService, projectGuard)
        every { projectGuard.visibleProjectObjectIds() } returns null
        every { projects.findAll() } returns listOf(live, archived)
        every { standupService.standup(null) } returns StandupDto(UUID.randomUUID(), "me", emptyList(), emptyList(), emptyList())
    }

    @Test
    fun activeSprintMakesProjectLive() {
        every { groups.listLevel1Groups("CHE") } returns
            listOf(
                ItemGroupService.GroupDto(UUID.randomUUID(), "sprint", "V24", "active", null, null),
                ItemGroupService.GroupDto(UUID.randomUUID(), "sprint", "V23", "completed", null, null),
            )
        every { milestoneService.list("CHE") } returns emptyList()
        every { groups.listLevel1Groups("OLD") } returns emptyList()
        every { milestoneService.list("OLD") } returns emptyList()
        val dto = service.dashboard()
        assertEquals(listOf("CHE"), dto.live.map { it.projectKey })
        assertEquals(listOf("V24"), dto.live[0].sprints.map { it.name }) // 非 active 被滤掉
    }

    @Test
    fun inProgressMilestoneAloneMakesProjectLive() {
        every { groups.listLevel1Groups(any()) } returns emptyList()
        every { milestoneService.list("CHE") } returns
            listOf(
                MilestoneService.MilestoneDto(milestoneId = UUID.randomUUID(), name = "M1", status = "in_progress", targetDate = "2026-11-01"),
                MilestoneService.MilestoneDto(milestoneId = UUID.randomUUID(), name = "M0", status = "completed", targetDate = null),
            )
        every { milestoneService.list("OLD") } returns emptyList()
        val dto = service.dashboard()
        assertEquals(listOf("CHE"), dto.live.map { it.projectKey })
        assertEquals(listOf("M1"), dto.live[0].milestones.map { it.name })
    }

    @Test
    fun idleProjectsDropped() {
        every { groups.listLevel1Groups(any()) } returns emptyList()
        every { milestoneService.list(any()) } returns emptyList()
        assertTrue(service.dashboard().live.isEmpty())
    }

    @Test
    fun `并发删项目——重查 404 的行丢弃,不拖垮整端点(YPJ-402)`() {
        every { groups.listLevel1Groups("CHE") } throws yangzhou.api.error.NotFoundException("项目不存在:CHE")
        every { groups.listLevel1Groups("OLD") } returns emptyList()
        every { milestoneService.list(any()) } returns emptyList()
        assertTrue(service.dashboard().live.isEmpty())
    }

    @Test
    fun `一行 404 只丢该行,其余项目照常入图(YPJ-402)`() {
        val another = Project(id = 3L, objectId = UUID(0, 3), workspaceObjectId = UUID(0, 9), key = "NEW", name = "NEW")
        every { projects.findAll() } returns listOf(live, another)
        every { groups.listLevel1Groups("CHE") } throws yangzhou.api.error.NotFoundException("项目不存在:CHE")
        every { groups.listLevel1Groups("NEW") } returns
            listOf(ItemGroupService.GroupDto(UUID.randomUUID(), "sprint", "V9", "active", null, null))
        every { milestoneService.list(any()) } returns emptyList()
        assertEquals(listOf("NEW"), service.dashboard().live.map { it.projectKey })
    }

    @Test
    fun `YPJ-443——live 只聚合可见项目`() {
        every { projectGuard.visibleProjectObjectIds() } returns setOf(UUID(0, 1)) // 仅 CHE 可见
        every { projects.findAllByObjectIdIn(setOf(UUID(0, 1))) } returns listOf(live)
        every { groups.listLevel1Groups("CHE") } returns
            listOf(ItemGroupService.GroupDto(UUID.randomUUID(), "sprint", "V9", "active", null, null))
        every { milestoneService.list(any()) } returns emptyList()
        assertEquals(listOf("CHE"), service.dashboard().live.map { it.projectKey })
    }
}
