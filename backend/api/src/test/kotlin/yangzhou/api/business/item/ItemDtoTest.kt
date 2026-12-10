package yangzhou.api.business.item

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ItemDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 MoveBoardOrderRequest 逐字段赋值`() {
        val x = ItemController.MoveBoardOrderRequest(
            itemId = sampleId,
            dir = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.dir)
    }

    @Test
    fun `全量构造 ApplyBoardOrderRequest 逐字段赋值`() {
        val x = ItemController.ApplyBoardOrderRequest(
            itemIds = listOf(sampleId),
        )
        assertEquals(listOf(sampleId), x.itemIds)
    }

    @Test
    fun `ApplyBoardOrderRequest 全量合法值通过校验`() {
        val x = ItemController.ApplyBoardOrderRequest(
            itemIds = listOf(sampleId),
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `ApplyBoardOrderRequest 的 itemIds 被 NotEmpty 拒`() {
        val x = ItemController.ApplyBoardOrderRequest(
            itemIds = emptyList(),
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "itemIds" })
    }

    @Test
    fun `全量构造 RequirementDto 逐字段赋值`() {
        val x = ItemService.RequirementDto(
            attribute = "s",
            minLevel = 7,
        )
        assertEquals("s", x.attribute)
        assertEquals(7, x.minLevel)
    }

    @Test
    fun `全量构造 ItemAttributeDto 逐字段赋值`() {
        val x = ItemService.ItemAttributeDto(
            attribute = "s",
            value = "s",
        )
        assertEquals("s", x.attribute)
        assertEquals("s", x.value)
    }

    @Test
    fun `全量构造 GitRefDto 逐字段赋值`() {
        val x = ItemService.GitRefDto(
            kind = "s",
            repo = "s",
            ref = "s",
            url = "s",
            state = "s",
        )
        assertEquals("s", x.kind)
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
        assertEquals("s", x.url)
        assertEquals("s", x.state)
    }

    @Test
    fun `缺省构造 ItemDto 取默认值`() {
        val x = ItemService.ItemDto(itemId = sampleId, number = "s", title = "s", description = "s", type = "s", status = "s", assignee = "s", parentItemId = sampleId, externalRef = "s", requirements = emptyList())
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.description)
        assertEquals("s", x.type)
        assertEquals("s", x.status)
        assertEquals("s", x.assignee)
        assertEquals(sampleId, x.parentItemId)
        assertNull(x.parentNumber)
        assertEquals("s", x.externalRef)
        assertEquals(emptyList(), x.requirements)
        assertEquals(0, x.attributes.size)
        assertEquals(0, x.labels.size)
        assertEquals(0, x.gitRefs.size)
        assertNull(x.assigneeColor)
        assertFalse(x.assigneeDisabled)
        assertFalse(x.dueSoon)
        assertNull(x.startDate)
        assertNull(x.dueDate)
        assertFalse(x.overdue)
        assertNull(x.feasSignal)
        assertFalse(x.blocked)
        assertNull(x.priority)
        assertNull(x.estimateValue)
        assertNull(x.estimateUnit)
        assertNull(x.createdAt)
        assertNull(x.sprintId)
        assertNull(x.sprintName)
        assertNull(x.boardOrder)
        assertFalse(x.onBoard)
        assertNull(x.closeReason)
        assertNull(x.closeNote)
        assertNull(x.autoAssignedSprintName)
        assertEquals(0, x.warnings.size)
        assertEquals(0, x.milestoneIds.size)
        assertEquals(0, x.totalMinutes)
        assertNull(x.startedAt)
        assertNull(x.completedAt)
    }

    @Test
    fun `全量构造 ItemDto 逐字段赋值`() {
        val x = ItemService.ItemDto(
            itemId = sampleId,
            number = "s",
            title = "s",
            description = "s",
            type = "s",
            status = "s",
            assignee = "s",
            parentItemId = sampleId,
            parentNumber = "s",
            externalRef = "s",
            requirements = emptyList(),
            attributes = emptyList(),
            labels = listOf("s"),
            gitRefs = emptyList(),
            assigneeColor = "s",
            assigneeDisabled = true,
            dueSoon = true,
            startDate = "s",
            dueDate = "s",
            overdue = true,
            feasSignal = "s",
            blocked = true,
            priority = "s",
            estimateValue = 1.5,
            estimateUnit = "s",
            createdAt = "s",
            sprintId = sampleId,
            sprintName = "s",
            boardOrder = 7,
            onBoard = true,
            closeReason = "s",
            closeNote = "s",
            autoAssignedSprintName = "s",
            warnings = listOf("s"),
            milestoneIds = listOf(sampleId),
            totalMinutes = 7L,
            startedAt = "s",
            completedAt = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.description)
        assertEquals("s", x.type)
        assertEquals("s", x.status)
        assertEquals("s", x.assignee)
        assertEquals(sampleId, x.parentItemId)
        assertEquals("s", x.parentNumber)
        assertEquals("s", x.externalRef)
        assertEquals(0, x.requirements.size)
        assertEquals(0, x.attributes.size)
        assertEquals(listOf("s"), x.labels)
        assertEquals(0, x.gitRefs.size)
        assertEquals("s", x.assigneeColor)
        assertEquals(true, x.assigneeDisabled)
        assertEquals(true, x.dueSoon)
        assertEquals("s", x.startDate)
        assertEquals("s", x.dueDate)
        assertEquals(true, x.overdue)
        assertEquals("s", x.feasSignal)
        assertEquals(true, x.blocked)
        assertEquals("s", x.priority)
        assertEquals(1.5, x.estimateValue)
        assertEquals("s", x.estimateUnit)
        assertEquals("s", x.createdAt)
        assertEquals(sampleId, x.sprintId)
        assertEquals("s", x.sprintName)
        assertEquals(7, x.boardOrder)
        assertEquals(true, x.onBoard)
        assertEquals("s", x.closeReason)
        assertEquals("s", x.closeNote)
        assertEquals("s", x.autoAssignedSprintName)
        assertEquals(listOf("s"), x.warnings)
        assertEquals(listOf(sampleId), x.milestoneIds)
        assertEquals(7L, x.totalMinutes)
        assertEquals("s", x.startedAt)
        assertEquals("s", x.completedAt)
    }

    @Test
    fun `全量构造 ApplyBoardOrderResponse 逐字段赋值`() {
        val x = ItemService.ApplyBoardOrderResponse(
            status = "s",
            ordered = emptyList(),
            report = ItemService.ApplyReport(applied = listOf("s"), ignored = listOf("s"), deduped = listOf("s")),
        )
        assertEquals("s", x.status)
        assertEquals(0, x.ordered.size)
        assertEquals(ItemService.ApplyReport(applied = listOf("s"), ignored = listOf("s"), deduped = listOf("s")), x.report)
    }

    @Test
    fun `全量构造 ApplyReport 逐字段赋值`() {
        val x = ItemService.ApplyReport(
            applied = listOf("s"),
            ignored = listOf("s"),
            deduped = listOf("s"),
        )
        assertEquals(listOf("s"), x.applied)
        assertEquals(listOf("s"), x.ignored)
        assertEquals(listOf("s"), x.deduped)
    }

    @Test
    fun `全量构造 MoveBoardOrderResponse 逐字段赋值`() {
        val x = ItemService.MoveBoardOrderResponse(
            status = "s",
            ordered = emptyList(),
        )
        assertEquals("s", x.status)
        assertEquals(0, x.ordered.size)
    }

    @Test
    fun `全量构造 OrderedBoardOrder 逐字段赋值`() {
        val x = ItemService.OrderedBoardOrder(
            itemId = sampleId,
            boardOrder = 7,
        )
        assertEquals(sampleId, x.itemId)
        assertEquals(7, x.boardOrder)
    }

    @Test
    fun `全量构造 RecycleItemDto 逐字段赋值`() {
        val x = ItemService.RecycleItemDto(
            itemId = sampleId,
            number = "s",
            title = "s",
            projectName = "s",
            deletedAt = "s",
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.projectName)
        assertEquals("s", x.deletedAt)
    }

    @Test
    fun `全量构造 ActivityDto 逐字段赋值`() {
        val x = ItemService.ActivityDto(
            objectId = sampleId,
            kind = "s",
            oldValue = "s",
            newValue = "s",
            reason = "s",
            actorMemberId = sampleId,
            createdAt = Instant.parse("2026-12-02T00:00:00Z"),
        )
        assertEquals(sampleId, x.objectId)
        assertEquals("s", x.kind)
        assertEquals("s", x.oldValue)
        assertEquals("s", x.newValue)
        assertEquals("s", x.reason)
        assertEquals(sampleId, x.actorMemberId)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), x.createdAt)
    }

    @Test
    fun `缺省构造 RequirementInput 取默认值`() {
        val x = RequirementInput(attribute = "s")
        assertEquals("s", x.attribute)
        assertNull(x.minLevel)
    }

    @Test
    fun `全量构造 RequirementInput 逐字段赋值`() {
        val x = RequirementInput(
            attribute = "s",
            minLevel = 7,
        )
        assertEquals("s", x.attribute)
        assertEquals(7, x.minLevel)
    }

    @Test
    fun `缺省构造 CreateItemRequest 取默认值`() {
        val x = CreateItemRequest(title = "s")
        assertEquals("s", x.title)
        assertNull(x.description)
        assertEquals("task", x.type)
        assertNull(x.parentItemId)
        assertNull(x.statusItemId)
        assertNull(x.externalRef)
        assertEquals(0, x.requirements.size)
        assertNull(x.sprintId)
        assertNull(x.estimateValue)
        assertNull(x.estimateUnit)
    }

    @Test
    fun `全量构造 CreateItemRequest 逐字段赋值`() {
        val x = CreateItemRequest(
            title = "s",
            description = "s",
            type = "s",
            parentItemId = sampleId,
            statusItemId = sampleId,
            externalRef = "s",
            requirements = emptyList(),
            sprintId = sampleId,
            estimateValue = "s",
            estimateUnit = "s",
        )
        assertEquals("s", x.title)
        assertEquals("s", x.description)
        assertEquals("s", x.type)
        assertEquals(sampleId, x.parentItemId)
        assertEquals(sampleId, x.statusItemId)
        assertEquals("s", x.externalRef)
        assertEquals(0, x.requirements.size)
        assertEquals(sampleId, x.sprintId)
        assertEquals("s", x.estimateValue)
        assertEquals("s", x.estimateUnit)
    }

    @Test
    fun `CreateItemRequest 全量合法值通过校验`() {
        val x = CreateItemRequest(
            title = "s",
            description = "s",
            type = "s",
            parentItemId = sampleId,
            statusItemId = sampleId,
            externalRef = "s",
            requirements = emptyList(),
            sprintId = sampleId,
            estimateValue = "s",
            estimateUnit = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateItemRequest 的 title 被 NotBlank 拒`() {
        val x = CreateItemRequest(
            title = " ",
            description = "s",
            type = "s",
            parentItemId = sampleId,
            statusItemId = sampleId,
            externalRef = "s",
            requirements = emptyList(),
            sprintId = sampleId,
            estimateValue = "s",
            estimateUnit = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "title" })
    }

    @Test
    fun `缺省构造 AssigneeRequest 取默认值`() {
        val x = AssigneeRequest()
        assertNull(x.assigneeItemId)
    }

    @Test
    fun `全量构造 AssigneeRequest 逐字段赋值`() {
        val x = AssigneeRequest(
            assigneeItemId = sampleId,
        )
        assertEquals(sampleId, x.assigneeItemId)
    }

    @Test
    fun `缺省构造 ReplaceRequirementsRequest 取默认值`() {
        val x = ReplaceRequirementsRequest()
        assertEquals(0, x.requirements.size)
    }

    @Test
    fun `全量构造 ReplaceRequirementsRequest 逐字段赋值`() {
        val x = ReplaceRequirementsRequest(
            requirements = emptyList(),
        )
        assertEquals(0, x.requirements.size)
    }

    @Test
    fun `缺省构造 ReplaceItemAttributesRequest 取默认值`() {
        val x = ReplaceItemAttributesRequest()
        assertEquals(0, x.values.size)
    }

    @Test
    fun `全量构造 ReplaceItemAttributesRequest 逐字段赋值`() {
        val x = ReplaceItemAttributesRequest(
            values = emptyList(),
        )
        assertEquals(0, x.values.size)
    }

    @Test
    fun `缺省构造 ReplaceLabelsRequest 取默认值`() {
        val x = ReplaceLabelsRequest()
        assertEquals(0, x.labels.size)
    }

    @Test
    fun `全量构造 ReplaceLabelsRequest 逐字段赋值`() {
        val x = ReplaceLabelsRequest(
            labels = listOf("s"),
        )
        assertEquals(listOf("s"), x.labels)
    }

    @Test
    fun `全量构造 AttributeValueInput 逐字段赋值`() {
        val x = AttributeValueInput(
            attribute = "s",
            value = "s",
        )
        assertEquals("s", x.attribute)
        assertEquals("s", x.value)
    }

    @Test
    fun `缺省构造 UpdateItemRequest 取默认值`() {
        val x = UpdateItemRequest()
        assertNull(x.title)
        assertNull(x.description)
        assertNull(x.type)
        assertNull(x.statusItemId)
        assertNull(x.parentItemId)
        assertNull(x.startDate)
        assertNull(x.dueDate)
        assertNull(x.priority)
        assertNull(x.estimateValue)
        assertNull(x.estimateUnit)
        assertNull(x.closeReason)
        assertNull(x.closeNote)
    }

    @Test
    fun `全量构造 UpdateItemRequest 逐字段赋值`() {
        val x = UpdateItemRequest(
            title = "s",
            description = "s",
            type = "s",
            statusItemId = sampleId,
            parentItemId = sampleId,
            startDate = "s",
            dueDate = "s",
            priority = "s",
            estimateValue = "s",
            estimateUnit = "s",
            closeReason = "s",
            closeNote = "s",
        )
        assertEquals("s", x.title)
        assertEquals("s", x.description)
        assertEquals("s", x.type)
        assertEquals(sampleId, x.statusItemId)
        assertEquals(sampleId, x.parentItemId)
        assertEquals("s", x.startDate)
        assertEquals("s", x.dueDate)
        assertEquals("s", x.priority)
        assertEquals("s", x.estimateValue)
        assertEquals("s", x.estimateUnit)
        assertEquals("s", x.closeReason)
        assertEquals("s", x.closeNote)
    }
}
