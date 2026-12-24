package yangzhou.api.business.dependency

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.item.ItemActivityLogger
import yangzhou.api.business.notification.NotificationService
import yangzhou.persistence.Item
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/**
 * YPJ-212(spec 0416):FS 依赖自动联动重排。
 * 前置 due 变更(Δ = 新 − 旧)→ 全部可达后继 start/due 差值平移,级联传播;
 * 环在建依赖时已拦(DependencyService),BFS visited 集防脏数据环死循环。
 * 未排期后继(start/due 双无)跳过——借锚机制已动态呈现,无值可移。
 */
@Service
class RescheduleService(
    private val dependencies: ItemDependencyRepository,
    private val items: ItemRepository,
    private val activityLogger: ItemActivityLogger,
    private val notifications: NotificationService,
) {
    data class RescheduleResult(val shiftedNumbers: List<String>)

    /**
     * 纯函数:从 trigger 出发沿前置→后继边可达的全部节点,BFS 序(确定性);LinkedHashSet 防环。
     * 单测真值表见 RescheduleServiceTest。
     */
    fun reachableSuccessors(
        triggerId: UUID,
        edges: Map<UUID, List<UUID>>,
    ): List<UUID> {
        val visited = LinkedHashSet<UUID>(setOf(triggerId))
        val queue = ArrayDeque<UUID>(listOf(triggerId))
        val order = mutableListOf<UUID>()
        while (queue.isNotEmpty()) {
            val front = queue.removeFirst()
            for (succ in edges[front].orEmpty()) {
                if (visited.add(succ)) {
                    queue.add(succ)
                    order.add(succ)
                }
            }
        }
        return order
    }

    /** due 变更联动入口:任一端为 null(清除)或无差值 → 不联动。返回被平移项编号(PATCH warnings 用)。 */
    @Transactional
    fun propagate(
        trigger: Item,
        oldDue: LocalDateTime?,
        newDue: LocalDateTime?,
        actorId: UUID?,
    ): RescheduleResult {
        if (oldDue == null || newDue == null || oldDue == newDue) return RescheduleResult(emptyList())
        val delta = Duration.between(oldDue, newDue)
        val visited = LinkedHashSet<UUID>(setOf(trigger.objectId!!))
        var frontier = listOf(trigger.objectId!!)
        val numbers = mutableListOf<String>()
        while (frontier.isNotEmpty()) {
            val rows = dependencies.findByDependsOnItemObjectIdIn(frontier)
            frontier = mutableListOf()
            for (row in rows) {
                val succId = row.itemObjectId
                if (!visited.add(succId)) continue // 脏数据环/多前置共享后继:只平移一次
                val succ = items.findByObjectId(succId) ?: continue
                if (succ.startDate == null && succ.dueDate == null) continue // 未排期占位:借锚已呈现,跳过
                val oldRange = "${succ.startDate ?: "—"} ~ ${succ.dueDate ?: "—"}"
                val shifted =
                    succ.copy(
                        startDate = succ.startDate?.plus(delta),
                        dueDate = succ.dueDate?.plus(delta),
                    )
                items.save(shifted)
                activityLogger.log(succId, "auto_rescheduled", oldRange, "${shifted.startDate ?: "—"} ~ ${shifted.dueDate ?: "—"}", actorId)
                notifications.notifyAutoRescheduled(shifted, actorId, oldRange, "${shifted.startDate ?: "—"} ~ ${shifted.dueDate ?: "—"}")
                numbers.add(succ.number.toString())
                frontier.add(succId) // 级联:被平移项成为下一层前置
            }
        }
        return RescheduleResult(numbers)
    }
}
