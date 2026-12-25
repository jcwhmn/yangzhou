package yangzhou.api.business.time

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class TimeDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 TimeEntryDto 逐字段赋值`() {
        val x = TimeEntryService.TimeEntryDto(
            timeEntryId = sampleId,
            itemId = sampleId,
            member = "s",
            startedAt = "s",
            endedAt = "s",
            minutes = 7L,
            note = "s",
            source = "manual",
        )
        assertEquals(sampleId, x.timeEntryId)
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.member)
        assertEquals("s", x.startedAt)
        assertEquals("s", x.endedAt)
        assertEquals(7L, x.minutes)
        assertEquals("s", x.note)
        assertEquals("manual", x.source)
    }

    @Test
    fun `全量构造 ItemTimeLog 逐字段赋值`() {
        val x = TimeEntryService.ItemTimeLog(
            entries = emptyList(),
            totalMinutes = 7L,
            humanMinutes = 5L,
            branchSpanMinutes = 2L,
        )
        assertEquals(0, x.entries.size)
        assertEquals(7L, x.totalMinutes)
        assertEquals(5L, x.humanMinutes)
        assertEquals(2L, x.branchSpanMinutes)
    }

    @Test
    fun `全量构造 MemberSummary 逐字段赋值`() {
        val x = TimeEntryService.MemberSummary(
            memberId = sampleId,
            displayName = "s",
            totalMinutes = 7L,
            entryCount = 7,
            humanMinutes = 5L,
            branchSpanMinutes = 2L,
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals(7L, x.totalMinutes)
        assertEquals(7, x.entryCount)
        assertEquals(5L, x.humanMinutes)
        assertEquals(2L, x.branchSpanMinutes)
    }

    @Test
    fun `全量构造 SuggestedEntry 逐字段赋值`() {
        val x = TimeEntryService.SuggestedEntry(
            repo = "s",
            ref = "s",
            commitCount = 7,
            startedAt = "s",
            endedAt = "s",
            note = "s",
        )
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
        assertEquals(7, x.commitCount)
        assertEquals("s", x.startedAt)
        assertEquals("s", x.endedAt)
        assertEquals("s", x.note)
    }

    @Test
    fun `全量构造 SnapshotRef 逐字段赋值`() {
        val x = TimeEntryService.SnapshotRef(
            repo = "s",
            ref = "s",
            capturedAt = Instant.parse("2026-12-02T00:00:00Z"),
            capturedBy = "s",
            commits = emptyList(),
        )
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), x.capturedAt)
        assertEquals("s", x.capturedBy)
        assertEquals(0, x.commits.size)
    }

    @Test
    fun `全量构造 CreateTimeEntryRequest 逐字段赋值`() {
        val x = CreateTimeEntryRequest(
            minutes = 7,
            startedAt = "s",
            endedAt = "s",
            note = "s",
        )
        assertEquals(7, x.minutes)
        assertEquals("s", x.startedAt)
        assertEquals("s", x.endedAt)
        assertEquals("s", x.note)
    }

    @Test
    fun `CreateTimeEntryRequest 全量合法值通过校验`() {
        val x = CreateTimeEntryRequest(
            minutes = 7,
            startedAt = "s",
            endedAt = "s",
            note = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateTimeEntryRequest 的 minutes 被 NotNull 拒`() {
        val x = CreateTimeEntryRequest(
            minutes = null,
            startedAt = "s",
            endedAt = "s",
            note = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "minutes" })
    }

    @Test
    fun `全量构造 TypeMinutesDto 逐字段赋值`() {
        val x = TypeMinutesDto(
            typeKey = "s",
            typeName = "s",
            minutes = 7L,
            entryCount = 7,
            humanMinutes = 5L,
            branchSpanMinutes = 2L,
        )
        assertEquals("s", x.typeKey)
        assertEquals("s", x.typeName)
        assertEquals(7L, x.minutes)
        assertEquals(7, x.entryCount)
        assertEquals(5L, x.humanMinutes)
        assertEquals(2L, x.branchSpanMinutes)
    }

    @Test
    fun `全量构造 DayMinutesDto 逐字段赋值`() {
        val x = DayMinutesDto(
            date = "s",
            minutes = 7L,
            humanMinutes = 5L,
            branchSpanMinutes = 2L,
        )
        assertEquals("s", x.date)
        assertEquals(7L, x.minutes)
        assertEquals(5L, x.humanMinutes)
        assertEquals(2L, x.branchSpanMinutes)
    }

    @Test
    fun `全量构造 TimeReportDto 逐字段赋值`() {
        val x = TimeReportDto(
            byMember = emptyList(),
            byType = emptyList(),
            byDay = emptyList(),
        )
        assertEquals(0, x.byMember.size)
        assertEquals(0, x.byType.size)
        assertEquals(0, x.byDay.size)
    }
}
