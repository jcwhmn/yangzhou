package yangzhou.api.business.dependency

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.repository.ItemDependencyRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-86 单测补齐:DependencyService 全分支(含成环 BFS 与 blocked 聚合)。 */
class DependencyServiceUnitTest {
    private val dependencies = mockk<ItemDependencyRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)
    private val service = DependencyService(dependencies, items, projects, statuses, mockk(relaxed = true), mockk(relaxed = true), memberService)

    private val projA = UUID(0, 1)
    private val projB = UUID(0, 2)
    private val projectA = Project(id = 1L, objectId = projA, workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")

    private fun item(
        id: Long?,
        number: Int,
        project: UUID = projA,
        status: Status,
    ) = Item(
        id = id,
        objectId = id?.let { UUID(0, it) } ?: UUID.randomUUID(),
        projectObjectId = project,
        number = number,
        title = "item-$number",
        statusObjectId = status.objectId,
    )

    private fun status(
        name: String,
        final: Boolean = false,
        position: Int = 0,
    ) = Status(
        projectObjectId = projA,
        name = name,
        statusType = if (final) yangzhou.persistence.StatusType.FINAL else yangzhou.persistence.StatusType.ACTIVE,
        position = position,
    )

    @BeforeEach
    fun setup() {
        clearMocks(dependencies, items, projects, statuses)
        every { projects.findByObjectId(any()) } returns (projectA)
        every { memberService.current() } returns
            yangzhou.persistence.Member(
                objectId = UUID(0, 5),
                workspaceObjectId = UUID(0, 9),
                username = "me",
                passwordHash = null,
                displayName = "me",
            )
    }

    @Nested
    inner class Add {
        @Test
        fun selfDependencyRejected() {
            val id = UUID.randomUUID()
            assertFailsWith<BadRequestException> { service.add(id, id) }
        }

        @Test
        fun missingItemRejected() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.add(UUID.randomUUID(), UUID.randomUUID()) }
        }

        @Test
        fun missingTargetRejected() {
            val a = item(1L, 1, status = status("To Do"))
            every { items.findByObjectId(any()) } returns null
            every { items.findByObjectId(a.objectId) } returns a
            assertFailsWith<BadRequestException> { service.add(a.objectId, UUID.randomUUID()) }
        }

        @Test
        fun crossProjectRejected() {
            val a = item(1L, 1, status = status("To Do"))
            val b = item(2L, 2, project = projB, status = status("To Do"))
            every { items.findByObjectId(a.objectId) } returns a
            every { items.findByObjectId(b.objectId) } returns b
            assertFailsWith<BadRequestException> { service.add(a.objectId, b.objectId) }
        }

        @Test
        fun duplicateRejected() {
            val a = item(1L, 1, status = status("To Do"))
            val b = item(2L, 2, status = status("To Do"))
            every { items.findByObjectId(a.objectId) } returns a
            every { items.findByObjectId(b.objectId) } returns b
            every { dependencies.existsByItemObjectIdAndDependsOnItemObjectId(UUID(0, 1), UUID(0, 2)) } returns true
            assertFailsWith<ConflictException> { service.add(a.objectId, b.objectId) }
        }

        @Test
        fun cycleRejected() {
            // 已有 b→a;再加 a→b 成环
            val a = item(1L, 1, status = status("To Do"))
            val b = item(2L, 2, status = status("To Do"))
            every { items.findByObjectId(a.objectId) } returns a
            every { items.findByObjectId(b.objectId) } returns b
            every { dependencies.existsByItemObjectIdAndDependsOnItemObjectId(UUID(0, 1), UUID(0, 2)) } returns false
            every { dependencies.findByDependsOnItemObjectId(UUID(0, 1)) } returns
                listOf(ItemDependency(itemObjectId = UUID(0, 2), dependsOnItemObjectId = UUID(0, 1)))
            assertFailsWith<BadRequestException> { service.add(a.objectId, b.objectId) }
        }

        @Test
        fun acyclicSavedWithTargetFields() {
            val open = status("To Do")
            val a = item(1L, 1, status = open)
            val b = item(2L, 2, status = open)
            every { items.findByObjectId(a.objectId) } returns a
            every { items.findByObjectId(b.objectId) } returns b
            every { dependencies.existsByItemObjectIdAndDependsOnItemObjectId(UUID(0, 1), UUID(0, 2)) } returns false
            every { dependencies.findByDependsOnItemObjectId(UUID(0, 1)) } returns emptyList()
            every { dependencies.save(any()) } answers { firstArg() }
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open)
            val dto = service.add(a.objectId, b.objectId)
            assertEquals("CHE-2", dto.number)
            assertEquals("To Do", dto.statusName)
            assertFalse(dto.final)
        }
    }

    @Nested
    inner class ListRefs {
        @Test
        fun blockedAggregatesUnfinishedDeps() {
            val open = status("To Do")
            val done = status("Done", final = true)
            val a = item(1L, 1, status = open)
            every { items.findByObjectId(a.objectId) } returns a
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open, done)
            every { dependencies.findByItemObjectId(UUID(0, 1)) } returns
                listOf(
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 2)), // 未终态 → 阻塞
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 3)), // 终态 → 不阻塞
                )
            // YPJ-590(spec 0353 §4-3):被依赖 item 一次批量,不再逐条直查
            every { items.findAllByObjectIdIn(any()) } returns listOf(item(2L, 2, status = open), item(3L, 3, status = done))
            val result = service.list(a.objectId)
            assertTrue(result.blocked)
            assertEquals(2, result.dependencies.size)
            assertEquals(listOf(false, true), result.dependencies.map { it.final })
            verify(exactly = 1) { items.findAllByObjectIdIn(any()) }
            verify(exactly = 0) { items.findByObjectId(UUID(0, 2)) }
            verify(exactly = 0) { items.findByObjectId(UUID(0, 3)) }
        }

        @Test
        fun missingItemRejected() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.list(UUID.randomUUID()) }
        }
    }

    @Nested
    inner class Remove {
        @Test
        fun missingRowRejected() {
            every { dependencies.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.remove(UUID.randomUUID()) }
        }

        @Test
        fun rowDeleted() {
            val row = ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 2))
            every { dependencies.findByObjectId(row.objectId) } returns row
            service.remove(row.objectId)
            io.mockk.verify { dependencies.delete(row) }
        }
    }

    @Nested
    inner class BlockedItemObjectIds {
        @Test
        fun unfinishedTargetBlocksDependent() {
            val open = status("To Do")
            val done = status("Done", final = true)
            val a = item(1L, 1, status = open)
            val b = item(2L, 2, status = done)
            val c = item(3L, 3, status = open)
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projA) } returns listOf(a, b, c)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open, done)
            // a 依赖未终态 c → a 阻塞;b 依赖未终态 target 但 target 不在项目 → 不计;a 依赖 b(终态)→ 不阻塞
            every { dependencies.findByItemObjectIdIn(listOf(UUID(0, 1), UUID(0, 2), UUID(0, 3))) } returns
                listOf(
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 3)),
                    ItemDependency(itemObjectId = UUID(0, 2), dependsOnItemObjectId = UUID(0, 99)),
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 2)),
                )
            assertEquals(setOf(UUID(0, 1)), service.blockedItemObjectIds(projA))
        }
    }

    @Nested
    inner class PredecessorAnchors {
        @Test
        fun `逐目标取最晚前置锚——due 优先,start 退位,无时间或缺前置跳过`() {
            val open = status("Open")
            val a = item(1, 1, status = open).copy(dueDate = java.time.LocalDateTime.parse("2026-03-01T00:00"))
            val b = item(2, 2, status = open).copy(startDate = java.time.LocalDateTime.parse("2026-02-01T00:00"))
            val c = item(3, 3, status = open)
            val target = item(4, 4, status = open)
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projA) } returns listOf(a, b, c, target)
            every { dependencies.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = a.objectId!!),
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = b.objectId!!),
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = c.objectId!!),
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = UUID(0, 99)),
                )

            val anchors = service.predecessorAnchors(projA)

            assertEquals(java.time.LocalDateTime.parse("2026-03-01T00:00"), anchors[target.objectId])
            assertEquals(1, anchors.size)
        }
    }

    @Nested
    inner class BlockedByMap {
        // YPJ-472(spec 0290 §2.2):item → 未完成前置编号;终态前置/不在项目的前置跳过

        @Test
        fun `混合前置——只留未终态编号,终态与缺失目标跳过`() {
            val open = status("Open", position = 0)
            val done = status("Done", final = true, position = 1)
            val a = item(1, 1, status = open)
            val b = item(2, 2, status = done)
            val c = item(3, 3, status = open)
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projA) } returns listOf(a, b, c)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open, done)
            every { dependencies.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 3)), // 未终态 → CHE-3
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 2)), // 终态 → 跳过
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 99)), // 目标缺失 → 跳过
                    ItemDependency(itemObjectId = UUID(0, 3), dependsOnItemObjectId = UUID(0, 2)), // c 依赖终态 → 空
                )
            val map = service.blockedByMap(projA)
            assertEquals(listOf("CHE-3"), map[UUID(0, 1)])
            assertFalse(map.containsKey(UUID(0, 3)))
        }

        @Test
        fun `项目缺失返回空 map`() {
            every { projects.findByObjectId(projA) } returns null
            assertTrue(service.blockedByMap(projA).isEmpty())
        }
    }

    @Nested
    inner class BlockedSnapshot {
        // YPJ-571(spec 0336):一次快照同时产出 blockedIds + blockedBy,与旧两方法逐项等价

        @Test
        fun `一次快照同时产出集合与映射,且与旧两方法结果一致`() {
            val open = status("Open", position = 0)
            val done = status("Done", final = true, position = 1)
            val a = item(1, 1, status = open)
            val b = item(2, 2, status = done)
            val c = item(3, 3, status = open)
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projA) } returns listOf(a, b, c)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open, done)
            every { dependencies.findByItemObjectIdIn(any()) } returns
                listOf(
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 3)), // a 等 c → 阻塞 CHE-3
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 2)), // a 等 b(终态)→ 跳过
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = UUID(0, 99)), // 目标缺失 → 跳过
                    ItemDependency(itemObjectId = UUID(0, 3), dependsOnItemObjectId = UUID(0, 2)), // c 等终态 → 不阻塞
                    ItemDependency(itemObjectId = UUID(0, 3), dependsOnItemObjectId = UUID(0, 1)), // c 等 a → 阻塞 CHE-1
                )
            val statusById = mapOf(open.objectId!! to open, done.objectId!! to done)

            val snapshot = service.blockedSnapshot("CHE", listOf(a, b, c), statusById)

            assertEquals(setOf(UUID(0, 1), UUID(0, 3)), snapshot.blockedIds)
            assertEquals(listOf("CHE-3"), snapshot.blockedBy[UUID(0, 1)])
            assertEquals(listOf("CHE-1"), snapshot.blockedBy[UUID(0, 3)])
            assertFalse(snapshot.blockedBy.containsKey(UUID(0, 2)))
            // 与旧两方法(委托同一实现)逐项相等
            assertEquals(snapshot.blockedIds, service.blockedItemObjectIds(projA))
            assertEquals(snapshot.blockedBy, service.blockedByMap(projA))
        }

        @Test
        fun `无依赖行返回空快照`() {
            val open = status("Open")
            val a = item(1, 1, status = open)
            every { dependencies.findByItemObjectIdIn(any()) } returns emptyList()

            val snapshot = service.blockedSnapshot("CHE", listOf(a), mapOf(open.objectId!! to open))

            assertTrue(snapshot.blockedIds.isEmpty())
            assertTrue(snapshot.blockedBy.isEmpty())
        }
    }

    @Nested
    inner class BlockerTargets {
        // YPJ-600(spec 0359):看板集的前置票定向补查(可能不在看板)

        @Test
        fun `空 id 集不查库`() {
            assertTrue(service.blockerTargets(emptyList()).isEmpty())
            verify(exactly = 0) { dependencies.findByItemObjectIdIn(any()) }
        }

        @Test
        fun `无依赖行返回空,不查 item`() {
            every { dependencies.findByItemObjectIdIn(any()) } returns emptyList()

            assertTrue(service.blockerTargets(listOf(UUID(0, 1))).isEmpty())
            verify(exactly = 0) { items.findAllByObjectIdIn(any()) }
        }

        @Test
        fun `前置票按依赖行取回,软删前置剔除`() {
            val open = status("Open")
            val alive = item(3, 3, status = open)
            val deleted = item(4, 4, status = open).copy(deletedAt = java.time.Instant.parse("2026-01-01T00:00:00Z"))
            every { dependencies.findByItemObjectIdIn(listOf(UUID(0, 1))) } returns
                listOf(
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = alive.objectId!!),
                    ItemDependency(itemObjectId = UUID(0, 1), dependsOnItemObjectId = deleted.objectId!!),
                )
            every { items.findAllByObjectIdIn(setOf(alive.objectId!!, deleted.objectId!!)) } returns listOf(alive, deleted)

            assertEquals(listOf(alive.objectId), service.blockerTargets(listOf(UUID(0, 1))).map { it.objectId })
        }
    }

    @Nested
    inner class Snapshot {
        // YPJ-591(spec 0354):甘特一次装配——同一份依赖行产出 blocked + 锚点,且不再自己查库

        @Test
        fun `一份依赖行同时产出 blocked 与锚点,与两个旧方法逐项相等`() {
            val open = status("Open", position = 0)
            val done = status("Done", final = true, position = 1)
            val a = item(1, 1, status = open).copy(dueDate = java.time.LocalDateTime.parse("2026-03-01T00:00"))
            val b = item(2, 2, status = done)
            val target = item(3, 3, status = open)
            val statusById = mapOf(open.objectId!! to open, done.objectId!! to done)
            val depRows =
                listOf(
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = a.objectId!!), // target 等未终态 a → 阻塞 + 锚 due
                    ItemDependency(itemObjectId = target.objectId!!, dependsOnItemObjectId = b.objectId!!), // 前置终态 → 不阻塞
                )

            val snap = service.snapshot("CHE", listOf(a, b, target), statusById, depRows)

            assertEquals(setOf(target.objectId!!), snap.blockedIds)
            assertEquals(java.time.LocalDateTime.parse("2026-03-01T00:00"), snap.anchors[target.objectId])
            // 调用方已给依赖行 → 不再回查(甘特少一次全项目依赖查询的断言)
            verify(exactly = 0) { dependencies.findByItemObjectIdIn(any()) }
        }
    }

    @Nested
    inner class UnfinishedBlockerNumbers {
        // YPJ-472(spec 0290 §3.2):单票版;空依赖早返,项目缺失返空

        @Test
        fun `无依赖行早返空列表——不查库`() {
            val a = item(1, 1, status = status("Open"))
            every { dependencies.findByItemObjectId(a.objectId!!) } returns emptyList()
            assertTrue(service.unfinishedBlockerNumbers(a).isEmpty())
        }

        @Test
        fun `有依赖——未终态前置返回编号,已终态过滤`() {
            val open = status("Open", position = 0)
            val done = status("Done", final = true, position = 1)
            val a = item(1, 1, status = open)
            val b = item(2, 2, status = done)
            val c = item(3, 3, status = open)
            every { dependencies.findByItemObjectId(a.objectId!!) } returns
                listOf(
                    ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = c.objectId!!),
                    ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = b.objectId!!),
                )
            every { items.findAllByObjectIdIn(any()) } returns listOf(b, c)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open, done)
            assertEquals(listOf("CHE-3"), service.unfinishedBlockerNumbers(a))
        }

        @Test
        fun `项目缺失返回空列表`() {
            val a = item(1, 1, status = status("Open"))
            every { dependencies.findByItemObjectId(a.objectId!!) } returns
                listOf(ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = UUID(0, 9)))
            every { projects.findByObjectId(projA) } returns null
            assertTrue(service.unfinishedBlockerNumbers(a).isEmpty())
        }

        @Test
        fun `目标缺失行跳过`() {
            val a = item(1, 1, status = status("Open"))
            every { dependencies.findByItemObjectId(a.objectId!!) } returns
                listOf(ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = UUID(0, 99)))
            every { items.findAllByObjectIdIn(any()) } returns emptyList()
            assertTrue(service.unfinishedBlockerNumbers(a).isEmpty())
        }

        @Test
        fun `软删前置不算阻塞(YPJ-572 spec 0338,对齐 get() 原 blockedSnapshot 口径)`() {
            val open = status("Open")
            val a = item(1, 1, status = open)
            val del = item(2, 2, status = open).copy(deletedAt = java.time.Instant.now())
            every { dependencies.findByItemObjectId(a.objectId!!) } returns
                listOf(ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = del.objectId!!))
            every { items.findAllByObjectIdIn(any()) } returns listOf(del)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open)
            assertTrue(service.unfinishedBlockerNumbers(a).isEmpty())
        }
    }

    @Nested
    inner class AssertNotBlocked {
        @Test
        fun `无阻塞放行`() {
            val a = item(1, 1, status = status("Open"))
            every { dependencies.findByItemObjectId(a.objectId!!) } returns emptyList()
            service.assertNotBlocked(a) // 不抛
        }

        @Test
        fun `有未终态前置抛 409 且 message 含编号`() {
            val open = status("Open", position = 0)
            val a = item(1, 1, status = open)
            val b = item(2, 2, status = open)
            every { dependencies.findByItemObjectId(a.objectId!!) } returns
                listOf(ItemDependency(itemObjectId = a.objectId!!, dependsOnItemObjectId = b.objectId!!))
            every { items.findAllByObjectIdIn(any()) } returns listOf(b)
            every { statuses.findByProjectObjectIdOrderByPosition(projA) } returns listOf(open)
            val ex = assertFailsWith<ConflictException> { service.assertNotBlocked(a) }
            assertTrue(ex.message!!.contains("CHE-2"))
        }
    }
}
