package yangzhou.api.business.milestone

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.Milestone
import yangzhou.persistence.MilestoneItem
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MilestoneItemRepository
import yangzhou.persistence.repository.MilestoneRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** YPJ-89 单测补齐:MilestoneService(状态机:单 in_progress/终态不可变);YPJ-170 徽标/描述/负责人/终态删除守卫。 */
class MilestoneServiceUnitTest {

/** YPJ-612:校验器用仓库策略的真实实例(纯函数,无需 mock)。 */
    private fun realContentValidator() = yangzhou.markdown.MarkdownContentValidator(yangzhou.markdown.ContentPolicy.load())

    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val milestones = mockk<MilestoneRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val milestoneItems = mockk<MilestoneItemRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val clock = Clock.fixed(Instant.parse("2026-11-12T00:00:00Z"), ZoneOffset.UTC)
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)
    private val activityLogger = mockk<yangzhou.api.business.item.ItemActivityLogger>(relaxed = true)
    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)
    private val service =
        MilestoneService(
            projects, milestones, members, milestoneItems, items, statuses, clock, projectGuard, activityLogger, memberService, realContentValidator(),
        )

    private val project = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    private val m = Milestone(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 1), name = "M1")

    @BeforeEach
    fun setup() {
        clearMocks(projects, milestones, members, milestoneItems, items, statuses)
        every { projects.findByKey("CHE") } returns project
        every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId) } returns m
        // spec 0274:挂摘留痕取当前成员
        every { memberService.current() } returns
            Member(objectId = UUID(0, 5), workspaceObjectId = UUID(0, 9), username = "me", passwordHash = null, displayName = "me")
    }

    @Nested
    inner class CreateMilestone {
        @Test
        fun blankNameRejected() {
            assertFailsWith<BadRequestException> { service.create("CHE", CreateMilestoneRequest("  ")) }
        }

        @Test
        fun badDateRejected() {
            assertFailsWith<BadRequestException> {
                service.create("CHE", CreateMilestoneRequest("M2", targetDate = "2026/01/01"))
            }
        }

        @Test
        fun ownerMalformedUuidRejected() {
            // YPJ-342(spec 0211):resolveOwner 的 catch(_: Exception) —— 非 UUID 文本→400(不是 404)
            assertFailsWith<BadRequestException> {
                service.create("CHE", CreateMilestoneRequest("M2", owner = "not-a-uuid"))
            }
        }

        @Test
        fun descriptionAndOwnerSaved() {
            every { milestones.save(any()) } answers { firstArg<Milestone>() }
            val ownerId = UUID(0, 7)
            every { members.findByObjectId(ownerId) } returns Member(id = 7L, objectId = ownerId, workspaceObjectId = UUID(0, 9), username = "amy", passwordHash = null, displayName = "Amy")
            val dto = service.create("CHE", CreateMilestoneRequest("M2", targetDate = "2026-12-01", description = "验收", owner = ownerId.toString()))
            assertEquals("验收", dto.description)
            assertEquals(ownerId, dto.owner)
        }

        @Test
        fun unknownOwnerRejected() {
            val oid = UUID(0, 8)
            every { members.findByObjectId(oid) } returns null
            assertFailsWith<NotFoundException> { service.create("CHE", CreateMilestoneRequest("M2", owner = oid.toString())) }
        }
    }

    @Nested
    inner class Badges {
        /** 固定时钟 today=2026-11-12;overdue=红(due<today 且未终态),dueSoon=黄([today, today+3)),互斥。 */
        private fun dtoFor(
            targetDate: String?,
            status: String = "planned",
        ): MilestoneService.MilestoneDto {
            every { milestones.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns
                listOf(m.copy(targetDate = targetDate?.let(java.time.LocalDate::parse), status = status))
            return service.list("CHE").single()
        }

        @Test
        fun overdueForPastNonTerminal() {
            assertEquals(true, dtoFor("2026-11-11").overdue)
            assertEquals(true, dtoFor("2026-11-11", status = "in_progress").overdue)
        }

        @Test
        fun noOverdueForTerminalNullFuture() {
            assertEquals(false, dtoFor("2026-11-11", status = "completed").overdue)
            assertEquals(false, dtoFor(null).overdue)
            assertEquals(false, dtoFor("2026-11-13").overdue)
        }

        @Test
        fun dueSoonWindow() {
            assertEquals(true, dtoFor("2026-11-12").dueSoon)
            assertEquals(true, dtoFor("2026-11-14").dueSoon)
            assertEquals(false, dtoFor("2026-11-15").dueSoon)
            assertEquals(false, dtoFor("2026-11-12", status = "completed").dueSoon)
        }

        @Test
        fun badgesMutuallyExclusive() {
            val d = dtoFor("2026-11-11")
            assertEquals(true, d.overdue)
            assertEquals(false, d.dueSoon)
        }
    }

    @Nested
    inner class UpdateMilestone {
        @Test
        fun invalidStatusRejected() {
            assertFailsWith<BadRequestException> {
                service.update("CHE", m.objectId, UpdateMilestoneRequest(status = "done"))
            }
        }

        @Test
        fun illegalTransitionRejected() {
            // planned → completed 跳两步
            assertFailsWith<ConflictException> {
                service.update("CHE", m.objectId, UpdateMilestoneRequest(status = "completed"))
            }
        }

        @Test
        fun terminalMilestoneImmutable() {
            val doneM = m.copy(status = "completed")
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), doneM.objectId) } returns doneM
            assertFailsWith<ConflictException> {
                service.update("CHE", doneM.objectId, UpdateMilestoneRequest(name = "M1x"))
            }
            assertFailsWith<ConflictException> {
                service.update("CHE", doneM.objectId, UpdateMilestoneRequest(targetDate = "2026-11-01"))
            }
            assertFailsWith<ConflictException> {
                service.update("CHE", doneM.objectId, UpdateMilestoneRequest(description = "x"))
            }
            assertFailsWith<ConflictException> {
                service.update("CHE", doneM.objectId, UpdateMilestoneRequest(owner = UUID(0, 7).toString()))
            }
        }

        @Test
        fun descriptionNullKeepsEmptyClears() {
            val withDesc = m.copy(description = "旧描述")
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), withDesc.objectId) } returns withDesc
            every { milestones.save(any()) } answers { firstArg<Milestone>() }

            // null = 不动
            assertEquals("旧描述", service.update("CHE", withDesc.objectId, UpdateMilestoneRequest(name = "M1")).description)
            // 空串 = 清空
            assertEquals(null, service.update("CHE", withDesc.objectId, UpdateMilestoneRequest(description = "")).description)
        }

        @Test
        fun ownerNullKeepsEmptyClears() {
            val ownerId = UUID(0, 7)
            val withOwner = m.copy(ownerObjectId = ownerId)
            every { members.findByObjectId(ownerId) } returns Member(id = 7L, objectId = ownerId, workspaceObjectId = UUID(0, 9), username = "amy", passwordHash = null, displayName = "Amy")
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), withOwner.objectId) } returns withOwner
            every { milestones.save(any()) } answers { firstArg<Milestone>() }

            // null = 不动
            assertEquals(ownerId, service.update("CHE", withOwner.objectId, UpdateMilestoneRequest(name = "M1")).owner)
            // 空串 = 清空
            assertEquals(null, service.update("CHE", withOwner.objectId, UpdateMilestoneRequest(owner = "")).owner)
        }

        @Test
        fun secondInProgressRejected() {
            val other = Milestone(id = 2L, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), name = "M0", status = "in_progress")
            every { milestones.findByProjectObjectIdAndStatus(UUID(0, 1), "in_progress") } returns listOf(other)
            assertFailsWith<ConflictException> {
                service.update("CHE", m.objectId, UpdateMilestoneRequest(status = "in_progress"))
            }
        }

        @Test
        fun legalTransitionSaved() {
            every { milestones.findByProjectObjectIdAndStatus(UUID(0, 1), "in_progress") } returns emptyList()
            every { milestones.save(any()) } answers { firstArg<Milestone>() }
            val dto = service.update("CHE", m.objectId, UpdateMilestoneRequest(status = "in_progress"))
            assertEquals("in_progress", dto.status)
            verify { milestones.save(withArg<Milestone> { assertEquals("in_progress", it.status) }) }
        }
    }

    @Nested
    inner class DeleteMilestone {
        @Test
        fun terminalDeleteRejected() {
            val doneM = m.copy(status = "completed")
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), doneM.objectId) } returns doneM
            assertFailsWith<ConflictException> { service.delete("CHE", doneM.objectId) }
        }

        @Test
        fun nonTerminalDeleted() {
            service.delete("CHE", m.objectId)
            verify { milestones.delete(m) }
        }
    }

    @Nested
    inner class FindMilestone {
        @Test
        fun missingRejected() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns null
            assertFailsWith<NotFoundException> { service.update("CHE", UUID.randomUUID(), UpdateMilestoneRequest(name = "x")) }
        }
    }

    @Nested
    inner class GateGuard {
        private val activeStatus = Status(id = 1, projectObjectId = UUID(0, 1), name = "进行中", statusType = StatusType.ACTIVE)
        private val finalStatus = Status(id = 2, projectObjectId = UUID(0, 1), name = "完成", statusType = StatusType.FINAL)

        private fun gateM() = m.copy(status = "in_progress")

        private fun stubGate(
            item: Item,
            status: Status,
        ) {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), gateM().objectId) } returns gateM()
            every { milestones.save(any<Milestone>()) } answers { firstArg<Milestone>() }
            every { milestoneItems.findByMilestoneObjectId(gateM().objectId) } returns
                listOf(MilestoneItem(milestoneObjectId = gateM().objectId, itemObjectId = item.objectId))
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { statuses.findAllByObjectIdIn(any()) } returns listOf(status)
        }

        @Test
        fun notFinalGateBlocksCompletion() {
            val item = Item(id = 1, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), number = 12, title = "支付联调", statusObjectId = activeStatus.objectId)
            stubGate(item, activeStatus)
            val e = assertFailsWith<ConflictException> { service.update("CHE", gateM().objectId, UpdateMilestoneRequest(status = "completed")) }
            kotlin.test.assertTrue(e.message!!.contains("CHE-12 支付联调"), e.message)
        }

        @Test
        fun allFinalGatesPass() {
            val item = Item(id = 1, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), number = 12, title = "回归通过", statusObjectId = finalStatus.objectId)
            stubGate(item, finalStatus)
            val dto = service.update("CHE", gateM().objectId, UpdateMilestoneRequest(status = "completed"))
            assertEquals("completed", dto.status)
        }

        @Test
        fun zeroGatePasses() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), gateM().objectId) } returns gateM()
            every { milestones.save(any<Milestone>()) } answers { firstArg<Milestone>() }
            every { milestoneItems.findByMilestoneObjectId(gateM().objectId) } returns emptyList()
            assertEquals("completed", service.update("CHE", gateM().objectId, UpdateMilestoneRequest(status = "completed")).status)
        }

        @Test
        fun readinessOnList() {
            val m2 = Milestone(id = 2, objectId = UUID(0, 3), projectObjectId = UUID(0, 1), name = "M2")
            val active = Item(id = 1, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), number = 12, title = "A", statusObjectId = activeStatus.objectId)
            val done = Item(id = 2, objectId = UUID(0, 4), projectObjectId = UUID(0, 1), number = 13, title = "B", statusObjectId = finalStatus.objectId)
            every { milestones.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(gateM(), m2)
            every { milestoneItems.findByMilestoneObjectIdIn(any()) } returns
                listOf(
                    MilestoneItem(milestoneObjectId = gateM().objectId, itemObjectId = active.objectId),
                    MilestoneItem(milestoneObjectId = gateM().objectId, itemObjectId = done.objectId),
                )
            every { items.findAllByObjectIdIn(any()) } returns listOf(active, done)
            every { statuses.findAllByObjectIdIn(any()) } returns listOf(activeStatus, finalStatus)
            val dtos = service.list("CHE")
            assertEquals(1, dtos[0].gateDone)
            assertEquals(2, dtos[0].gateTotal)
            assertEquals(null, dtos[1].gateDone)
            assertEquals(null, dtos[1].gateTotal)
            // YPJ-590(spec 0353 §4-2):2 个里程碑的列表 3 次批量查询,不再按里程碑循环
            verify(exactly = 1) { milestoneItems.findByMilestoneObjectIdIn(any()) }
            verify(exactly = 1) { items.findAllByObjectIdIn(any()) }
            verify(exactly = 1) { statuses.findAllByObjectIdIn(any()) }
            verify(exactly = 0) { milestoneItems.findByMilestoneObjectId(any()) }
        }
    }

    @Nested
    inner class NextPlannedOf {
        private fun ms(
            name: String,
            targetDate: LocalDate?,
            createdAt: Instant,
        ) = Milestone(id = null, objectId = UUID.randomUUID(), projectObjectId = UUID(0, 1), name = name, targetDate = targetDate, createdAt = createdAt)

        @Test
        fun earliestTargetDateWins() {
            val a = ms("A", LocalDate.parse("2026-03-02"), Instant.parse("2026-01-01T00:00:00Z"))
            val b = ms("B", LocalDate.parse("2026-03-01"), Instant.parse("2026-01-02T00:00:00Z"))
            assertEquals("B", nextPlannedOf(listOf(a, b))?.name)
        }

        @Test
        fun nullDateRanksLast() {
            val a = ms("A", null, Instant.parse("2026-01-01T00:00:00Z"))
            val b = ms("B", LocalDate.parse("2026-03-01"), Instant.parse("2026-01-02T00:00:00Z"))
            assertEquals("B", nextPlannedOf(listOf(a, b))?.name)
            assertEquals("A", nextPlannedOf(listOf(a))?.name)
        }

        @Test
        fun tieTakesEarlierCreatedAt() {
            val a = ms("A", LocalDate.parse("2026-03-01"), Instant.parse("2026-01-01T00:00:00Z"))
            val b = ms("B", LocalDate.parse("2026-03-01"), Instant.parse("2026-01-02T00:00:00Z"))
            assertEquals("A", nextPlannedOf(listOf(b, a))?.name)
        }

        @Test
        fun emptyListNull() {
            assertNull(nextPlannedOf(emptyList()))
        }
    }

    @Nested
    inner class GateItemsOps {
        private val item =
            Item(id = 11L, objectId = UUID(0, 11), projectObjectId = UUID(0, 1), number = 1, title = "A", statusObjectId = UUID(0, 21))
        private val done = Status(id = 3L, objectId = UUID(0, 21), projectObjectId = UUID(0, 1), name = "Done", statusType = StatusType.FINAL, position = 1)

        @Test
        fun `gateItems - 挂接行滤软删并按 number 升序`() {
            every { milestoneItems.findByMilestoneObjectId(m.objectId!!) } returns
                listOf(MilestoneItem(milestoneObjectId = m.objectId!!, itemObjectId = item.objectId!!))
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { statuses.findAllByObjectIdIn(any()) } returns listOf(done)

            val rows = service.gateItems("CHE", m.objectId!!)

            assertEquals(1, rows.size)
            assertEquals(true, rows.single().final)
            assertEquals("CHE-1", rows.single().number)
        }

        @Test
        fun `setGateItems - 校验必存在且同项目后全量替换`() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId!!) } returns m
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { statuses.findAllByObjectIdIn(any()) } returns listOf(done)
            val saved = mutableListOf<MilestoneItem>()
            every { milestoneItems.save(any()) } answers { firstArg<MilestoneItem>().also { saved += it } }

            service.setGateItems("CHE", m.objectId!!, MilestoneService.SetMilestoneItemsRequest(listOf(item.objectId!!, item.objectId!!)))

            assertEquals(1, saved.size)
            verify { milestoneItems.deleteByMilestoneObjectId(m.objectId!!) }

            every { items.findAllByObjectIdIn(any()) } returns emptyList()
            assertFailsWith<BadRequestException> { service.setGateItems("CHE", m.objectId!!, MilestoneService.SetMilestoneItemsRequest(listOf(item.objectId!!))) }

            every { items.findAllByObjectIdIn(any()) } returns listOf(item.copy(projectObjectId = UUID(0, 2)))
            assertFailsWith<BadRequestException> { service.setGateItems("CHE", m.objectId!!, MilestoneService.SetMilestoneItemsRequest(listOf(item.objectId!!))) }

            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId!!) } returns null
            assertFailsWith<NotFoundException> { service.setGateItems("CHE", m.objectId!!, MilestoneService.SetMilestoneItemsRequest(emptyList())) }
        }
    }

    @Nested
    inner class UpdateEdges {
        private val inProgress = m.copy(objectId = UUID(0, 7), status = "in_progress")
        private val planned = m.copy(objectId = UUID(0, 31), name = "Next", status = "planned")

        @Test
        fun `owner 格式坏 400,成员不存在 404`() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId!!) } returns m
            assertFailsWith<BadRequestException> { service.update("CHE", m.objectId!!, UpdateMilestoneRequest(owner = "not-uuid")) }
            every { members.findByObjectId(UUID(0, 41)) } returns null
            assertFailsWith<NotFoundException> { service.update("CHE", m.objectId!!, UpdateMilestoneRequest(owner = UUID(0, 41).toString())) }
        }

        @Test
        fun `完成前关口未就绪 409,全就绪完成后接棒 planned`() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), inProgress.objectId!!) } returns inProgress
            val open = Status(id = 2L, objectId = UUID(0, 21), projectObjectId = UUID(0, 1), name = "Doing", statusType = StatusType.ACTIVE, position = 1)
            val item = Item(id = 11L, objectId = UUID(0, 11), projectObjectId = UUID(0, 1), number = 1, title = "A", statusObjectId = open.objectId!!)
            every { milestoneItems.findByMilestoneObjectId(inProgress.objectId!!) } returns
                listOf(MilestoneItem(milestoneObjectId = inProgress.objectId!!, itemObjectId = item.objectId!!))
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { statuses.findAllByObjectIdIn(any()) } returns listOf(open)
            assertFailsWith<ConflictException> {
                service.update("CHE", inProgress.objectId!!, UpdateMilestoneRequest(status = "completed"))
            }

            every { milestoneItems.findByMilestoneObjectId(inProgress.objectId!!) } returns emptyList()
            every { milestones.findByProjectObjectIdAndStatus(UUID(0, 1), "planned") } returns listOf(planned)
            val saved = mutableListOf<Milestone>()
            every { milestones.save(any()) } answers { firstArg<Milestone>().also { saved += it } }

            service.update("CHE", inProgress.objectId!!, UpdateMilestoneRequest(status = "completed"))

            assertEquals(listOf("completed", "in_progress"), saved.map { it.status })
        }

        @Test
        fun `终态编辑 409,进行中只能一个 409`() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId!!) } returns m.copy(status = "completed")
            assertFailsWith<ConflictException> {
                service.update("CHE", m.objectId!!, UpdateMilestoneRequest(targetDate = "2026-12-01"))
            }

            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), m.objectId!!) } returns m
            every { milestones.findByProjectObjectIdAndStatus(UUID(0, 1), "in_progress") } returns listOf(inProgress)
            assertFailsWith<ConflictException> {
                service.update("CHE", m.objectId!!, UpdateMilestoneRequest(status = "in_progress"))
            }
        }

        @Test
        fun `清空 target、description、owner 落 null`() {
            val withFields = m.copy(targetDate = LocalDate.parse("2026-12-01"), description = "d", ownerObjectId = UUID(0, 5))
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), withFields.objectId!!) } returns withFields
            every { milestones.save(any()) } answers { firstArg() }
            every { milestoneItems.findByMilestoneObjectId(any()) } returns emptyList()

            val dto =
                service.update(
                    "CHE",
                    withFields.objectId!!,
                    UpdateMilestoneRequest(targetDate = "", description = "", owner = ""),
                )

            assertNull(dto.targetDate)
            assertNull(dto.description)
            assertNull(dto.owner)
        }

        @Test
        fun `非空三态值——解析日期、改描述、解析 owner`() {
            val owner = Member(id = 5L, objectId = UUID(0, 5), workspaceObjectId = UUID(0, 1), username = "me", passwordHash = null, displayName = "我")
            every { members.findByObjectId(owner.objectId!!) } returns owner
            every { milestones.save(any()) } answers { firstArg<Milestone>() }
            every { milestoneItems.findByMilestoneObjectId(any()) } returns emptyList()

            val dto =
                service.update(
                    "CHE",
                    m.objectId!!,
                    UpdateMilestoneRequest(targetDate = "2026-12-24", description = "新描述", owner = owner.objectId!!.toString()),
                )

            assertEquals("2026-12-24", dto.targetDate)
            assertEquals("新描述", dto.description)
            assertEquals(owner.objectId, dto.owner)
        }

        // ---------- YPJ-380:L235 接棒级联分支补测 ----------

        @Test
        fun `completed 复置 completed——不接棒`() {
            val done = m.copy(objectId = UUID(0, 9), status = "completed")
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), done.objectId!!) } returns done
            every { milestones.save(any()) } answers { firstArg() }
            every { milestoneItems.findByMilestoneObjectId(any()) } returns emptyList()

            service.update("CHE", done.objectId!!, UpdateMilestoneRequest(status = "completed"))

            verify(exactly = 0) { milestones.findByProjectObjectIdAndStatus(any(), "planned") }
        }

        @Test
        fun `in_progress 复置同态——不接棒`() {
            every { milestones.findByProjectObjectIdAndObjectId(UUID(0, 1), inProgress.objectId!!) } returns inProgress
            every { milestones.save(any()) } answers { firstArg() }
            every { milestoneItems.findByMilestoneObjectId(any()) } returns emptyList()

            service.update("CHE", inProgress.objectId!!, UpdateMilestoneRequest(status = "in_progress"))

            verify(exactly = 0) { milestones.findByProjectObjectIdAndStatus(any(), "planned") }
        }
    }
}
