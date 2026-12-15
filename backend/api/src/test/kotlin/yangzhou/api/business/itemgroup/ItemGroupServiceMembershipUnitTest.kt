package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** spec 0208:归属替换 / 看板拉入退板 / 自动激活 sprint 缺口。 */
class ItemGroupServiceMembershipUnitTest : ItemGroupServiceFixture() {
    private fun member(
        groupId: UUID,
        itemId: UUID,
    ) = ItemGroupMember(groupObjectId = groupId, itemObjectId = itemId)

    private fun stubL1SprintWorkflow() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("active", StatusType.ACTIVE))
        every { workflow.startStatusName(any()) } returns "planned"
        every { groups.save(any()) } answers { firstArg() }
    }

    @Test
    fun replaceMembershipEarlyGates() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        // groupId 指向不存在组
        assertFailsWith<NotFoundException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = UUID(0, 77)))
        }
        // groupType 与目标组类型不一致
        val target = group("S1")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId!!) } returns target
        assertFailsWith<BadRequestException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = target.objectId!!, groupType = "phase"))
        }
        // groupId 为空且 groupType 为空
        assertFailsWith<BadRequestException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = null, groupType = "  "))
        }
        // groupType 不在项目内
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "ghost") } returns null
        assertFailsWith<NotFoundException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupType = "ghost"))
        }
        // item 不在项目/不存在
        every { itemRepo.findByObjectId(UUID(0, 78)) } returns null
        assertFailsWith<NotFoundException> {
            service.replaceMembership(UUID(0, 78), ItemGroupService.MembershipRequest(groupId = target.objectId!!))
        }
        // 非叶层类型不可直挂 item
        assertFailsWith<ConflictException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupType = "phase"))
        }
        // 目标组已完成
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        val done = group("D", status = "completed")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, done.objectId!!) } returns done
        assertFailsWith<ConflictException> {
            service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = done.objectId!!))
        }
    }

    @Test
    fun replaceMembershipMovesAcrossGroupsWithHistory() {
        val item = item()
        val itemId = item.objectId!!
        val target = group("S2", status = "active")
        val old = group("S1", status = "active")
        val oldRow = member(old.objectId!!, itemId)
        every { itemRepo.findByObjectId(itemId) } returns item
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId!!) } returns target
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        every { memberships.findByItemObjectIdIn(listOf(itemId)) } returns listOf(oldRow)
        every { groups.findAllByObjectIdIn(setOf(old.objectId!!)) } returns listOf(old)
        every { itemService.get(itemId) } returns itemDto(itemId)

        service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = target.objectId!!))

        verify { memberships.delete(oldRow) }
        verify {
            memberHistory.recordRemove(old.objectId!!, itemId, fixedInstant, toGroupObjectId = target.objectId!!, removedReason = null, actorMemberObjectId = UUID(0, 99))
        }
        verify {
            memberships.save(match { it.groupObjectId == target.objectId && it.itemObjectId == itemId })
            memberHistory.recordAdd(target.objectId!!, itemId, fixedInstant, fromGroupObjectId = old.objectId, addedReason = null, actorMemberObjectId = UUID(0, 99))
            itemService.applySprintPullSchedule(item)
            itemService.logMembershipActivity(itemId, old.name, target.name, null)
        }
    }

    @Test
    fun replaceMembershipCleansStaleFinalRowsAndIdempotentTimed() {
        val item = item()
        val itemId = item.objectId!!
        val done = group("D", status = "completed")
        val staleRow = member(done.objectId!!, itemId)
        val target = group("S2", status = "active")
        every { itemRepo.findByObjectId(itemId) } returns item
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId!!) } returns target
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        every { memberships.findByItemObjectIdIn(listOf(itemId)) } returns listOf(staleRow)
        every { groups.findAllByObjectIdIn(setOf(done.objectId!!)) } returns listOf(done)
        every { itemService.get(itemId) } returns itemDto(itemId)
        service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = target.objectId!!))
        verify { memberships.delete(staleRow) }

        // 已在目标组(幂等):不重写行,timed 仍补排期
        val liveRow = member(target.objectId!!, itemId)
        every { memberships.findByItemObjectIdIn(listOf(itemId)) } returns listOf(liveRow)
        every { groups.findAllByObjectIdIn(setOf(target.objectId!!)) } returns listOf(target)
        service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = target.objectId!!))
        verify { itemService.applySprintPullSchedule(item) }
        verify(exactly = 0) { memberships.delete(liveRow) }
    }

    @Test
    fun replaceMembershipRemoveClearsBoardOrder() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { itemService.get(itemId) } returns itemDto(itemId)
        service.replaceMembership(itemId, ItemGroupService.MembershipRequest(groupId = null, groupType = "sprint"))
        verify { itemService.removeBoardOrder(itemId) }
    }

    @Test
    fun boardMembershipS0TogglesFlagAndOrder() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { itemService.get(itemId) } returns itemDto(itemId)

        service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = true))
        verify { itemRepo.save(match { it.objectId == itemId && it.onBoard }) }

        service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = false))
        verify { itemRepo.save(match { it.objectId == itemId && !it.onBoard }) }
        verify { itemService.removeBoardOrder(itemId) }

        every { itemRepo.findByObjectId(UUID(0, 79)) } returns null
        assertFailsWith<NotFoundException> {
            service.boardMembership(UUID(0, 79), ItemGroupService.BoardMembershipRequest(onBoard = true))
        }
    }

    @Test
    fun boardMembershipWithGroupsAttachesToActiveSprint() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { itemService.get(itemId) } returns itemDto(itemId)
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        val active = group("active-sprint", status = "active")
        val planned = group("planned-sprint", status = "planned")
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(planned, active)

        service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = true))
        verify {
            memberships.save(match { it.groupObjectId == active.objectId && it.itemObjectId == itemId })
            memberHistory.recordAdd(active.objectId!!, itemId, fixedInstant, addedReason = "board", actorMemberObjectId = UUID(0, 99))
            itemService.applySprintPullSchedule(item)
            itemService.logMembershipActivity(itemId, null, active.name, null)
        }
    }

    /** spec 0302(YPJ-496):显式 groupId 优先于「最早 active」——四个门 + active/planned 两路。 */
    private fun stubExplicitGroup(item: Item, target: ItemGroup) {
        every { itemRepo.findByObjectId(item.objectId!!) } returns item
        every { itemService.get(item.objectId!!) } returns itemDto(item.objectId!!)
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        // 若无显式组级，缺省分支会选到这个早期 active —— 断言显式组优先时它是陪衬
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(group("earliest-active", status = "active"))
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, target.objectId!!) } returns target
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
    }

    @Test
    fun boardMembershipExplicitGroupOverridesEarliestActive() {
        val item = item()
        val target = group("picked", status = "active")
        stubExplicitGroup(item, target)

        service.boardMembership(
            item.objectId!!,
            ItemGroupService.BoardMembershipRequest(onBoard = true, groupId = target.objectId!!),
        )
        verify { memberships.save(match { it.groupObjectId == target.objectId && it.itemObjectId == item.objectId }) }
        verify(exactly = 0) { groups.save(any()) } // active 组不触发 start
    }

    @Test
    fun boardMembershipExplicitPlannedGroupStartsIt() {
        val item = item()
        val target = group("picked-planned", status = "planned")
        stubExplicitGroup(item, target)
        stubL1SprintWorkflow()
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "sprint") } returns sprintType
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"

        service.boardMembership(
            item.objectId!!,
            ItemGroupService.BoardMembershipRequest(onBoard = true, groupId = target.objectId!!),
        )
        // 显式 planned 组 → 自动激活(与缺省分支同口径)
        verify { groups.save(match { it.objectId == target.objectId && it.status == "active" }) }
        verify { memberships.save(match { it.groupObjectId == target.objectId && it.itemObjectId == item.objectId }) }
    }

    @Test
    fun boardMembershipExplicitGroupGates() {
        val item = item()
        // 组不存在
        every { itemRepo.findByObjectId(item.objectId!!) } returns item
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, UUID(0, 77)) } returns null
        assertFailsWith<NotFoundException> {
            service.boardMembership(
                item.objectId!!,
                ItemGroupService.BoardMembershipRequest(onBoard = true, groupId = UUID(0, 77)),
            )
        }
        // 非 level-1 组
        val phase = group("phase-g", type = "phase", status = "active")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, phase.objectId!!) } returns phase
        every { types.findByProjectObjectIdAndTypeKey(projectObjectId, "phase") } returns
            ItemGroupType(
                id = 2L,
                objectId = UUID(0, 90),
                projectObjectId = projectObjectId,
                typeKey = "phase",
                name = "Phase",
                builtin = true,
                timed = false,
            )
        assertFailsWith<BadRequestException> {
            service.boardMembership(
                item.objectId!!,
                ItemGroupService.BoardMembershipRequest(onBoard = true, groupId = phase.objectId!!),
            )
        }
        // 组已完成(FINAL)
        val done = group("done", status = "completed")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, done.objectId!!) } returns done
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        assertFailsWith<ConflictException> {
            service.boardMembership(
                item.objectId!!,
                ItemGroupService.BoardMembershipRequest(onBoard = true, groupId = done.objectId!!),
            )
        }
    }

    @Test
    fun boardMembershipWithGroupsStartsPlannedSprint() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { itemService.get(itemId) } returns itemDto(itemId)
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        val planned = group("planned-sprint", status = "planned")
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(planned)
        stubL1SprintWorkflow()
        every { workflow.applyAction(sprintType, "planned", "start") } returns "active"

        service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = true))
        verify { groups.save(match { it.objectId == planned.objectId && it.status == "active" }) }
        verify { memberships.save(match { it.groupObjectId == planned.objectId && it.itemObjectId == itemId }) }
        verify { groupStatusHistories.save(any()) }
    }

    @Test
    fun boardMembershipWithoutAttachableSprintConflicts() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(group("done", status = "completed"))
        assertFailsWith<ConflictException> {
            service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = true))
        }
    }

    @Test
    fun boardMembershipOffBoardWithGroupsRemovesMembership() {
        val item = item()
        val itemId = item.objectId!!
        every { itemRepo.findByObjectId(itemId) } returns item
        every { itemService.get(itemId) } returns itemDto(itemId)
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { workflow.finalStatusNames(sprintType) } returns emptySet()
        val active = group("active-sprint", status = "active")
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(active)

        service.boardMembership(itemId, ItemGroupService.BoardMembershipRequest(onBoard = false))
        verify { itemRepo.save(match { it.objectId == itemId && !it.onBoard }) }
        verify { itemService.removeBoardOrder(itemId) }
    }
}
