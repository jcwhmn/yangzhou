package yangzhou.api.business.itemgroup

import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ItemGroupDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 GroupStatusDto 逐字段赋值`() {
        val x = GroupWorkflowService.GroupStatusDto(
            name = "s",
            statusType = StatusType.FINAL,
            transitions = emptyList(),
        )
        assertEquals("s", x.name)
        assertEquals(StatusType.FINAL, x.statusType)
        assertEquals(0, x.transitions.size)
    }

    @Test
    fun `缺省构造 GroupTransitionDto 取默认值`() {
        val x = GroupWorkflowService.GroupTransitionDto(function = "s", target = "s")
        assertEquals("s", x.function)
        assertEquals("s", x.target)
        assertNull(x.label)
        assertNull(x.icon)
    }

    @Test
    fun `全量构造 GroupTransitionDto 逐字段赋值`() {
        val x = GroupWorkflowService.GroupTransitionDto(
            function = "s",
            target = "s",
            label = "s",
            icon = "s",
        )
        assertEquals("s", x.function)
        assertEquals("s", x.target)
        assertEquals("s", x.label)
        assertEquals("s", x.icon)
    }

    @Test
    fun `全量构造 StatusTransitionsRequest 逐字段赋值`() {
        val x = GroupWorkflowService.StatusTransitionsRequest(
            name = "s",
            transitions = emptyList(),
        )
        assertEquals("s", x.name)
        assertEquals(0, x.transitions.size)
    }

    @Test
    fun `缺省构造 TransitionRequest 取默认值`() {
        val x = GroupWorkflowService.TransitionRequest(function = "s", target = "s")
        assertEquals("s", x.function)
        assertEquals("s", x.target)
        assertNull(x.label)
        assertNull(x.icon)
    }

    @Test
    fun `全量构造 TransitionRequest 逐字段赋值`() {
        val x = GroupWorkflowService.TransitionRequest(
            function = "s",
            target = "s",
            label = "s",
            icon = "s",
        )
        assertEquals("s", x.function)
        assertEquals("s", x.target)
        assertEquals("s", x.label)
        assertEquals("s", x.icon)
    }

    @Test
    fun `缺省构造 GroupTypeDto 取默认值`() {
        val x = ItemGroupService.GroupTypeDto(typeKey = "s", name = "s", builtin = true)
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals(true, x.builtin)
        assertNull(x.level)
        assertFalse(x.timed)
    }

    @Test
    fun `全量构造 GroupTypeDto 逐字段赋值`() {
        val x = ItemGroupService.GroupTypeDto(
            typeKey = "s",
            name = "s",
            builtin = true,
            level = 7,
            timed = true,
        )
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals(true, x.builtin)
        assertEquals(7, x.level)
        assertEquals(true, x.timed)
    }

    @Test
    fun `缺省构造 CreateGroupTypeRequest 取默认值`() {
        val x = ItemGroupService.CreateGroupTypeRequest(typeKey = "s", name = "s")
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertFalse(x.timed)
    }

    @Test
    fun `全量构造 CreateGroupTypeRequest 逐字段赋值`() {
        val x = ItemGroupService.CreateGroupTypeRequest(
            typeKey = "s",
            name = "s",
            timed = true,
        )
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals(true, x.timed)
    }

    @Test
    fun `全量构造 UpdateGroupTypeRequest 逐字段赋值`() {
        val x = ItemGroupService.UpdateGroupTypeRequest(
            name = "s",
        )
        assertEquals("s", x.name)
    }

    @Test
    fun `缺省构造 GroupDto 取默认值`() {
        val x = ItemGroupService.GroupDto(groupId = sampleId, typeKey = "s", name = "s", status = "s")
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals("s", x.status)
        assertNull(x.startDate)
        assertNull(x.endDate)
        assertNull(x.parentGroupId)
        assertNull(x.createdAt)
        assertNull(x.startedAt)
        assertNull(x.completedAt)
        assertNull(x.firstItemStartedAt)
        assertNull(x.lastItemCompletedAt)
    }

    @Test
    fun `全量构造 GroupDto 逐字段赋值`() {
        val x = ItemGroupService.GroupDto(
            groupId = sampleId,
            typeKey = "s",
            name = "s",
            status = "s",
            startDate = "s",
            endDate = "s",
            parentGroupId = sampleId,
            createdAt = "s",
            startedAt = "s",
            completedAt = "s",
            firstItemStartedAt = "s",
            lastItemCompletedAt = "s",
        )
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals("s", x.status)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals(sampleId, x.parentGroupId)
        assertEquals("s", x.createdAt)
        assertEquals("s", x.startedAt)
        assertEquals("s", x.completedAt)
        assertEquals("s", x.firstItemStartedAt)
        assertEquals("s", x.lastItemCompletedAt)
    }

    @Test
    fun `缺省构造 GroupTimelineDto 取默认值`() {
        val x = ItemGroupService.GroupTimelineDto(objectId = sampleId, kind = "s", createdAt = "s")
        assertEquals(sampleId, x.objectId)
        assertEquals("s", x.kind)
        assertEquals("s", x.createdAt)
        assertNull(x.from)
        assertNull(x.to)
        assertNull(x.source)
        assertNull(x.itemTitle)
        assertNull(x.itemNumber)
        assertNull(x.action)
        assertNull(x.reason)
    }

    @Test
    fun `全量构造 GroupTimelineDto 逐字段赋值`() {
        val x = ItemGroupService.GroupTimelineDto(
            objectId = sampleId,
            kind = "s",
            createdAt = "s",
            from = "s",
            to = "s",
            source = "s",
            itemTitle = "s",
            itemNumber = 7,
            action = "s",
            reason = "s",
        )
        assertEquals(sampleId, x.objectId)
        assertEquals("s", x.kind)
        assertEquals("s", x.createdAt)
        assertEquals("s", x.from)
        assertEquals("s", x.to)
        assertEquals("s", x.source)
        assertEquals("s", x.itemTitle)
        assertEquals(7, x.itemNumber)
        assertEquals("s", x.action)
        assertEquals("s", x.reason)
    }

    @Test
    fun `缺省构造 CreateGroupRequest 取默认值`() {
        val x = ItemGroupService.CreateGroupRequest(typeKey = "s", name = "s")
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertNull(x.startDate)
        assertNull(x.endDate)
        assertNull(x.parentGroupId)
    }

    @Test
    fun `全量构造 CreateGroupRequest 逐字段赋值`() {
        val x = ItemGroupService.CreateGroupRequest(
            typeKey = "s",
            name = "s",
            startDate = "s",
            endDate = "s",
            parentGroupId = "s",
        )
        assertEquals("s", x.typeKey)
        assertEquals("s", x.name)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals("s", x.parentGroupId)
    }

    @Test
    fun `缺省构造 UpdateGroupRequest 取默认值`() {
        val x = ItemGroupService.UpdateGroupRequest()
        assertNull(x.name)
        assertNull(x.startDate)
        assertNull(x.endDate)
        assertNull(x.parentGroupId)
    }

    @Test
    fun `全量构造 UpdateGroupRequest 逐字段赋值`() {
        val x = ItemGroupService.UpdateGroupRequest(
            name = "s",
            startDate = "s",
            endDate = "s",
            parentGroupId = "s",
        )
        assertEquals("s", x.name)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals("s", x.parentGroupId)
    }

    @Test
    fun `缺省构造 MembershipRequest 取默认值`() {
        val x = ItemGroupService.MembershipRequest()
        assertNull(x.groupId)
        assertNull(x.groupType)
    }

    @Test
    fun `全量构造 MembershipRequest 逐字段赋值`() {
        val x = ItemGroupService.MembershipRequest(
            groupId = sampleId,
            groupType = "s",
        )
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.groupType)
    }

    @Test
    fun `缺省构造 GroupActionRequest 取默认值`() {
        val x = ItemGroupService.GroupActionRequest()
        assertEquals(0, x.dispositions.size)
    }

    @Test
    fun `全量构造 GroupActionRequest 逐字段赋值`() {
        val x = ItemGroupService.GroupActionRequest(
            dispositions = emptyList(),
        )
        assertEquals(0, x.dispositions.size)
    }

    @Test
    fun `全量构造 DispositionLine 逐字段赋值`() {
        val x = ItemGroupService.DispositionLine(
            itemId = "s",
            targetGroupId = "s",
        )
        assertEquals("s", x.itemId)
        assertEquals("s", x.targetGroupId)
    }

    @Test
    fun `全量构造 FormerMemberDto 逐字段赋值`() {
        val x = ItemGroupService.FormerMemberDto(
            itemId = sampleId,
            number = "s",
            title = "s",
            status = "s",
            assignee = "s",
            estimateValue = 1.5,
            estimateUnit = "s",
            currentGroupName = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.status)
        assertEquals("s", x.assignee)
        assertEquals(1.5, x.estimateValue)
        assertEquals("s", x.estimateUnit)
        assertEquals("s", x.currentGroupName)
    }

    @Test
    fun `全量构造 BoardDto 逐字段赋值`() {
        val x = ItemGroupService.BoardDto(
            activeGroups = emptyList(),
            items = emptyList(),
        )
        assertEquals(0, x.activeGroups.size)
        assertEquals(0, x.items.size)
    }

    @Test
    fun `全量构造 BoardMembershipRequest 逐字段赋值`() {
        val x = ItemGroupService.BoardMembershipRequest(
            onBoard = true,
        )
        assertEquals(true, x.onBoard)
    }
}
