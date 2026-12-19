package yangzhou.api.business.favorite

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.project.ProjectService
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Favorite
import yangzhou.persistence.repository.FavoriteRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/** V9-S2 收藏(服务端存储,跨浏览器/重装持久;V9-Q12)。 */
@Service
class FavoriteService(
    private val favorites: FavoriteRepository,
    private val projects: ProjectRepository,
    private val memberService: MemberService,
    private val projectService: ProjectService,
    private val projectGuard: ProjectGuard,
) {
    data class FavoriteDto(
        val projectId: UUID,
        val key: String,
        val name: String,
    )

    @Transactional
    fun add(projectKey: String): FavoriteDto {
        projectGuard.requireMember(projectKey) // YPJ-443:非成员不得收藏任意项目
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val meId = memberService.current().objectId!!
        val pid = project.objectId!!
        if (!favorites.existsByMemberObjectIdAndProjectObjectId(meId, pid)) {
            favorites.save(Favorite(memberObjectId = meId, projectObjectId = pid))
        }
        return FavoriteDto(project.objectId, project.key, project.name)
    }

    @Transactional
    fun remove(projectKey: String) {
        val meId = memberService.current().objectId!!
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        favorites.findByMemberObjectIdAndProjectObjectId(meId, project.objectId!!)?.let { favorites.delete(it) }
    }

    /** YPJ-582 S3(spec 0348):项目页 chrome 只需要「本项目是否已收藏」,不必拉全量收藏列表。 */
    fun isFavorite(projectKey: String): Boolean {
        val meId = memberService.current().objectId!!
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        return favorites.existsByMemberObjectIdAndProjectObjectId(meId, project.objectId!!)
    }

    fun list(): List<FavoriteDto> {
        val meId = memberService.current().objectId!!
        val visible = projectService.visibleProjectObjectIds()
        return favorites.findByMemberObjectIdOrderByCreatedAtAsc(meId)
            .filter { visible == null || it.projectObjectId in visible } // 被驱逐项目的收藏行不删,重新入池自动恢复(spec 0183 §2.3)
            .mapNotNull { f ->
                projects.findByObjectId(f.projectObjectId)?.let { FavoriteDto(it.objectId, it.key, it.name) }
            }
    }
}
