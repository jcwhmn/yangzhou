package yangzhou.api.business.time

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.persistence.TimeEntry
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals

/** YPJ-661(spec 0423 §3.3):人时/分支跨度按 source_key 二划分,两口径和等于现行合计。 */
class TimeEntrySplitTest {
    private val itemId: UUID = UUID(0, 9)
    private val now: Instant = Instant.parse("2026-12-27T10:00:00Z")

    private fun entry(
        minutes: Int,
        source: String = "manual",
        sourceKey: String? = null,
        startedAt: String = "2026-12-27T09:00:00Z",
    ) = TimeEntry(
        itemObjectId = itemId,
        memberObjectId = UUID(0, 5),
        startedAt = Instant.parse(startedAt),
        endedAt = Instant.parse("2026-12-27T09:30:00Z"),
        minutes = minutes,
        source = source,
        sourceKey = sourceKey,
    )

    @Nested
    inner class splitMinutes {
        @Test
        fun `manual 计时补录归人时 - auto 引擎段归分支跨度`() {
            val rows = listOf(entry(30), entry(120, source = "auto", sourceKey = "k1"))
            assertEquals(30L to 120L, TimeEntryService.splitMinutes(rows, now))
        }

        @Test
        fun `冻结 auto 段保留 source_key 仍归分支跨度 - 不混入人时`() {
            val frozen = entry(90, source = "manual", sourceKey = "k2")
            assertEquals(false, TimeEntryService.isBranchSpan(entry(10)))
            assertEquals(true, TimeEntryService.isBranchSpan(frozen))
            assertEquals(0L to 90L, TimeEntryService.splitMinutes(listOf(frozen), now))
        }

        @Test
        fun `两口径之和等于现行 minutesOf 合计`() {
            val rows =
                listOf(
                    entry(30),
                    entry(120, source = "auto", sourceKey = "k1"),
                    entry(45, source = "manual", sourceKey = "k-old"),
                )
            val (human, branch) = TimeEntryService.splitMinutes(rows, now)
            assertEquals(rows.sumOf { TimeEntryService.minutesOf(it, now) }, human + branch)
        }
    }

    @Nested
    inner class buckets {
        @Test
        fun `dayBuckets 按天同时产出两口径与合计 - 首末补零桶`() {
            val rows =
                listOf(
                    entry(30, startedAt = "2026-12-26T09:00:00Z"),
                    entry(60, source = "auto", sourceKey = "k", startedAt = "2026-12-26T10:00:00Z"),
                    entry(15, startedAt = "2026-12-28T09:00:00Z"),
                )
            val days = TimeEntryService.dayBuckets(rows, now)
            assertEquals(listOf("2026-12-26", "2026-12-27", "2026-12-28"), days.map { it.date })
            assertEquals(DayMinutesDto("2026-12-26", 90, 30, 60), days[0])
            assertEquals(DayMinutesDto("2026-12-27", 0, 0, 0), days[1])
            assertEquals(DayMinutesDto("2026-12-28", 15, 15, 0), days[2])
        }

        @Test
        fun `typeBuckets 按类型同时产出两口径 - 缺失类型跳过`() {
            val rows = listOf(entry(30), entry(60, source = "auto", sourceKey = "k"), entry(10))
            val types =
                TimeEntryService.typeBuckets(
                    rows = rows + entry(5).copy(itemObjectId = UUID(0, 77)),
                    itemTypeByObjectId = mapOf(itemId to "task"),
                    typeNames = emptyMap(),
                    now = now,
                )
            assertEquals(listOf(TypeMinutesDto("task", "task", 100, 3, 40, 60)), types)
        }
    }
}
