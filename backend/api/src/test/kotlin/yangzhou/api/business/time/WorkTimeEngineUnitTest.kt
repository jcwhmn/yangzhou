package yangzhou.api.business.time

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Nested
import yangzhou.persistence.Item
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemStatusHistory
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
    // spec 0367(YPJ-607):批量预载 IN 变体默认空;单 item 路径各自 stub 逐查
    private val gitRefs = mockk<ItemGitRefRepository> { every { findByItemObjectIdIn(any()) } returns emptyList() }
    private val timeEntries = mockk<TimeEntryRepository>(relaxed = true) {
        every { findByItemObjectIdOrderByStartedAtDesc(any()) } returns emptyList()
        every { findByItemObjectIdIn(any()) } returns emptyList()
    }
    private val activityEvents = mockk<WorkActivityEventRepository> { every { findByItemObjectIdIn(any()) } returns emptyList() }
    private val dismissals = mockk<yangzhou.persistence.repository.WorkTimeDismissalRepository> {
        every { findByItemObjectId(any()) } returns emptyList()
        every { findByItemObjectIdIn(any()) } returns emptyList()
    }
    private val histories = mockk<ItemStatusHistoryRepository> { every { findByItemObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns emptyList() }
    private val statuses = mockk<StatusRepository>()
    private val members = mockk<MemberRepository>()
    private val now = Instant.parse("2026-12-07T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneId.of("UTC"))

    private val itemId = UUID(0, 1)
    private val projectId = UUID(0, 2)
    private val assignee = UUID(0, 3)

    private val engine =
        WorkTimeEngine(projects, items, gitRefs, timeEntries, activityEvents, dismissals, histories, statuses, members, clock, 120, 120, 120)

    private val engineNoCap =
        WorkTimeEngine(projects, items, gitRefs, timeEntries, activityEvents, dismissals, histories, statuses, members, clock, 120, 120, 0)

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
            every { workdayBreakStart } returns null
            every { workdayBreakEnd } returns null
        },
    ) {
        every { items.findByObjectId(itemId) } returns it
        every { gitRefs.findByItemObjectId(itemId) } returns listOf(r)
        every { dismissals.findByItemObjectId(itemId) } returns emptyList()
        every { gitRefs.save(any()) } answers { firstArg<ItemGitRef>() }
        every { activityEvents.findByItemObjectIdOrderByOccurredAt(itemId) } returns commits
        // spec 0367(YPJ-607):reconcileAll 批量路径读 IN 变体 —— 同数据双桩,两路径等价
        every { gitRefs.findByItemObjectIdIn(any()) } returns listOf(r)
        every { timeEntries.findByItemObjectIdIn(any()) } returns emptyList()
        every { dismissals.findByItemObjectIdIn(any()) } returns emptyList()
        every { activityEvents.findByItemObjectIdIn(any()) } returns commits
        every { statuses.findByProjectObjectIdOrderByPosition(projectId) } returns
            finalIds.map { fid ->
                mockk {
                    every { objectId } returns fid
                    every { statusType } returns yangzhou.persistence.StatusType.FINAL
                }
            }
        val historyRows: List<ItemStatusHistory> =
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
        every { histories.findByItemObjectIdOrderByCreatedAtAsc(itemId) } returns historyRows
        every { histories.findByItemObjectIdInOrderByCreatedAtAscIdAsc(any()) } returns historyRows
        if (project != null) every { projects.findByObjectId(projectId) } returns project
        every { members.findByObjectId(assignee) } returns mockk { every { displayName } returns "甲" }
    }

    private fun commit(at: String): WorkActivityEvent = WorkActivityEvent(itemObjectId = itemId, kind = "commit", source = "webhook", occurredAt = Instant.parse(at), dedupeKey = "k$at")

    @Nested
    inner class reconcileItem {
        @Test
        fun `should query activity events once per reconcile`() {
            stubCommon(item(), ref(workStartedAt = Instant.parse("2026-12-07T10:00:00Z")), commits = listOf(commit("2026-12-07T10:30:00Z")))

            engine.reconcileItem(itemId)

            verify(exactly = 1) { activityEvents.findByItemObjectIdOrderByOccurredAt(itemId) }
        }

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

        // spec 0257(YPJ-398):逐 commit 切段 + 每段 2h 封顶
        private fun capturePieces(): List<TimeEntry> {
            val slot = io.mockk.slot<Iterable<TimeEntry>>()
            verify(exactly = 1) { timeEntries.saveAll(capture(slot)) }
            return slot.captured.sortedBy { it.startedAt }
        }

        @Test
        fun `should split at each commit`() {
            // 起点冻结 09:00,commits 10:00/11:30,未收口 idle(末 commit+2h=13:30 → now 12:00 截)
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-07T09:00:00Z")),
                commits = listOf(
                    commit("2026-12-07T10:00:00Z"),
                    commit("2026-12-07T11:30:00Z"),
                ),
            )

            engine.reconcileItem(itemId)

            val pieces = capturePieces()
            kotlin.test.assertEquals(3, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T09:00:00Z"), pieces[0].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T10:00:00Z"), pieces[0].endedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T10:00:00Z"), pieces[1].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:30:00Z"), pieces[1].endedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:30:00Z"), pieces[2].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T12:00:00Z"), pieces[2].endedAt)
        }

        @Test
        fun `should cap long gap between commits at 2h and drop the rest`() {
            // commits 08:30 与 11:50(gap 3h20m),Done 锚 12:00;gap 段封顶在前一 commit 起 2h,余量丢弃
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-07T08:00:00Z")),
                commits = listOf(commit("2026-12-07T08:30:00Z"), commit("2026-12-07T11:50:00Z")),
                finalIds = setOf(UUID(0, 9)),
                doneAt = Instant.parse("2026-12-07T12:00:00Z"),
            )

            engine.reconcileItem(itemId)

            val pieces = capturePieces()
            kotlin.test.assertEquals(3, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T08:00:00Z"), pieces[0].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T08:30:00Z"), pieces[0].endedAt)
            // gap 段 08:30 起 2h 封顶 → 10:30;11:50 的边界不延长它
            kotlin.test.assertEquals(Instant.parse("2026-12-07T08:30:00Z"), pieces[1].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T10:30:00Z"), pieces[1].endedAt)
            // 末段 11:50 → Done 12:00(实际 10 分钟)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:50:00Z"), pieces[2].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T12:00:00Z"), pieces[2].endedAt)
        }

        @Test
        fun `should fall back to single branch interval when cap disabled`() {
            stubCommon(item(), ref(workStartedAt = Instant.parse("2026-12-07T09:00:00Z")), commits = listOf(commit("2026-12-07T10:00:00Z")))

            engineNoCap.reconcileItem(itemId)

            val pieces = capturePieces()
            kotlin.test.assertEquals(1, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T09:00:00Z"), pieces[0].startedAt)
        }

        @Test
        fun `should drop zero-length segments from duplicate commit times`() {
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-07T09:00:00Z")),
                commits = listOf(commit("2026-12-07T10:00:00Z"), commit("2026-12-07T10:00:00Z")),
            )

            engine.reconcileItem(itemId)

            // 同刻 commit 段为零长被丢弃;末段从第二 commit 起到 idle(12:00)
            val pieces = capturePieces()
            kotlin.test.assertEquals(2, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T09:00:00Z"), pieces[0].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T10:00:00Z"), pieces[0].endedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T10:00:00Z"), pieces[1].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T12:00:00Z"), pieces[1].endedAt)
        }

        @Test
        fun `should subtract fully contained lunch break when project configures one`() {
            stubCommon(
                item(),
                ref(workStartedAt = Instant.parse("2026-12-07T09:00:00Z")),
                commits = listOf(commit("2026-12-07T11:00:00Z")),
                finalIds = setOf(UUID(0, 9)),
                doneAt = Instant.parse("2026-12-07T14:10:00Z"),
                project =
                mockk {
                    every { workdayStart } returns "08:00"
                    every { workdayEnd } returns "18:00"
                    every { workMode } returns "work"
                    every { workdayBreakStart } returns "12:00"
                    every { workdayBreakEnd } returns "14:00"
                },
            )

            engine.reconcileItem(itemId)

            // 段 09-11(首段不触休息),11:00→14:10 全包午休 12-14 → 11-12 + 14:00-14:10
            val pieces = capturePieces()
            kotlin.test.assertEquals(3, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T09:00:00Z"), pieces[0].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:00:00Z"), pieces[0].endedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:00:00Z"), pieces[1].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T12:00:00Z"), pieces[1].endedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T14:00:00Z"), pieces[2].startedAt)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T14:10:00Z"), pieces[2].endedAt)
        }

        @Test
        fun `should keep branch-only item as one capped segment`() {
            // 无 commit:idleEnd = 建分支(ref.createdAt 09:00)+2h = 11:00
            stubCommon(item(), ref(workStartedAt = Instant.parse("2026-12-07T09:00:00Z")))

            engine.reconcileItem(itemId)

            val pieces = capturePieces()
            kotlin.test.assertEquals(1, pieces.size)
            kotlin.test.assertEquals(Instant.parse("2026-12-07T11:00:00Z"), pieces[0].endedAt)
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
            every { projects.findAll() } returns emptyList()
            every { members.findAll() } returns emptyList()

            engine.reconcileAll()

            verify(exactly = 1) { timeEntries.deleteAutoByItemObjectId(other) }
        }

        @Test
        fun `should preload projects and members and cache statuses by project`() {
            val proj =
                mockk<Project> {
                    every { objectId } returns projectId
                    every { workdayStart } returns "00:00"
                    every { workdayEnd } returns "24:00"
                    every { workMode } returns "wall"
                    every { workdayBreakStart } returns null
                    every { workdayBreakEnd } returns null
                }
            val it1 = item()
            stubCommon(it1, ref(workStartedAt = Instant.parse("2026-12-07T10:00:00Z")), commits = listOf(commit("2026-12-07T10:30:00Z")), project = proj)
            every { gitRefs.findItemObjectIdsWithBranch() } returns listOf(itemId)
            every { projects.findAll() } returns listOf(proj)
            every { members.findAll() } returns listOf(
                mockk {
                    every { objectId } returns assignee
                    every { displayName } returns "甲"
                },
            )

            engine.reconcileAll()

            verify(exactly = 0) { projects.findByObjectId(any()) }
            verify(exactly = 0) { members.findByObjectId(any()) }
            verify(exactly = 0) { activityEvents.findByItemObjectIdOrderByOccurredAt(any()) } // spec 0367:五类行走批量 IN
            verify(exactly = 0) { gitRefs.findByItemObjectId(any()) }
            verify(exactly = 1) { statuses.findByProjectObjectIdOrderByPosition(projectId) }
        }
    }
}
