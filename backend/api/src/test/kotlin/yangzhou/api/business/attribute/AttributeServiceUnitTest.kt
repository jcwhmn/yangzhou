package yangzhou.api.business.attribute

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.springframework.dao.DataIntegrityViolationException
import yangzhou.api.business.workspace.WorkspaceService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.AttributeDefinitionRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-86 单测补齐:AttributeService 全分支(nested class 按方法分组)。 */
class AttributeServiceUnitTest {
    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)
    private val workspaceService = mockk<WorkspaceService>(relaxed = true)
    private val itemLabels = mockk<yangzhou.persistence.repository.ItemLabelRepository>(relaxed = true)
    private val projects = mockk<yangzhou.persistence.repository.ProjectRepository>(relaxed = true)
    private val service = AttributeService(definitions, workspaceService, itemLabels, projects)

    private val wsId = UUID(0, 7)

    private fun def(
        id: Long?,
        name: String,
        kind: String = "skill",
        parentId: UUID? = null,
        objectId: UUID = id?.let { UUID(0, it) } ?: UUID.randomUUID(),
    ) = AttributeDefinition(id = id, objectId = objectId, workspaceObjectId = wsId, name = name, kind = kind, parentObjectId = parentId)

    @BeforeEach
    fun setup() {
        clearMocks(definitions, workspaceService)
        every { workspaceService.required() } returns Workspace(id = 1, objectId = wsId, name = "ws")
    }

    @Nested
    inner class Roles {
        @Test
        fun `ensureDefaultRoles seeds missing and skips existing role or colliding name`() {
            val existingRole = def(1L, "developer", kind = "role")
            val existingSkill = def(2L, "qa", kind = "skill")
            every { definitions.findByWorkspaceObjectId(wsId) } returns listOf(existingRole, existingSkill)
            val saved = mutableListOf<AttributeDefinition>()
            every { definitions.save(any()) } answers {
                saved.add(firstArg())
                firstArg()
            }
            service.ensureDefaultRoles(wsId)
            assertEquals(listOf("frontend", "backend", "reviewer", "po"), saved.map { it.name })
            assertTrue(saved.all { it.kind == "role" && !it.leveled })
        }

        @Test
        fun `roles endpoint lists workspace roles ordered by id`() {
            every { projects.findByKey("CHE") } returns yangzhou.persistence.Project(id = 1, workspaceObjectId = wsId, key = "CHE", name = "CHE")
            every { definitions.findByWorkspaceObjectId(wsId) } returns emptyList()
            every { definitions.save(any()) } answers { firstArg() }
            val r2 = def(20L, "qa", kind = "role")
            val r1 = def(10L, "developer", kind = "role")
            every { definitions.findByWorkspaceObjectIdAndKind(wsId, "role") } returns listOf(r2, r1)
            val roles = service.roles("CHE")
            assertEquals(listOf("developer", "qa"), roles.map { it.key })
        }

        @Test
        fun `roles endpoint missing project 404`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.roles("NOPE") }
        }
    }

    @Nested
    inner class Create {
        @Test
        fun invalidKindRejected() {
            for (kind in listOf("skillx", "", "CATEGORY")) {
                assertFailsWith<BadRequestException> { service.create("n", kind, false, null) }
            }
        }

        @Test
        fun duplicateNameRejected() {
            every { definitions.existsByWorkspaceObjectIdAndName(wsId, "kotlin") } returns true
            assertFailsWith<ConflictException> { service.create("kotlin", "skill", false, null) }
        }

        @Test
        fun categoryCannotHaveParent() {
            assertFailsWith<BadRequestException> { service.create("c", "category", false, UUID.randomUUID()) }
        }

        @Test
        fun parentMustExist() {
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, any()) } returns null
            assertFailsWith<NotFoundException> { service.create("leaf", "skill", false, UUID.randomUUID()) }
        }

        @Test
        fun parentMustBeCategory() {
            val parent = def(1L, "leaf-parent", kind = "skill")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, parent.objectId) } returns parent
            assertFailsWith<BadRequestException> { service.create("leaf", "skill", false, parent.objectId) }
        }

        @Test
        fun leafUnderCategorySaved() {
            val cat = def(1L, "lang", kind = "category")
            every { definitions.existsByWorkspaceObjectIdAndName(wsId, "kotlin") } returns false
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            every { definitions.save(any()) } answers { firstArg() }
            var savedParent: UUID? = null
            every { definitions.save(any()) } answers {
                savedParent = firstArg<AttributeDefinition>().parentObjectId
                firstArg()
            }
            val dto = service.create("kotlin", "skill", true, cat.objectId)
            assertEquals(UUID(0, 1), savedParent)
        }
    }

    @Nested
    inner class Update {
        @Test
        fun missingAttributeRejected() {
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, any()) } returns null
            assertFailsWith<NotFoundException> { service.update(UUID.randomUUID(), null, null, null, false) }
        }

        @Test
        fun categoryKindIsImmutable() {
            val cat = def(1L, "c", kind = "category")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            assertFailsWith<BadRequestException> { service.update(cat.objectId, "skill", null, null, false) }
        }

        @Test
        fun categoryCannotBeReparented() {
            val cat = def(1L, "c", kind = "category")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            every { definitions.save(any()) } answers { firstArg() }
            val dto = service.update(cat.objectId, null, true, UUID.randomUUID(), false)
            assertEquals(null, dto.parentObjectId) // category 忽略 parent 入参
        }

        @Test
        fun leafUnassignClearsParent() {
            val leaf = def(2L, "kotlin", parentId = UUID(0, 1))
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.save(any()) } answers { firstArg() }
            assertEquals(null, service.update(leaf.objectId, null, null, null, unassign = true).parentObjectId)
        }

        @Test
        fun integrityViolationBecomesConflict() {
            val leaf = def(2L, "kotlin")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.save(any()) } throws DataIntegrityViolationException("dup")
            assertFailsWith<ConflictException> { service.update(leaf.objectId, null, true, null, false) }
        }

        @Test
        fun parentMissingRejected() {
            val leaf = def(2L, "kotlin")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, UUID(0, 8)) } returns null
            assertFailsWith<NotFoundException> { service.update(leaf.objectId, null, null, UUID(0, 8), false) }
        }

        @Test
        fun parentMustBeCategory() {
            val leaf = def(2L, "kotlin")
            val otherLeaf = def(3L, "java", kind = "skill")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, otherLeaf.objectId) } returns otherLeaf
            assertFailsWith<BadRequestException> { service.update(leaf.objectId, null, null, otherLeaf.objectId, false) }
        }

        @Test
        fun reparentSavesCategoryAndKindChange() {
            val leaf = def(2L, "kotlin")
            val cat = def(1L, "lang", kind = "category")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            every { definitions.save(any()) } answers { firstArg() }

            val dto = service.update(leaf.objectId, "label", true, cat.objectId, false)

            assertEquals("label", dto.kind)
            assertEquals(true, dto.leveled)
            assertEquals(cat.objectId, dto.parentObjectId)
            assertEquals(null, dto.categoryName) // update 不回填分类名(与 list 口径不同)
        }
    }

    @Nested
    inner class Delete {
        @Test
        fun missingAttributeRejected() {
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, any()) } returns null
            assertFailsWith<NotFoundException> { service.delete(UUID.randomUUID()) }
        }

        @Test
        fun categoryWithChildrenRejected() {
            val cat = def(1L, "lang", kind = "category")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            every { definitions.findByWorkspaceObjectId(wsId) } returns listOf(cat, def(2L, "kotlin", parentId = UUID(0, 1)))
            assertFailsWith<ConflictException> { service.delete(cat.objectId) }
        }

        @Test
        fun referencedAttributeRejected() {
            val leaf = def(2L, "kotlin")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, leaf.objectId) } returns leaf
            every { definitions.findByWorkspaceObjectId(wsId) } returns listOf(leaf)
            every { definitions.delete(leaf) } throws DataIntegrityViolationException("fk")
            assertFailsWith<ConflictException> { service.delete(leaf.objectId) }
        }

        @Test
        fun emptyCategoryDeleted() {
            val cat = def(1L, "lang", kind = "category")
            every { definitions.findByWorkspaceObjectIdAndObjectId(wsId, cat.objectId) } returns cat
            every { definitions.findByWorkspaceObjectId(wsId) } returns listOf(cat)
            service.delete(cat.objectId)
            verify { definitions.delete(cat) }
        }
    }

    @Nested
    inner class List {
        @Test
        fun leavesCarryCategoryName() {
            val cat = def(1L, "lang", kind = "category")
            val leaf = def(2L, "kotlin", parentId = UUID(0, 1))
            val orphan = def(3L, "misc")
            every { definitions.findByWorkspaceObjectId(wsId) } returns listOf(cat, leaf, orphan)
            val dtos = service.list().associateBy { it.name }
            assertEquals("lang", dtos["kotlin"]?.categoryName)
            assertEquals(null, dtos["misc"]?.categoryName)
        }
    }
}
