package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** spec 0208:写路径 / 层级联动 / 完成处置缺口。 */
class ItemGroupServiceWriteUnitTest : ItemGroupServiceFixture() {
    private fun stubTypeRows(vararg rows: yangzhou.persistence.ItemGroupType) {
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns rows.toList()
    }

    private fun stubStatusWorkflow() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START),
                groupStatus("active", StatusType.ACTIVE),
                groupStatus("completed", StatusType.FINAL),
            )
        every { workflow.startStatusName(any()) } returns "planned"
        every { groups.save(any()) } answers { firstArg() }
    }

    @Test
    fun createGroupRejectsMissingTypeAndName() {
        assertFailsWith<BadRequestException> {
            service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = " ", name = "x"))
        }
        assertFailsWith<NotFoundException> {
            service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = "ghost", name = "x"))
        }
        assertFailsWith<BadRequestException> {
            service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "  "))
        }
    }

    @Test
    fun createGroupEnforcesHierarchyRules() {
        // 有上层类型 → 必挂父
        stubTypeRows(sprintType, phaseType)
        assertFailsWith<BadRequestException> {
            service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "S1"))
        }
        // 无上层类型 → 顶层不可挂父
        stubTypeRows(sprintType)
        assertFailsWith<BadRequestException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "S1", parentGroupId = UUID.randomUUID().toString()),
            )
        }
        // builtin 不参与层级树
        stubTypeRows(releaseType)
        assertFailsWith<BadRequestException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "release", name = "R1", parentGroupId = UUID.randomUUID().toString()),
            )
        }
        // 父 ID 非法
        stubTypeRows(sprintType, phaseType)
        assertFailsWith<BadRequestException> {
            service.createGroup("CHE", ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "S1", parentGroupId = "not-a-uuid"))
        }
        // 父组不存在
        assertFailsWith<NotFoundException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "S1", parentGroupId = UUID.randomUUID().toString()),
            )
        }
        // 父组类型层级不邻接
        val wrongParent = group("P", type = "sprint")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, wrongParent.objectId!!) } returns wrongParent
        assertFailsWith<BadRequestException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "sprint", name = "S1", parentGroupId = wrongParent.objectId!!.toString()),
            )
        }
    }

    @Test
    fun createGroupStoresParentDatesAndCreatedHistory() {
        stubTypeRows(sprintType, phaseType)
        stubStatusWorkflow()
        val parent = group("P", type = "phase")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        val out = service.createGroup(
            "CHE",
            ItemGroupService.CreateGroupRequest(
                typeKey = "sprint",
                name = "  S1  ",
                startDate = "2026-12-01",
                endDate = "",
                parentGroupId = parent.objectId!!.toString(),
            ),
        )
        assertEquals("S1", out.name)
        assertEquals("2026-12-01", out.startDate)
        assertNull(out.endDate)
        assertEquals(parent.objectId, out.parentGroupId)
        assertEquals("planned", out.status)
        verify { groupStatusHistories.save(any()) }
    }

    @Test
    fun createGroupRejectsBadDateFormat() {
        stubTypeRows(releaseType)
        stubStatusWorkflow()
        assertFailsWith<BadRequestException> {
            service.createGroup(
                "CHE",
                ItemGroupService.CreateGroupRequest(typeKey = "release", name = "R1", startDate = "2026/12/01"),
            )
        }
    }

    @Test
    fun updateGroupRejectsBlankNameAndIllegalParent() {
        val g = group("S1")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(name = "  "))
        }
        // builtin 不可改挂
        val builtin = group("R1", type = "release")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, builtin.objectId!!) } returns builtin
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", builtin.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = UUID.randomUUID().toString()))
        }
        // 顶层组不可改挂
        stubTypeRows(sprintType)
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = UUID.randomUUID().toString()))
        }
        // 父 ID 非法
        stubTypeRows(sprintType, phaseType)
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = "  bad  "))
        }
        // 目标父组不存在
        assertFailsWith<NotFoundException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = UUID.randomUUID().toString()))
        }
        // 父组类型层级不邻接
        val wrong = group("P", type = "sprint")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, wrong.objectId!!) } returns wrong
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = wrong.objectId!!.toString()))
        }
    }

    @Test
    fun updateGroupPatchesNameAndDates() {
        val g = group("S1", status = "active").copy(startDate = java.time.LocalDate.parse("2026-12-01"))
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.save(any()) } answers { firstArg() }
        val out = service.updateGroup(
            "CHE",
            g.objectId!!,
            ItemGroupService.UpdateGroupRequest(name = "  S2 ", startDate = "", endDate = "2026-12-09"),
        )
        assertEquals("S2", out.name)
        assertNull(out.startDate)
        assertEquals("2026-12-09", out.endDate)
        assertEquals("active", out.status)
        assertFailsWith<BadRequestException> {
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(endDate = "12/09"))
        }
    }

    @Test
    fun updateGroupRecomputesOldAndNewParents() {
        stubTypeRows(sprintType, phaseType)
        val oldParent = group("P-old", type = "phase", status = "active")
        val newParent = group("P-new", type = "phase", status = "active")
        val child = group("S1", parentObjectId = oldParent.objectId)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, child.objectId!!) } returns child
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, newParent.objectId!!) } returns newParent
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, oldParent.objectId!!) } returns oldParent
        // 新父无子 → recompute 早退;旧父无子 → 回 START(cascade 留痕)
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, any()) } returns emptyList()
        every { groups.save(any()) } answers { firstArg() }
        every { workflow.statusNameByType(phaseType, StatusType.START) } returns "planned"
        every { workflow.statusType(phaseType, "active") } returns StatusType.ACTIVE
        every { groupStatuses.findByGroupTypeIdOrderByPosition(2L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))

        val out = service.updateGroup(
            "CHE",
            child.objectId!!,
            ItemGroupService.UpdateGroupRequest(parentGroupId = newParent.objectId!!.toString()),
        )
        assertEquals(newParent.objectId, out.parentGroupId)
        verify { groups.save(match { it.objectId == oldParent.objectId && it.status == "planned" }) }
        verify { groupStatusHistories.save(any()) }
    }

    @Test
    fun deleteGroupRejectsChildrenAndNonEmptyHistoryType() {
        val g = group("S1")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, g.objectId!!) } returns listOf(group("child"))
        assertFailsWith<ConflictException> { service.deleteGroup("CHE", g.objectId!!) }

        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, g.objectId!!) } returns emptyList()
        every { memberships.existsByGroupObjectId(g.objectId!!) } returns true
        assertFailsWith<ConflictException> { service.deleteGroup("CHE", g.objectId!!) }
    }

    @Test
    fun deleteCustomGroupCascadesAndRecomputesParent() {
        val parent = group("P", type = "phase")
        val g = group("custom", type = "phase", parentObjectId = parent.objectId)
        val m = yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = UUID(0, 51))
        val mh = yangzhou.persistence.ItemGroupMemberHistory(groupObjectId = g.objectId!!, itemObjectId = UUID(0, 51), addedAt = fixedInstant)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, g.objectId!!) } returns emptyList()
        every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(m)
        every { memberHistory.findByGroupObjectId(g.objectId!!) } returns listOf(mh)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, parent.objectId!!) } returns emptyList()
        service.deleteGroup("CHE", g.objectId!!)
        verify {
            memberships.delete(m)
            memberHistory.delete(mh)
            groups.delete(g)
        }
    }

    @Test
    fun actionRejectsParentLayerAndAppliesDispositions() {
        val parentLayer = group("P", type = "phase")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parentLayer.objectId!!) } returns parentLayer
        assertFailsWith<ConflictException> { service.action("CHE", parentLayer.objectId!!, "start") }

        val g = group("S1")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START),
                groupStatus("active", StatusType.ACTIVE),
                groupStatus("completed", StatusType.FINAL),
            )
        every { workflow.applyAction(sprintType, "planned", "complete") } returns "completed"
        every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
        every { groups.save(any()) } answers { firstArg() }
        val memberId = UUID(0, 51)
        every { memberships.findByGroupObjectId(g.objectId!!) } returns
            listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = memberId))

        fun actionWith(dispositions: List<ItemGroupService.DispositionLine>) = service.action(
            "CHE",
            g.objectId!!,
            "complete",
            ItemGroupService.GroupActionRequest(dispositions),
        )

        assertFailsWith<BadRequestException> {
            actionWith(listOf(ItemGroupService.DispositionLine(memberId.toString(), null), ItemGroupService.DispositionLine(memberId.toString(), null)))
        }
        assertFailsWith<BadRequestException> { actionWith(listOf(ItemGroupService.DispositionLine("bad-uuid", null))) }
        assertFailsWith<BadRequestException> { actionWith(listOf(ItemGroupService.DispositionLine(UUID(0, 52).toString(), null))) }
        assertFailsWith<BadRequestException> { actionWith(listOf(ItemGroupService.DispositionLine(memberId.toString(), "bad-target"))) }

        // 成功处置:回 Backlog(targetGroupId=null) → 走 replaceMembership 移出 + 删排序行
        val item = item(memberId)
        every { itemRepo.findByObjectId(memberId) } returns item
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { workflow.finalStatusNames(sprintType) } returns emptySet()
        every { itemService.get(memberId) } returns itemDto(memberId)
        val out = actionWith(listOf(ItemGroupService.DispositionLine(memberId.toString(), null)))
        assertEquals("completed", out.status)
        verify { itemService.removeBoardOrder(memberId) }
        verify { itemService.logMembershipActivity(memberId, any(), null, any()) }
    }

    @Test
    fun updateGroupKeepsNullDatesAndAcceptsExplicitStart() {
        val g = group("S1").copy(startDate = java.time.LocalDate.parse("2026-12-01"), endDate = null)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groups.save(any()) } answers { firstArg() }
        assertEquals("2026-12-01", service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest()).startDate)
        assertEquals("2026-12-05", service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(startDate = "2026-12-05")).startDate)
    }

    @Test
    fun actionCascadesParentAndGrandparentStatuses() {
        val archType =
            yangzhou.persistence.ItemGroupType(
                id = 3L,
                objectId = UUID(0, 5),
                projectObjectId = projectObjectId,
                typeKey = "arch",
                name = "架构",
                level = 3,
            )
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "arch") } returns archType
        val grand = group("G", type = "arch", status = "planned")
        val parent = group("P", type = "phase", status = "planned", parentObjectId = grand.objectId)
        val child = group("S1", parentObjectId = parent.objectId)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, child.objectId!!) } returns child
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, grand.objectId!!) } returns grand
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, parent.objectId!!) } returns
            listOf(child.copy(status = "active"))
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, grand.objectId!!) } returns
            listOf(parent.copy(status = "active"))
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))
        every { groupStatuses.findByGroupTypeIdOrderByPosition(2L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))
        every { groupStatuses.findByGroupTypeIdOrderByPosition(3L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
        every { workflow.statusType(phaseType, "planned") } returns StatusType.START
        every { workflow.statusType(phaseType, "active") } returns StatusType.ACTIVE
        every { workflow.statusType(archType, "planned") } returns StatusType.START
        every { workflow.statusType(archType, "active") } returns StatusType.ACTIVE
        every { workflow.statusNameByType(phaseType, StatusType.ACTIVE) } returns "active"
        every { workflow.statusNameByType(archType, StatusType.ACTIVE) } returns "active"
        every { groups.save(any()) } answers { firstArg() }

        service.action("CHE", child.objectId!!, "start")

        verify { groups.save(match { it.objectId == parent.objectId && it.status == "active" }) }
        verify { groups.save(match { it.objectId == grand.objectId && it.status == "active" }) }
        verify(exactly = 3) { groupStatusHistories.save(any()) }
    }

    @Test
    fun dispositionCanMoveIntoTargetGroup() {
        val g = group("S1")
        val memberId = UUID(0, 51)
        val target = group("S2", status = "planned")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, g.objectId!!) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("completed", StatusType.FINAL))
        every { workflow.applyAction(sprintType, "planned", "complete") } returns "completed"
        every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
        every { groups.save(any()) } answers { firstArg() }
        every { memberships.findByGroupObjectId(g.objectId!!) } returns
            listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = memberId))
        val item = item(memberId)
        every { itemRepo.findByObjectId(memberId) } returns item
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId!!) } returns target
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        every { itemService.get(memberId) } returns itemDto(memberId)

        service.action(
            "CHE",
            g.objectId!!,
            "complete",
            ItemGroupService.GroupActionRequest(
                listOf(ItemGroupService.DispositionLine(memberId.toString(), target.objectId!!.toString())),
            ),
        )
        verify {
            memberships.save(match { it.groupObjectId == target.objectId && it.itemObjectId == memberId })
            memberHistory.recordAdd(target.objectId!!, memberId, fixedInstant, fromGroupObjectId = null, addedReason = "disposition", actorMemberObjectId = UUID(0, 99))
        }
    }

    @Test
    fun actionPropagatesToParentStatus() {
        val parent = group("P", type = "phase", status = "planned")
        val child = group("S1", parentObjectId = parent.objectId)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, child.objectId!!) } returns child
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, parent.objectId!!) } returns parent
        every { groups.findAllByProjectObjectIdAndParentObjectId(projectObjectId, parent.objectId!!) } returns emptyList()
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START),
                groupStatus("active", StatusType.ACTIVE),
            )
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
        every { groups.save(any()) } answers { firstArg() }
        val out = service.action("CHE", child.objectId!!, "start")
        assertEquals("active", out.status)
        verify { groupStatusHistories.save(any()) }
    }
}
