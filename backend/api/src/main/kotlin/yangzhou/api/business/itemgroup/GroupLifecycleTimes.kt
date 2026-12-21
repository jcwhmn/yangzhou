package yangzhou.api.business.itemgroup

import yangzhou.persistence.GroupStatusHistory
import java.time.Instant
import java.util.UUID

/**
 * YPJ-269(spec 0174):ItemGroup 生命周期时刻派生——公式与 item 侧 LifecycleTimes(YPJ-132/0150)逐字同构:
 * startedAt=当前轮起点(0262/YPJ-377 修订;回退待办为 null);completedAt=当前轮口径(0377/YPJ-635 修订:最后一条 history 的 to ∈ finalIds 才算完成,重开未再完成 → null)。
 * 组侧独立实现而非泛化 item 签名(spec 0174 否决记录:动 item 4 个调用点零行为收益);
 * 两侧公式漂移时以 LifecycleTimes 注释为准双向锚定。
 */
object GroupLifecycleTimes {
    /** 当前轮起点:迁出 START 或从 FINAL 重开;当前停 START(回退)则 null。`from` 缺失按前一条 to 推断。 */
    fun startedAt(
        histories: List<GroupStatusHistory>,
        startIds: Set<UUID>,
        finalIds: Set<UUID>,
    ): Instant? {
        if (histories.isEmpty() || histories.last().toGroupStatusObjectId in startIds) return null
        var origin: Instant? = null
        var prevTo: UUID? = null
        for (h in histories) {
            val from = h.fromGroupStatusObjectId ?: prevTo
            if (from != null && (from in startIds || from in finalIds)) origin = h.createdAt
            prevTo = h.toGroupStatusObjectId
        }
        return origin ?: histories.first().createdAt
    }

    /** 0377(YPJ-635):当前轮口径,与 item 侧同改(两侧公式漂移时以 LifecycleTimes 注释为准双向锚定)。 */
    fun completedAt(
        histories: List<GroupStatusHistory>,
        finalIds: Set<UUID>,
    ): Instant? = histories.lastOrNull()?.takeIf { it.toGroupStatusObjectId in finalIds }?.createdAt
}
