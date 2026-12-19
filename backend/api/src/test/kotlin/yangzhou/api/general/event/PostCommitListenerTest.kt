package yangzhou.api.general.event

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.item.ItemActivityLogger
import yangzhou.api.business.notification.NotificationService
import yangzhou.persistence.Item
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** YPJ-595(spec 0356):提交后副作用分发与失败语义(失败只记 WARN,不向上抛)。 */
class PostCommitListenerTest {
    private val notifications = mockk<NotificationService>(relaxed = true)
    private val activityLogger = mockk<ItemActivityLogger>(relaxed = true)
    private val listener = PostCommitListener(notifications, activityLogger)

    private val itemOid = UUID(0, 1)
    private val actorId = UUID(0, 5)
    private val item =
        Item(
            id = 1L,
            objectId = itemOid,
            projectObjectId = UUID(0, 100),
            number = 7,
            title = "任务",
            statusObjectId = UUID(0, 40),
            assigneeObjectId = UUID(0, 7),
        )

    @BeforeEach
    fun setup() {
        clearMocks(notifications, activityLogger)
    }

    @Nested
    inner class Dispatch {
        @Test
        fun `活动行走 ItemActivityLogger 原参`() {
            listener.on(PostCommitEffect.ActivityLog(itemOid, "assigned", "小王", "小李", actorId, "manual"))

            verify(exactly = 1) { activityLogger.log(itemOid, "assigned", "小王", "小李", actorId, "manual") }
        }

        @Test
        fun `认领与改派映射到对应通知`() {
            listener.on(PostCommitEffect.Claimed(item, actorId, "我"))
            listener.on(PostCommitEffect.Reassigned(item, actorId, UUID(0, 7), "小王", null))

            verify(exactly = 1) { notifications.notifyClaimed(item, actorId, "我") }
            verify(exactly = 1) { notifications.notifyReassigned(item, actorId, UUID(0, 7), "小王", null) }
        }

        @Test
        fun `指派、提示 actor、状态变更各映射到对应通知`() {
            listener.on(PostCommitEffect.Assigned(item, actorId, UUID(0, 7), "小王"))
            listener.on(PostCommitEffect.ActorNudge(item, actorId, "我", "小王"))
            listener.on(PostCommitEffect.StatusChanged(item, actorId, "To Do", "In Progress"))

            verify(exactly = 1) { notifications.notifyAssigned(item, actorId, UUID(0, 7), "小王") }
            verify(exactly = 1) { notifications.notifyActor(item, actorId, "我", "小王") }
            verify(exactly = 1) { notifications.notifyStatusChange(item, actorId, "To Do", "In Progress") }
        }
    }

    @Nested
    inner class FailureSemantics {
        @Test
        fun `通知写失败不抛出——业务已提交,只记 WARN`() {
            every { notifications.notifyClaimed(any(), any(), any()) } throws RuntimeException("db 掉了")

            listener.on(PostCommitEffect.Claimed(item, actorId, "我")) // 不抛 = 业务不受影响
        }

        @Test
        fun `活动行写失败同样吞掉`() {
            every { activityLogger.log(any(), any(), any(), any(), any(), any()) } throws RuntimeException("db 掉了")

            listener.on(PostCommitEffect.ActivityLog(itemOid, "claimed", null, "我", actorId, null))
        }
    }

    @Nested
    inner class Payload {
        @Test
        fun `载荷自带 itemObjectId,监听侧无需回查`() {
            val effect = PostCommitEffect.Claimed(item, actorId, "我")

            assertEquals(itemOid, effect.itemObjectId)
            assertNotNull(effect.item.objectId)
        }
    }
}
