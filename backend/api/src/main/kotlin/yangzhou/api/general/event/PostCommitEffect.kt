package yangzhou.api.general.event

import yangzhou.persistence.Item
import java.util.UUID

/**
 * YPJ-595(spec 0356):写事务提交后才执行的副作用载荷(通知 / 活动行)。
 * 载荷携带算好的值,监听侧不再读连接、不依赖已结束的事务。
 */
sealed interface PostCommitEffect {
    val itemObjectId: UUID

    /** 活动日志(与原 ItemActivityLogger.log 同参)。 */
    data class ActivityLog(
        override val itemObjectId: UUID,
        val kind: String,
        val oldValue: String?,
        val newValue: String?,
        val actorId: UUID?,
        val reason: String?,
    ) : PostCommitEffect

    data class Claimed(
        val item: Item,
        val actorId: UUID,
        val actorName: String,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class Assigned(
        val item: Item,
        val actorId: UUID,
        val assigneeId: UUID,
        val assigneeName: String,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class ActorNudge(
        val item: Item,
        val actorId: UUID,
        val actorName: String,
        val assigneeName: String,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class Reassigned(
        val item: Item,
        val actorId: UUID,
        val oldAssigneeId: UUID,
        val oldAssigneeName: String?,
        val newAssigneeName: String?,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class StatusChanged(
        val item: Item,
        val actorId: UUID,
        val fromStatusName: String?,
        val toStatusName: String,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    /** spec 0422 §6.4(YPJ-658):提名闭环四事件;通知 kind=nomination,newValue=提名 objectId 指针。 */
    data class NominationCreated(
        val item: Item,
        val actorId: UUID?,
        val nomineeId: UUID,
        val roleLabel: String,
        val nominationId: UUID,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class NominationAccepted(
        val item: Item,
        val actorId: UUID?,
        val nominatorId: UUID,
        val roleLabel: String,
        val nominationId: UUID,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    data class NominationDeclined(
        val item: Item,
        val actorId: UUID?,
        val nominatorId: UUID,
        val roleLabel: String,
        val nominationId: UUID,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    /** 作废/取消通知(recipient 按场景:cancel→nominee;accept 作废其它/认领作废→各提名者)。 */
    data class NominationCancelled(
        val item: Item,
        val actorId: UUID?,
        val recipientId: UUID,
        val roleLabel: String,
        val nominationId: UUID,
        val reason: String?,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    /** 惰性过期(接受时发现已过期,写库后通知提名者)。 */
    data class NominationExpired(
        val item: Item,
        val actorId: UUID?,
        val nominatorId: UUID,
        val roleLabel: String,
        val nominationId: UUID,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }

    /** spec 0428 §4(YPJ-660):无 owner 超时 → 提醒项目 lead 去提名(纯通知,不改任何状态)。 */
    data class NominationReminder(
        val item: Item,
        val leadId: UUID,
    ) : PostCommitEffect {
        override val itemObjectId: UUID get() = item.objectId!!
    }
}
