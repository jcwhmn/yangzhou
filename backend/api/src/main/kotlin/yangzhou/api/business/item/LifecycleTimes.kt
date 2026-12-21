package yangzhou.api.business.item

import yangzhou.persistence.ItemStatusHistory
import java.time.Instant
import java.util.UUID

/**
 * YPJ-132(spec 0171):Item 生命周期时刻派生——唯一公式出口,与甘特 0150 口径逐字一致
 * (actualStart=当前轮起点;actualEnd=最近一次迁入 FINAL,YPJ-245 校准)。
 * C 案纯派生:不落列,读侧实时算;调用方批量取 history 后内存分组传入。
 * 0262(YPJ-377):startedAt 由「首次迁出 START」修订为「当前轮起点」——回退待办后为 null,
 * 甘特实际条不再被历史轮拉宽;历史轮区间改由 [prevSegments] 供 Hover 展示。
 *
 * 轮次边界 = 迁出 START,或从 FINAL 迁出(重开)。仅看「迁出 START」会把已完成轮当成同一轮
 * (FINAL 不是 START),重开后起点会退回到上一轮,故必须把 FINAL 出边也算作新一轮开始。
 * `from` 缺失(旧数据/测试桩)时按前一条记录的 `to` 推断。
 */
object LifecycleTimes {
    /** 当前轮起点;当前停在 START(回退待办)则 null。直建 ACTIVE(from=null)回落首条记录。 */
    fun startedAt(
        histories: List<ItemStatusHistory>,
        startIds: Set<UUID>,
        finalIds: Set<UUID>,
    ): Instant? {
        if (histories.isEmpty() || histories.last().toStatusObjectId in startIds) return null
        var origin: Instant? = null
        var prevTo: UUID? = null
        for (h in histories) {
            val from = h.fromStatusObjectId ?: prevTo
            if (from != null && (from in startIds || from in finalIds)) origin = h.createdAt
            prevTo = h.toStatusObjectId
        }
        return origin ?: histories.first().createdAt
    }

    /** 已闭合轮次 [轮起点, 结束点];结束 = 迁回 START 或迁入 FINAL。当前未闭合轮不计。 */
    fun prevSegments(
        histories: List<ItemStatusHistory>,
        startIds: Set<UUID>,
        finalIds: Set<UUID>,
    ): List<Pair<Instant, Instant>> {
        val out = mutableListOf<Pair<Instant, Instant>>()
        var open: Instant? = null
        var prevTo: UUID? = null
        for ((i, h) in histories.withIndex()) {
            val from = h.fromStatusObjectId ?: prevTo
            val endsRound = h.toStatusObjectId in startIds || h.toStatusObjectId in finalIds
            val startsRound =
                (from != null && (from in startIds || from in finalIds)) || (i == 0 && !endsRound) // 直建 ACTIVE:首条即开轮
            if (startsRound && !endsRound) {
                open = h.createdAt
            } else if (endsRound && open != null) {
                out += open to h.createdAt
                open = null
            }
            prevTo = h.toStatusObjectId
        }
        return out
    }

    /** 0377(YPJ-635):当前轮口径——最后一条 history 的 to ∈ finalIds 才算完成(重开未再完成 → null,与 startedAt 对称)。 */
    fun completedAt(
        histories: List<ItemStatusHistory>,
        finalIds: Set<UUID>,
    ): Instant? = histories.lastOrNull()?.takeIf { it.toStatusObjectId in finalIds }?.createdAt
}
