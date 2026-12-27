package yangzhou.api.business.nomination

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.candidate.CandidateService
import yangzhou.api.business.item.PersonWipCounter
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.NominationRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID

/**
 * spec 0427(YPJ-659):技能提名候选(只排序不落笔)。
 * 排序/候选池复用 CandidateService(rankCandidates 直出);WIP 与开工闸共用 PersonWipCounter;GET 零写入。
 */
@Service
class NomineeService(
    private val items: ItemRepository,
    private val projects: ProjectRepository,
    private val definitions: AttributeDefinitionRepository,
    private val attributeService: AttributeService,
    private val candidateService: CandidateService,
    private val nominations: NominationRepository,
    private val projectGuard: ProjectGuard,
    private val wipCounter: PersonWipCounter,
) {
    data class NomineeDto(
        val rank: Int,
        val memberId: UUID,
        val displayName: String,
        val virtual: Boolean,
        val signal: String,
        val missingCount: Int,
        val totalDelta: Int,
        val verdicts: List<CandidateService.VerdictDto>,
        val wipCount: Int,
        val wipWarning: Boolean,
        val alreadyNominated: Boolean,
    )

    @Transactional(readOnly = true)
    fun nominees(
        itemId: UUID,
        roleKey: String,
    ): List<NomineeDto> {
        val item = items.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId)
        val project = projects.findByObjectId(item.projectObjectId) ?: throw NotFoundException("项目不存在")
        val trimmed = roleKey.trim()
        attributeService.ensureDefaultRoles(project.workspaceObjectId)
        val role =
            definitions.findByWorkspaceObjectIdAndKindAndName(project.workspaceObjectId, "role", trimmed)
                ?: throw BadRequestException("ROLE_NOT_FOUND:角色不存在:$trimmed")
        val pendingKeys =
            nominations
                .findByItemObjectIdAndStatus(itemId, "pending")
                .map { it.nomineeMemberObjectId to it.roleObjectId }
                .toSet()
        return candidateService.candidates(itemId).map { c ->
            val wipCount = wipCounter.countActive(item.projectObjectId, c.memberId)
            NomineeDto(
                rank = c.rank,
                memberId = c.memberId,
                displayName = c.displayName,
                virtual = c.virtual,
                signal = c.signal,
                missingCount = c.missingCount,
                totalDelta = c.totalDelta,
                verdicts = c.verdicts,
                wipCount = wipCount,
                wipWarning = wipCount > PersonWipCounter.PERSON_WIP_LIMIT,
                alreadyNominated = (c.memberId to role.objectId) in pendingKeys,
            )
        }
    }
}
