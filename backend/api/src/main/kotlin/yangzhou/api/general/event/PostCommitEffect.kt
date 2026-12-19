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
}
