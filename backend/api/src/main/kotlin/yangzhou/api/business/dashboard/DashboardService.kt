package yangzhou.api.business.dashboard

import org.springframework.stereotype.Service
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.milestone.MilestoneService
import yangzhou.api.business.standup.StandupDto
import yangzhou.api.business.standup.StandupService
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/** 跨项目在途组:只含有途(active sprint / in_progress milestone)的项目。 */
data class LiveGroupDto(
    val projectKey: String,
    val sprints: List<LiveSprintDto>,
    val milestones: List<LiveMilestoneDto>,
)

data class LiveSprintDto(
    val sprintId: UUID,
    val name: String,
    val endDate: String?,
)

data class LiveMilestoneDto(
    val milestoneId: UUID,
    val name: String,
    val targetDate: String?,
    /** 北极星卡(US-M10):读同一 MilestoneDto,零新口径。 */
    val daysToTarget: Int? = null,
    val gateDone: Int? = null,
    val gateTotal: Int? = null,
)

data class DashboardDto(
    val standup: StandupDto,
    val live: List<LiveGroupDto>,
)

@Service
class DashboardService(
    private val projects: ProjectRepository,
    private val standupService: StandupService,
    private val groups: ItemGroupService,
    private val milestoneService: MilestoneService,
    private val projectGuard: ProjectGuard,
) {
    fun dashboard(): DashboardDto {
        // YPJ-443(spec 0284 §3.2.2):live 只聚合可见项目
        val visible = projectGuard.visibleProjectObjectIds()
        val candidates =
            if (visible == null) {
                projects.findAll()
            } else {
                projects.findAllByObjectIdIn(visible)
            }
        val live =
            candidates
                .filter { it.archivedAt == null }
                // YPJ-402:并发删项目时「枚举→按键重查」会 404(e2e 8 workers 实锤);该行丢弃,不拖垮整端点
                .mapNotNull { p ->
                    try {
                        liveRow(p)
                    } catch (e: yangzhou.api.error.NotFoundException) {
                        null
                    }
                }.filter { it.sprints.isNotEmpty() || it.milestones.isNotEmpty() }
        return DashboardDto(standup = standupService.standup(null), live = live)
    }

    private fun liveRow(p: yangzhou.persistence.Project): LiveGroupDto = LiveGroupDto(
        projectKey = p.key,
        sprints =
        groups
            .listLevel1Groups(p.key)
            .filter { it.status == "active" }
            .map { LiveSprintDto(it.groupId, it.name, it.endDate) },
        milestones =
        milestoneService
            .list(p.key)
            .filter { it.status == "in_progress" }
            .map {
                LiveMilestoneDto(
                    it.milestoneId,
                    it.name,
                    it.targetDate,
                    it.daysToTarget,
                    it.gateDone,
                    it.gateTotal,
                )
            },
    )
}
