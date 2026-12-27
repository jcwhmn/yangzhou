package yangzhou.api.general.event

import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import yangzhou.persistence.Item
import java.util.UUID

/**
 * YPJ-595(spec 0356):写路径统一入口——业务事务内只发布载荷,通知/活动行由
 * [PostCommitListener] 在提交后执行(事务变短,锁持有时间下降)。
 */
@Component
class PostCommitEffects(
    private val publisher: ApplicationEventPublisher,
) {
    fun activity(
        itemObjectId: UUID,
        kind: String,
        oldValue: String?,
        newValue: String?,
        actorId: UUID?,
        reason: String? = null,
    ) = publisher.publishEvent(PostCommitEffect.ActivityLog(itemObjectId, kind, oldValue, newValue, actorId, reason))

    fun claimed(
        item: Item,
        actorId: UUID,
        actorName: String,
    ) = publisher.publishEvent(PostCommitEffect.Claimed(item, actorId, actorName))

    fun assigned(
        item: Item,
        actorId: UUID,
        assigneeId: UUID,
        assigneeName: String,
    ) = publisher.publishEvent(PostCommitEffect.Assigned(item, actorId, assigneeId, assigneeName))

    fun actorNudge(
        item: Item,
        actorId: UUID,
        actorName: String,
        assigneeName: String,
    ) = publisher.publishEvent(PostCommitEffect.ActorNudge(item, actorId, actorName, assigneeName))

    fun reassigned(
        item: Item,
        actorId: UUID,
        oldAssigneeId: UUID,
        oldAssigneeName: String?,
        newAssigneeName: String?,
    ) = publisher.publishEvent(PostCommitEffect.Reassigned(item, actorId, oldAssigneeId, oldAssigneeName, newAssigneeName))

    fun statusChanged(
        item: Item,
        actorId: UUID,
        fromStatusName: String?,
        toStatusName: String,
    ) = publisher.publishEvent(PostCommitEffect.StatusChanged(item, actorId, fromStatusName, toStatusName))

    fun nominationCreated(
        item: Item,
        actorId: UUID?,
        nomineeId: UUID,
        roleLabel: String,
        nominationId: UUID,
    ) = publisher.publishEvent(PostCommitEffect.NominationCreated(item, actorId, nomineeId, roleLabel, nominationId))

    fun nominationAccepted(
        item: Item,
        actorId: UUID?,
        nominatorId: UUID,
        roleLabel: String,
        nominationId: UUID,
    ) = publisher.publishEvent(PostCommitEffect.NominationAccepted(item, actorId, nominatorId, roleLabel, nominationId))

    fun nominationDeclined(
        item: Item,
        actorId: UUID?,
        nominatorId: UUID,
        roleLabel: String,
        nominationId: UUID,
    ) = publisher.publishEvent(PostCommitEffect.NominationDeclined(item, actorId, nominatorId, roleLabel, nominationId))

    fun nominationCancelled(
        item: Item,
        actorId: UUID?,
        recipientId: UUID,
        roleLabel: String,
        nominationId: UUID,
        reason: String? = null,
    ) = publisher.publishEvent(PostCommitEffect.NominationCancelled(item, actorId, recipientId, roleLabel, nominationId, reason))

    fun nominationExpired(
        item: Item,
        actorId: UUID?,
        nominatorId: UUID,
        roleLabel: String,
        nominationId: UUID,
    ) = publisher.publishEvent(PostCommitEffect.NominationExpired(item, actorId, nominatorId, roleLabel, nominationId))

    fun nominationReminder(
        item: Item,
        leadId: UUID,
    ) = publisher.publishEvent(PostCommitEffect.NominationReminder(item, leadId))
}
