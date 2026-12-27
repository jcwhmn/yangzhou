package yangzhou.api.business.nomination

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.general.event.PostCommitEffects
import yangzhou.persistence.Nomination
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.NominationRepository
import java.time.Clock
import java.util.UUID

/**
 * spec 0422 §6.8 / 0428 §3(YPJ-660):提名作废单点。
 * 只依赖仓储 + 提交后副作用(不依赖 MemberService,避免与提名切片成环),
 * 供 ItemService(终态 / 软删子树)、MemberService(成员停用)、ProjectMemberService(移出项目)复用;
 * 「到期」仍走 [NominationService] 的惰性路径——本类只管非时间原因的作废。
 */
@Service
class NominationCleanup(
    private val nominations: NominationRepository,
    private val items: ItemRepository,
    private val members: MemberRepository,
    private val definitions: AttributeDefinitionRepository,
    private val effects: PostCommitEffects,
    private val clock: Clock,
) {
    /** 票转终态 / 软删(整棵子树):一次批量条件 UPDATE,逐行留痕并通知提名者。 */
    @Transactional
    fun cancelForItems(
        itemObjectIds: Collection<UUID>,
        reason: String,
        actorId: UUID?,
    ) {
        if (itemObjectIds.isEmpty()) return
        val rows = nominations.findPendingByItemObjectIdIn(itemObjectIds)
        if (rows.isEmpty()) return
        nominations.cancelAllPendingByItemObjectIdIn(itemObjectIds, reason, clock.instant())
        // 批量 UPDATE 已把命中行落 cancelled,这里只补留痕与通知(逐行再走条件 UPDATE 会恒 0 行)
        rows.forEach { notifyCancelled(it, reason, notifyNominee = false, actorId = actorId) }
    }

    /**
     * 成员停用(spec 0428 §3):作为被提名者 → `nominee_disabled`(通知提名者);
     * 作为提名者 → `nominator_removed`(通知被提名者——提名者已不可用,由对方知情并重提)。
     */
    @Transactional
    fun cancelForMember(
        memberObjectId: UUID,
        actorId: UUID?,
    ) {
        nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(memberObjectId, "pending")
            .forEach { cancel(it, "nominee_disabled", notifyNominee = false, actorId) }
        nominations.findByNominatorMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(memberObjectId, "pending")
            .forEach { cancel(it, "nominator_removed", notifyNominee = true, actorId) }
    }

    /** 成员移出项目:只作废**本项目内**由他发起的 pending(通知被提名者)。 */
    @Transactional
    fun cancelForNominatorInProject(
        memberObjectId: UUID,
        projectObjectId: UUID,
        actorId: UUID?,
    ) {
        nominations
            .findPendingByNominatorInProject(memberObjectId, projectObjectId)
            .forEach { cancel(it, "nominator_removed", notifyNominee = true, actorId) }
    }

    /** 条件 UPDATE 命中才留痕/通知(并发多路命中只落一次)。 */
    private fun cancel(
        row: Nomination,
        reason: String,
        notifyNominee: Boolean,
        actorId: UUID?,
    ) {
        if (nominations.cancelIfPending(row.objectId, reason, clock.instant()) == 0) return
        notifyCancelled(row, reason, notifyNominee, actorId)
    }

    private fun notifyCancelled(
        row: Nomination,
        reason: String,
        notifyNominee: Boolean,
        actorId: UUID?,
    ) {
        val item = items.findByObjectId(row.itemObjectId) ?: return
        effects.activity(item.objectId!!, "nomination_cancelled", null, memberName(row.nomineeMemberObjectId), actorId, reason)
        val recipient = if (notifyNominee) row.nomineeMemberObjectId else row.nominatorMemberObjectId
        effects.nominationCancelled(item, actorId, recipient, roleKeyOf(row), row.objectId, reason)
    }

    private fun memberName(memberObjectId: UUID): String = members.findByObjectId(memberObjectId)?.displayName ?: memberObjectId.toString()

    private fun roleKeyOf(row: Nomination): String = definitions.findAllByObjectIdIn(listOf(row.roleObjectId)).firstOrNull()?.name ?: "?"
}
