package yangzhou.api.business.metrics

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MetricsHistoryRow
import yangzhou.persistence.repository.MetricsItemRow
import yangzhou.persistence.repository.MetricsRepository
import yangzhou.persistence.repository.MetricsStatusRow
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-333(spec 0207):cfd 逐日快照重放 与 aging WIP 停留。 */
class MetricsServiceSnapshotTest {
    private val repo = mockk<MetricsRepository>()
    private val projects = mockk<ProjectRepository>()
    private val memberHistory = mockk<ItemGroupMemberHistoryRepository>()
    private val itemTypes = mockk<ItemTypeRepository>()
    private val clock = Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC)

    private val service = MetricsService(repo, projects, memberHistory, itemTypes, clock)

    private val projectObjectId = UUID(0, 100)
    private val startId = UUID(0, 10)
    private val activeId = UUID(0, 20)
    private val finalId = UUID(0, 30)

    private fun item(
        id: Long,
        statusId: UUID,
        createdAt: String = "2026-03-01T00:00:00Z",
    ) = MetricsItemRow(
        itemObjectId = UUID(0, id),
        number = id.toInt(),
        title = "i$id",
        type = "task",
        statusObjectId = statusId,
        assigneeObjectId = null,
        createdAt = Instant.parse(createdAt),
    )

    private fun row(
        itemId: Long,
        from: UUID?,
        to: UUID,
        at: String,
    ) = MetricsHistoryRow(UUID(0, itemId), from, to, Instant.parse(at))

    @BeforeEach
    fun setUp() {
        every { projects.findByKey("YPJ") } returns
            Project(objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
        // spec 0367:快照键含版本元组,默认恒定
        every { projects.responseVersionTuple(projectObjectId) } returns ""
        every { repo.statuses("YPJ") } returns
            listOf(
                MetricsStatusRow(startId, "To Do", "START", 1),
                MetricsStatusRow(activeId, "In Progress", "ACTIVE", 2),
                MetricsStatusRow(finalId, "Done", "FINAL", 3),
            )
    }

    // ---------- cfd ----------

    @Test
    fun `cfd 逐日按末条历史重放状态存量`() {
        every { repo.items("YPJ") } returns listOf(item(1, activeId), item(2, finalId))
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-03-01T09:00:00Z"),
                row(1, startId, activeId, "2026-03-03T09:00:00Z"),
                row(2, null, startId, "2026-03-02T09:00:00Z"),
                row(2, startId, finalId, "2026-03-04T09:00:00Z"),
            )

        val res = service.cfd("YPJ", "2026-03-01T00:00:00Z", "2026-03-05T00:00:00Z")

        // 起点 = max(窗口起点, 首条历史日) = 03-01;终点 = min(窗口终点, 今天)
        assertEquals(listOf("2026-03-01", "2026-03-02", "2026-03-03", "2026-03-04", "2026-03-05"), res.series.map { it.date })
        assertEquals(listOf(false, false, true), res.statuses.map { s -> s.isFinal })
        // 03-01:仅 item1 在 To Do(item2 首条历史在 03-02)
        assertEquals(mapOf(startId.toString() to 1), res.series[0].counts)
        // 03-02:item1 To Do + item2 To Do
        assertEquals(mapOf(startId.toString() to 2), res.series[1].counts)
        // 03-03:item1 到 In Progress,item2 仍 To Do
        assertEquals(mapOf(activeId.toString() to 1, startId.toString() to 1), res.series[2].counts)
        // 03-04:item2 完成
        assertEquals(mapOf(activeId.toString() to 1, finalId.toString() to 1), res.series[3].counts)
        assertTrue(res.definitions.containsKey("cfd"))
    }

    @Test
    fun `cfd 无历史时从窗口起点铺到空序列`() {
        every { repo.items("YPJ") } returns listOf(item(1, startId))
        every { repo.history("YPJ") } returns emptyList()

        val res = service.cfd("YPJ", "2026-03-01T00:00:00Z", "2026-03-02T00:00:00Z")

        assertEquals(listOf("2026-03-01", "2026-03-02"), res.series.map { it.date })
        assertEquals(listOf(emptyMap<String, Int>(), emptyMap<String, Int>()), res.series.map { it.counts })
    }

    // ---------- aging ----------

    @Test
    fun `aging 列 WIP 停留天数并按久远降序`() {
        every { repo.items("YPJ") } returns
            listOf(
                item(1, activeId), // WIP,进入 03-05 → 5.5 天
                item(2, activeId), // WIP,无历史 → 用 createdAt 03-01 → 9.5 天
                item(3, startId), // START 排除
                item(4, finalId), // FINAL 排除
            )
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-03-01T09:00:00Z"),
                row(1, startId, activeId, "2026-03-05T00:00:00Z"),
            )

        val res = service.aging("YPJ")

        assertEquals(listOf(2, 1), res.items.map { it.number })
        assertEquals(listOf(9.5, 5.5), res.items.map { it.ageDays })
        assertEquals("In Progress", res.items.first().statusName)
        assertEquals(activeId, res.items.first().statusId)
        // queueWidth 排除 FINAL,含 START/ACTIVE 两个状态
        assertEquals(listOf("To Do", "In Progress"), res.queueWidth.map { it.name })
        assertEquals(listOf(1, 2), res.queueWidth.map { it.count })
        assertEquals(listOf(true, false), res.queueWidth.map { it.isStart })
        assertTrue(res.definitions.containsKey("aging"))
    }

    @Test
    fun `aging 只收非首非终状态`() {
        every { repo.items("YPJ") } returns listOf(item(1, startId), item(2, finalId))
        every { repo.history("YPJ") } returns emptyList()

        val res = service.aging("YPJ")

        assertEquals(emptyList(), res.items)
        assertEquals(listOf(1, 0), res.queueWidth.map { it.count })
    }
}
