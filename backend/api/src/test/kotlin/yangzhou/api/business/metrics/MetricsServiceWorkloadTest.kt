package yangzhou.api.business.metrics

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.ItemType
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MetricsItemRow
import yangzhou.persistence.repository.MetricsMemberRow
import yangzhou.persistence.repository.MetricsRepository
import yangzhou.persistence.repository.MetricsStatusRow
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** YPJ-333(spec 0207):workload 口径——状态/负责人/类型三组计数与项目守卫。 */
class MetricsServiceWorkloadTest {
    private val repo = mockk<MetricsRepository>()
    private val projects = mockk<ProjectRepository>()
    private val memberHistory = mockk<ItemGroupMemberHistoryRepository>()
    private val itemTypes = mockk<ItemTypeRepository>()
    private val clock = Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC)

    private val service = MetricsService(repo, projects, memberHistory, itemTypes, clock)

    private val projectObjectId = UUID(0, 100)

    @BeforeEach
    fun setUp() {
        every { projects.findByKey("YPJ") } returns
            Project(objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
        // spec 0367:快照键含版本元组;各用例内元组恒定,默认 ""
        every { projects.responseVersionTuple(projectObjectId) } returns ""
    }

    private fun status(
        id: Long,
        name: String,
        type: String,
    ) = MetricsStatusRow(UUID(0, id), name, type, id.toInt())

    private fun item(
        id: Long,
        statusId: Long,
        assignee: Long? = null,
        type: String = "task",
    ) = MetricsItemRow(
        itemObjectId = UUID(0, id),
        number = id.toInt(),
        title = "i$id",
        type = type,
        statusObjectId = UUID(0, statusId),
        assigneeObjectId = assignee?.let { UUID(0, it) },
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
    )

    /** spec 0367(YPJ-607):快照 TTL 内同 key 二连打只查库一次。 */
    @Test
    fun `快照命中_同key二连打只查库一次`() {
        every { repo.statuses("YPJ") } returns listOf(status(10, "To Do", "START"))
        every { repo.items("YPJ") } returns listOf(item(1, 10))
        every { repo.assignees("YPJ") } returns emptyList()
        every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns emptyList()
        // spec 0367:快照键 = objectId + 版本元组(0362);测试内元组恒定 → 二连打命中同一快照
        every { projects.responseVersionTuple(projectObjectId) } returns "v"

        service.workload("YPJ")
        service.workload("YPJ")

        io.mockk.verify(exactly = 1) { repo.items("YPJ") }
        io.mockk.verify(exactly = 0) { repo.history("YPJ") } // workload 不用 history,快照 lazy 不多付
    }

    @Test
    fun `按状态_负责人_类型分组并算 backlog-wip-done`() {
        every { repo.statuses("YPJ") } returns
            listOf(status(10, "To Do", "START"), status(20, "In Progress", "ACTIVE"), status(30, "Done", "FINAL"))
        every { repo.items("YPJ") } returns
            listOf(
                item(1, 10),
                item(2, 10, assignee = 501),
                item(3, 20, assignee = 501, type = "bug"),
                item(4, 30, assignee = 502),
            )
        every { repo.assignees("YPJ") } returns listOf(MetricsMemberRow(UUID(0, 501), "阿甲"))
        every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns
            listOf(ItemType(objectId = UUID(0, 900), projectObjectId = projectObjectId, typeKey = "bug", name = "缺陷"))

        val res = service.workload("YPJ")

        assertEquals(2, res.backlogSize) // 两个 START
        assertEquals(1, res.wip) // 非 start 非 final
        assertEquals(1, res.done)
        assertEquals(listOf("To Do", "In Progress", "Done"), res.byStatus.map { it.name })
        assertEquals(listOf(2, 1, 1), res.byStatus.map { it.count })
        assertEquals(listOf(true, false, false), res.byStatus.map { it.isStart })
        assertEquals(listOf(false, false, true), res.byStatus.map { it.isFinal })

        // 未指派排最后(nullsLast);已指派者 WIP 堆叠只含 ACTIVE 状态名
        assertNull(res.byAssignee.last().displayName)
        assertEquals(1, res.byAssignee.last().count)
        val assigned = res.byAssignee.first()
        assertEquals("阿甲", assigned.displayName)
        assertEquals(2, assigned.count)
        assertEquals(mapOf("In Progress" to 1), assigned.byStatus)

        // 类型名注入 + 按 type 升序
        assertEquals(listOf("bug", "task"), res.byType.map { it.type })
        assertEquals(listOf("缺陷", "task"), res.byType.map { it.name })
        assertEquals(listOf(1, 3), res.byType.map { it.count })
        assertEquals(true, res.definitions.containsKey("workload"))
    }

    @Test
    fun `类型定义缺失时回退裸 key`() {
        every { repo.statuses("YPJ") } returns listOf(status(10, "To Do", "START"))
        every { repo.items("YPJ") } returns listOf(item(1, 10, type = "custom"))
        every { repo.assignees("YPJ") } returns emptyList()
        every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectObjectId) } returns emptyList()

        assertEquals(TypeCountDto("custom", "custom", 1), service.workload("YPJ").byType.single())
    }

    @Test
    fun `未知项目 404`() {
        every { projects.findByKey("NOPE") } returns null
        assertFailsWith<NotFoundException> { service.workload("NOPE") }
    }
}
