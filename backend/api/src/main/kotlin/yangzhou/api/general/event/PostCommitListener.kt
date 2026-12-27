package yangzhou.api.general.event

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import yangzhou.api.business.item.ItemActivityLogger
import yangzhou.api.business.notification.NotificationService

/**
 * YPJ-595(spec 0356):提交后副作用执行器。
 *
 * 有意取舍:业务已提交,通知/活动行写失败**不回滚业务**,只记 WARN(票面 §失败语义)。
 * 事务回滚时本监听器不触发 → 回滚即无通知(spec 0356 §3 断言)。
 */
@Component
class PostCommitListener(
    private val notifications: NotificationService,
    private val activityLogger: ItemActivityLogger,
) {
    private val log = LoggerFactory.getLogger(PostCommitListener::class.java)

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(effect: PostCommitEffect) {
        runCatching { apply(effect) }
            .onFailure {
                log.warn(
                    "提交后副作用失败(业务不回滚) effect={} item={}",
                    effect::class.simpleName,
                    effect.itemObjectId,
                    it,
                )
            }
    }

    private fun apply(effect: PostCommitEffect) {
        when (effect) {
            is PostCommitEffect.ActivityLog ->
                activityLogger.log(
                    effect.itemObjectId,
                    effect.kind,
                    effect.oldValue,
                    effect.newValue,
                    effect.actorId,
                    effect.reason,
                )
            is PostCommitEffect.Claimed -> notifications.notifyClaimed(effect.item, effect.actorId, effect.actorName)
            is PostCommitEffect.Assigned ->
                notifications.notifyAssigned(effect.item, effect.actorId, effect.assigneeId, effect.assigneeName)
            is PostCommitEffect.ActorNudge ->
                notifications.notifyActor(effect.item, effect.actorId, effect.actorName, effect.assigneeName)
            is PostCommitEffect.StatusChanged ->
                notifications.notifyStatusChange(
                    effect.item,
                    effect.actorId,
                    effect.fromStatusName,
                    effect.toStatusName,
                )
            is PostCommitEffect.Reassigned ->
                notifications.notifyReassigned(
                    effect.item,
                    effect.actorId,
                    effect.oldAssigneeId,
                    effect.oldAssigneeName,
                    effect.newAssigneeName,
                )
            is PostCommitEffect.NominationCreated ->
                notifications.notifyNomination(effect.item, effect.nomineeId, effect.actorId, effect.roleLabel, effect.nominationId)
            is PostCommitEffect.NominationAccepted ->
                notifications.notifyNomination(effect.item, effect.nominatorId, effect.actorId, effect.roleLabel, effect.nominationId)
            is PostCommitEffect.NominationDeclined ->
                notifications.notifyNomination(effect.item, effect.nominatorId, effect.actorId, effect.roleLabel, effect.nominationId)
            is PostCommitEffect.NominationCancelled ->
                notifications.notifyNomination(effect.item, effect.recipientId, effect.actorId, effect.roleLabel, effect.nominationId)
            is PostCommitEffect.NominationExpired ->
                notifications.notifyNomination(effect.item, effect.nominatorId, effect.actorId, effect.roleLabel, effect.nominationId)
            is PostCommitEffect.NominationReminder ->
                notifications.notifyNominationReminder(effect.item, effect.leadId)
        }
    }
}
