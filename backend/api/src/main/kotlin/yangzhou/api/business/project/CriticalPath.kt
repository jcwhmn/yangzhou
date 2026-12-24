package yangzhou.api.business.project

import java.util.PriorityQueue
import java.util.UUID

/**
 * YPJ-211(spec 0415):甘特关键路径——依赖图(FS 边)上节点时长之和的最长路。
 * 纯函数:输入节点(id/时长小时/行序)与边(from=前置,to=后继);返回按路径顺序的 itemId(空=无关键路径)。
 * 环防御:Kahn 拓扑排序,环上节点与入环边不参与(依赖 API 无环校验,防御不报错);
 * 并列先取链更长(节点数多,零时长尾不丢),再按行序取先出现者(确定性)。无有效边或最大时长 <= 0 → 空。
 */
object CriticalPath {
    data class Node(val id: UUID, val durationHours: Double, val index: Int)

    data class Edge(val fromId: UUID, val toId: UUID)

    fun compute(
        nodes: List<Node>,
        edges: List<Edge>,
    ): List<UUID> {
        val byId = nodes.associateBy { it.id }
        val validEdges =
            edges
                .filter { it.fromId in byId && it.toId in byId && it.fromId != it.toId }
                .distinctBy { it.fromId to it.toId }
        if (validEdges.isEmpty()) return emptyList()

        val succs = mutableMapOf<UUID, MutableList<UUID>>()
        val preds = mutableMapOf<UUID, MutableList<UUID>>()
        for (e in validEdges) {
            succs.getOrPut(e.fromId) { mutableListOf() }.add(e.toId)
            preds.getOrPut(e.toId) { mutableListOf() }.add(e.fromId)
        }
        val indeg = byId.keys.associateWith { preds[it]?.size ?: 0 }.toMutableMap()
        // 行序优先队列 → 拓扑序确定性
        val queue = PriorityQueue<UUID>(compareBy { byId.getValue(it).index })
        indeg.filterValues { it == 0 }.keys.forEach { queue.add(it) }
        val topo = mutableListOf<UUID>()
        while (queue.isNotEmpty()) {
            val u = queue.poll()
            topo.add(u)
            succs[u].orEmpty().forEach { v ->
                val left = indeg.getValue(v) - 1
                indeg[v] = left
                if (left == 0) queue.add(v)
            }
        }

        val dist = mutableMapOf<UUID, Double>()
        val pred = mutableMapOf<UUID, UUID?>()
        val len = mutableMapOf<UUID, Int>()
        // topo 中所有前置都已先算(dist 必在);并列先链更长,再行序靠前者
        val pick =
            compareBy<UUID> { dist.getValue(it) }
                .thenBy { len.getValue(it) }
                .thenByDescending { byId.getValue(it).index }
        for (v in topo) {
            val best = preds[v].orEmpty().filter { it in dist }.maxWithOrNull(pick)
            val d = byId.getValue(v).durationHours
            dist[v] = d + (best?.let { dist.getValue(it) } ?: 0.0)
            len[v] = 1 + (best?.let { len.getValue(it) } ?: 0)
            pred[v] = best
        }
        if (topo.isEmpty()) return emptyList()
        val end = topo.maxWithOrNull(pick) ?: return emptyList()
        if (dist.getValue(end) <= 0.0) return emptyList()
        val path = mutableListOf<UUID>()
        var cur: UUID? = end
        while (cur != null) {
            path.add(cur)
            cur = pred[cur]
        }
        return path.reversed()
    }
}
