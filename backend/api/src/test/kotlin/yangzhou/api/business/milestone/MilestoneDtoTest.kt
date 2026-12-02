package yangzhou.api.business.milestone

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class MilestoneDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `缺省构造 CreateMilestoneRequest 取默认值`() {
        val x = CreateMilestoneRequest(name = "s")
        assertEquals("s", x.name)
        assertNull(x.targetDate)
        assertNull(x.description)
        assertNull(x.owner)
    }

    @Test
    fun `全量构造 CreateMilestoneRequest 逐字段赋值`() {
        val x = CreateMilestoneRequest(
            name = "s",
            targetDate = "s",
            description = "s",
            owner = "s",
        )
        assertEquals("s", x.name)
        assertEquals("s", x.targetDate)
        assertEquals("s", x.description)
        assertEquals("s", x.owner)
    }

    @Test
    fun `CreateMilestoneRequest 全量合法值通过校验`() {
        val x = CreateMilestoneRequest(
            name = "s",
            targetDate = "s",
            description = "s",
            owner = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateMilestoneRequest 的 name 被 NotBlank 拒`() {
        val x = CreateMilestoneRequest(
            name = " ",
            targetDate = "s",
            description = "s",
            owner = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `缺省构造 UpdateMilestoneRequest 取默认值`() {
        val x = UpdateMilestoneRequest()
        assertNull(x.name)
        assertNull(x.targetDate)
        assertNull(x.status)
        assertNull(x.description)
        assertNull(x.owner)
    }

    @Test
    fun `全量构造 UpdateMilestoneRequest 逐字段赋值`() {
        val x = UpdateMilestoneRequest(
            name = "s",
            targetDate = "s",
            status = "s",
            description = "s",
            owner = "s",
        )
        assertEquals("s", x.name)
        assertEquals("s", x.targetDate)
        assertEquals("s", x.status)
        assertEquals("s", x.description)
        assertEquals("s", x.owner)
    }

    @Test
    fun `缺省构造 MilestoneDto 取默认值`() {
        val x = MilestoneService.MilestoneDto(milestoneId = sampleId, name = "s", status = "s")
        assertEquals(sampleId, x.milestoneId)
        assertEquals("s", x.name)
        assertNull(x.description)
        assertNull(x.owner)
        assertEquals("s", x.status)
        assertNull(x.targetDate)
        assertFalse(x.overdue)
        assertFalse(x.dueSoon)
        assertNull(x.daysToTarget)
        assertNull(x.gateDone)
        assertNull(x.gateTotal)
    }

    @Test
    fun `全量构造 MilestoneDto 逐字段赋值`() {
        val x = MilestoneService.MilestoneDto(
            milestoneId = sampleId,
            name = "s",
            description = "s",
            owner = sampleId,
            status = "s",
            targetDate = "s",
            overdue = true,
            dueSoon = true,
            daysToTarget = 7,
            gateDone = 7,
            gateTotal = 7,
        )
        assertEquals(sampleId, x.milestoneId)
        assertEquals("s", x.name)
        assertEquals("s", x.description)
        assertEquals(sampleId, x.owner)
        assertEquals("s", x.status)
        assertEquals("s", x.targetDate)
        assertEquals(true, x.overdue)
        assertEquals(true, x.dueSoon)
        assertEquals(7, x.daysToTarget)
        assertEquals(7, x.gateDone)
        assertEquals(7, x.gateTotal)
    }

    @Test
    fun `全量构造 GateItemDto 逐字段赋值`() {
        val x = MilestoneService.GateItemDto(
            itemId = sampleId,
            number = "s",
            title = "s",
            status = "s",
            final = true,
        )
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.status)
        assertEquals(true, x.final)
    }

    @Test
    fun `缺省构造 SetMilestoneItemsRequest 取默认值`() {
        val x = MilestoneService.SetMilestoneItemsRequest()
        assertEquals(0, x.itemIds.size)
    }

    @Test
    fun `全量构造 SetMilestoneItemsRequest 逐字段赋值`() {
        val x = MilestoneService.SetMilestoneItemsRequest(
            itemIds = listOf(sampleId),
        )
        assertEquals(listOf(sampleId), x.itemIds)
    }
}
