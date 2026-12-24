package yangzhou.api.business.dependency

import io.mockk.mockk
import org.junit.jupiter.api.Nested
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-212(spec 0416)真值表纯函数部分:可达后继 BFS 序 + 防环;propagate 分支走 mockk。 */
class RescheduleServiceUnitTest {
    private val dependencies = mockk<ItemDependencyRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val activityLogger = mockk<yangzhou.api.business.item.ItemActivityLogger>(relaxed = true)
    private val notifications = mockk<yangzhou.api.business.notification.NotificationService>(relaxed = true)
    private val service = RescheduleService(dependencies, items, activityLogger, notifications)

    private fun id(n: Long) = UUID(0, n)

    @Nested
    inner class reachableSuccessors {
        @Test
        fun `链 A→B→C 从 A 出发取 B、C 按序`() {
            val edges = mapOf(id(1) to listOf(id(2)), id(2) to listOf(id(3)))
            assertEquals(listOf(id(2), id(3)), service.reachableSuccessors(id(1), edges))
        }

        @Test
        fun `菱形 A→B、A→C、B→D、C→D 不重复只取一次`() {
            val edges = mapOf(id(1) to listOf(id(2), id(3)), id(2) to listOf(id(4)), id(3) to listOf(id(4)))
            assertEquals(listOf(id(2), id(3), id(4)), service.reachableSuccessors(id(1), edges))
        }

        @Test
        fun `脏数据环 A→B→A 只平移一轮不穷举`() {
            val edges = mapOf(id(1) to listOf(id(2)), id(2) to listOf(id(1)))
            assertEquals(listOf(id(2)), service.reachableSuccessors(id(1), edges))
        }

        @Test
        fun `无后继边返回空`() {
            assertEquals(emptyList(), service.reachableSuccessors(id(1), emptyMap()))
        }

        @Test
        fun `孤支不混入——从 B 出发不含 A 的其它后继`() {
            val edges = mapOf(id(1) to listOf(id(2), id(3)), id(2) to listOf(id(4)))
            assertEquals(listOf(id(4)), service.reachableSuccessors(id(2), edges))
        }
    }

    private fun item(
        n: Long,
        start: java.time.LocalDateTime? = null,
        due: java.time.LocalDateTime? = null,
    ) = yangzhou.persistence.Item(
        id = n,
        objectId = id(n),
        projectObjectId = id(9),
        number = n.toInt(),
        title = "i-$n",
        statusObjectId = id(8),
        startDate = start,
        dueDate = due,
    )

    private val t = java.time.LocalDateTime.of(2026, 9, 10, 0, 0)

    @Nested
    inner class propagate {
        @Test
        fun `任一端 null 或无差值不联动`() {
            val trigger = item(1)
            assertEquals(emptyList(), service.propagate(trigger, null, t, null).shiftedNumbers)
            assertEquals(emptyList(), service.propagate(trigger, t, null, null).shiftedNumbers)
            assertEquals(emptyList(), service.propagate(trigger, t, t, null).shiftedNumbers)
        }

        @Test
        fun `已排期后继差值平移并留痕`() {
            val trigger = item(1, t, t.plusDays(1))
            val succ = item(2, t.plusDays(2), t.plusDays(3))
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(1))) } returns
                listOf(yangzhou.persistence.ItemDependency(objectId = id(7), itemObjectId = id(2), dependsOnItemObjectId = id(1)))
            io.mockk.every { items.findByObjectId(id(2)) } returns succ
            io.mockk.every { items.save(any()) } answers { firstArg() }

            val r = service.propagate(trigger, t, t.plusDays(1), id(5))
            assertEquals(listOf("2"), r.shiftedNumbers)
            io.mockk.verify {
                items.save(withArg { s -> require(s.startDate == t.plusDays(3) && s.dueDate == t.plusDays(4)) })
                activityLogger.log(id(2), "auto_rescheduled", any(), any(), id(5))
                notifications.notifyAutoRescheduled(any(), id(5), any(), any())
            }
        }

        @Test
        fun `仅 due 的后继只平移 due`() {
            val trigger = item(1, t, t)
            val succ = item(2, due = t.plusDays(3))
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(1))) } returns
                listOf(yangzhou.persistence.ItemDependency(objectId = id(7), itemObjectId = id(2), dependsOnItemObjectId = id(1)))
            io.mockk.every { items.findByObjectId(id(2)) } returns succ
            io.mockk.every { items.save(any()) } answers { firstArg() }

            val r = service.propagate(trigger, t, t.plusDays(1), id(5))
            assertEquals(listOf("2"), r.shiftedNumbers)
            io.mockk.verify {
                items.save(withArg { s -> require(s.startDate == null && s.dueDate == t.plusDays(4)) })
            }
        }

        @Test
        fun `仅 start 的后继只平移 start`() {
            val trigger = item(1, t, t)
            val succ = item(2, start = t.plusDays(2))
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(1))) } returns
                listOf(yangzhou.persistence.ItemDependency(objectId = id(7), itemObjectId = id(2), dependsOnItemObjectId = id(1)))
            io.mockk.every { items.findByObjectId(id(2)) } returns succ
            io.mockk.every { items.save(any()) } answers { firstArg() }

            val r = service.propagate(trigger, t, t.plusDays(1), id(5))
            assertEquals(listOf("2"), r.shiftedNumbers)
            io.mockk.verify {
                items.save(withArg { s -> require(s.startDate == t.plusDays(3) && s.dueDate == null) })
            }
        }

        @Test
        fun `脏数据环 A→B→A 只平移 B 一轮`() {
            val trigger = item(1, t, t)
            val b = item(2, t.plusDays(2), t.plusDays(3))
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(1))) } returns
                listOf(yangzhou.persistence.ItemDependency(objectId = id(7), itemObjectId = id(2), dependsOnItemObjectId = id(1)))
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(2))) } returns
                listOf(yangzhou.persistence.ItemDependency(objectId = id(8), itemObjectId = id(1), dependsOnItemObjectId = id(2)))
            io.mockk.every { items.findByObjectId(id(2)) } returns b
            io.mockk.every { items.save(any()) } answers { firstArg() }

            val r = service.propagate(trigger, t, t.plusDays(1), id(5))
            assertEquals(listOf("2"), r.shiftedNumbers)
        }

        @Test
        fun `未排期占位与脏数据环均跳过`() {
            val trigger = item(1, t, t)
            io.mockk.every { dependencies.findByDependsOnItemObjectIdIn(listOf(id(1))) } returns
                listOf(
                    yangzhou.persistence.ItemDependency(objectId = id(7), itemObjectId = id(2), dependsOnItemObjectId = id(1)),
                    yangzhou.persistence.ItemDependency(objectId = id(8), itemObjectId = id(3), dependsOnItemObjectId = id(1)),
                )
            io.mockk.every { items.findByObjectId(id(2)) } returns item(2) // 无日期占位
            io.mockk.every { items.findByObjectId(id(3)) } returns null // 脏数据:行存 item 删

            val r = service.propagate(trigger, t, t.plusDays(1), null)
            assertEquals(emptyList(), r.shiftedNumbers)
        }
    }
}
