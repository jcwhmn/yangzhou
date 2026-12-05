package yangzhou.api.business.item

import yangzhou.persistence.Item
import java.util.UUID

/**
 * spec 0247(YPJ-161):父 item 完成处置——"含非终态项的子树"判定。
 * 纯函数,供 ItemService(严格校验+升顶层)与 GithubSyncService(自动完成留痕)共用。
 */
data class BlockingChild(
    val item: Item,
    /** 该子树内非终态 item 数(含自身) */
    val openCount: Int,
)

/**
 * 直接子中"自身或其任一后代非终态"者。已完成(整棵子树全终态)的直接子不返回——它们留在父下作历史。
 * @param isFinal statusObjectId → 是否终态
 */
fun blockingChildren(
    items: List<Item>,
    isFinal: (UUID) -> Boolean,
    parentId: UUID,
): List<BlockingChild> {
    val childrenByParent = items.filter { it.parentObjectId != null }.groupBy { it.parentObjectId!! }
    fun openCount(item: Item): Int {
        val own = if (isFinal(item.statusObjectId)) 0 else 1
        return own + (childrenByParent[item.objectId] ?: emptyList()).sumOf { openCount(it) }
    }
    return (childrenByParent[parentId] ?: emptyList())
        .map { BlockingChild(it, openCount(it)) }
        .filter { it.openCount > 0 }
        .sortedBy { it.item.number }
}
