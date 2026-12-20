package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.verify
import yangzhou.api.business.item.ItemService
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.GroupActivity
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemGroupMemberHistory
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.Member
import yangzhou.persistence.StatusType
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** spec 0208:查询/派生端点缺口(listGroups/getGroup/timeline/items/backlog/board/formerMembers)。 */
class ItemGroupServiceQueryUnitTest : ItemGroupServiceFixture() {
    private fun member(
        groupId: UUID,
        itemId: UUID,
    ) = ItemGroupMember(groupObjectId = groupId, itemObjectId = itemId)

    private fun itemHistory(
        itemId: UUID,
        to: UUID,
        at: Instant,
    ) = ItemStatusHistory(itemObjectId = itemId, toStatusObjectId = to, source = "action", createdAt = at)

    private fun groupHistory(
        groupId: UUID,
        to: UUID,
        at: Instant,
        from: UUID? = null,
        source: String = "action",
    ) = statusHistory(toStatusObjectId = to, groupObjectId = groupId, at = at, source = source, from = from)

    @Test
    fun listLevel1GroupsReturnsEmptyWithoutLevel1() {
        assertTrue(service.listLevel1Groups("CHE").isEmpty())
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(group("S1"), group("P1", type = "phase"))
        assertEquals(listOf("S1"), service.listLevel1Groups("CHE").map { it.name })
    }

    @Test
    fun listGroupsAppliesTypeLevelAndParentFilters() {
        val parent = group("P1", type = "phase")
        val s1 = group("S1", parentObjectId = parent.objectId)
        val s2 = group("S2")
        val all = listOf(s1, s2, parent)
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns all
        assertEquals(3, service.listGroups("CHE", typeKey = null).size)
        assertEquals(listOf("S1", "S2"), service.listGroups("CHE", typeKey = "sprint").map { it.name })
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 2) } returns phaseType
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        assertEquals(listOf("P1"), service.listGroups("CHE", typeKey = null, level = 2).map { it.name })
        assertEquals(listOf("S1"), service.listGroups("CHE", typeKey = null, parentId = parent.objectId).map { it.name })
        assertEquals(
            listOf("S1"),
            service.listGroups("CHE", typeKey = "sprint", level = 1, parentId = parent.objectId).map { it.name },
        )
    }

    @Test
    fun listGroupsDerivesCompletedAtForCompletedGroups() {
        val done = group("D1", status = "completed")
        val legacy = group("G1", type = "ghost", status = "completed") // 类型缺失/无史行 = 存量组
        val open = group("S1")
        val finalId = UUID(0, 201)
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(done, legacy, open)
        every { groupStatusHistories.findByGroupObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns
            listOf(groupHistory(done.objectId!!, finalId, Instant.parse("2026-01-02T00:00:00Z")))
        // spec 0367(YPJ-607):类型/组状态改批量取回(sprintType.id = 1L)
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprintType, phaseType, releaseType)
        every { groupStatuses.findByGroupTypeIdIn(listOf(1L)) } returns
            listOf(groupStatus("completed", StatusType.FINAL, objectId = finalId))
        val byName = service.listGroups("CHE", typeKey = null).associateBy { it.name }
        assertEquals("2026-01-02T00:00:00Z", byName.getValue("D1").completedAt)
        assertNull(byName.getValue("G1").completedAt)
        assertNull(byName.getValue("S1").completedAt)
    }

    /** spec 0367(YPJ-607):多类型 completed 组一次批量派生,FINAL 集按 type 各自隔离。 */
    @Test
    fun listGroupsDerivesCompletedAtAcrossTypesInOneBatch() {
        val doneSprint = group("D1", status = "completed")
        val donePhase = group("P1", type = "phase", status = "completed")
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(doneSprint, donePhase)
        every { groupStatusHistories.findByGroupObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns
            listOf(
                groupHistory(doneSprint.objectId!!, UUID(0, 201), Instant.parse("2026-01-02T00:00:00Z")),
                groupHistory(donePhase.objectId!!, UUID(0, 202), Instant.parse("2026-01-03T00:00:00Z")),
            )
        every { types.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(sprintType, phaseType)
        every { groupStatuses.findByGroupTypeIdIn(listOf(1L, 2L)) } returns
            listOf(
                groupStatus("completed", StatusType.FINAL, objectId = UUID(0, 201)), // groupTypeId=1(sprint)
                groupStatus("done", StatusType.FINAL, objectId = UUID(0, 202)).copy(groupTypeId = 2L), // phase
                groupStatus("active", StatusType.ACTIVE).copy(groupTypeId = 2L), // 非 FINAL 不入集合
            )
        val byName = service.listGroups("CHE", typeKey = null).associateBy { it.name }
        assertEquals("2026-01-02T00:00:00Z", byName.getValue("D1").completedAt)
        assertEquals("2026-01-03T00:00:00Z", byName.getValue("P1").completedAt)
    }

    @Test
    fun getGroupDerivesLifecycleFromHistory() {
        val g = group("S1")
        val gid = g.objectId!!
        val planned = UUID(0, 101)
        val active = UUID(0, 102)
        val completed = UUID(0, 103)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START, objectId = planned),
                groupStatus("active", StatusType.ACTIVE, objectId = active),
                groupStatus("completed", StatusType.FINAL, objectId = completed),
            )
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(
                groupHistory(gid, planned, fixedInstant, source = "created"),
                groupHistory(gid, active, fixedInstant.plusSeconds(60)),
                groupHistory(gid, completed, fixedInstant.plusSeconds(120)),
            )
        // 无成员 → item 派生值为 null
        val empty = service.getGroup("CHE", gid)
        assertEquals(fixedInstant.plusSeconds(60).toString(), empty.startedAt)
        assertEquals(fixedInstant.plusSeconds(120).toString(), empty.completedAt)
        assertNull(empty.firstItemStartedAt)
        assertNull(empty.lastItemCompletedAt)

        val a = UUID(0, 51)
        val b = UUID(0, 52)
        val todo = UUID(0, 201)
        val done = UUID(0, 202)
        every { memberships.findByGroupObjectId(gid) } returns listOf(member(gid, a), member(gid, b))
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns
            listOf(status("todo", StatusType.START, objectId = todo), status("done", StatusType.FINAL, objectId = done))
        every { itemStatusHistories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(listOf(a, b)) } returns
            listOf(
                itemHistory(a, todo, fixedInstant),
                itemHistory(a, active, fixedInstant.plusSeconds(60)),
                itemHistory(a, done, fixedInstant.plusSeconds(300)),
                itemHistory(b, todo, fixedInstant),
                itemHistory(b, active, fixedInstant.plusSeconds(120)),
                itemHistory(b, done, fixedInstant.plusSeconds(240)),
            )
        val withMembers = service.getGroup("CHE", gid)
        assertEquals(fixedInstant.plusSeconds(60).toString(), withMembers.firstItemStartedAt)
        assertEquals(fixedInstant.plusSeconds(300).toString(), withMembers.lastItemCompletedAt)
    }

    @Test
    fun getGroupTimelineMergesStatusAndMemberEpisodes() {
        val g = group("S1")
        val gid = g.objectId!!
        val planned = UUID(0, 101)
        val active = UUID(0, 102)
        val itemId = UUID(0, 51)
        val child = group("子组", type = "phase")
        val childId = child.objectId!!
        val unknownId = UUID(0, 53)
        val toGroupId = UUID(0, 13)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START, objectId = planned),
                groupStatus("active", StatusType.ACTIVE, objectId = active),
            )
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(
                groupHistory(gid, planned, fixedInstant, source = "created"),
                groupHistory(gid, active, fixedInstant.plusSeconds(60), from = planned),
            )
        val joining = ItemGroupMemberHistory(
            groupObjectId = gid,
            itemObjectId = itemId,
            addedAt = fixedInstant.plusSeconds(120),
            removedAt = fixedInstant.plusSeconds(180),
            toGroupObjectId = toGroupId,
            addedReason = "manual",
            removedReason = "disposition",
        )
        val fromChild = ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = childId, addedAt = fixedInstant.plusSeconds(240))
        val ghost = ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = unknownId, addedAt = fixedInstant.plusSeconds(300))
        every { memberHistory.findByGroupObjectId(gid) } returns listOf(joining, fromChild, ghost)
        every { itemRepo.findAllByObjectIdIn(setOf(itemId, childId, unknownId)) } returns listOf(item(itemId))
        every { groups.findAllByObjectIdIn(setOf(childId, unknownId)) } returns listOf(child)
        val toGroup = group("目标组", type = "phase")
        every { groups.findAllByObjectIdIn(setOf(toGroupId)) } returns listOf(toGroup.copy(objectId = toGroupId))

        val out = service.getGroupTimeline("CHE", gid)
        // DESC 出参
        assertEquals(out.map { it.createdAt }.sortedDescending(), out.map { it.createdAt })
        val created = out.first { it.source == "created" }
        assertEquals("planned", created.to)
        assertNull(created.from)
        val action = out.first { it.source == "action" }
        assertEquals("planned", action.from)
        assertEquals("active", action.to)
        val leave = out.first { it.action == "leave" }
        assertEquals("disposition", leave.reason)
        assertEquals("目标组", leave.to)
        assertEquals(1, leave.itemNumber)
        val childJoin = out.first { it.objectId == fromChild.objectId }
        assertEquals("子组", childJoin.itemTitle)
        assertNull(childJoin.itemNumber)
        assertEquals("manual", out.first { it.objectId == joining.objectId && it.action == "join" }.reason)
        assertEquals("-", out.first { it.objectId == ghost.objectId }.itemTitle)
    }

    @Test
    fun getGroupTimelineDegradesUnknownStatusAndToGroup() {
        val g = group("S1")
        val gid = g.objectId!!
        val known = UUID(0, 101)
        val unknownFrom = UUID(0, 199)
        val toGroupId = UUID(0, 13)
        val memberId = UUID(0, 51)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START, objectId = known))
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(
                groupHistory(gid, known, fixedInstant, source = "created"),
                // from 不在状态表、to 也不在 → from null / to "-"
                yangzhou.persistence.GroupStatusHistory(
                    groupObjectId = gid,
                    fromGroupStatusObjectId = unknownFrom,
                    toGroupStatusObjectId = UUID(0, 300),
                    source = "action",
                    createdAt = fixedInstant.plusSeconds(30),
                ),
            )
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(
                ItemGroupMemberHistory(
                    groupObjectId = gid,
                    itemObjectId = memberId,
                    addedAt = fixedInstant.plusSeconds(60),
                    removedAt = fixedInstant.plusSeconds(90),
                    toGroupObjectId = toGroupId,
                ),
            )
        every { itemRepo.findAllByObjectIdIn(setOf(memberId)) } returns listOf(item(memberId))
        // relatedNames 只含别的 id(或缺省):to 组名回 null
        every { groups.findAllByObjectIdIn(any()) } returns emptyList()

        val rows = service.getGroupTimeline("CHE", gid)

        val action = rows.first { it.source == "action" }
        assertNull(action.from)
        assertEquals("-", action.to)
        val leave = rows.first { it.action == "leave" }
        assertNull(leave.to)
        assertEquals(1, leave.itemNumber)
    }

    @Test
    fun getGroupTimelineResolvesFromGroupNameAndDegradesWhenMissing() {
        val g = group("S1")
        val gid = g.objectId!!
        val movedIn = UUID(0, 51)
        val fromKnown = UUID(0, 21)
        val fromMissing = UUID(0, 22)
        val sourceGroup = group("源组", type = "phase")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START, objectId = UUID(0, 101)))
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns emptyList()
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(
                ItemGroupMemberHistory(
                    groupObjectId = gid,
                    itemObjectId = movedIn,
                    addedAt = fixedInstant,
                    fromGroupObjectId = fromKnown,
                ),
                ItemGroupMemberHistory(
                    groupObjectId = gid,
                    itemObjectId = movedIn,
                    addedAt = fixedInstant.plusSeconds(60),
                    fromGroupObjectId = fromMissing,
                ),
            )
        every { itemRepo.findAllByObjectIdIn(setOf(movedIn)) } returns emptyList()
        // 一次查齐 relatedIds:fromKnown 命中名字;fromMissing 不在返回集 → 该行 from 回 null
        every { groups.findAllByObjectIdIn(setOf(fromKnown, fromMissing)) } returns listOf(sourceGroup.copy(objectId = fromKnown))

        val joins = service.getGroupTimeline("CHE", gid).filter { it.action == "join" }
        assertEquals(2, joins.size)
        assertEquals(setOf("源组", null), joins.map { it.from }.toSet())
        assertNull(joins[0].to)
    }

    @Test
    fun getGroupTimelineSynthesizesCreatedRowWhenMissing() {
        val g = group("S1")
        val gid = g.objectId!!
        val planned = UUID(0, 101)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START, objectId = planned))
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(groupHistory(gid, planned, fixedInstant.plusSeconds(60)))
        val synthetic = service.getGroupTimeline("CHE", gid).filter { it.source == "created" }
        assertEquals(1, synthetic.size)
        assertEquals(g.objectId, synthetic[0].objectId)

        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns emptyList()
        val only = service.getGroupTimeline("CHE", gid)
        assertEquals(1, only.size)
        assertEquals("status", only[0].kind)
        assertEquals("created", only[0].source)
    }

    @Test
    fun itemsAndBacklogFollowMembership() {
        val g = group("S1")
        val gid = g.objectId!!
        val a = UUID(0, 51)
        val b = UUID(0, 52)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        assertTrue(service.items("CHE", gid).isEmpty())
        every { memberships.findByGroupObjectId(gid) } returns listOf(member(gid, a))
        every { itemRepo.findActiveObjectIdsIn(listOf(a)) } returns listOf(a)
        every { itemService.list("CHE", onlyIds = setOf(a)) } returns listOf(itemDto(a))
        assertEquals(listOf(a), service.items("CHE", gid).map { it.itemId })

        every { itemService.list("CHE", scope = ItemService.ListScope.BACKLOG) } returns listOf(itemDto(b))
        assertEquals(listOf(b), service.backlog("CHE").map { it.itemId })
    }

    @Test
    fun itemsSkipsListWhenAllMembersDeleted() {
        val g = group("S1")
        val gid = g.objectId!!
        val a = UUID(0, 51)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { memberships.findByGroupObjectId(gid) } returns listOf(member(gid, a))
        every { itemRepo.findActiveObjectIdsIn(listOf(a)) } returns emptyList()

        assertTrue(service.items("CHE", gid).isEmpty())
        verify(exactly = 0) { itemService.list(any(), any(), any()) }
    }

    @Test
    fun boardFallsBackToBacklogComplementWithoutGroups() {
        val a = UUID(0, 51)
        every { itemService.list("CHE", scope = ItemService.ListScope.NON_BACKLOG) } returns listOf(itemDto(a))
        val out = service.board("CHE")
        assertTrue(out.activeGroups.isEmpty())
        assertEquals(listOf(a), out.items.map { it.itemId })
        // YPJ-571(spec 0336):无 active 只调一次 list(NON_BACKLOG),不再 backlogOnly + 全量两遍
        verify(exactly = 1) { itemService.list("CHE", scope = ItemService.ListScope.NON_BACKLOG) }
        verify(exactly = 0) { itemService.list("CHE", scope = ItemService.ListScope.BACKLOG) }
        verify(exactly = 0) { itemService.list("CHE", scope = ItemService.ListScope.ALL) }
    }

    @Test
    fun boardUnionsActiveGroupMembers() {
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        val active = group("进行中", status = "active")
        val planned = group("计划中", status = "planned")
        val a = UUID(0, 51)
        val b = UUID(0, 52)
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(active, planned)
        every { memberships.findByGroupObjectId(active.objectId!!) } returns listOf(member(active.objectId!!, a))
        every { memberships.findByGroupObjectIdIn(listOf(active.objectId!!)) } returns listOf(member(active.objectId!!, a))
        every { itemRepo.findActiveObjectIdsIn(setOf(a)) } returns listOf(a)
        every { itemService.listBoardItems("CHE", setOf(a)) } returns listOf(ItemService.ItemCardDto.of(itemDto(a)))
        val out = service.board("CHE")
        assertEquals(listOf("进行中"), out.activeGroups.map { it.name })
        assertEquals(listOf(a), out.items.map { it.itemId })
        verify(exactly = 1) { itemService.listBoardItems("CHE", setOf(a)) } // YPJ-600:board 不再走 list(onlyIds)
        assertEquals(setOf(a), service.boardItemObjectIds("CHE"))

        every { memberships.findByGroupObjectId(active.objectId!!) } returns emptyList()
        assertTrue(service.board("CHE").items.isEmpty())
    }

    @Test
    fun boardActiveAllMembersDeletedReturnsEmptyWithoutList() {
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        val active = group("进行中", status = "active")
        val a = UUID(0, 51)
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(active)
        every { memberships.findByGroupObjectId(active.objectId!!) } returns listOf(member(active.objectId!!, a))
        every { itemRepo.findActiveObjectIdsIn(setOf(a)) } returns emptyList()

        val out = service.board("CHE")
        assertEquals(listOf("进行中"), out.activeGroups.map { it.name })
        assertTrue(out.items.isEmpty())
        verify(exactly = 0) { itemService.list(any(), any(), any()) }
        verify(exactly = 0) { itemService.listBoardItems(any(), any()) }
    }

    @Test
    fun groupMemberItemsUnionLeafAndChildGroups() {
        val parent = group("P1", type = "phase")
        val leaf1 = group("S1", parentObjectId = parent.objectId)
        val leaf2 = group("S2", parentObjectId = parent.objectId)
        val a = UUID(0, 51)
        val b = UUID(0, 52)
        every { groups.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns listOf(parent, leaf1, leaf2)
        every { memberships.findByGroupObjectIdIn(any()) } answers {
            val ids = firstArg<Collection<UUID>>()
            listOf(member(leaf1.objectId!!, a), member(leaf2.objectId!!, b)).filter { it.groupObjectId in ids }
        }
        assertEquals(setOf(a), service.groupMemberItemObjectIds("CHE", listOf(leaf1.objectId!!)))
        assertEquals(setOf(a, b), service.groupMemberItemObjectIds("CHE", listOf(parent.objectId!!)))
        // 两次调用(leaf 组 / 父组)各一次批量,恒不逐叶直查
        verify(exactly = 2) { memberships.findByGroupObjectIdIn(any()) }
        verify(exactly = 0) { memberships.findByGroupObjectId(any()) }
        val ghost = UUID(0, 99)
        assertFailsWith<NotFoundException> { service.groupMemberItemObjectIds("CHE", listOf(ghost)) }
    }

    @Test
    fun formerMembersRequiresCompletionThenFiltersEpisodes() {
        val g = group("S1", status = "active")
        val gid = g.objectId!!
        val planned = UUID(0, 101)
        val active = UUID(0, 102)
        val completed = UUID(0, 103)
        val gone = UUID(0, 51)
        val live = UUID(0, 52)
        val early = UUID(0, 53)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                groupStatus("planned", StatusType.START, objectId = planned),
                groupStatus("active", StatusType.ACTIVE, objectId = active),
                groupStatus("completed", StatusType.FINAL, objectId = completed),
            )
        // 无完成史行 → 空段
        assertTrue(service.formerMembers("CHE", gid).isEmpty())
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(groupHistory(gid, completed, fixedInstant))
        // 本组仍 FINAL → 空段
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
        every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g.copy(status = "completed")
        assertTrue(service.formerMembers("CHE", gid).isEmpty())

        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { memberships.findByGroupObjectId(gid) } returns listOf(member(gid, live))
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(
                ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = gone, addedAt = fixedInstant, removedAt = fixedInstant.plusSeconds(60)),
                ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = live, addedAt = fixedInstant, removedAt = fixedInstant.plusSeconds(60)),
                ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = early, addedAt = fixedInstant, removedAt = fixedInstant.minusSeconds(60)),
                ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = UUID(0, 54), addedAt = fixedInstant),
            )
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns
            listOf(status("todo", StatusType.START, objectId = UUID(0, 201)))
        every { itemService.listBoardItems("CHE", setOf(gone)) } returns listOf(ItemService.ItemCardDto.of(itemDto(gone)))
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        val currentGroup = group("当前 Sprint", status = "active")
        every { memberships.findByItemObjectIdIn(listOf(gone)) } returns
            listOf(member(currentGroup.objectId!!, gone))
        every { groups.findAllByObjectIdIn(setOf(currentGroup.objectId!!)) } returns listOf(currentGroup)
        val out = service.formerMembers("CHE", gid)
        assertEquals(listOf(gone), out.map { it.itemId })
        assertEquals("当前 Sprint", out[0].currentGroupName)

        // 候选为空(成员全为现役/终态前移出) → 空段
        every { itemService.listBoardItems("CHE", setOf(gone)) } returns emptyList()
        assertTrue(service.formerMembers("CHE", gid).isEmpty())
    }

    @Test
    fun formerMembersSkipsFinalItemsAndResolvesOnlyLiveLevel1Groups() {
        val g = group("S1", status = "active")
        val gid = g.objectId!!
        val completed = UUID(0, 103)
        val doneStatus = UUID(0, 201)
        val todoStatus = UUID(0, 202)
        val goneFinal = UUID(0, 51)
        val goneOpen = UUID(0, 52)
        val goneInFinalGroup = UUID(0, 53)
        val phaseId = UUID(0, 61)
        val activeSprint = group("当前 Sprint", status = "active")
        val completedSprint = group("旧 Sprint", status = "completed")
        val phase = group("阶段", type = "phase", status = "active")
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("planned", StatusType.START), groupStatus("completed", StatusType.FINAL, objectId = completed))
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(groupHistory(gid, completed, fixedInstant))
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(goneFinal, goneOpen, goneInFinalGroup).map {
                ItemGroupMemberHistory(
                    groupObjectId = gid,
                    itemObjectId = it,
                    addedAt = fixedInstant,
                    removedAt = fixedInstant.plusSeconds(60),
                )
            }
        // 终态票在候选里被滤掉(736/737)
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns
            listOf(
                yangzhou.persistence.Status(id = 201L, objectId = doneStatus, projectObjectId = projectObjectId, name = "Done", statusType = StatusType.FINAL),
                yangzhou.persistence.Status(id = 202L, objectId = todoStatus, projectObjectId = projectObjectId, name = "Todo", statusType = StatusType.START),
            )
        every { itemService.listBoardItems("CHE", setOf(goneFinal, goneOpen, goneInFinalGroup)) } returns
            listOf(
                ItemService.ItemCardDto.of(itemDto(goneFinal, status = "Done")), // YPJ-341:状态名与状态表同源,fixture 对齐
                ItemService.ItemCardDto.of(itemDto(goneOpen, status = "Todo")),
                ItemService.ItemCardDto.of(itemDto(goneInFinalGroup, status = "Todo")),
            )
        every { types.findByProjectObjectIdAndLevel(projectObjectId, 1) } returns sprintType
        every { workflow.finalStatusNames(sprintType) } returns setOf("completed")
        // 现属组:一个 active sprint(算名字)、一个已完成 sprint(不算)、一个 phase(类型不符不算)
        every { memberships.findByItemObjectIdIn(any()) } returns
            listOf(
                member(activeSprint.objectId!!, goneOpen),
                member(completedSprint.objectId!!, goneFinal),
                member(phase.objectId!!, goneInFinalGroup),
            )
        every { groups.findAllByObjectIdIn(any()) } returns listOf(activeSprint, completedSprint, phase)

        val rows = service.formerMembers("CHE", gid)

        // YPJ-341 已修:终态票按状态名滤除,段只剩非终态两张;现属组解析断言不变
        assertEquals(setOf(goneOpen, goneInFinalGroup), rows.map { it.itemId }.toSet())
        assertEquals("当前 Sprint", rows.first { it.itemId == goneOpen }.currentGroupName)
        assertNull(rows.first { it.itemId == goneInFinalGroup }.currentGroupName)
        assertEquals("Todo", rows.first { it.itemId == goneOpen }.status)
    }

    @Test
    fun formerMembersWithoutLevel1HasNoCurrentGroup() {
        val g = group("S1", status = "active")
        val gid = g.objectId!!
        val completed = UUID(0, 103)
        val gone = UUID(0, 51)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(groupStatus("completed", StatusType.FINAL, objectId = completed))
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns
            listOf(groupHistory(gid, completed, fixedInstant))
        every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
        every { memberHistory.findByGroupObjectId(gid) } returns
            listOf(ItemGroupMemberHistory(groupObjectId = gid, itemObjectId = gone, addedAt = fixedInstant, removedAt = fixedInstant.plusSeconds(60)))
        every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns emptyList()
        every { itemService.listBoardItems("CHE", setOf(gone)) } returns listOf(ItemService.ItemCardDto.of(itemDto(gone)))
        // level1Key 缺省 null → 现属组不解析
        val out = service.formerMembers("CHE", gid)
        assertEquals(listOf(gone), out.map { it.itemId })
        assertNull(out[0].currentGroupName)
    }

    @Test
    fun getGroupTimelineIncludesGroupActivityAndResolvesActor() {
        val g = group("S1")
        val gid = g.objectId!!
        val actorId = UUID(0, 55)
        every { groups.findByProjectObjectIdAndObjectId(projectObjectId, gid) } returns g
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns emptyList()
        every { groupStatusHistories.findByGroupObjectIdOrderByCreatedAtAscIdAsc(gid) } returns emptyList()
        every { memberHistory.findByGroupObjectId(gid) } returns emptyList()
        every { groupActivities.findByGroupObjectIdOrderByCreatedAtAsc(gid) } returns
            listOf(
                GroupActivity(
                    groupObjectId = gid,
                    kind = "renamed",
                    fromValue = "S1",
                    toValue = "S2",
                    actorMemberObjectId = actorId,
                    createdAt = fixedInstant.plusSeconds(10),
                ),
                GroupActivity(
                    groupObjectId = gid,
                    kind = "closure",
                    fromValue = "2",
                    toValue = "Backlog",
                    createdAt = fixedInstant.plusSeconds(20),
                ),
            )
        every { members.findAllByObjectIdIn(setOf(actorId)) } returns
            listOf(Member(id = 1L, objectId = actorId, workspaceObjectId = UUID(0, 9), username = null, passwordHash = null, displayName = "张三"))

        val rows = service.getGroupTimeline("CHE", gid)

        val renamed = rows.first { it.action == "renamed" }
        assertEquals("S1", renamed.from)
        assertEquals("S2", renamed.to)
        assertEquals("张三", renamed.actor)
        assertEquals("group", renamed.kind)
        assertNull(rows.first { it.action == "closure" }.actor)
        // 合成 created 行仍存在且 actor 空
        assertNull(rows.first { it.source == "created" }.actor)
    }
}
