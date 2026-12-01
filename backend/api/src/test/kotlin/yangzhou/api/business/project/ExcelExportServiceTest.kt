package yangzhou.api.business.project

import io.mockk.every
import io.mockk.mockk
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.TimeEntryRepository
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-333(spec 0207):Excel 导出——sheet1 item 树序、sheet2 工时明细与折算。 */
class ExcelExportServiceTest {
    private val projects = mockk<ProjectRepository>()
    private val items = mockk<ItemRepository>()
    private val members = mockk<MemberRepository>()
    private val timeEntries = mockk<TimeEntryRepository>()
    private val projectService = mockk<ProjectService>()

    private val service = ExcelExportService(projects, items, members, timeEntries, projectService)

    private val projectObjectId = UUID(0, 100)
    private val workspaceObjectId = UUID(0, 1)
    private val project =
        Project(objectId = projectObjectId, workspaceObjectId = workspaceObjectId, key = "YPJ", name = "yangzhou")

    private fun item(
        id: Long,
        assignee: Long? = null,
        type: String = "task",
    ) = Item(
        objectId = UUID(0, id),
        projectObjectId = projectObjectId,
        number = id.toInt(),
        title = "标题$id",
        type = type,
        statusObjectId = UUID(0, 10),
        assigneeObjectId = assignee?.let { UUID(0, it) },
    )

    private fun row(
        id: Long,
        overdue: Boolean = false,
        start: String? = "2026-03-01T09:00",
        due: String? = "2026-03-02T18:00",
    ) = ProjectService.GanttRow(
        itemId = UUID(0, id),
        parentItemId = null,
        number = "YPJ-${id.toInt()}",
        title = "标题$id",
        startDate = start,
        dueDate = due,
        statusName = "In Progress",
        statusType = "ACTIVE",
        overdue = overdue,
        blocked = false,
        estimateValue = null,
        estimateUnit = null,
        depth = 0,
    )

    @BeforeEach
    fun setUp() {
        every { projects.findByKey("YPJ") } returns project
        every { projectService.gantt("YPJ", "all", null) } returns
            ProjectService.GanttDto(listOf(row(1), row(2, overdue = true, start = null, due = null)))
        every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId) } returns
            listOf(item(1, assignee = 501), item(2, type = "bug"))
        every { members.findByWorkspaceObjectId(workspaceObjectId) } returns
            listOf(Member(objectId = UUID(0, 501), workspaceObjectId = workspaceObjectId, username = "jia", passwordHash = "x", displayName = "阿甲"))
        every { timeEntries.findByItemObjectIdIn(any()) } returns
            listOf(
                // 补录取 minutes
                TimeEntry(
                    objectId = UUID(0, 900),
                    itemObjectId = UUID(0, 1),
                    memberObjectId = UUID(0, 501),
                    startedAt = Instant.parse("2026-03-01T09:00:00Z"),
                    endedAt = Instant.parse("2026-03-01T11:00:00Z"),
                    minutes = 45,
                    note = "补录",
                ),
                // 计时中:无 minutes 无 endedAt → 折算到 now
                TimeEntry(
                    objectId = UUID(0, 901),
                    itemObjectId = UUID(0, 1),
                    memberObjectId = UUID(0, 999),
                    startedAt = Instant.now().minusSeconds(600),
                    endedAt = null,
                    minutes = null,
                    note = null,
                ),
            )
        every { members.findAllByObjectIdIn(setOf(UUID(0, 501), UUID(0, 999))) } returns
            listOf(Member(objectId = UUID(0, 501), workspaceObjectId = workspaceObjectId, username = "jia", passwordHash = "x", displayName = "阿甲"))
    }

    private fun workbook(bytes: ByteArray) = XSSFWorkbook(bytes.inputStream())

    @Test
    fun `导出 sheet1 按甘特树序写行_空负责人与超期文案`() {
        val res = service.export("YPJ")

        assertEquals("YPJ-export.xlsx", res.filename)
        workbook(res.bytes).use { wb ->
            assertEquals(listOf("项目 item 清单", "工时明细"), (0 until wb.numberOfSheets).map { wb.getSheetName(it) })
            val s1 = wb.getSheetAt(0)
            assertEquals("编号", s1.getRow(0).getCell(0).stringCellValue)
            assertEquals("超期", s1.getRow(0).getCell(8).stringCellValue)

            val first = s1.getRow(1)
            assertEquals("YPJ-1", first.getCell(0).stringCellValue)
            assertEquals("标题1", first.getCell(1).stringCellValue)
            assertEquals("task", first.getCell(2).stringCellValue)
            assertEquals("In Progress", first.getCell(3).stringCellValue)
            assertEquals("阿甲", first.getCell(4).stringCellValue)
            assertEquals("2026-03-01T09:00", first.getCell(5).stringCellValue)
            assertEquals("2026-03-02T18:00", first.getCell(6).stringCellValue)
            assertEquals(55.0, first.getCell(7).numericCellValue) // 45(补录)+10(计时中折算到 now)
            assertEquals("否", first.getCell(8).stringCellValue)

            val second = s1.getRow(2)
            assertEquals("", second.getCell(4).stringCellValue) // 无负责人
            assertEquals("", second.getCell(5).stringCellValue) // 无开始日期
            assertEquals("是", second.getCell(8).stringCellValue)
        }
    }

    @Test
    fun `sheet2 写工时明细_计时中显式标注_未知成员与 item 回退`() {
        val res = service.export("YPJ")

        workbook(res.bytes).use { wb ->
            val s2 = wb.getSheetAt(1)
            assertEquals("成员", s2.getRow(0).getCell(0).stringCellValue)
            assertEquals(2, s2.lastRowNum) // 表头 + 2 行(按 startedAt 降序:计时中那条更新)

            val inProgress = s2.getRow(1)
            assertEquals("?", inProgress.getCell(0).stringCellValue) // 成员未在全集里 → "?"
            assertEquals("YPJ-1", inProgress.getCell(1).stringCellValue)
            assertEquals("(计时中)", inProgress.getCell(3).stringCellValue)
            assertEquals("", inProgress.getCell(5).stringCellValue)

            val backfilled = s2.getRow(2)
            assertEquals("阿甲", backfilled.getCell(0).stringCellValue)
            assertEquals("YPJ-1", backfilled.getCell(1).stringCellValue)
            assertEquals(45.0, backfilled.getCell(4).numericCellValue)
            assertEquals("补录", backfilled.getCell(5).stringCellValue)
        }
    }

    @Test
    fun `未知项目 404`() {
        every { projects.findByKey("NOPE") } returns null
        assertFailsWith<NotFoundException> { service.export("NOPE") }
    }
}
