package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.persistence.StatusType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * YPJ-336(spec 0210 延伸):父组状态级联重算真值表(recomputeParentStatus,spec 0111/0113/0114)。
 * 以前只被集成测试走到「任一子 ACTIVE → ACTIVE」,这里补齐:全 FINAL → FINAL、混合 → START、
 * 已在目标态不写不记史、类型无状态名不改、无子组/父组缺失不动、级联到祖父时本层未变即截断。
 * 触发入口用 deleteGroup(删子组即联动父组),避开 action 的 workflow 迁移链。
 */
class ItemGroupServicePropagationUnitTest : ItemGroupServiceFixture() {
    private val parent = group("P", type = "phase", status = "planned")
    private val leaf = group("S1", type = "sprint", status = "completed", parentObjectId = parent.objectId)

    @BeforeEach
    fun stubCommon() {
        every { projects.findByKey("CHE") } returns project
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "phase") } returns phaseType
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns sprintType
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, leaf.objectId!!) } returns leaf
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, leaf.objectId!!) } returns emptyList()
        every { memberships.findByGroupObjectId(leaf.objectId!!) } returns emptyList()
        every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
        every { workflow.statusType(sprintType, "planned") } returns StatusType.START
        every { workflow.statusType(phaseType, "planned") } returns StatusType.START
        every { workflow.statusType(phaseType, "completed") } returns StatusType.FINAL
        every { groups.save(any()) } answers { firstArg() }
        every { groupStatusHistories.save(any()) } answers { firstArg() }
        every { groupStatuses.findByGroupTypeIdOrderByPosition(phaseType.id!!) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("completed", StatusType.FINAL))
    }

    private fun childrenOfParent(vararg children: yangzhou.persistence.ItemGroup) {
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, parent.objectId!!) } returns children.toList()
    }

    @Test
    fun `全子组完成——父组联动完成并记史`() {
        val sibling = group("S2", status = "completed", parentObjectId = parent.objectId)
        childrenOfParent(leaf, sibling)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        every { workflow.statusNameByType(phaseType, StatusType.FINAL) } returns "completed"

        service.deleteGroup("CHE", leaf.objectId!!)

        verify { groups.save(match { it.objectId == parent.objectId && it.status == "completed" }) }
        verify { groupStatusHistories.save(match { it.source == "cascade" }) }
    }

    @Test
    fun `子组混合(未开始+完成)——父组回 START`() {
        val sibling = group("S2", status = "completed", parentObjectId = parent.objectId)
        childrenOfParent(leaf.copy(status = "planned"), sibling)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent.copy(status = "active")
        every { workflow.statusNameByType(phaseType, StatusType.START) } returns "planned"

        service.deleteGroup("CHE", leaf.objectId!!)

        verify { groups.save(match { it.objectId == parent.objectId && it.status == "planned" }) }
    }

    @Test
    fun `父组已在目标态——不写库不记史`() {
        val sibling = group("S2", status = "completed", parentObjectId = parent.objectId)
        childrenOfParent(leaf, sibling)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent.copy(status = "completed")

        service.deleteGroup("CHE", leaf.objectId!!)

        verify(exactly = 0) { groups.save(any()) }
        verify(exactly = 0) { groupStatusHistories.save(any()) }
    }

    @Test
    fun `父组类型无对应状态名——不改父组`() {
        val sibling = group("S2", status = "completed", parentObjectId = parent.objectId)
        childrenOfParent(leaf, sibling)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        every { workflow.statusNameByType(phaseType, StatusType.FINAL) } returns null

        service.deleteGroup("CHE", leaf.objectId!!)

        verify(exactly = 0) { groups.save(any()) }
    }

    @Test
    fun `父组无子组——不动`() {
        childrenOfParent()
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent

        service.deleteGroup("CHE", leaf.objectId!!)

        verify(exactly = 0) { groups.save(any()) }
    }

    @Test
    fun `父组查不到——不动`() {
        childrenOfParent(leaf)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns null

        service.deleteGroup("CHE", leaf.objectId!!)

        verify(exactly = 0) { groups.save(any()) }
    }

    @Test
    fun `级联祖父——本层变了才上溯,祖父查不到即截断`() {
        val grand = group("G", type = "phase", status = "planned")
        val mid = group("M", type = "phase", status = "planned", parentObjectId = grand.objectId)
        val leaf2 = group("S9", type = "sprint", status = "completed", parentObjectId = mid.objectId)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, leaf2.objectId!!) } returns leaf2
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, leaf2.objectId!!) } returns emptyList()
        every { memberships.findByGroupObjectId(leaf2.objectId!!) } returns emptyList()
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, mid.objectId!!) } returns mid
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, mid.objectId!!) } returns listOf(leaf2)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, grand.objectId!!) } returns null
        every { workflow.statusNameByType(phaseType, StatusType.FINAL) } returns "completed"

        service.deleteGroup("CHE", leaf2.objectId!!)

        verify { groups.save(match { it.objectId == mid.objectId && it.status == "completed" }) }
        verify(exactly = 0) { groups.save(match { it.objectId == grand.objectId }) }
        assertEquals("planned", grand.status)
    }
}
