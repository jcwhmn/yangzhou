package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** spec 0208:类型 CRUD / workflow 委托缺口(存量 TypeCrud 之外的校验与委托路径)。 */
class ItemGroupServiceTypeUnitTest : ItemGroupServiceFixture() {
    private val level3Type =
        ItemGroupType(id = 9L, objectId = UUID(0, 90), projectObjectId = projectObjectId, typeKey = "arch", name = "架构", level = 3)

    @Test
    fun listTypesMapsRepositoryRows() {
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprintType, releaseType)
        val out = service.listTypes("CHE")
        assertEquals(listOf("sprint", "release"), out.map { it.typeKey })
        assertEquals(listOf(true, false), out.map { it.builtin }.reversed())
        every { projects.findByKey("NOPE") } returns null
        assertFailsWith<NotFoundException> { service.listTypes("NOPE") }
    }

    @Test
    fun createTypeRejectsBlankKeyAndLevelCap() {
        assertFailsWith<BadRequestException> {
            service.createType("CHE", ItemGroupService.CreateGroupTypeRequest(typeKey = "  ", name = "x"))
        }
        assertFailsWith<BadRequestException> {
            service.createType("CHE", ItemGroupService.CreateGroupTypeRequest(typeKey = "extra", name = "  "))
        }
        // 已占 level 1..3 → 新类型需 level 4 > 封顶 3
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(sprintType, phaseType, level3Type)
        assertFailsWith<BadRequestException> {
            service.createType("CHE", ItemGroupService.CreateGroupTypeRequest(typeKey = "fourth", name = "第四层"))
        }
    }

    @Test
    fun updateTypeTrimsNameAndRejectsBlank() {
        every { types.save(any()) } answers { firstArg() }
        val out = service.updateType("CHE", "sprint", ItemGroupService.UpdateGroupTypeRequest(name = "  新 Sprint  "))
        assertEquals("新 Sprint", out.name)
        assertFailsWith<BadRequestException> {
            service.updateType("CHE", "sprint", ItemGroupService.UpdateGroupTypeRequest(name = "   "))
        }
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "ghost") } returns null
        assertFailsWith<NotFoundException> {
            service.updateType("CHE", "ghost", ItemGroupService.UpdateGroupTypeRequest(name = "x"))
        }
    }

    @Test
    fun deleteTypeRejectsMiddleLayer() {
        // 上下层类型均在 → 中间链不可删(0114)
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(sprintType, phaseType, level3Type)
        assertFailsWith<ConflictException> { service.deleteType("CHE", "phase") }
    }

    @Test
    fun deleteTypeAllowsTopLayerWithNoGroups() {
        // 顶层(无更大 level)且无组 → 放行
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprintType, level3Type)
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "arch") } returns level3Type
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns emptyList()
        service.deleteType("CHE", "arch")
        verify { types.delete(any()) }
    }

    @Test
    fun workflowAndUpdateWorkflowDelegate() {
        val dto = GroupWorkflowService.GroupStatusDto("planned", StatusType.START, emptyList())
        every { workflow.workflow(sprintType) } returns listOf(dto)
        assertEquals(listOf(dto), service.workflow("CHE", "sprint"))

        val req = listOf(GroupWorkflowService.StatusTransitionsRequest("planned", emptyList()))
        every { workflow.updateWorkflow(sprintType, req) } returns listOf(dto)
        assertEquals(listOf(dto), service.updateWorkflow("CHE", "sprint", req))
        verify {
            projectGuard.requireEditor("CHE")
            workflow.updateWorkflow(sprintType, req)
        }
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "ghost") } returns null
        assertFailsWith<NotFoundException> { service.workflow("CHE", "ghost") }
    }
}
