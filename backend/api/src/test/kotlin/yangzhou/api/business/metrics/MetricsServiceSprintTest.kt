package yangzhou.api.business.metrics

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.ItemGroupMemberHistory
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
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-333(spec 0207):sprint 维度——burndown / burnup / scopeChange / velocity。 */
class MetricsServiceSprintTest {
    private val repo = mockk<MetricsRepository>()
    private val projects = mockk<ProjectRepository>()
    private val memberHistory = mockk<ItemGroupMemberHistoryRepository>()
    private val itemTypes = mockk<ItemTypeRepository>()
    private val clock = Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC)

    private val service = MetricsService(repo, projects, memberHistory, itemTypes, clock)

    private val projectObjectId = UUID(0, 100)
    private val startId = UUID(0, 10)
    private val finalId = UUID(0, 30)
    private val sprintId = UUID(0, 700)
    private val sprint = MetricsGroupRow(sprintId, "sprint", "S1", "active", LocalDate.parse("2026-03-01"), LocalDate.parse("2026-03-05"), Instant.EPOCH)

    private fun item(
        id: Long,
        createdAt: String = "2026-02-20T00:00:00Z",
    ) = MetricsItemRow(
        itemObjectId = UUID(0, id),
        number = id.toInt(),
        title = "i$id",
        type = "task",
        statusObjectId = finalId,
        assigneeObjectId = null,
        createdAt = Instant.parse(createdAt),
    )

    private fun row(
        itemId: Long,
        from: UUID?,
        to: UUID,
        at: String,
    ) = MetricsHistoryRow(UUID(0, itemId), from, to, Instant.parse(at))

    private fun episode(
        itemId: Long,
        addedAt: String,
        removedAt: String? = null,
        groupObjectId: UUID = sprintId,
    ) = ItemGroupMemberHistory(
        groupObjectId = groupObjectId,
        itemObjectId = UUID(0, itemId),
        addedAt = Instant.parse(addedAt),
        removedAt = removedAt?.let { Instant.parse(it) },
    )

    @BeforeEach
    fun setUp() {
        every { projects.findByKey("YPJ") } returns
            Project(objectId = projectObjectId, workspaceObjectId = UUID(0, 1), key = "YPJ", name = "yangzhou")
        // spec 0367:快照键含版本元组,默认恒定
        every { projects.responseVersionTuple(projectObjectId) } returns ""
        every { repo.statuses("YPJ") } returns
            listOf(MetricsStatusRow(startId, "To Do", "START", 1), MetricsStatusRow(finalId, "Done", "FINAL", 3))
        every { repo.groups("YPJ", null) } returns listOf(sprint)
        every { repo.group(any(), any()) } answers { (listOf(sprint)).firstOrNull { it.groupObjectId == secondArg<java.util.UUID>() } }
        every { repo.groupMembers("YPJ") } returns
            listOf(
                MetricsGroupMemberRow(sprintId, UUID(0, 1), Instant.parse("2026-03-01T09:00:00Z")),
                MetricsGroupMemberRow(sprintId, UUID(0, 2), Instant.parse("2026-03-03T09:00:00Z")),
            )
        every { repo.items("YPJ") } returns listOf(item(1), item(2))
        every { repo.history("YPJ") } returns
            listOf(
                row(1, null, startId, "2026-02-20T09:00:00Z"),
                row(1, startId, finalId, "2026-03-02T09:00:00Z"),
                row(2, null, startId, "2026-02-20T09:00:00Z"),
                row(2, startId, finalId, "2026-03-04T09:00:00Z"),
            )
        every { memberHistory.findByGroupObjectId(sprintId) } returns
            listOf(
                episode(1, "2026-03-01T09:00:00Z"),
                episode(2, "2026-03-03T09:00:00Z", removedAt = "2026-03-04T12:00:00Z"),
            )
    }

    // ---------- burndown ----------

    @Test
    fun `burndown 理想线与实际剩余`() {
        val res = service.burndown("YPJ", sprintId)

        assertEquals(sprintId, res.groupId)
        assertEquals("S1", res.name)
        assertEquals("2026-03-01", res.startDate)
        assertEquals("2026-03-05", res.endDate)
        assertEquals(2, res.total)
        assertEquals(listOf("2026-03-01", "2026-03-02", "2026-03-03", "2026-03-04", "2026-03-05"), res.ideal.map { it.date })
        assertEquals(listOf(2, 1, 1, 0, 0), res.ideal.map { it.remaining })
        assertEquals(listOf(2, 1, 1, 0, 0), res.actual.map { it.remaining })
        assertTrue(res.definitions.containsKey("burndown"))
    }

    @Test
    fun `burndown sprint 缺起止日期 400_不存在 404`() {
        every { repo.groups("YPJ", null) } returns
            listOf(MetricsGroupRow(sprintId, "sprint", "S0", "planned", null, null, Instant.EPOCH))
        every { repo.group("YPJ", sprintId) } returns MetricsGroupRow(sprintId, "sprint", "S0", "planned", null, null, Instant.EPOCH)

        assertFailsWith<BadRequestException> { service.burndown("YPJ", sprintId) }
        assertFailsWith<NotFoundException> { service.burndown("YPJ", UUID(0, 999)) }
    }

    // ---------- burnup ----------

    @Test
    fun `burnup done 累计与 scope 按留痕重放`() {
        val res = service.burnup("YPJ", sprintId)

        assertEquals(listOf(0, 1, 1, 2, 2), res.done.map { it.cumulative })
        // item2 在 03-03 加入、03-04 中午移出:03-04 日末(=03-05T00:00)已不在册(removed_at ≤ t)
        assertEquals(listOf(1, 1, 2, 1, 1), res.scope.map { it.total })
        assertTrue(res.definitions.containsKey("burnup"))
    }

    @Test
    fun `burnup 缺起止日期 400`() {
        every { repo.groups("YPJ", null) } returns
            listOf(MetricsGroupRow(sprintId, "sprint", "S0", "planned", LocalDate.parse("2026-03-01"), null, Instant.EPOCH))
        every { repo.group("YPJ", sprintId) } returns MetricsGroupRow(sprintId, "sprint", "S0", "planned", LocalDate.parse("2026-03-01"), null, Instant.EPOCH)

        assertFailsWith<BadRequestException> { service.burnup("YPJ", sprintId) }
    }

    // ---------- scopeChange ----------

    @Test
    fun `scopeChange 首末在册与加减次数`() {
        val res = service.scopeChange("YPJ", sprintId)

        // 起点 = 03-01 00:00,此时尚无 episode 覆盖(item1 09:00 才加入)
        assertEquals(0, res.original)
        assertEquals(1, res.final) // 结束时仅 item1 在册
        assertEquals(2, res.adds)
        assertEquals(1, res.removes)
        assertEquals(1, res.net)
        assertTrue(res.definitions.containsKey("scopeChange"))
    }

    @Test
    fun `scopeChange 缺起止日期 400`() {
        every { repo.groups("YPJ", null) } returns
            listOf(MetricsGroupRow(sprintId, "sprint", "S0", "planned", null, LocalDate.parse("2026-03-05"), Instant.EPOCH))
        every { repo.group("YPJ", sprintId) } returns MetricsGroupRow(sprintId, "sprint", "S0", "planned", null, LocalDate.parse("2026-03-05"), Instant.EPOCH)

        assertFailsWith<BadRequestException> { service.scopeChange("YPJ", sprintId) }
    }

    // ---------- velocity ----------

    @Test
    fun `velocity 只取有起止日期的 sprint 并计窗口内完成数`() {
        val openEnded = MetricsGroupRow(UUID(0, 701), "sprint", "S2", "planned", LocalDate.parse("2026-03-06"), null, Instant.EPOCH)
        every { repo.level1TypeKey("YPJ") } returns listOf("sprint")
        every { repo.groups("YPJ", "sprint") } returns listOf(sprint, openEnded)
        every { repo.group(any(), any()) } answers { (listOf(sprint, openEnded)).firstOrNull { it.groupObjectId == secondArg<java.util.UUID>() } }

        val res = service.velocity("YPJ")

        val row = res.sprints.single()
        assertEquals(sprintId, row.groupId)
        assertEquals(2, row.completed) // 03-02 与 03-04 都落在 [03-01, 03-05 日末]
        assertEquals("2026-03-01", row.startDate)
        assertEquals("2026-03-05", row.endDate)
        assertTrue(res.definitions.containsKey("velocity"))
    }

    @Test
    fun `velocity 无 level-1 组类型时返回空表`() {
        every { repo.level1TypeKey("YPJ") } returns emptyList()

        assertEquals(emptyList(), service.velocity("YPJ").sprints)
    }
}
