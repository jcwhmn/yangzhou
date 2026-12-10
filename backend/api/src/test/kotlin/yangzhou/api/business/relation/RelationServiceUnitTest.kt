package yangzhou.api.business.relation

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.ItemRelation
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ItemRelationRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** spec 0278(YPJ-389):RelationService 全分支(双向列表/软删过滤/幂等/自关联/跨项目/拒软删/删边留痕)。 */
class RelationServiceUnitTest {
    private val relations = mockk<ItemRelationRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)
    private val logger = mockk<yangzhou.api.business.item.ItemActivityLogger>(relaxed = true)
    private val service =
        RelationService(relations, items, projects, mockk(relaxed = true), logger, memberService)

    private val projA = UUID(0, 1)
    private val projectA = Project(id = 1L, objectId = projA, workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")

    private fun item(
        id: Long,
        project: UUID = projA,
        deletedAt: Instant? = null,
    ) = Item(
        id = id,
        objectId = UUID(0, id),
        projectObjectId = project,
        number = id.toInt(),
        title = "item-$id",
        statusObjectId = UUID(0, 700),
        deletedAt = deletedAt,
    )

    @BeforeEach
    fun setup() {
        clearMocks(relations, items, projects)
        every { projects.findByObjectId(any()) } returns projectA
        every { memberService.current() } returns
            Member(
                objectId = UUID(0, 5),
                workspaceObjectId = UUID(0, 9),
                username = "me",
                passwordHash = null,
                displayName = "me",
            )
    }

    private fun row(
        itemObjectId: UUID,
        relatedItemObjectId: UUID,
    ) = ItemRelation(itemObjectId = itemObjectId, relatedItemObjectId = relatedItemObjectId)

    @Nested
    inner class List {
        @Test
        fun `should merge both directions and hide soft-deleted neighbors`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { items.findByObjectId(UUID(0, 3)) } returns item(3, deletedAt = Instant.now())
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 1), UUID(0, 2)))
            every { relations.findByRelatedItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 3), UUID(0, 1)))

            val result = service.list(UUID(0, 1))

            assertEquals(1, result.relations.size)
            assertEquals("CHE-2", result.relations[0].number)
        }

        @Test
        fun `should render question number when project unresolvable`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { projects.findByObjectId(any()) } returns null
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 1), UUID(0, 2)))
            every { relations.findByRelatedItemObjectId(UUID(0, 1)) } returns emptyList()

            assertEquals("null-2", service.list(UUID(0, 1)).relations[0].number)
        }

        @Test
        fun `should throw not found when item missing`() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.list(UUID(0, 99)) }
        }

        @Test
        fun `should skip row when neighbor row unresolvable`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 99)) } returns null
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 1), UUID(0, 99)))
            every { relations.findByRelatedItemObjectId(UUID(0, 1)) } returns emptyList()

            assertEquals(0, service.list(UUID(0, 1)).relations.size)
        }
    }

    @Nested
    inner class Add {
        @Test
        fun `should create and log with normalized pair`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { relations.findByItemObjectId(any()) } returns emptyList()
            every { relations.save(any()) } answers { firstArg() }

            val dto = service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2)))

            assertEquals("CHE-2", dto.number)
            verify {
                relations.save(
                    withArg {
                        assertTrue(it.itemObjectId == UUID(0, 1) && it.relatedItemObjectId == UUID(0, 2))
                    },
                )
            }
            verify { logger.log(any(), "relation_added", null, "CHE-2", any()) }
        }

        @Test
        fun `should be idempotent on same pair without extra log`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            val existing = row(UUID(0, 1), UUID(0, 2))
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(existing)

            val dto = service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2)))

            assertEquals(existing.objectId, dto.relationItemId)
            verify(exactly = 0) { logger.log(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `should skip log when project unresolvable`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { projects.findByObjectId(any()) } returns null
            every { relations.findByItemObjectId(any()) } returns emptyList()
            every { relations.save(any()) } answers { firstArg() }

            service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2)))

            verify(exactly = 0) { logger.log(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `should reject self relation`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            assertFailsWith<BadRequestException> { service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 1))) }
        }

        @Test
        fun `should throw not found when acting item missing`() {
            every { items.findByObjectId(UUID(0, 99)) } returns null
            assertFailsWith<NotFoundException> { service.add(UUID(0, 99), RelationService.CreateRelationRequest(UUID(0, 2))) }
        }

        @Test
        fun `should find existing pair created from reverse side`() {
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            val existing = row(UUID(0, 1), UUID(0, 2)) // 存储侧恒 x=1;从 item 2 发起,规范化后 x 侧查找命中
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(existing)

            val dto = service.add(UUID(0, 2), RelationService.CreateRelationRequest(UUID(0, 1)))

            assertEquals(existing.objectId, dto.relationItemId)
        }

        @Test
        fun `should not treat same pair with different kind as existing`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 1), UUID(0, 2)).copy(kind = "other"))
            every { relations.save(any()) } answers { firstArg() }

            service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2)))

            verify { relations.save(any()) } // kind 不匹配 → 新建
        }

        @Test
        fun `should not treat different target as existing`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { items.findByObjectId(UUID(0, 3)) } returns item(3)
            every { relations.findByItemObjectId(UUID(0, 1)) } returns listOf(row(UUID(0, 1), UUID(0, 3)))
            every { relations.save(any()) } answers { firstArg() }

            service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2)))

            verify { relations.save(any()) }
        }

        @Test
        fun `should accept explicit kind`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { relations.findByItemObjectId(any()) } returns emptyList()
            every { relations.save(any()) } answers { firstArg() }

            val dto = service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2), kind = "relates_to"))

            assertEquals("relates_to", dto.kind)
        }

        @Test
        fun `should reject cross project`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2, project = UUID(0, 2))
            assertFailsWith<BadRequestException> { service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2))) }
        }

        @Test
        fun `should reject soft-deleted target`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2, deletedAt = Instant.now())
            assertFailsWith<BadRequestException> { service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 2))) }
        }

        @Test
        fun `should reject missing target`() {
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 42)) } returns null
            assertFailsWith<BadRequestException> { service.add(UUID(0, 1), RelationService.CreateRelationRequest(UUID(0, 42))) }
        }
    }

    @Nested
    inner class Remove {
        @Test
        fun `should delete row and log removed with target number`() {
            val r = row(UUID(0, 1), UUID(0, 2))
            every { relations.findByObjectId(r.objectId) } returns r
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)

            service.remove(r.objectId)

            verify { relations.delete(r) }
            verify { logger.log(UUID(0, 1), "relation_removed", "CHE-2", null, any()) }
        }

        @Test
        fun `should throw not found when relation missing`() {
            every { relations.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.remove(UUID(0, 99)) }
        }

        @Test
        fun `should throw not found when anchor item missing`() {
            val r = row(UUID(0, 99), UUID(0, 1))
            every { relations.findByObjectId(r.objectId) } returns r
            every { items.findByObjectId(UUID(0, 99)) } returns null
            assertFailsWith<NotFoundException> { service.remove(r.objectId) }
        }

        @Test
        fun `should skip log when removed target unresolvable`() {
            val r = row(UUID(0, 1), UUID(0, 99))
            every { relations.findByObjectId(r.objectId) } returns r
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)
            every { items.findByObjectId(UUID(0, 99)) } returns null

            service.remove(r.objectId)

            verify { relations.delete(r) }
            verify(exactly = 0) { logger.log(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `should resolve reversed row target from related side`() {
            val r = row(UUID(0, 2), UUID(0, 1)) // 对端是 itemObjectId,本票在 related 端
            every { relations.findByObjectId(r.objectId) } returns r
            every { items.findByObjectId(UUID(0, 2)) } returns item(2)
            every { items.findByObjectId(UUID(0, 1)) } returns item(1)

            service.remove(r.objectId)

            verify { logger.log(UUID(0, 2), "relation_removed", "CHE-1", null, any()) }
        }
    }
}
