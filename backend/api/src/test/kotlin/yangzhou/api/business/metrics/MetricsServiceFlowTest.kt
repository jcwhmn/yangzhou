package yangzhou.api.business.metrics

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.error.BadRequestException
import yangzhou.persistence.Project
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MetricsGroupMemberRow
import yangzhou.persistence.repository.MetricsGroupRow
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
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-333(spec 0207):throughput / flowTimes / reopenRate 与窗口校验。 */
class MetricsServiceFlowTest {
    private val repo = mockk<MetricsRepository>()
    private val projects = mockk<ProjectRepository>()
    private val memberHistory = mockk<ItemGroupMemberHistoryRepository>()
    private val itemTypes = mockk<ItemTypeRepository>()
    private val clock = Clock.fixed(Instant.parse("2026-03-20T00:00:00Z"), ZoneOffset.UTC)

    private val service = MetricsService(repo, projects, memberHistory, itemTypes, clock)

    private val projectObjectId = UUID(0, 100)
    private val startId = UUID(0, 10)
    private val activeId = UUID(0, 20)
    private val finalId = UUID(0, 30)

    private fun status(
        id: UUID,
        name: String,
        type: String,
        pos: Int,
    ) = MetricsStatusRow(id, name, type, pos)

    private fun item(
        id: Long,
        statusId: UUID = UUID(0, 30),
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
            listOf(status(startId, "To Do", "START", 1), status(activeId, "In Progress", "ACTIVE", 2), status(finalId, "Done", "FINAL", 3))
    }

    // ---------- throughput ----------

    @Test
    fun `throughput 按日分桶_只计首次完成`() {
        every { repo.items("YPJ") } returns listOf(item(1), item(2), item(3))
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-03-01T09:00:00Z"),
                row(1, startId, finalId, "2026-03-02T09:00:00Z"), // 完成
                row(1, finalId, activeId, "2026-03-03T09:00:00Z"), // 重开
                row(1, activeId, finalId, "2026-03-04T09:00:00Z"), // 再完成(不重复计)
                row(2, null, startId, "2026-03-01T09:00:00Z"),
                row(2, startId, finalId, "2026-03-02T23:00:00Z"), // 同一天第二笔
                row(3, null, startId, "2026-03-01T09:00:00Z"), // 未完成
            )

        val res = service.throughput("YPJ", "2026-03-02T00:00:00Z", "2026-03-03T23:59:59Z", "day", null)

        assertEquals("day", res.bucket)
        assertEquals(listOf("2026-03-02", "2026-03-03"), res.buckets.map { it.start })
        assertEquals(listOf(2, 0), res.buckets.map { it.completed })
        assertEquals(true, res.definitions.containsKey("throughput"))
    }

    @Test
    fun `throughput 按周分桶_对齐周一`() {
        every { repo.items("YPJ") } returns listOf(item(1))
        every { repo.history("YPJ") } returns
            listOf(row(1, null, startId, "2026-03-01T09:00:00Z"), row(1, startId, finalId, "2026-03-04T09:00:00Z")) // 周三

        val res = service.throughput("YPJ", "2026-03-02T00:00:00Z", "2026-03-15T00:00:00Z", "week", null)

        assertEquals(listOf("2026-03-02", "2026-03-09"), res.buckets.map { it.start })
        assertEquals(listOf(1, 0), res.buckets.map { it.completed })
    }

    @Test
    fun `throughput 组限定只计该组成员`() {
        val groupObjectId = UUID(0, 700)
        every { repo.groups("YPJ", null) } returns listOf(MetricsGroupRow(groupObjectId, "sprint", "S1", "active", null, null, Instant.EPOCH))
        every { repo.group(any(), any()) } answers { (listOf(MetricsGroupRow(groupObjectId, "sprint", "S1", "active", null, null, Instant.EPOCH))).firstOrNull { it.groupObjectId == secondArg<java.util.UUID>() } }
        every { repo.groupMembers("YPJ") } returns
            listOf(MetricsGroupMemberRow(groupObjectId, UUID(0, 1), Instant.parse("2026-03-01T00:00:00Z")))
        every { repo.items("YPJ") } returns listOf(item(1), item(2))
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-03-01T09:00:00Z"),
                row(1, startId, finalId, "2026-03-02T09:00:00Z"),
                row(2, null, startId, "2026-03-01T09:00:00Z"),
                row(2, startId, finalId, "2026-03-02T10:00:00Z"),
            )

        val res = service.throughput("YPJ", "2026-03-01T00:00:00Z", "2026-03-03T00:00:00Z", "day", groupObjectId)

        assertEquals(listOf(0, 1, 0), res.buckets.map { it.completed }) // 窗口 3 天,完成落在第 2 天
    }

    @Test
    fun `throughput 组不存在 404_bucket 非法 400`() {
        every { repo.groups("YPJ", null) } returns emptyList()
        every { repo.group(any(), any()) } returns null
        assertFailsWith<yangzhou.api.error.NotFoundException> {
            service.throughput("YPJ", null, null, "day", UUID(0, 999))
        }
        assertFailsWith<BadRequestException> {
            service.throughput("YPJ", null, null, "month", null)
        }
    }

    // ---------- flowTimes ----------

    @Test
    fun `flowTimes 算 cycle-lead 与百分位_无 cycle 计数`() {
        every { repo.items("YPJ") } returns
            listOf(item(1, createdAt = "2026-03-01T00:00:00Z"), item(2, createdAt = "2026-03-01T00:00:00Z"), item(3))
        every { repo.history("YPJ") } returns
            listOf(
                // item1:创建即 START,2 天后离开 start,再 3 天完成 → cycle 3,lead 5
                row(1, null, startId, "2026-03-01T00:00:00Z"),
                row(1, startId, activeId, "2026-03-02T00:00:00Z"),
                row(1, activeId, finalId, "2026-03-05T00:00:00Z"),
                // item2:创建即完成(无 from 行 → 无 cycle)
                row(2, null, finalId, "2026-03-03T00:00:00Z"),
                // item3:无历史 → 不进 flows
            )

        val res = service.flowTimes("YPJ", "2026-03-01T00:00:00Z", "2026-03-31T00:00:00Z")

        assertEquals(2, res.items.size)
        assertEquals(1, res.noCycleCount)
        // 按完成时刻升序:item2(Mar3) 在前
        assertEquals(listOf(null, 3.0), res.items.map { it.cycleDays })
        assertEquals(listOf(2.0, 4.0), res.items.map { it.leadDays })
        assertEquals(3.0, res.percentiles.cycleP50) // 唯一 cycle 值
        assertEquals(3.0, res.percentiles.cycleP95)
        assertEquals(3.0, res.percentiles.leadP50) // [2,4] 线性插值中位
        assertEquals(3.9, res.percentiles.leadP95)
        assertTrue(res.definitions.containsKey("percentiles"))
    }

    @Test
    fun `flowTimes 完成时刻落在窗口外则排除`() {
        every { repo.items("YPJ") } returns listOf(item(1))
        every { repo.history("YPJ") } returns
            listOf(row(1, null, startId, "2026-03-01T00:00:00Z"), row(1, startId, finalId, "2026-03-05T00:00:00Z"))

        val res = service.flowTimes("YPJ", "2026-03-06T00:00:00Z", "2026-03-10T00:00:00Z")

        assertEquals(emptyList(), res.items)
        assertNull(res.percentiles.cycleP50)
        assertNull(res.percentiles.leadP50)
        assertEquals(0, res.noCycleCount)
    }

    // ---------- reopenRate ----------

    @Test
    fun `reopenRate 计窗口内首次完成后重开的占比`() {
        every { repo.items("YPJ") } returns listOf(item(1), item(2), item(3))
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-03-01T00:00:00Z"),
                row(1, startId, finalId, "2026-03-02T00:00:00Z"),
                row(1, finalId, activeId, "2026-03-03T00:00:00Z"), // 重开
                row(2, null, startId, "2026-03-01T00:00:00Z"),
                row(2, startId, finalId, "2026-03-02T00:00:00Z"), // 完成未重开
                row(3, null, startId, "2026-03-01T00:00:00Z"), // 未完成
            )

        val res = service.reopenRate("YPJ", "2026-03-01T00:00:00Z", "2026-03-31T00:00:00Z")

        assertEquals(2, res.completed)
        assertEquals(1, res.reopened)
        assertEquals(0.5, res.rate)
        assertEquals("2026-03-01T00:00:00Z", res.from)
        assertEquals("2026-03-31T00:00:00Z", res.to)
    }

    @Test
    fun `reopenRate 无完成则 rate 为 null`() {
        every { repo.items("YPJ") } returns listOf(item(1))
        every { repo.history("YPJ") } returns listOf(row(1, null, startId, "2026-03-01T00:00:00Z"))

        val res = service.reopenRate("YPJ", null, null)

        assertEquals(0, res.completed)
        assertNull(res.rate)
    }

    // ---------- window / parseInstant ----------

    @Test
    fun `window 缺省取近 90 天`() {
        every { repo.items("YPJ") } returns emptyList()
        every { repo.history("YPJ") } returns emptyList()

        val res = service.reopenRate("YPJ", null, null)

        assertEquals("2025-12-20T00:00:00Z", res.from) // now(2026-03-20) − 90d
        assertEquals("2026-03-20T00:00:00Z", res.to)
    }

    @Test
    fun `window 校验 from 不早于 to 与 365 天上限`() {
        assertFailsWith<BadRequestException> {
            service.reopenRate("YPJ", "2026-03-20T00:00:00Z", "2026-03-20T00:00:00Z")
        }
        assertFailsWith<BadRequestException> {
            service.reopenRate("YPJ", "2024-01-01T00:00:00Z", "2026-03-20T00:00:00Z")
        }
    }

    @Test
    fun `window 非 ISO 时间 400`() {
        assertFailsWith<BadRequestException> {
            service.reopenRate("YPJ", "2026/03/01", null)
        }
    }
}
