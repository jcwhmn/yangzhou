package yangzhou.api.business.time

import io.mockk.Called
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.github.GithubCommitService
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.projectmember.ProjectMemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.repository.ItemCommitSnapshotRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemTypeRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.TimeEntryRepository
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * YPJ-83 mockk 子票④:TimeEntryService 校验分支 + 建议纯函数单测。
 * 协作者 mockk(relaxed);泛型 save 显式 firstArg(P0);被测代码用 Instant.now(),断言不钉具体时刻。
 */
class TimeEntryServiceUnitTest {
    private val timeEntries = mockk<TimeEntryRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberService>(relaxed = true)
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)
    private val githubCommits = mockk<GithubCommitService>(relaxed = true)
    private val commitSnapshots = mockk<ItemCommitSnapshotRepository>(relaxed = true)
    private val objectMapper = ObjectMapper()
    private val groups = mockk<ItemGroupRepository>(relaxed = true)
    private val groupMembers = mockk<ItemGroupMemberRepository>(relaxed = true)
    private val itemTypes = mockk<ItemTypeRepository>(relaxed = true)
    private val dismissals = mockk<yangzhou.persistence.repository.WorkTimeDismissalRepository>(relaxed = true)
    private val statuses = mockk<yangzhou.persistence.repository.StatusRepository>(relaxed = true)
    private val activityLogger = mockk<yangzhou.api.business.item.ItemActivityLogger>(relaxed = true) // spec 0281

    private val service =
        TimeEntryService(
            timeEntries,
            items,
            projects,
            members,
            memberService,
            projectGuard,
            projectMembers,
            githubCommits,
            commitSnapshots,
            objectMapper,
            groups,
            groupMembers,
            itemTypes,
            dismissals,
            statuses,
            activityLogger,
        )

    private val item =
        Item(id = 9L, objectId = UUID(0, 9), projectObjectId = UUID(0, 100), number = 7, title = "任务", statusObjectId = UUID(0, 40))
    private val activeStatus =
        mockk<yangzhou.persistence.Status> {
            every { statusType } returns yangzhou.persistence.StatusType.ACTIVE
            every { name } returns "In Progress"
        }
    private val me =
        Member(id = 5L, objectId = UUID(0, 5), workspaceObjectId = UUID(0, 1), username = "me", passwordHash = "x", displayName = "我")

    @BeforeEach
    fun setup() {
        clearMocks(timeEntries, items, projects, members, memberService, projectMembers, githubCommits)
        every { items.findByObjectId(item.objectId) } returns item
        every { memberService.current() } returns me
        every { projectMembers.assertAssignable(any(), any()) } returns Unit
        every { statuses.findByObjectId(item.statusObjectId) } returns activeStatus
        every { timeEntries.save(any()) } answers {
            val arg: TimeEntry = firstArg()
            arg.copy(id = 1L, objectId = UUID(0, 1))
        } // 泛型 save 坑(P0)
        every { items.findByObjectId(UUID(0, 9)) } returns (item)
    }

    @Nested
    inner class Create {
        @Test
        fun `记录与终止互斥 400`() {
            assertFailsWith<BadRequestException> {
                service.create(item.objectId, 30, "2026-10-07T14:00:00Z", null, null)
            }
        }

        @Test
        fun `endedAt 无 startedAt 400`() {
            assertFailsWith<BadRequestException> {
                service.create(item.objectId, null, null, "2026-10-07T15:00:00Z", null)
            }
        }

        @Test
        fun `endedAt 不晚于 startedAt 400`() {
            assertFailsWith<BadRequestException> {
                service.create(item.objectId, null, "2026-10-07T15:00:00Z", "2026-10-07T14:00:00Z", null)
            }
        }

        @Test
        fun `minutes 非正 400`() {
            assertFailsWith<BadRequestException> {
                service.create(item.objectId, 0, null, null, null)
            }
        }

        @Test
        fun `item 不存在 404`() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.create(UUID.randomUUID(), 30, null, null, null) }
        }

        @Test
        fun `池外成员 409`() {
            every { projectMembers.assertAssignable(any(), any()) } throws ConflictException("该成员不在项目成员中")
            assertFailsWith<ConflictException> { service.create(item.objectId, 30, null, null, null) }
        }

        @Test
        fun `计时模式 先停表中未结束条目再开新表`() {
            val running =
                TimeEntry(
                    id = 1L,
                    objectId = UUID(0, 1),
                    itemObjectId = UUID(0, 9),
                    memberObjectId = UUID(0, 5),
                    startedAt = Instant.now().minusSeconds(3600),
                )
            every { timeEntries.findByMemberObjectIdAndEndedAtIsNull(UUID(0, 5)) } returns listOf(running)

            val saved = mutableListOf<TimeEntry>()
            every { timeEntries.save(any()) } answers {
                val arg: TimeEntry = firstArg()
                saved.add(arg)
                arg
            }
            val dto = service.create(item.objectId, null, "2026-10-07T14:00:00Z", "2026-10-07T15:00:00Z", null)

            assertEquals(60L, dto.minutes) // 终止记录:endedAt-startedAt 自动算时长
            val stoppedOld = saved.filter { it.endedAt != null && it.startedAt < Instant.now().minusSeconds(3000) }
            assertEquals(1, stoppedOld.size) // 旧表已自动停(旧行为:先停全部未结束)
        }

        @Test
        fun `计时模式 开始新计时——自动关掉我未结束的条目`() {
            val stale =
                TimeEntry(
                    id = 2L,
                    objectId = UUID(0, 2),
                    itemObjectId = UUID(0, 9),
                    memberObjectId = me.objectId!!,
                    startedAt = Instant.parse("2026-10-07T09:00:00Z"),
                )
            every { timeEntries.findByMemberObjectIdAndEndedAtIsNull(me.objectId!!) } returns listOf(stale)
            val saved = mutableListOf<TimeEntry>()
            every { timeEntries.save(any()) } answers {
                val arg: TimeEntry = firstArg()
                saved.add(arg)
                arg.copy(id = saved.size.toLong(), objectId = UUID(0, 100L + saved.size))
            }

            val dto = service.create(item.objectId, null, null, null, "开始写码")

            assertNull(dto.endedAt) // 进行中
            assertEquals("开始写码", dto.note)
            val stopped = saved.filter { it.objectId == stale.objectId }
            assertEquals(1, stopped.size) // 旧计时被 copy + endedAt 关掉
            assertNotNull(stopped.single().endedAt)
        }

        @Test
        fun `记录模式 minutes 落库,回填 startedAt 与 endedAt`() {
            val dto = service.create(item.objectId, 45, null, null, "做完了")

            assertEquals(45L, dto.minutes)
            assertEquals("做完了", dto.note)
            assertTrue(dto.endedAt != null)
        }
    }

    @Nested
    inner class TimerStatusGuard {
        private fun status(type: yangzhou.persistence.StatusType, name: String) = mockk<yangzhou.persistence.Status> {
            every { statusType } returns type
            every { this@mockk.name } returns name
        }

        @Test
        fun `To Do 票开计时 409`() {
            every { statuses.findByObjectId(item.statusObjectId) } returns
                status(yangzhou.persistence.StatusType.START, "To Do")
            assertFailsWith<ConflictException> { service.create(item.objectId, null, null, null, null) }
        }

        @Test
        fun `Done 票开计时 409`() {
            every { statuses.findByObjectId(item.statusObjectId) } returns
                status(yangzhou.persistence.StatusType.FINAL, "Done")
            assertFailsWith<ConflictException> { service.create(item.objectId, null, null, null, null) }
        }

        @Test
        fun `Done 票补录不受限`() {
            every { statuses.findByObjectId(item.statusObjectId) } returns
                status(yangzhou.persistence.StatusType.FINAL, "Done")
            val dto = service.create(item.objectId, 30, null, null, null)
            assertEquals(30L, dto.minutes)
        }

        @Test
        fun `Done 票起止补录不受限`() {
            every { statuses.findByObjectId(item.statusObjectId) } returns
                status(yangzhou.persistence.StatusType.FINAL, "Done")
            val dto = service.create(item.objectId, null, "2026-10-07T14:00:00Z", "2026-10-07T15:00:00Z", null)
            assertEquals(60L, dto.minutes)
        }

        @Test
        fun `状态查不到时放行防御`() {
            every { statuses.findByObjectId(item.statusObjectId) } returns null
            val dto = service.create(item.objectId, null, null, null, null)
            assertNull(dto.endedAt)
        }
    }

    @Nested
    inner class Stop {
        @Test
        fun `非本人记录 404 不暴露`() {
            every { memberService.current() } returns me.copy(id = 6L, objectId = UUID(0, 6))
            every { timeEntries.findByObjectId(any()) } returns
                TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5), startedAt = Instant.now())

            assertFailsWith<NotFoundException> { service.stop(UUID.randomUUID()) }
        }

        @Test
        fun `已结束 409`() {
            every { timeEntries.findByObjectId(any()) } returns
                TimeEntry(
                    id = 1L,
                    objectId = UUID(0, 1),
                    itemObjectId = UUID(0, 9),
                    memberObjectId = UUID(0, 5),
                    startedAt = Instant.now(),
                    endedAt = Instant.now(),
                )

            assertFailsWith<ConflictException> { service.stop(UUID.randomUUID()) }
        }

        @Test
        fun `不存在 404`() {
            every { timeEntries.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.stop(UUID.randomUUID()) }
        }

        @Test
        fun `正常停 endedAt 落`() {
            val open =
                TimeEntry(
                    id = 1L,
                    objectId = UUID(0, 1),
                    itemObjectId = UUID(0, 9),
                    memberObjectId = UUID(0, 5),
                    startedAt = Instant.now().minusSeconds(600),
                )
            every { timeEntries.findByObjectId(any()) } returns open
            every { members.findByObjectId(UUID(0, 5)) } returns (me)

            val dto = service.stop(UUID.randomUUID())

            assertTrue(dto.endedAt != null)
        }
    }

    @Nested
    inner class Update {
        private fun endedEntry(source: String = "manual", minutes: Int? = 30, note: String? = null) = TimeEntry(
            id = 1L,
            objectId = UUID(0, 1),
            itemObjectId = UUID(0, 9),
            memberObjectId = UUID(0, 5),
            startedAt = Instant.parse("2026-12-07T10:00:00Z"),
            endedAt = Instant.parse("2026-12-07T10:30:00Z"),
            minutes = minutes,
            note = note,
            source = source,
            sourceKey = if (source == "auto") "1000-2000" else null,
        )

        @Test
        fun `空 body 400`() {
            assertFailsWith<BadRequestException> { service.update(UUID.randomUUID(), null, null, false) }
        }

        @Test
        fun `minutes 非正 400`() {
            assertFailsWith<BadRequestException> { service.update(UUID.randomUUID(), 0, null, false) }
            assertFailsWith<BadRequestException> { service.update(UUID.randomUUID(), -5, null, false) }
        }

        @Test
        fun `不存在或非本人 404`() {
            every { timeEntries.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.update(UUID.randomUUID(), 45, null, false) }

            every { memberService.current() } returns me.copy(id = 6L, objectId = UUID(0, 6))
            every { timeEntries.findByObjectId(any()) } returns endedEntry()
            assertFailsWith<NotFoundException> { service.update(UUID.randomUUID(), 45, null, false) }
        }

        @Test
        fun `计时中 409`() {
            every { timeEntries.findByObjectId(any()) } returns endedEntry().copy(endedAt = null)
            assertFailsWith<ConflictException> { service.update(UUID.randomUUID(), 45, null, false) }
        }

        @Test
        fun `修正 auto 行——冻结为 manual 且 source_key 保留`() {
            val entry = endedEntry(source = "auto")
            every { timeEntries.findByObjectId(any()) } returns entry
            every { members.findByObjectId(UUID(0, 5)) } returns me
            every { timeEntries.save(any()) } answers { firstArg<TimeEntry>() }

            val dto = service.update(UUID.randomUUID(), 45, "改过", false)

            assertEquals(45L, dto.minutes)
            assertEquals("manual", dto.source)
            assertEquals("改过", dto.note)
            assertEquals("1000-2000", entry.sourceKey)
        }

        @Test
        fun `confirm 无变化——也冻结 manual,数值不动`() {
            val entry = endedEntry(source = "auto", minutes = 30)
            every { timeEntries.findByObjectId(any()) } returns entry
            every { members.findByObjectId(UUID(0, 5)) } returns me
            every { timeEntries.save(any()) } answers { firstArg<TimeEntry>() }

            val dto = service.update(UUID.randomUUID(), null, null, true)

            assertEquals(30L, dto.minutes)
            assertEquals("manual", dto.source)
        }

        @Test
        fun `无变化无 confirm——保持 auto`() {
            val entry = endedEntry(source = "auto", minutes = 30, note = "n")
            every { timeEntries.findByObjectId(any()) } returns entry
            every { members.findByObjectId(UUID(0, 5)) } returns me
            every { timeEntries.save(any()) } answers { firstArg<TimeEntry>() }

            val dto = service.update(UUID.randomUUID(), 30, "n", false)

            assertEquals("auto", dto.source)
        }

        @Test
        fun `note 空串视同 null`() {
            val entry = endedEntry(note = "n")
            every { timeEntries.findByObjectId(any()) } returns entry
            every { members.findByObjectId(UUID(0, 5)) } returns me
            every { timeEntries.save(any()) } answers { firstArg<TimeEntry>() }

            val dto = service.update(UUID.randomUUID(), null, "  ", false)

            assertNull(dto.note)
        }
    }

    @Nested
    inner class Delete {
        @Test
        fun `不存在或非本人 404`() {
            every { timeEntries.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.delete(UUID.randomUUID()) }

            every { memberService.current() } returns me.copy(id = 6L, objectId = UUID(0, 6))
            every { timeEntries.findByObjectId(any()) } returns
                TimeEntry(
                    id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5),
                    startedAt = Instant.now(), endedAt = Instant.now(),
                )
            assertFailsWith<NotFoundException> { service.delete(UUID.randomUUID()) }
        }

        @Test
        fun `计时中 409`() {
            every { timeEntries.findByObjectId(any()) } returns
                TimeEntry(
                    id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5),
                    startedAt = Instant.now(),
                )
            assertFailsWith<ConflictException> { service.delete(UUID.randomUUID()) }
        }

        @Test
        fun `auto 行删除写墓碑,manual 行不写`() {
            val auto =
                TimeEntry(
                    id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5),
                    startedAt = Instant.parse("2026-12-07T10:00:00Z"), endedAt = Instant.parse("2026-12-07T10:30:00Z"),
                    source = "auto", sourceKey = "1000-2000",
                )
            every { timeEntries.findByObjectId(auto.objectId) } returns auto
            every { dismissals.findByItemObjectIdAndSourceKey(any(), any()) } returns null
            val savedDismissals = mutableListOf<yangzhou.persistence.WorkTimeDismissal>()
            every { dismissals.save(any()) } answers {
                savedDismissals += firstArg<yangzhou.persistence.WorkTimeDismissal>()
                firstArg()
            }

            service.delete(auto.objectId)

            assertEquals(1, savedDismissals.size)
            assertEquals("1000-2000", savedDismissals.single().sourceKey)
            verify { timeEntries.delete(auto) }

            // manual 行(source_key 空)不写墓碑
            val manual = auto.copy(objectId = UUID(0, 2), source = "manual", sourceKey = null)
            every { timeEntries.findByObjectId(manual.objectId) } returns manual
            service.delete(manual.objectId)
            assertEquals(1, savedDismissals.size)
        }

        @Test
        fun `同一 source_key 二次删除不重复写墓碑`() {
            val auto =
                TimeEntry(
                    id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5),
                    startedAt = Instant.now(), endedAt = Instant.now(), source = "auto", sourceKey = "k",
                )
            every { timeEntries.findByObjectId(any()) } returns auto
            every { dismissals.findByItemObjectIdAndSourceKey(any(), any()) } returns
                yangzhou.persistence.WorkTimeDismissal(
                    itemObjectId = UUID(0, 9), sourceKey = "k",
                    startedAt = Instant.now(), endedAt = Instant.now(),
                )

            service.delete(UUID.randomUUID())

            verify(exactly = 0) { dismissals.save(any()) }
        }
    }

    @Nested
    inner class BuildSuggestions {
        private fun commit(date: String?) = GithubCommitService.CommitDto(
            sha = "abc",
            message = "m",
            author = "a",
            date = date,
            url = null,
        )

        @Test
        fun `少于 2 个有效 commit 剔除`() {
            val refs =
                listOf(
                    GithubCommitService.RefCommitsDto("r", "YPJ-7-x", commits = listOf(commit("2026-10-07T14:00:00Z"))),
                )
            assertTrue(TimeEntryService.buildSuggestions(refs).isEmpty())
        }

        @Test
        fun `正常 first last 时间轴与 commitCount`() {
            val refs =
                listOf(
                    GithubCommitService.RefCommitsDto(
                        "r",
                        "YPJ-7-x",
                        commits =
                        listOf(
                            commit("2026-10-07T16:00:00Z"),
                            commit("2026-10-07T14:00:00Z"),
                            commit("bad-date"),
                            commit(null),
                        ),
                    ),
                )

            val suggestions = TimeEntryService.buildSuggestions(refs)

            assertEquals(1, suggestions.size)
            val s = suggestions.single()
            assertEquals("2026-10-07T14:00:00Z", s.startedAt)
            assertEquals("2026-10-07T16:00:00Z", s.endedAt)
            assertEquals(4, s.commitCount) // 计数含坏日期(时间轴只取可解析者)
        }
    }

    @Nested
    inner class Report {
        @Test
        fun `from 晚于 to 400`() {
            assertFailsWith<BadRequestException> {
                service.report("CHE", "2026-11-14T00:00:00Z", "2026-11-01T00:00:00Z", null)
            }
        }

        @Test
        fun `from 非法格式 400`() {
            assertFailsWith<BadRequestException> { service.report("CHE", "2026-11-14", null, null) }
            assertFailsWith<BadRequestException> { service.report("CHE", null, "yesterday", null) }
        }

        @Test
        fun `项目不存在 404`() {
            every { projects.findByKey("GHOST") } returns null // relaxed 默认回子 mock 非非 null,必须显式 null
            assertFailsWith<NotFoundException> { service.report("GHOST", null, null, null) }
        }

        @Test
        fun `dayBuckets 首末日之间补零`() {
            val now = Instant.parse("2026-11-14T10:00:00Z")
            val rows =
                listOf(
                    TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-10T08:00:00Z"), minutes = 90),
                    TimeEntry(id = 2L, objectId = UUID(0, 2), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-12T08:00:00Z"), minutes = 30),
                )

            val buckets = TimeEntryService.dayBuckets(rows, now)

            assertEquals(3, buckets.size) // 11-10 / 11-11 / 11-12
            assertEquals("2026-11-10", buckets[0].date)
            assertEquals(90L, buckets[0].minutes)
            assertEquals(0L, buckets[1].minutes)
            assertEquals(30L, buckets[2].minutes)
            assertEquals(emptyList(), TimeEntryService.dayBuckets(emptyList(), now))
        }

        @Test
        fun `dayBuckets 进行中条目折算到 now`() {
            val now = Instant.parse("2026-11-14T10:00:00Z")
            val rows =
                listOf(
                    TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = UUID(0, 9), memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-14T08:00:00Z")), // 无 minutes 无 endedAt
                )

            val buckets = TimeEntryService.dayBuckets(rows, now)

            assertEquals(120L, buckets.single().minutes)
        }

        @Test
        fun `typeBuckets 聚合与定义名缺失回退 key`() {
            val now = Instant.parse("2026-11-14T10:00:00Z")
            val i9 = UUID(0, 9)
            val i10 = UUID(0, 10)
            val rows =
                listOf(
                    TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = i9, memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-10T08:00:00Z"), minutes = 90),
                    TimeEntry(id = 2L, objectId = UUID(0, 2), itemObjectId = i9, memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-10T09:00:00Z"), minutes = 30),
                    TimeEntry(id = 3L, objectId = UUID(0, 3), itemObjectId = i10, memberObjectId = UUID(0, 5), startedAt = Instant.parse("2026-11-12T08:00:00Z"), minutes = 15),
                )
            val itemTypes = mapOf(i9 to "task", i10 to "bug")

            val buckets =
                TimeEntryService.typeBuckets(rows, itemTypes, mapOf("task" to "杂活"), now)

            assertEquals(2, buckets.size)
            assertEquals("bug", buckets[0].typeKey) // sortedBy typeKey 字典序 bug 在前
            assertEquals("bug", buckets[0].typeName) // 无定义回退 key
            assertEquals(15L, buckets[0].minutes)
            assertEquals("task", buckets[1].typeKey)
            assertEquals("杂活", buckets[1].typeName)
            assertEquals(120L, buckets[1].minutes)
        }
    }

    @Nested
    inner class Snapshots {
        private fun snapshotRef(
            repo: String = "octo/r",
            ref: String = "YPJ-7-x",
            capturedBy: String,
            dates: List<String?>,
        ) = TimeEntryService.SnapshotRef(
            repo = repo,
            ref = ref,
            capturedAt = Instant.parse("2026-11-14T12:00:00Z"),
            capturedBy = capturedBy,
            commits = dates.map { d -> GithubCommitService.CommitDto("abc", "m", "a", d, null) },
        )

        @Test
        fun `单 commit 加 FINAL 锚成段——commit 到 captured_at`() {
            val out =
                TimeEntryService.buildSuggestionsFromSnapshots(
                    emptySet(),
                    listOf(snapshotRef(capturedBy = "finalize", dates = listOf("2026-11-13T09:00:00Z"))),
                )

            assertEquals(1, out.size)
            assertEquals("2026-11-13T09:00:00Z", out[0].startedAt)
            assertEquals("2026-11-14T12:00:00Z", out[0].endedAt) // = captured_at
            assertEquals(1, out[0].commitCount)
            assertEquals("分支 YPJ-7-x · 单提交(commit→完成时刻)", out[0].note)
        }

        @Test
        fun `快照两个以上 dated 同现有口径 first last`() {
            val out =
                TimeEntryService.buildSuggestionsFromSnapshots(
                    emptySet(),
                    listOf(
                        snapshotRef(
                            capturedBy = "finalize",
                            dates = listOf("2026-11-10T09:00:00Z", "2026-11-13T18:00:00Z", null),
                        ),
                    ),
                )

            assertEquals(1, out.size)
            assertEquals("2026-11-10T09:00:00Z", out[0].startedAt)
            assertEquals("2026-11-13T18:00:00Z", out[0].endedAt)
            assertEquals(3, out[0].commitCount) // commitCount 用快照全部 commits 数
        }

        @Test
        fun `单 commit 无 FINAL 锚或零 dated 不出`() {
            val out =
                TimeEntryService.buildSuggestionsFromSnapshots(
                    emptySet(),
                    listOf(
                        snapshotRef(ref = "r-read", capturedBy = "read", dates = listOf("2026-11-13T09:00:00Z")),
                        snapshotRef(ref = "r-nodate", capturedBy = "finalize", dates = listOf(null)),
                    ),
                )

            assertTrue(out.isEmpty())
        }

        @Test
        fun `live 已出段的 ref 跳过,快照补 live 不足的 ref`() {
            val out =
                TimeEntryService.buildSuggestionsFromSnapshots(
                    setOf("octo/r" to "r-done"),
                    listOf(
                        snapshotRef(repo = "octo/r", ref = "r-done", capturedBy = "finalize", dates = listOf("2026-11-10T09:00:00Z", "2026-11-11T09:00:00Z")),
                        snapshotRef(repo = "octo/r", ref = "r-open", capturedBy = "finalize", dates = listOf("2026-11-12T09:00:00Z")),
                    ),
                )

            assertEquals(1, out.size)
            assertEquals("r-open", out[0].ref)
        }
    }

    // ---------- report / summary / listForItem / suggest 编排层 ----------

    @Nested
    inner class ReportServiceCall {
        private val projectOid = UUID(0, 100)
        private val che = yangzhou.persistence.Project(objectId = projectOid, workspaceObjectId = UUID(0, 1), key = "CHE", name = "CHE")

        private fun entry(
            id: Long,
            startedAt: String,
            minutes: Int,
            member: UUID = UUID(0, 5),
        ) = TimeEntry(id = id, objectId = UUID(0, id), itemObjectId = item.objectId!!, memberObjectId = member, startedAt = Instant.parse(startedAt), minutes = minutes)

        @Test
        fun `全项目——区间下推仓库层并按成员、类型、日聚合`() {
            every { projects.findByKey("CHE") } returns che
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectOid) } returns listOf(item)
            val from = Instant.parse("2026-11-01T00:00:00Z")
            val to = Instant.parse("2026-11-15T00:00:00Z")
            every { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), from, to) } returns
                listOf(entry(1, "2026-11-10T08:00:00Z", 90))
            every { members.findAllByObjectIdIn(any()) } returns listOf(me)
            every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectOid) } returns
                listOf(yangzhou.persistence.ItemType(objectId = UUID(0, 31), projectObjectId = projectOid, typeKey = "task", name = "杂活"))

            val report = service.report("CHE", "2026-11-01T00:00:00Z", "2026-11-15T00:00:00Z", null)

            assertEquals(1, report.byMember.size)
            assertEquals(90L, report.byMember.single().totalMinutes)
            assertEquals("我", report.byMember.single().displayName)
            assertEquals("杂活", report.byType.single().typeName)
            assertEquals(1, report.byDay.size)
        }

        @Test
        fun `区间解析后逐字传给仓库层——null 与可空边界`() {
            every { projects.findByKey("CHE") } returns che
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectOid) } returns listOf(item)
            every { members.findAllByObjectIdIn(any()) } returns listOf(me)
            every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectOid) } returns emptyList()
            val from = Instant.parse("2026-10-01T00:00:00Z")
            val to = Instant.parse("2026-11-30T00:00:00Z") // 跨月区间
            every { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), null, null) } returns emptyList()
            every { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), from, to) } returns emptyList()

            service.report("CHE", null, null, null)
            service.report("CHE", "2026-10-01T00:00:00Z", "2026-11-30T00:00:00Z", null)

            verify { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), null, null) }
            verify { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), from, to) }
        }

        @Test
        fun `区间内无记录——三组聚合均为空`() {
            every { projects.findByKey("CHE") } returns che
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectOid) } returns listOf(item)
            every { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), any(), any()) } returns emptyList()
            every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectOid) } returns emptyList()

            val report = service.report("CHE", "2026-11-01T00:00:00Z", "2026-11-15T00:00:00Z", null)

            assertEquals(emptyList(), report.byMember)
            assertEquals(emptyList(), report.byType)
            assertEquals(emptyList(), report.byDay)
        }

        @Test
        fun `限组——只算组成员 item,组不存在 404`() {
            every { projects.findByKey("CHE") } returns che
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectOid) } returns listOf(item)
            val gid = UUID(0, 77)
            every { groups.findByProjectObjectIdAndObjectId(projectOid, gid) } returns null
            assertFailsWith<NotFoundException> { service.report("CHE", null, null, gid) }

            every { groups.findByProjectObjectIdAndObjectId(projectOid, gid) } returns
                yangzhou.persistence.ItemGroup(objectId = gid, projectObjectId = projectOid, type = "sprint", name = "V33")
            every { groupMembers.findByGroupObjectId(gid) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = gid, itemObjectId = item.objectId!!))
            every { timeEntries.findByItemObjectIdInAndStartedAtRange(any(), null, null) } returns listOf(entry(1, "2026-11-10T08:00:00Z", 45))
            every { members.findAllByObjectIdIn(any()) } returns listOf(me)
            every { itemTypes.findByProjectObjectIdOrderByCreatedAt(projectOid) } returns emptyList()

            assertEquals(45L, service.report("CHE", null, null, gid).byMember.single().totalMinutes)
        }
    }

    @Nested
    inner class SummaryAndList {
        private val projectOid = UUID(0, 100)
        private val che = yangzhou.persistence.Project(objectId = projectOid, workspaceObjectId = UUID(0, 1), key = "CHE", name = "CHE")

        @Test
        fun `项目汇总——按成员合计降序,未知成员回退`() {
            every { projects.findByKey("CHE") } returns che
            every { items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectOid) } returns listOf(item)
            val other = UUID(0, 6)
            every { timeEntries.findByItemObjectIdIn(any()) } returns
                listOf(
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-11-10T08:00:00Z"), minutes = 30),
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = other, startedAt = Instant.parse("2026-11-10T09:00:00Z"), minutes = 120),
                )
            every { members.findAllByObjectIdIn(any()) } returns listOf(me)

            val out = service.summary("CHE")

            assertEquals(2, out.size)
            assertEquals(120L, out[0].totalMinutes)
            assertEquals("?", out[0].displayName)
            assertEquals(UUID(0, 0), out[0].memberId)
            assertEquals("我", out[1].displayName)
        }

        @Test
        fun `项目不存在——404`() {
            every { projects.findByKey("GHOST") } returns null
            assertFailsWith<NotFoundException> { service.summary("GHOST") }
        }

        @Test
        fun `单 item 工时——成员名回填与合计,item 不存在 404`() {
            every { timeEntries.findByItemObjectIdOrderByStartedAtDesc(item.objectId!!) } returns
                listOf(
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-11-10T08:00:00Z"), minutes = 30),
                    TimeEntry(itemObjectId = item.objectId!!, memberObjectId = UUID(0, 99), startedAt = Instant.parse("2026-11-09T08:00:00Z"), minutes = 15),
                )
            every { members.findAllByObjectIdIn(any()) } returns listOf(me)

            val log = service.listForItem(item.objectId!!)
            assertEquals(45L, log.totalMinutes)
            assertEquals("我", log.entries[0].member)
            assertEquals("?", log.entries[1].member)

            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.listForItem(UUID.randomUUID()) }
        }
    }

    @Nested
    inner class SuggestOrchestration {
        @Test
        fun `live 优先,快照补单提交段,坏行与无 FINAL 锚跳过`() {
            val commit =
                { date: String ->
                    GithubCommitService.CommitDto(sha = "s-$date", message = "m", author = null, date = date, url = null)
                }
            every { githubCommits.commitsForItem(item.objectId!!) } returns
                listOf(
                    GithubCommitService.RefCommitsDto(
                        repo = "o/r",
                        ref = "feat/a",
                        commits = listOf(commit("2026-11-10T09:00:00Z"), commit("2026-11-11T09:00:00Z")),
                    ),
                )
            val snapshot =
                { ref: String, json: String, by: String ->
                    yangzhou.persistence.ItemCommitSnapshot(
                        itemObjectId = item.objectId!!,
                        repo = "o/r",
                        ref = ref,
                        via = "branch",
                        commitsJson = json,
                        commitCount = 1,
                        capturedAt = Instant.parse("2026-11-12T00:00:00Z"),
                        capturedBy = by,
                    )
                }
            every { commitSnapshots.findByItemObjectId(item.objectId!!) } returns
                listOf(
                    snapshot("feat/a", "[]", "finalize"), // live 已出段 → 跳过
                    snapshot("feat/b", """[{"sha":"x","message":"m","date":"2026-11-10T10:00:00Z"}]""", "finalize"),
                    snapshot("feat/c", "not-json", "finalize"), // 坏行不炸
                    snapshot("feat/d", """[{"sha":"y","message":"m","date":"2026-11-10T10:00:00Z"}]""", "manual"),
                )

            val out = service.suggest(item.objectId!!)

            assertEquals(2, out.size)
            assertEquals("feat/a", out[0].ref)
            assertEquals("feat/b", out[1].ref)
            assertEquals("2026-11-12T00:00:00Z", out[1].endedAt)
        }

        @Test
        fun `item 不存在——404`() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.suggest(UUID.randomUUID()) }
        }

        @Test
        fun `快照 commit 字段缺失或 null——逐字段容错解码`() {
            // YPJ-382:author/date/url 三字段的缺失键/isNull/有值三态
            every { githubCommits.commitsForItem(item.objectId!!) } returns emptyList()
            every { commitSnapshots.findByItemObjectId(item.objectId!!) } returns
                listOf(
                    yangzhou.persistence.ItemCommitSnapshot(
                        itemObjectId = item.objectId!!,
                        repo = "o/r",
                        ref = "feat/z",
                        via = "branch",
                        commitsJson =
                        """[
                                {"sha":"1","message":"m"},
                                {"sha":"2","message":"m","author":null,"date":null,"url":null},
                                {"sha":"3","message":"m","author":"a","date":"2026-11-10T09:00:00Z","url":"http://x"}
                            ]""",
                        commitCount = 3,
                        capturedAt = Instant.parse("2026-11-12T00:00:00Z"),
                        capturedBy = "finalize",
                    ),
                )

            val out = service.suggest(item.objectId!!)

            assertEquals(1, out.size)
            assertEquals("feat/z", out[0].ref)
        }
    }

    /** spec 0281(YPJ-423):用户可达工时动作全留痕——六分支各一行,actor 必填。 */
    @Nested
    inner class ActivityLogging {
        private fun loggedKinds(): MutableList<String> {
            val kinds = mutableListOf<String>()
            verify { activityLogger.log(any(), capture(kinds), any(), any(), any(), any()) }
            return kinds
        }

        @Test
        fun `minutes 补录记 time_logged,new 为分钟数`() {
            service.create(item.objectId, 30, null, null, null)
            assertEquals(listOf("time_logged"), loggedKinds())
            verify { activityLogger.log(item.objectId!!, "time_logged", null, "30 分钟", me.objectId!!, null) }
        }

        @Test
        fun `起止补录记 time_logged,new 为起止区间`() {
            service.create(item.objectId, null, "2026-12-12T09:00:00Z", "2026-12-12T11:00:00Z", null)
            assertEquals(listOf("time_logged"), loggedKinds())
            verify {
                activityLogger.log(item.objectId!!, "time_logged", null, "2026-12-12T09:00:00Z ~ 2026-12-12T11:00:00Z", me.objectId!!, null)
            }
        }

        @Test
        fun `开计时记 time_started`() {
            every { timeEntries.findByMemberObjectIdAndEndedAtIsNull(me.objectId!!) } returns emptyList()
            service.create(item.objectId, null, null, null, null)
            assertEquals(listOf("time_started"), loggedKinds())
        }

        @Test
        fun `开新计时自动停旧——旧条记 time_stopped,再记 time_started`() {
            val running =
                TimeEntry(itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-12-12T08:00:00Z"))
            every { timeEntries.findByMemberObjectIdAndEndedAtIsNull(me.objectId!!) } returns listOf(running)
            service.create(item.objectId, null, null, null, null)
            assertEquals(listOf("time_stopped", "time_started"), loggedKinds())
            verify { activityLogger.log(item.objectId!!, "time_stopped", "2026-12-12T08:00:00Z", any(), me.objectId!!, null) }
        }

        @Test
        fun `stop 记 time_stopped,old 为开始 new 为结束`() {
            val entry =
                TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-12-12T08:00:00Z"))
            every { memberService.current().objectId } returns me.objectId
            every { timeEntries.findByObjectId(UUID(0, 1)) } returns entry
            service.stop(UUID(0, 1))
            assertEquals(listOf("time_stopped"), loggedKinds())
            verify { activityLogger.log(item.objectId!!, "time_stopped", "2026-12-12T08:00:00Z", any(), me.objectId!!, null) }
        }

        @Test
        fun `编辑 minutes 记 time_edited,old 为原值`() {
            val entry =
                TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-12-12T08:00:00Z"), endedAt = Instant.parse("2026-12-12T09:00:00Z"), minutes = 30)
            every { memberService.current().objectId } returns me.objectId
            every { timeEntries.findByObjectId(UUID(0, 1)) } returns entry
            service.update(UUID(0, 1), 60, null, false)
            assertEquals(listOf("time_edited"), loggedKinds())
            verify { activityLogger.log(item.objectId!!, "time_edited", "30 分钟", "60 分钟", me.objectId!!, null) }
        }

        @Test
        fun `confirm 冻结无值变化不记`() {
            val entry =
                TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-12-12T08:00:00Z"), endedAt = Instant.parse("2026-12-12T09:00:00Z"), minutes = 30, note = "n")
            every { memberService.current().objectId } returns me.objectId
            every { timeEntries.findByObjectId(UUID(0, 1)) } returns entry
            service.update(UUID(0, 1), 30, "n", true)
            verify { activityLogger wasNot Called }
        }

        @Test
        fun `删除记 time_deleted,old 为被删区间`() {
            val entry =
                TimeEntry(id = 1L, objectId = UUID(0, 1), itemObjectId = item.objectId!!, memberObjectId = me.objectId!!, startedAt = Instant.parse("2026-12-12T08:00:00Z"), endedAt = Instant.parse("2026-12-12T09:00:00Z"))
            every { memberService.current().objectId } returns me.objectId
            every { timeEntries.findByObjectId(UUID(0, 1)) } returns entry
            service.delete(UUID(0, 1))
            assertEquals(listOf("time_deleted"), loggedKinds())
            verify { activityLogger.log(item.objectId!!, "time_deleted", "2026-12-12T08:00:00Z ~ 2026-12-12T09:00:00Z · 60 分钟", null, me.objectId!!, null) }
        }
    }
}
