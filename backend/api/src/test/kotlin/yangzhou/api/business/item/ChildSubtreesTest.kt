package yangzhou.api.business.item

import yangzhou.persistence.Item
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0247(YPJ-161):阻塞子树判定纯逻辑——只升"子树含非终态项"的直接子,已全终态的留在父下。 */
class ChildSubtreesTest {
    private val projectId: UUID = UUID.randomUUID()
    private val finalId: UUID = UUID.randomUUID()
    private val startId: UUID = UUID.randomUUID()
    private var nextNumber = 1

    private fun item(
        status: UUID,
        parent: UUID? = null,
    ): Item = Item(
        projectObjectId = projectId,
        number = nextNumber++,
        title = "n",
        parentObjectId = parent,
        statusObjectId = status,
    )

    private fun isFinal(id: UUID) = id == finalId

    @Test
    fun `无子条目时无阻塞`() {
        val parent = item(finalId)
        val other = item(startId)
        assertTrue(blockingChildren(listOf(parent, other), ::isFinal, parent.objectId).isEmpty())
    }

    @Test
    fun `全终态子树不阻塞（留在父下作历史）`() {
        val parent = item(startId)
        val child = item(finalId, parent.objectId)
        item(finalId, child.objectId) // 孙辈也 Done
        assertTrue(blockingChildren(listOf(parent, child), ::isFinal, parent.objectId).isEmpty())
    }

    @Test
    fun `直接子未完成即阻塞，计数含自身`() {
        val parent = item(startId)
        val child = item(startId, parent.objectId)
        val blocked = blockingChildren(listOf(parent, child), ::isFinal, parent.objectId)
        assertEquals(1, blocked.size)
        assertEquals(1, blocked[0].openCount)
    }

    @Test
    fun `子已终态但子孙未完成 → 该子树仍阻塞，计数只数开放项`() {
        val parent = item(startId)
        val child = item(finalId, parent.objectId)
        val grand1 = item(startId, child.objectId)
        val grand2 = item(startId, child.objectId)
        val blocked = blockingChildren(listOf(parent, child, grand1, grand2), ::isFinal, parent.objectId)
        assertEquals(listOf(child.objectId), blocked.map { it.item.objectId })
        assertEquals(2, blocked[0].openCount)
    }

    @Test
    fun `多层混合：只返回含开放项的直接子，按编号序`() {
        val parent = item(startId)
        val doneChild = item(finalId, parent.objectId)
        val openChild = item(startId, parent.objectId)
        val deepOpen = item(startId, doneChild.objectId)
        val blocked = blockingChildren(listOf(parent, doneChild, openChild, deepOpen), ::isFinal, parent.objectId)
        assertEquals(listOf(doneChild.objectId, openChild.objectId), blocked.map { it.item.objectId })
    }

    @Test
    fun `已删条目不在输入集内（调用方按 deletedAt 过滤）`() {
        val parent = item(startId)
        val child = item(startId, parent.objectId)
        assertTrue(blockingChildren(listOf(parent), ::isFinal, parent.objectId).isEmpty())
    }
}
