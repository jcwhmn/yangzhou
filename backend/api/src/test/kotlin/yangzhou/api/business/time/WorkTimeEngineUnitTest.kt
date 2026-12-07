package yangzhou.api.business.time

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Nested
import yangzhou.persistence.Item
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.Project
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import yangzhou.persistence.repository.TimeEntryRepository
import yangzhou.persistence.repository.WorkActivityEventRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test

/** spec 0254 v2(YPJ-271):引擎分支单测(Mockk;区间算术本体归 WorkIntervalMathTest)。 */
class WorkTimeEngineUnitTest {
    private val projects = mockk<ProjectRepository>()
    private val items = mockk<ItemRepository>()

    // 禁 relaxed:mockk 对 CrudRepository 泛型 save 的 relaxed 默认答会在桥接处 CCE(仓内惯例:全显式 stub)
    private val gitRefs = mockk<ItemGitRefRepository>()
    private val timeEntries = mockk<TimeEntryRepository>(relaxed = true) {
        every { findByItemObjectIdOrderByStartedAtDesc(any()) } returns emptyList()
    }
    private val activityEvents = mockk<WorkActivityEventRepository>()
    private val dismissals = mockk<yangzhou.persistence.repository.WorkTimeDismissalRepository> { every { findByItemObjectId(any()) } returns emptyList() }
    private val histories = mockk<ItemStatusHistoryRepository>()
    private val statuses = mockk<StatusRepository>()
    private val members = mockk<MemberRepository>()
    private val now = Instant.parse("2026-12-07T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneId.of("UTC"))

    private val itemId = UUID(0, 1)
    private val projectId = UUID(0, 2)
    private val assignee = UUID(0, 3)

    private val engine =
        WorkTimeEngine(projects, items, gitRefs, timeEntries, activityEvents, dismissals, histories, statuses, members, clock, 120, 120)

    private fun item(assignee: UUID? = this.assignee): Item = mockk {
        every { objectId } returns itemId
        every { projectObjectId } returns projectId
        every { assigneeObjectId } returns assignee
    }

    private fun ref(workStartedAt: Instant? = null): ItemGitRef = ItemGitRef(itemObjectId = itemId, kind = "branch", repo = "octo/r", ref = "CHE-1-x", workStartedAt = workStartedAt, createdAt = Instant.parse("2026-12-07T09:00:00Z"))

    private fun stubCommon(
        it: Item,
        r: ItemGitRef,
        commits: List<WorkActivityEvent> = emptyList(),
        finalIds: Set<UUID> = emptySet(),
        doneAt: Instant? = null,
        project: Project? = mockk {
            every { workdayStart } returns "00:00"
            every { workdayEnd } returns "24:00"
            every { workMode } returns "wall"
        },
    ) {
        every { items.findByObjectId(itemId) } returns it
        every { gitRefs.findByItemObjectId(itemId) } returns listOf(r)
        every { gitRefs.save(any()) } answers { firstArg<ItemGitRef>() }
        every { activityEvents.findByItemObjectIdOrderByOccurredAt(itemId) } returns commits
        every { statuses.findByProjectObjectIdOrderByPosition(projectId) } returns
            finalIds.map { fid ->
                mockk {
                    every { objectId } returns fid
                    every { statusType } returns yangzhou.persistence.StatusType.FINAL
                }
            }
        every { histories.findByItemObjectIdOrderByCreatedAtAsc(itemId) } returns
            if (doneAt == null) {
                emptyList()
            } else {
                listOf(
                    mockk {
                        every { toStatusObjectId } returns finalIds.first()
                        every { createdAt } returns doneAt
                    },
                )
            }
        if (project != null) every { projects.findByObjectId(projectId) } returns project
        every { members.findByObjectId(assignee) } returns mockk { every { displayName } returns "甲" }
    }

    private fun commit(at: String): WorkActivityEvent = WorkActivityEvent(itemObjectId = itemId, kind = "commit", source = "webhook", occurredAt = Instant.parse(at), dedupeKey = "k$at")

    @Nested
    inner class reconcileItem {
        @Test
        fun `should skip unknown item`() {
            every { items.findByObjectId(itemId) } returns null

            engine.reconcileItem(itemId)

            verify(exactly = 0) { timeEntries.deleteAutoByItemObjectId(any()) }
        }

        @Test
        fun `should clear auto rows when no branch ref`() {
            val it = item()
            every { items.findByObjectId(itemId) } returns it
            every { gitRefs.findByItemObjectId(itemId) } returns emptyList()

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(itemId) }
            verify(exactly = 0) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should clear auto rows when no assignee`() {
            val it = item(assignee = null)
            every { items.findByObjectId(itemId) } returns it
            every { gitRefs.findByItemObjectId(itemId) } returns listOf(ref())

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(itemId) }
            verify(exactly = 0) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should freeze start on first run and save auto piece`() {
            val r = ref(workStartedAt = null)
            stubCommon(item(), r, commits = listOf(commit("2026-12-07T10:30:00Z")))

            engine.reconcileItem(itemId)

            // 首 commit − 2h(12:30−2h);save 是泛型方法,用 slot 断言避免 mockk 泛型推断坑
            val slot = io.mockk.slot<ItemGitRef>()
            verify(exactly = 1) { gitRefs.save(capture(slot)) }
            kotlin.test.assertEquals(Instant.parse("2026-12-07T08:30:00Z"), slot.captured.workStartedAt)
            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(itemId) }
            verify(exactly = 1) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should keep frozen start on rerun`() {
            val frozen = Instant.parse("2026-12-01T08:00:00Z")
            stubCommon(item(), ref(workStartedAt = frozen))

            engine.reconcileItem(itemId)

            verify(exactly = 0) { gitRefs.save(any()) }
        }

        @Test
        fun `should close at earlier of merge and done anchors`() {
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-06T00:00:00Z")),
                commits = listOf(commit("2026-12-06T10:00:00Z")),
                finalIds = setOf(UUID(0, 9)),
                doneAt = Instant.parse("2026-12-07T09:00:00Z"),
            )
            every { activityEvents.findByItemObjectIdOrderByOccurredAt(itemId) } returns
                listOf(commit("2026-12-06T10:00:00Z"), mergeEvent(at = "2026-12-07T08:00:00Z"))

            engine.reconcileItem(itemId)

            // merge(08:00) 早于 done(09:00) → 区间收在 merge,末段 = 裁剪后片段
            verify(exactly = 1) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should idle-close at last commit plus tail`() {
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-06T00:00:00Z")),
                commits = listOf(commit("2026-12-06T10:00:00Z")),
            )

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should skip saving when nothing remains after subtraction and trim`() {
            // 手工行完全覆盖分支区间(4h 前 → now)
            stubCommon(item(), ref(workStartedAt = now.minus(Duration.ofHours(4))))
            every { timeEntries.findByItemObjectIdOrderByStartedAtDesc(itemId) } returns
                listOf(TimeEntry(itemObjectId = itemId, memberObjectId = assignee, startedAt = now.minus(Duration.ofHours(4)), endedAt = now))

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(itemId) }
            verify(exactly = 0) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should skip unknown project`() {
            stubCommon(item(), ref(workStartedAt = Instant.parse("2026-12-01T00:00:00Z")), project = null)
            every { projects.findByObjectId(projectId) } returns null

            engine.reconcileItem(itemId)

            verify(exactly = 0) { timeEntries.saveAll(any<Iterable<TimeEntry>>()) }
        }

        @Test
        fun `should stamp source key on saved pieces`() {
            stubCommon(item(), ref(workStartedAt = Instant.parse("2026-12-06T00:00:00Z")))
            val slot = io.mockk.slot<Iterable<TimeEntry>>()

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.saveAll(capture(slot)) }
            val pieces = slot.captured.toList()
            kotlin.test.assertTrue(pieces.isNotEmpty())
            kotlin.test.assertTrue(pieces.all { it.source == "auto" && it.sourceKey == "${it.startedAt.toEpochMilli()}-${it.endedAt!!.toEpochMilli()}" })
        }

        @Test
        fun `should carve out dismissed intervals from rebuilt pieces`() {
            stubCommon(item(), ref(workStartedAt = now.minus(Duration.ofHours(4))))
            // 墓碑覆盖分支区间后半段:重建只剩前半
            every { dismissals.findByItemObjectId(itemId) } returns
                listOf(
                    yangzhou.persistence.WorkTimeDismissal(
                        itemObjectId = itemId,
                        sourceKey = "x",
                        startedAt = now.minus(Duration.ofHours(2)),
                        endedAt = now,
                    ),
                )
            val slot = io.mockk.slot<Iterable<TimeEntry>>()

            engine.reconcileItem(itemId)

            verify(exactly = 1) { timeEntries.saveAll(capture(slot)) }
            val pieces = slot.captured.toList()
            kotlin.test.assertEquals(listOf(now.minus(Duration.ofHours(4)) to now.minus(Duration.ofHours(2))), pieces.map { it.startedAt to it.endedAt })
        }
    }

    private fun mergeEvent(at: String): WorkActivityEvent = WorkActivityEvent(itemObjectId = itemId, kind = "pr_merged", source = "webhook", occurredAt = Instant.parse(at), dedupeKey = "m$at")

    @Nested
    inner class reconcileAll {
        @Test
        fun `should isolate per-item failures`() {
            val other = UUID(0, 5)
            every { gitRefs.findItemObjectIdsWithBranch() } returns listOf(itemId, other)
            every { items.findByObjectId(itemId) } throws RuntimeException("boom")
            every { items.findByObjectId(other) } returns item()
            every { gitRefs.findByItemObjectId(other) } returns emptyList()

            engine.reconcileAll()

            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(other) }
        }
    }
}
