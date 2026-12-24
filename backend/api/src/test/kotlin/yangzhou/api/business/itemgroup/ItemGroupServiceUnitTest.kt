package yangzhou.api.business.itemgroup

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.springframework.dao.DataIntegrityViolationException
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.GroupStatus
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.Project
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.ItemGroupMemberHistoryRepository
import yangzhou.persistence.repository.ItemGroupMemberRepository
import yangzhou.persistence.repository.ItemGroupRepository
import yangzhou.persistence.repository.ItemGroupTypeRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** spec 0097 S2 单测:统一组服务(类型 CRUD 守卫/组 CRUD/动作白名单/归属按类型正交)。原 GroupTypeServiceUnitTest 14 例语义迁移。 */
class ItemGroupServiceUnitTest {
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val types = mockk<ItemGroupTypeRepository>(relaxed = true)
    private val workflow = mockk<GroupWorkflowService>(relaxed = true)
    private val groups = mockk<ItemGroupRepository>(relaxed = true)
    private val memberships = mockk<ItemGroupMemberRepository>(relaxed = true)
    private val baselines = mockk<yangzhou.persistence.repository.ItemGroupBaselineRepository>(relaxed = true)
    private val itemRepo = mockk<ItemRepository>(relaxed = true)
    private val itemService = mockk<yangzhou.api.business.item.ItemService>(relaxed = true)
    private val memberHistory = mockk<ItemGroupMemberHistoryRepository>(relaxed = true)
    private val groupStatuses = mockk<yangzhou.persistence.repository.GroupStatusRepository>(relaxed = true)
    private val groupStatusHistories = mockk<yangzhou.persistence.repository.GroupStatusHistoryRepository>(relaxed = true)
    private val itemStatusHistories = mockk<yangzhou.persistence.repository.ItemStatusHistoryRepository>(relaxed = true)
    private val statuses = mockk<yangzhou.persistence.repository.StatusRepository>(relaxed = true)
    private val groupActivities = mockk<yangzhou.persistence.repository.GroupActivityRepository>(relaxed = true)
    private val members = mockk<yangzhou.persistence.repository.MemberRepository>(relaxed = true)
    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)

    // YPJ-574:类型读经 LookupCache——委托到仓库 mock,既有 stub 继续生效
    private val lookupCache =
        mockk<yangzhou.api.cache.LookupCache>(relaxed = true).also {
            every { it.groupTypesByProject(any()) } answers { types.findByProjectObjectIdOrderByCreatedAt(firstArg()) }
            every { it.groupTypeByKey(any(), any()) } answers { types.findByProjectObjectIdAndTypeKey(firstArg(), secondArg()) }
            every { it.groupTypeAtLevel(any(), any()) } answers { types.findByProjectObjectIdAndLevel(firstArg(), secondArg()) }
        }

    private val service =
        ItemGroupService(projectGuard, projects, types, workflow, groups, memberships, baselines, itemRepo, itemService, memberHistory, groupStatuses, groupStatusHistories, itemStatusHistories, statuses, groupActivities, members, memberService, mockk<yangzhou.api.business.dependency.DependencyService>(relaxed = true), Clock.systemUTC(), lookupCache)

    private val project = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    private val sprintType = ItemGroupType(id = 1L, objectId = UUID(0, 2), projectObjectId = UUID(0, 1), typeKey = "sprint", name = "Sprint", level = 1, timed = true, builtin = false)
    private val phaseType = ItemGroupType(id = 2L, objectId = UUID(0, 3), projectObjectId = UUID(0, 1), typeKey = "phase", name = "阶段")

    private var groupSeq = 10L

    private fun group(
        name: String,
        type: String = "sprint",
        status: String = "planned",
    ): ItemGroup {
        groupSeq += 1
        return ItemGroup(id = 9L, objectId = UUID(0, groupSeq), projectObjectId = UUID(0, 1), type = type, name = name, status = status)
    }

    @BeforeEach
    fun setup() {
        clearMocks(projectGuard, projects, types, workflow, groups, memberships, itemRepo, itemService, memberHistory, groupStatuses, groupStatusHistories, itemStatusHistories, statuses, groupActivities, members, memberService)
        every { groupActivities.save(any()) } answers { firstArg() }
        every { memberService.current().objectId } returns UUID(0, 99)
        every { projects.findByKey("CHE") } returns project
        every { types.findByProjectObjectIdAndTypeKey(UUID(0, 1), "sprint") } returns sprintType
        every { types.findByProjectObjectIdAndTypeKey(UUID(0, 1), "phase") } returns phaseType
        every { types.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(sprintType, phaseType)
        every { types.findByProjectObjectIdAndLevel(UUID(0, 1), 1) } returns sprintType
        every { groups.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(group("S1"), group("P1", "phase"))
        every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } answers { group("S1") }
        every { workflow.startStatusName(any()) } returns "planned"
        every { groupStatusHistories.save(any()) } answers { firstArg() } // 泛型 save relaxed 返回 Object 会 CCE,显式回传 firstArg
        // YPJ-269:recordTransition 依 workflow 态名解析 objectId,单测给 sprint 型三态种子
        every { groupStatuses.findByGroupTypeIdOrderByPosition(any()) } returns listOf(
            GroupStatus(groupTypeId = 1L, name = "planned", statusType = StatusType.START),
            GroupStatus(groupTypeId = 1L, name = "active", statusType = StatusType.ACTIVE),
            GroupStatus(groupTypeId = 1L, name = "completed", statusType = StatusType.FINAL),
        )
        every { workflow.finalStatusNames(any()) } returns setOf("completed")
        every { itemService.get(any()) } returns mockk()
        // relaxed mock 的泛型 save 返回 Object 代理会 CCE,显式回传首参
        every { memberships.save(any<ItemGroupMember>()) } answers { firstArg<ItemGroupMember>() }
    }

    @Nested
    inner class TypeCrud {
        @Test
        fun createTypeRejectsDupSprintKey() {
            // spec 0100 切片B:保留字废除,"sprint" 可用但同项目 typeKey 唯一约束照常
            every { types.existsByProjectObjectIdAndTypeKey(UUID(0, 1), "sprint") } returns true
            assertFailsWith<ConflictException> { service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("sprint", "x")) }
        }

        @Test
        fun createTypeRejectsBadKeyAndDup() {
            assertFailsWith<BadRequestException> { service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("X-上", "x")) }
            every { types.existsByProjectObjectIdAndTypeKey(UUID(0, 1), "phase2") } returns true
            assertFailsWith<ConflictException> { service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("phase2", "x")) }
        }

        @Test
        fun createTypeSeedsWorkflow() {
            every { types.existsByProjectObjectIdAndTypeKey(UUID(0, 1), "phase2") } returns false
            every { types.save(any()) } answers { firstArg<ItemGroupType>().copy(id = 3L, objectId = UUID(0, 11)) }
            service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("phase2", "二阶段"))
            verify { workflow.seedFor(any()) }
        }

        @Test
        fun deleteTypeRejectsBuiltinAndNonEmpty() {
            assertFailsWith<ConflictException> { service.deleteType("CHE", "sprint") }
            // phase 下有组 P1
            assertFailsWith<ConflictException> { service.deleteType("CHE", "phase") }
        }

        @Test
        fun deleteTypeAllowsEmptyLevel1() {
            // spec 0100 切片B:可删性只看空非空,空 level-1 可删(2026-11-05 用户拍板)
            every { groups.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns emptyList()
            service.deleteType("CHE", "sprint")
            verify { types.delete(sprintType) }
        }

        @Test
        fun deleteTypeUnknownNotFound() {
            every { types.findByProjectObjectIdAndTypeKey(UUID(0, 1), "ghost") } returns null // relaxed mock 默认给子 mock,须显式 null
            assertFailsWith<NotFoundException> { service.deleteType("CHE", "ghost") }
        }

        @Test
        fun createTypeAssignsLevelBottomUpAndTimed() {
            // 项目里尚无非 NULL level(首个用户类型 = level 1;timed 透传;YPJ-165 后无内建类型)
            every { types.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(sprintType.copy(level = null))
            every { types.save(any()) } answers { firstArg<ItemGroupType>().copy(id = 3L, objectId = UUID(0, 11)) }
            val dto = service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("iteration", "迭代", timed = true))
            assertEquals(1, dto.level)
            assertEquals(true, dto.timed)
            // 已有 level-1 → 下一个 level 2;timed 缺省 false
            every { types.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(sprintType.copy(level = 1))
            val dto2 = service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("epic", "Epic"))
            assertEquals(2, dto2.level)
            assertEquals(false, dto2.timed)
        }

        @Test
        fun createTypeMapsUniqueLevelRaceToConflict() {
            every { types.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns emptyList()
            every { types.save(any()) } throws DataIntegrityViolationException("ux_item_group_type_project_level")
            assertFailsWith<ConflictException> { service.createType("CHE", ItemGroupService.CreateGroupTypeRequest("iteration", "迭代")) }
        }
    }

    @Nested
    inner class GroupCrud {
        @Test
        fun createGroupStartsAtWorkflowStart() {
            every { groups.save(any()) } answers { firstArg<ItemGroup>().copy(id = 9L, objectId = UUID(0, 12)) }
            val dto = service.createGroup("CHE", ItemGroupService.CreateGroupRequest("phase", "P2"))
            assertEquals("planned", dto.status)
            verify { workflow.startStatusName(phaseType) }
        }

        @Test
        fun updateGroupIgnoresStatus() {
            val g = group("S1")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            val dto = service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(name = "S1 改"))
            assertEquals("S1 改", dto.name)
            assertEquals("planned", dto.status) // spec 0097:status 只走动作端点
        }

        @Test
        fun updateGroupRecordsRenameAndDatesActivities() {
            val g =
                ItemGroup(
                    id = 1L,
                    objectId = UUID(0, 10),
                    projectObjectId = UUID(0, 1),
                    type = "sprint",
                    name = "S1",
                    startDate = java.time.LocalDate.parse("2026-12-01"),
                    endDate = java.time.LocalDate.parse("2026-12-05"),
                )
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            service.updateGroup(
                "CHE",
                g.objectId!!,
                ItemGroupService.UpdateGroupRequest(name = "S1 改", startDate = "2026-12-02", endDate = "2026-12-05"),
            )
            // YPJ-387(spec 0270):真实差异才落组级事件行,actor=当前人
            verify {
                groupActivities.save(
                    match {
                        it.kind == "renamed" &&
                            it.fromValue == "S1" &&
                            it.toValue == "S1 改" &&
                            it.actorMemberObjectId == UUID(0, 99)
                    },
                )
            }
            verify {
                groupActivities.save(
                    match {
                        it.kind == "dates_changed" &&
                            it.fromValue == "2026-12-01 ~ 2026-12-05" &&
                            it.toValue == "2026-12-02 ~ 2026-12-05"
                    },
                )
            }
        }

        @Test
        fun updateGroupWithoutDifferencesRecordsNoActivity() {
            val g = group("S1")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(name = "S1"))
            verify(exactly = 0) { groupActivities.save(any()) }
        }

        @Test
        fun deleteSprintLikeGroupRejectsNonEmpty() {
            every { memberships.existsByGroupObjectId(any()) } returns true
            assertFailsWith<ConflictException> { service.deleteGroup("CHE", UUID(0, 10)) }
        }

        @Test
        fun deleteCustomGroupCascadesMembershipAndHistory() {
            val g = group("P1", "phase")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { memberships.existsByGroupObjectId(any()) } returns true
            val m = yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = UUID(0, 20))
            every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(m)
            every { memberHistory.findByGroupObjectId(g.objectId!!) } returns emptyList()
            service.deleteGroup("CHE", g.objectId!!)
            verify { memberships.delete(m) }
            verify { groups.delete(g) }
        }

        // ---------- YPJ-381:改父后旧父回退(spec 0114:L553/555) ----------

        private fun epicType() = ItemGroupType(id = 3L, objectId = UUID(0, 4), projectObjectId = UUID(0, 1), typeKey = "epic", name = "Epic", level = 2)

        private fun stubReparentTargets(epicOld: ItemGroup, epicNew: ItemGroup, childrenOfOld: List<ItemGroup>, startName: String?): ItemGroup {
            val epic = epicType()
            every { types.findByProjectObjectIdAndTypeKey(UUID(0, 1), "epic") } returns epic
            every { types.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(sprintType, phaseType, epic)
            val g = group("S1", status = "planned").copy(parentObjectId = epicOld.objectId)
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), epicOld.objectId!!) } returns epicOld
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), epicNew.objectId!!) } returns epicNew
            every { groups.findAllByProjectObjectIdAndParentObjectId(UUID(0, 1), epicOld.objectId!!) } returns childrenOfOld
            every { workflow.statusNameByType(epic, StatusType.START) } returns startName
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            return g
        }

        @Test
        fun `改父后旧父无子且非起点——回起点并留 cascade 史行`() {
            val epicOld = group("E1", "epic", status = "active")
            val epicNew = group("E2", "epic", status = "planned")
            val g = stubReparentTargets(epicOld, epicNew, childrenOfOld = emptyList(), startName = "planned")

            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = epicNew.objectId.toString()))

            verify { groups.save(match { it.objectId == epicOld.objectId && it.status == "planned" }) }
            verify { groupStatusHistories.save(match { it.source == "cascade" }) } // YPJ-269 回退史行
        }

        @Test
        fun `改父后旧父缺失(数据破损)——跳过回退不炸`() {
            val epicOld = group("E1", "epic", status = "active")
            val epicNew = group("E2", "epic", status = "planned")
            val g = stubReparentTargets(epicOld, epicNew, childrenOfOld = emptyList(), startName = "planned")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), epicOld.objectId!!) } returns null

            val dto = service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = epicNew.objectId.toString()))

            assertEquals("planned", dto.status)
        }

        @Test
        fun `改父后旧父仍有子——走 0111 recompute 联动而非无子特殊支`() {
            val epicOld = group("E1", "epic", status = "active")
            val epicNew = group("E2", "epic", status = "planned")
            val sibling = group("S0", status = "planned").copy(parentObjectId = epicOld.objectId)
            val g = stubReparentTargets(epicOld, epicNew, childrenOfOld = listOf(sibling), startName = "planned")

            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = epicNew.objectId.toString()))

            // 余子 planned → recompute 推 START → 旧父联动到 planned(L553 无子判定为假,不进特殊支)
            verify { groups.save(match { it.objectId == epicOld.objectId && it.status == "planned" }) }
        }

        @Test
        fun `改父后旧父已在起点——不重复落史行`() {
            val epicOld = group("E1", "epic", status = "planned") // 已在起点
            val epicNew = group("E2", "epic", status = "planned")
            val g = stubReparentTargets(epicOld, epicNew, childrenOfOld = emptyList(), startName = "planned")

            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = epicNew.objectId.toString()))

            verify(exactly = 0) { groups.save(match { it.objectId == epicOld.objectId }) }
        }

        @Test
        fun `改父后旧父类型无起点名——跳过回退`() {
            val epicOld = group("E1", "epic", status = "active")
            val epicNew = group("E2", "epic", status = "planned")
            val g = stubReparentTargets(epicOld, epicNew, childrenOfOld = emptyList(), startName = null)

            service.updateGroup("CHE", g.objectId!!, ItemGroupService.UpdateGroupRequest(parentGroupId = epicNew.objectId.toString()))

            verify(exactly = 0) { groups.save(match { it.objectId == epicOld.objectId }) }
        }
    }

    @Nested
    inner class Actions {
        @Test
        fun actionAppliesWhitelist() {
            val g = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { workflow.applyAction(sprintType, "active", "complete") } returns "completed"
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            assertEquals("completed", service.action("CHE", g.objectId!!, "complete").status)
        }

        @Test
        fun actionWithoutEdgeConflicts() {
            val g = group("S1")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), any()) } returns g
            every { workflow.applyAction(sprintType, "planned", "explode") } throws ConflictException("当前状态无此动作:explode")
            assertFailsWith<ConflictException> { service.action("CHE", g.objectId!!, "explode") }
        }

        // ---------- YPJ-210(spec 0412):sprint 进 ACTIVE 定格基线 ----------

        private fun baseItem(id: Long) = yangzhou.persistence.Item(id = id, objectId = UUID(0, id), projectObjectId = UUID(0, 1), number = id.toInt(), title = "i$id", statusObjectId = UUID(0, 99))

        @Test
        fun `start 定格基线——只存 start due 双非空的未删成员`() {
            val g = group("S1", status = "planned")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
            every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
            every { workflow.statusType(sprintType, "planned") } returns StatusType.START
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            val valid =
                baseItem(20).copy(startDate = LocalDateTime.parse("2026-12-01T00:00"), dueDate = LocalDateTime.parse("2026-12-05T23:59:59"))
            val deleted = valid.copy(id = 21L, objectId = UUID(0, 21), deletedAt = Instant.now())
            val noStart = baseItem(22).copy(dueDate = LocalDateTime.parse("2026-12-05T00:00"))
            val noDue = baseItem(23).copy(startDate = LocalDateTime.parse("2026-12-01T00:00"))
            val members =
                listOf(valid, deleted, noStart, noDue).map {
                    yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = it.objectId!!)
                }
            every { memberships.findByGroupObjectId(g.objectId!!) } returns members
            every { itemRepo.findAllByObjectIdIn(any()) } returns listOf(valid, deleted, noStart, noDue)

            service.action("CHE", g.objectId!!, "start")

            verify { baselines.deleteByGroupObjectId(g.objectId!!) }
            verify {
                baselines.saveAll(
                    match<Iterable<yangzhou.persistence.ItemGroupBaseline>> { rows ->
                        val list = rows.toList()
                        list.size == 1 &&
                            list.first().itemObjectId == valid.objectId &&
                            list.first().startDate == valid.startDate &&
                            list.first().dueDate == valid.dueDate
                    },
                )
            }
        }

        @Test
        fun `start 定格基线——成员为空不写行`() {
            val g = group("S1", status = "planned")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
            every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
            every { workflow.statusType(sprintType, "planned") } returns StatusType.START
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }

            service.action("CHE", g.objectId!!, "start")

            verify { baselines.deleteByGroupObjectId(g.objectId!!) }
            verify(exactly = 0) { baselines.saveAll(any<Iterable<yangzhou.persistence.ItemGroupBaseline>>()) }
        }

        // ---------- YPJ-381:完成处置(L638)+ rollover 三向(L668/673/674) ----------

        private fun stubComplete(g: ItemGroup) {
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { workflow.applyAction(sprintType, "active", "complete") } returns "completed"
            every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
        }

        @Test
        fun `完成组带空处置——不迁移成员`() {
            val g = group("S1", status = "active")
            stubComplete(g)
            service.action("CHE", g.objectId!!, "complete", ItemGroupService.GroupActionRequest(dispositions = emptyList()))
            verify(exactly = 0) { memberships.delete(any()) }
        }

        @Test
        fun `完成组带处置——按处置迁移成员回池`() {
            val g = group("S1", status = "active")
            stubComplete(g)
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 1, title = "x", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = item.objectId!!))
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(g.copy(status = "completed"))

            service.action("CHE", g.objectId!!, "complete", ItemGroupService.GroupActionRequest(dispositions = listOf(ItemGroupService.DispositionLine(item.objectId!!.toString(), null))))

            verify(exactly = 1) { memberships.delete(any()) }
            verify { itemService.logMembershipActivity(item.objectId!!, "S1", null, "disposition") }
        }

        @Test
        fun `完成组未处置且组内有非终态——409 且不落库`() {
            val g = group("S1", status = "active")
            stubComplete(g)
            val open = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 7, title = "未完成", statusObjectId = UUID(0, 99))
            every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = open.objectId!!))
            every { itemRepo.findAllByObjectIdIn(any()) } returns listOf(open)
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns
                listOf(yangzhou.persistence.Status(id = 1L, objectId = UUID(0, 98), projectObjectId = UUID(0, 1), name = "Done", statusType = StatusType.FINAL, position = 4))
            every { projects.findByObjectId(UUID(0, 1)) } returns project

            val e = assertFailsWith<ConflictException> { service.action("CHE", g.objectId!!, "complete") }

            assertEquals(true, e.message?.contains("CHE-7"))
            verify(exactly = 0) { groups.save(any()) }
        }

        @Test
        fun `完成组全终态不改动成员——放行`() {
            val g = group("S1", status = "active")
            stubComplete(g)
            val done = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 7, title = "完成", statusObjectId = UUID(0, 98))
            every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = done.objectId!!))
            every { itemRepo.findAllByObjectIdIn(any()) } returns listOf(done)
            every { statuses.findByProjectObjectIdOrderByPosition(UUID(0, 1)) } returns
                listOf(yangzhou.persistence.Status(id = 1L, objectId = UUID(0, 98), projectObjectId = UUID(0, 1), name = "Done", statusType = StatusType.FINAL, position = 4))

            assertEquals("completed", service.action("CHE", g.objectId!!, "complete").status)
            verify(exactly = 0) { memberships.delete(any()) }
        }

        @Test
        fun `处置目标指向被完成组自身——400`() {
            val g = group("S1", status = "active")
            stubComplete(g)
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 1, title = "x", statusObjectId = UUID(0, 99))
            every { memberships.findByGroupObjectId(g.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = g.objectId!!, itemObjectId = item.objectId!!))

            assertFailsWith<BadRequestException> {
                service.action(
                    "CHE",
                    g.objectId!!,
                    "complete",
                    ItemGroupService.GroupActionRequest(dispositions = listOf(ItemGroupService.DispositionLine(item.objectId!!.toString(), g.objectId!!.toString()))),
                )
            }
            verify(exactly = 0) { groups.save(any()) }
        }

        @Test
        fun `非终态出边携处置——400`() {
            val g = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { workflow.applyAction(sprintType, "active", "reopen") } returns "planned"
            every { workflow.statusType(sprintType, "planned") } returns StatusType.START

            assertFailsWith<BadRequestException> {
                service.action("CHE", g.objectId!!, "reopen", ItemGroupService.GroupActionRequest(dispositions = listOf(ItemGroupService.DispositionLine(UUID(0, 20).toString(), null))))
            }
            verify(exactly = 0) { groups.save(any()) }
        }

        @Test
        fun `start 撞 active 同型——carryOver=keep 已作废——400`() {
            val g = group("S2", status = "planned")
            val old = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { groups.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(old, g)
            every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
            every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE

            assertFailsWith<BadRequestException> {
                service.action("CHE", g.objectId!!, "start", ItemGroupService.GroupActionRequest(closeActive = true, carryOver = "keep"))
            }
            verify(exactly = 0) { groups.save(any()) }
        }

        @Test
        fun `start 撞 active 同型——closeActive+to-new 迁成员入新组`() {
            val g = group("S2", status = "planned")
            val old = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { groups.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(old, g)
            every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
            every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
            every { workflow.workflow(sprintType) } returns listOf(
                GroupWorkflowService.GroupStatusDto("planned", StatusType.START, emptyList()),
                GroupWorkflowService.GroupStatusDto("active", StatusType.ACTIVE, listOf(GroupWorkflowService.GroupTransitionDto("complete", "completed"))),
            )
            every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 1, title = "x", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            every { memberships.findByGroupObjectId(old.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = old.objectId!!, itemObjectId = item.objectId!!))
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = old.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(old.copy(status = "completed")) // 收尾后为 stale 段

            service.action("CHE", g.objectId!!, "start", ItemGroupService.GroupActionRequest(closeActive = true, carryOver = "to-new"))

            verify { memberHistory.recordAdd(g.objectId!!, item.objectId!!, any(), old.objectId!!, "disposition", UUID(0, 99)) }
            verify { itemService.logMembershipActivity(item.objectId!!, "S1", "S2", "disposition") }
        }

        @Test
        fun `start 撞 active 同型——closeActive+to-backlog 迁成员回池`() {
            val g = group("S2", status = "planned")
            val old = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(UUID(0, 1), g.objectId!!) } returns g
            every { groups.findByProjectObjectIdOrderByCreatedAt(UUID(0, 1)) } returns listOf(old, g)
            every { workflow.applyAction(sprintType, "planned", "start") } returns "active"
            every { workflow.statusType(sprintType, "active") } returns StatusType.ACTIVE
            every { workflow.workflow(sprintType) } returns listOf(
                GroupWorkflowService.GroupStatusDto("planned", StatusType.START, emptyList()),
                GroupWorkflowService.GroupStatusDto("active", StatusType.ACTIVE, listOf(GroupWorkflowService.GroupTransitionDto("complete", "completed"))),
            )
            every { workflow.statusType(sprintType, "completed") } returns StatusType.FINAL
            every { groups.save(any()) } answers { firstArg<ItemGroup>() }
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 1, title = "x", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            every { memberships.findByGroupObjectId(old.objectId!!) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = old.objectId!!, itemObjectId = item.objectId!!))
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = old.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(old.copy(status = "completed"))

            service.action("CHE", g.objectId!!, "start", ItemGroupService.GroupActionRequest(closeActive = true, carryOver = "to-backlog"))

            verify { itemService.removeBoardOrder(item.objectId!!) } // 退 level-1 sprint → 删排序行
            verify { itemService.logMembershipActivity(item.objectId!!, "S1", null, "disposition") }
        }
    }

    @Nested
    inner class Membership {
        @Test
        fun replaceMembershipSwapsLiveRowOfSameType() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 20), projectObjectId = UUID(0, 1), number = 1, title = "x", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val oldSprint = group("S1", status = "active")
            val newSprint = group("S2", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, newSprint.objectId!!) } returns newSprint
            val rows =
                listOf(
                    yangzhou.persistence.ItemGroupMember(groupObjectId = oldSprint.objectId!!, itemObjectId = item.objectId!!),
                    yangzhou.persistence.ItemGroupMember(groupObjectId = UUID(0, 30), itemObjectId = item.objectId!!), // completed sprint(历史,保留)
                )
            every { memberships.findByItemObjectIdIn(any()) } returns rows
            val completed = group("S0", status = "completed")
            every { groups.findAllByObjectIdIn(any()) } returns listOf(oldSprint, completed)

            service.replaceMembership(
                item.objectId!!,
                ItemGroupService.MembershipRequest(groupId = newSprint.objectId, groupType = null),
                reason = "manual",
            )
            verify(exactly = 1) { memberships.delete(any()) } // 只删 live 旧行,历史行不动
            // spec 0201(YPJ-329):leave 带去向、join 带来源(live 优先、stale 兜底),reason 透传
            verify { memberHistory.recordRemove(oldSprint.objectId!!, item.objectId!!, any(), newSprint.objectId!!, "manual", UUID(0, 99)) }
            verify { memberHistory.recordAdd(newSprint.objectId!!, item.objectId!!, any(), oldSprint.objectId!!, "manual", UUID(0, 99)) }
            verify { itemService.logMembershipActivity(item.objectId!!, "S1", "S2", "manual") } // spec 0202(YPJ-330):活动行 X→Y,reason 透传
        }

        @Test
        fun membershipTargetFinalRejected() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 21), projectObjectId = UUID(0, 1), number = 2, title = "y", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val completed = group("S0", status = "completed")
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, completed.objectId!!) } returns completed
            every { memberships.findByItemObjectIdIn(any()) } returns emptyList()
            assertFailsWith<ConflictException> {
                service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = completed.objectId))
            }
            verify(exactly = 0) { itemService.logMembershipActivity(any(), any(), any(), any()) } // spec 0202:拒绝即不写活动
        }

        @Test
        fun membershipRemoveRequiresType() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 22), projectObjectId = UUID(0, 1), number = 3, title = "z", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            assertFailsWith<BadRequestException> {
                service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = null, groupType = null))
            }
            val live = group("S1", status = "active")
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = live.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(live)
            service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = null, groupType = "sprint"))
            verify { memberHistory.recordRemove(live.objectId!!, item.objectId!!, any(), null, null, UUID(0, 99)) } // 回 Backlog:去向空、未给原因
            verify { itemService.logMembershipActivity(item.objectId!!, "S1", null, null) } // spec 0202:Backlog 侧由 ItemService 兑字面
        }

        @Test
        fun membershipIdempotentWhenAlreadyInTargetLogsNothing() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 24), projectObjectId = UUID(0, 1), number = 5, title = "v", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val live = group("S1", status = "active")
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, live.objectId!!) } returns live
            every { memberships.findByItemObjectIdIn(any()) } returns
                listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = live.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(live)

            service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = live.objectId), reason = "manual")

            verify(exactly = 0) { memberships.delete(any()) }
            verify(exactly = 0) { memberHistory.recordRemove(any(), any(), any(), any(), any(), any()) }
            verify(exactly = 0) { itemService.logMembershipActivity(any(), any(), any(), any()) } // spec 0202 真值表:幂等早返无变更不写
        }

        @Test
        fun membershipUnknownGroupOrTypeNotFound() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 23), projectObjectId = UUID(0, 1), number = 4, title = "w", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, any()) } returns null
            assertFailsWith<NotFoundException> {
                service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = UUID(0, 40)))
            }
            every { types.findByProjectObjectIdAndTypeKey(item.projectObjectId, "ghost") } returns null
            assertFailsWith<NotFoundException> {
                service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = null, groupType = "ghost"))
            }
        }

        // ---------- YPJ-381:timed 拉排期 / 退板删序(L918/929/936) ----------

        @Test
        fun `幂等重拉非 timed 组——不铺排期`() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 25), projectObjectId = UUID(0, 1), number = 6, title = "u", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val phase = group("P1", "phase", status = "planned")
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, phase.objectId!!) } returns phase
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = phase.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(phase)

            service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = phase.objectId), reason = "manual")

            verify(exactly = 0) { itemService.applySprintPullSchedule(any()) }
        }

        @Test
        fun `移出非 level-1 型组——不删看板序`() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 26), projectObjectId = UUID(0, 1), number = 7, title = "q", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val phase = group("P1", "phase", status = "planned")
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = phase.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(phase)

            service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = null, groupType = "phase"))

            verify(exactly = 0) { itemService.removeBoardOrder(any()) }
        }

        @Test
        fun `拉入非 timed 型组——不铺排期`() {
            val item = yangzhou.persistence.Item(id = 1L, objectId = UUID(0, 27), projectObjectId = UUID(0, 1), number = 8, title = "r", statusObjectId = UUID(0, 99))
            every { itemRepo.findByObjectId(item.objectId!!) } returns item
            val p1 = group("P1", "phase", status = "planned")
            val p2 = group("P2", "phase", status = "planned")
            every { groups.findByProjectObjectIdAndObjectId(item.projectObjectId, p2.objectId!!) } returns p2
            every { memberships.findByItemObjectIdIn(any()) } returns listOf(yangzhou.persistence.ItemGroupMember(groupObjectId = p1.objectId!!, itemObjectId = item.objectId!!))
            every { groups.findAllByObjectIdIn(any()) } returns listOf(p1)

            service.replaceMembership(item.objectId!!, ItemGroupService.MembershipRequest(groupId = p2.objectId), reason = "manual")

            verify(exactly = 0) { itemService.applySprintPullSchedule(any()) }
        }
    }
}
