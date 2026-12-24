package yangzhou.api.business.project

import jakarta.validation.Validation
import jakarta.validation.Validator
import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ProjectDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 EstimateScaleDto 逐字段赋值`() {
        val x = EstimateScaleDto(
            key = "s",
            label = "s",
            value = 1.5,
            unit = "s",
        )
        assertEquals("s", x.key)
        assertEquals("s", x.label)
        assertEquals(1.5, x.value)
        assertEquals("s", x.unit)
    }

    @Test
    fun `全量构造 ExportFile 逐字段赋值`() {
        val x = ExcelExportService.ExportFile(
            filename = "s",
            bytes = byteArrayOf(1, 2),
        )
        assertEquals("s", x.filename)
        assertContentEquals(byteArrayOf(1, 2), x.bytes)
    }

    @Test
    fun `缺省构造 StatusDto 取默认值`() {
        val x = ProjectService.StatusDto(statusId = sampleId, name = "s", icon = "s", statusType = StatusType.FINAL, position = 7)
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.name)
        assertEquals("s", x.icon)
        assertEquals(StatusType.FINAL, x.statusType)
        assertEquals(7, x.position)
        assertFalse(x.requireCloseReason)
    }

    @Test
    fun `全量构造 StatusDto 逐字段赋值`() {
        val x = ProjectService.StatusDto(
            statusId = sampleId,
            name = "s",
            icon = "s",
            statusType = StatusType.FINAL,
            position = 7,
            requireCloseReason = true,
        )
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.name)
        assertEquals("s", x.icon)
        assertEquals(StatusType.FINAL, x.statusType)
        assertEquals(7, x.position)
        assertEquals(true, x.requireCloseReason)
    }

    @Test
    fun `全量构造 ProjectDto 逐字段赋值`() {
        val x = ProjectService.ProjectDto(
            projectId = sampleId,
            key = "s",
            name = "s",
            archived = true,
            feasSignal = "s",
            releaseEnabled = true,
            milestoneEnabled = true,
            estimateScales = emptyList(),
            estimateRequired = true,
            estimateScalesIsDefault = true,
            workdayStart = "s",
            workdayEnd = "s",
            workdayBreakStart = null,
            workdayBreakEnd = null,
            weekStartDay = 1,
            workMode = "s",
            defaultEstimateValue = "s",
            defaultEstimateUnit = "s",
            defaultStartOffsetMinutes = 7L,
            statuses = emptyList(),
        )
        assertEquals(sampleId, x.projectId)
        assertEquals("s", x.key)
        assertEquals("s", x.name)
        assertEquals(true, x.archived)
        assertEquals("s", x.feasSignal)
        assertEquals(true, x.releaseEnabled)
        assertEquals(true, x.milestoneEnabled)
        assertEquals(0, x.estimateScales.size)
        assertEquals(true, x.estimateRequired)
        assertEquals(true, x.estimateScalesIsDefault)
        assertEquals("s", x.workdayStart)
        assertEquals("s", x.workdayEnd)
        assertEquals(1, x.weekStartDay)
        assertEquals("s", x.workMode)
        assertEquals("s", x.defaultEstimateValue)
        assertEquals("s", x.defaultEstimateUnit)
        assertEquals(7L, x.defaultStartOffsetMinutes)
        assertEquals(0, x.statuses.size)
    }

    @Test
    fun `全量构造 DeletionPreviewDto 逐字段赋值`() {
        val x = ProjectService.DeletionPreviewDto(
            key = "s",
            name = "s",
            itemCount = 7L,
            groupCount = 7L,
            milestoneCount = 7L,
            viewCount = 7L,
            statusCount = 7L,
            memberCount = 7L,
        )
        assertEquals("s", x.key)
        assertEquals("s", x.name)
        assertEquals(7L, x.itemCount)
        assertEquals(7L, x.groupCount)
        assertEquals(7L, x.milestoneCount)
        assertEquals(7L, x.viewCount)
        assertEquals(7L, x.statusCount)
        assertEquals(7L, x.memberCount)
    }

    @Test
    fun `缺省构造 GanttRow 取默认值`() {
        val x = ProjectService.GanttRow(itemId = sampleId, parentItemId = sampleId, number = "s", title = "s", startDate = "s", dueDate = "s", statusName = "s", statusType = "s", overdue = true, blocked = true, estimateValue = 1.5, estimateUnit = "s", depth = 7)
        assertEquals(sampleId, x.itemId)
        assertEquals(sampleId, x.parentItemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.startDate)
        assertEquals("s", x.dueDate)
        assertEquals("s", x.statusName)
        assertEquals("s", x.statusType)
        assertEquals(true, x.overdue)
        assertEquals(true, x.blocked)
        assertEquals(1.5, x.estimateValue)
        assertEquals("s", x.estimateUnit)
        assertEquals(7, x.depth)
        assertNull(x.actualStart)
        assertNull(x.actualEnd)
        assertNull(x.assigneeName)
        assertNull(x.anchorDate)
        assertNull(x.checklistDone)
        assertNull(x.checklistTotal)
        assertEquals(0, x.totalMinutes)
    }

    @Test
    fun `全量构造 GanttRow 逐字段赋值`() {
        val x = ProjectService.GanttRow(
            itemId = sampleId,
            parentItemId = sampleId,
            number = "s",
            title = "s",
            startDate = "s",
            dueDate = "s",
            statusName = "s",
            statusType = "s",
            overdue = true,
            blocked = true,
            estimateValue = 1.5,
            estimateUnit = "s",
            depth = 7,
            actualStart = "s",
            actualEnd = "s",
            assigneeName = "s",
            anchorDate = "s",
            checklistDone = 7,
            checklistTotal = 7,
            totalMinutes = 7L,
        )
        assertEquals(sampleId, x.itemId)
        assertEquals(sampleId, x.parentItemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.startDate)
        assertEquals("s", x.dueDate)
        assertEquals("s", x.statusName)
        assertEquals("s", x.statusType)
        assertEquals(true, x.overdue)
        assertEquals(true, x.blocked)
        assertEquals(1.5, x.estimateValue)
        assertEquals("s", x.estimateUnit)
        assertEquals(7, x.depth)
        assertEquals("s", x.actualStart)
        assertEquals("s", x.actualEnd)
        assertEquals("s", x.assigneeName)
        assertEquals("s", x.anchorDate)
        assertEquals(7, x.checklistDone)
        assertEquals(7, x.checklistTotal)
        assertEquals(7L, x.totalMinutes)
    }

    @Test
    fun `全量构造 GanttDto 逐字段赋值`() {
        val x = ProjectService.GanttDto(
            rows = emptyList(),
        )
        assertEquals(0, x.rows.size)
    }

    @Test
    fun `全量构造 CreateProjectRequest 逐字段赋值`() {
        val x = CreateProjectRequest(
            key = "s",
            name = "s",
        )
        assertEquals("s", x.key)
        assertEquals("s", x.name)
    }

    @Test
    fun `CreateProjectRequest 全量合法值通过校验`() {
        val x = CreateProjectRequest(
            key = "AB",
            name = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateProjectRequest 的 key 被 NotBlank 拒`() {
        val x = CreateProjectRequest(
            key = " ",
            name = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "key" })
    }

    @Test
    fun `CreateProjectRequest 的 key 被 Pattern 拒`() {
        val x = CreateProjectRequest(
            key = "bad",
            name = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "key" })
    }

    @Test
    fun `CreateProjectRequest 的 name 被 NotBlank 拒`() {
        val x = CreateProjectRequest(
            key = "s",
            name = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `缺省构造 UpdateProjectSettingsRequest 取默认值`() {
        val x = UpdateProjectSettingsRequest()
        assertNull(x.releaseEnabled)
        assertNull(x.milestoneEnabled)
        assertNull(x.estimateScales)
        assertNull(x.estimateRequired)
        assertNull(x.workdayStart)
        assertNull(x.workdayEnd)
        assertNull(x.weekStartDay)
        assertNull(x.workMode)
        assertNull(x.defaultEstimateValue)
        assertNull(x.defaultEstimateUnit)
        assertNull(x.defaultStartOffsetMinutes)
        assertNull(x.ganttCollapseCompleted)
    }

    @Test
    fun `全量构造 UpdateProjectSettingsRequest 逐字段赋值`() {
        val x = UpdateProjectSettingsRequest(
            releaseEnabled = true,
            milestoneEnabled = true,
            estimateScales = emptyList(),
            estimateRequired = true,
            workdayStart = "s",
            workdayEnd = "s",
            weekStartDay = 3,
            workMode = "s",
            defaultEstimateValue = "s",
            defaultEstimateUnit = "s",
            defaultStartOffsetMinutes = 7L,
            ganttCollapseCompleted = true,
        )
        assertEquals(true, x.releaseEnabled)
        assertEquals(true, x.milestoneEnabled)
        assertEquals(0, x.estimateScales?.size)
        assertEquals(true, x.estimateRequired)
        assertEquals("s", x.workdayStart)
        assertEquals("s", x.workdayEnd)
        assertEquals(3, x.weekStartDay)
        assertEquals("s", x.workMode)
        assertEquals("s", x.defaultEstimateValue)
        assertEquals("s", x.defaultEstimateUnit)
        assertEquals(7L, x.defaultStartOffsetMinutes)
        assertEquals(true, x.ganttCollapseCompleted)
    }
}
