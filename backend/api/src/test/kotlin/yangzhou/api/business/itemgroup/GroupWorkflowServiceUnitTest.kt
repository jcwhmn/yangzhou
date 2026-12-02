package yangzhou.api.business.itemgroup

import io.mockk.every
import io.mockk.mockk
import tools.jackson.databind.ObjectMapper
import yangzhou.persistence.GroupStatus
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.GroupStatusRepository
import yangzhou.persistence.repository.ItemGroupTypeRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** spec 0097 S2 单测:GroupWorkflowService(种子模板/START 态/FINAL 名集/动作白名单 409)。 */
class GroupWorkflowServiceUnitTest {
    private val types = mockk<ItemGroupTypeRepository>(relaxed = true)
    private val groupStatuses = mockk<GroupStatusRepository>(relaxed = true)
    private val mapper = ObjectMapper()
    private val service = GroupWorkflowService(types, groupStatuses, mapper)

    private val sprintType = ItemGroupType(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 9), typeKey = "sprint", name = "Sprint", builtin = true, timed = true)

    private fun row(
        name: String,
        statusType: StatusType,
        transitions: String = "[]",
    ) = GroupStatus(id = name.length.toLong(), objectId = UUID(0, 2), groupTypeId = 1L, name = name, statusType = statusType, transitions = transitions)

    @Test
    fun seedWritesEdgesAsJson() {
        val saved = mutableListOf<GroupStatus>()
        every { groupStatuses.deleteByGroupTypeId(any()) } returns Unit
        every { groupStatuses.save(any()) } answers {
            saved.add(firstArg())
            firstArg()
        }
        service.seedFor(sprintType)
        assertEquals(3, saved.size)
        assertEquals("planned", saved[0].name)
        assertEquals(StatusType.START, saved[0].statusType)
        val edges = mapper.readTree(saved[0].transitions)
        assertEquals("start", edges[0]["function"].asString())
        assertEquals("active", edges[0]["target"].asString())
        // 0108:completed 加 reopen→active(重开=撤销内部收尾判断)
        val reopenEdges = mapper.readTree(saved[2].transitions)
        assertEquals(1, reopenEdges.size())
        assertEquals("reopen", reopenEdges[0]["function"].asString())
        assertEquals("active", reopenEdges[0]["target"].asString())
    }

    @Test
    fun seedCustomTypeAllConnectedSwitch() {
        val saved = mutableListOf<GroupStatus>()
        every { groupStatuses.deleteByGroupTypeId(any()) } returns Unit
        every { groupStatuses.save(any()) } answers {
            saved.add(firstArg())
            firstArg()
        }
        val phase = ItemGroupType(id = 2L, objectId = UUID(0, 3), projectObjectId = UUID(0, 9), typeKey = "phase", name = "阶段")
        service.seedFor(phase)
        assertEquals(3, saved.size)
        saved.forEach { assertEquals("switch", mapper.readTree(it.transitions)[0]["function"].asString()) }
        assertEquals(1, saved[1].transitions.let { mapper.readTree(it).size() }) // 每态单出边(三态循环)
    }

    @Test
    fun startStatusAndFinalNames() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                row("planned", StatusType.START),
                row("active", StatusType.ACTIVE),
                row("completed", StatusType.FINAL),
            )
        assertEquals("planned", service.startStatusName(sprintType))
        assertEquals(setOf("completed"), service.finalStatusNames(sprintType))
    }

    @Test
    fun applyActionFollowsEdgesAndRejectsOtherwise() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                row("planned", StatusType.START, """[{"function":"start","target":"active"}]"""),
                row("active", StatusType.ACTIVE, """[{"function":"complete","target":"completed"},{"function":"backward","target":"planned"}]"""),
                row("completed", StatusType.FINAL),
            )
        // 三个状态行全部先 stub(目标行查询需要真行,relaxed 子 mock 会在意图校验处炸)
        every { groupStatuses.findByGroupTypeIdAndName(1L, "planned") } returns row("planned", StatusType.START, """[{"function":"start","target":"active"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "active") } returns row("active", StatusType.ACTIVE, """[{"function":"complete","target":"completed"},{"function":"backward","target":"planned"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "completed") } returns row("completed", StatusType.FINAL)
        assertEquals("active", service.applyAction(sprintType, "planned", "start"))
        assertFailsWith<yangzhou.api.error.ConflictException> { service.applyAction(sprintType, "planned", "complete") }

        assertEquals("completed", service.applyAction(sprintType, "active", "complete"))

        assertFailsWith<yangzhou.api.error.ConflictException> { service.applyAction(sprintType, "completed", "start") } // 终态护栏
    }

    @Test
    fun actionRegistryValidatesIntent() {
        // spec 0097 §3.6:已知函数意图校验;未知函数数据驱动放行
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                row("planned", StatusType.START),
                row("active", StatusType.ACTIVE),
                row("completed", StatusType.FINAL),
            )
        // complete 出边指向非 FINAL → 409(意图违例)
        val bad = row("active", StatusType.ACTIVE, """[{"function":"complete","target":"active"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "active") } returns bad
        assertFailsWith<yangzhou.api.error.ConflictException> { service.applyAction(sprintType, "active", "complete") }

        // 预留 reopen:FINAL→ACTIVE 合法
        val done = row("completed", StatusType.FINAL, """[{"function":"reopen","target":"active"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "completed") } returns done
        assertEquals("active", service.applyAction(sprintType, "completed", "reopen"))

        // 预留 reopen 从非 FINAL 触发 → 409(source 意图违例)
        val activeGood = row("active", StatusType.ACTIVE, """[{"function":"reopen","target":"completed"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "active") } returns activeGood
        assertFailsWith<yangzhou.api.error.ConflictException> { service.applyAction(sprintType, "active", "reopen") }

        // 未知函数(postpone):出边存在即迁移,注册表不拦
        val postpone = row("planned", StatusType.START, """[{"function":"postpone","target":"active"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "planned") } returns postpone
        assertEquals("active", service.applyAction(sprintType, "planned", "postpone"))
    }

    @Test
    fun workflowMapsEdgesWithLabelIconAndSurvivesBrokenJson() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(
                row(
                    "planned",
                    StatusType.START,
                    """[{"function":"start","target":"active","label":"开始","icon":"p"},{"function":"noop","target":""}]""",
                ),
                row("broken", StatusType.ACTIVE, "not-json"),
            )
        val out = service.workflow(sprintType)
        assertEquals(2, out.size)
        assertEquals(
            listOf(GroupWorkflowService.GroupTransitionDto("start", "active", "开始", "p")),
            out[0].transitions,
        )
        assertTrue(out[1].transitions.isEmpty())
    }

    @Test
    fun seedReleaseTemplateHasCompleteToReleased() {
        val release = ItemGroupType(id = 4L, objectId = UUID(0, 4), projectObjectId = UUID(0, 9), typeKey = "release", name = "发布", builtin = true)
        val saved = mutableListOf<GroupStatus>()
        every { groupStatuses.deleteByGroupTypeId(any()) } returns Unit
        every { groupStatuses.save(any()) } answers {
            saved.add(firstArg())
            firstArg()
        }
        service.seedFor(release)
        assertEquals(listOf("planned", "released"), saved.map { it.name })
        assertEquals(StatusType.FINAL, saved[1].statusType)
        val edges = mapper.readTree(saved[0].transitions)
        assertEquals("complete", edges[0]["function"].asString())
        assertEquals("released", edges[0]["target"].asString())
    }

    @Test
    fun updateWorkflowReplacesEdgesWithTrimmedLabelIcon() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns workflowRows()
        val saved = mutableListOf<GroupStatus>()
        every { groupStatuses.save(any()) } answers {
            saved.add(firstArg())
            firstArg()
        }
        service.updateWorkflow(
            sprintType,
            listOf(
                GroupWorkflowService.StatusTransitionsRequest(
                    "planned",
                    listOf(GroupWorkflowService.TransitionRequest("switch", "active", "  开始  ", " s ")),
                ),
                GroupWorkflowService.StatusTransitionsRequest("active", emptyList()),
                GroupWorkflowService.StatusTransitionsRequest("completed", emptyList()),
            ),
        )
        assertEquals(3, saved.size)
        val edges = mapper.readTree(saved[0].transitions)
        assertEquals("switch", edges[0]["function"].asString())
        assertEquals("开始", edges[0]["label"].asString())
        assertEquals("s", edges[0]["icon"].asString())
        assertTrue(mapper.readTree(saved[1].transitions).size() == 0)
    }

    @Test
    fun updateWorkflowRejectsStateSetChanges() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns workflowRows()
        assertFailsWith<yangzhou.api.error.ConflictException> {
            service.updateWorkflow(
                sprintType,
                listOf(GroupWorkflowService.StatusTransitionsRequest("planned", emptyList())),
            )
        }
        assertFailsWith<yangzhou.api.error.ConflictException> {
            service.updateWorkflow(
                sprintType,
                listOf(
                    GroupWorkflowService.StatusTransitionsRequest("planned", emptyList()),
                    GroupWorkflowService.StatusTransitionsRequest("planned", emptyList()),
                    GroupWorkflowService.StatusTransitionsRequest("completed", emptyList()),
                ),
            )
        }
    }

    @Test
    fun updateWorkflowRejectsBadEdges() {
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns workflowRows()
        fun attempt(
            name: String = "planned",
            edge: GroupWorkflowService.TransitionRequest,
        ) {
            service.updateWorkflow(
                sprintType,
                workflowRows().map {
                    GroupWorkflowService.StatusTransitionsRequest(it.name, if (it.name == name) listOf(edge) else emptyList())
                },
            )
        }
        // 未注册函数
        assertFailsWith<yangzhou.api.error.ConflictException> {
            attempt(edge = GroupWorkflowService.TransitionRequest("explode", "active"))
        }
        // 同状态出边 function 重复
        assertFailsWith<yangzhou.api.error.ConflictException> {
            service.updateWorkflow(
                sprintType,
                workflowRows().map {
                    GroupWorkflowService.StatusTransitionsRequest(
                        it.name,
                        if (it.name == "planned") {
                            listOf(
                                GroupWorkflowService.TransitionRequest("switch", "active"),
                                GroupWorkflowService.TransitionRequest("switch", "completed"),
                            )
                        } else {
                            emptyList()
                        },
                    )
                },
            )
        }
        // 目标不在本 workflow
        assertFailsWith<yangzhou.api.error.ConflictException> {
            attempt(edge = GroupWorkflowService.TransitionRequest("switch", "ghost"))
        }
        // source 意图违例(reopen 只能从 FINAL 触发)
        assertFailsWith<yangzhou.api.error.ConflictException> {
            attempt(name = "active", edge = GroupWorkflowService.TransitionRequest("reopen", "active"))
        }
        // target 意图违例(complete 目标须 FINAL)
        assertFailsWith<yangzhou.api.error.ConflictException> {
            attempt(name = "active", edge = GroupWorkflowService.TransitionRequest("complete", "active"))
        }
        // label/icon 超长
        assertFailsWith<yangzhou.api.error.BadRequestException> {
            attempt(edge = GroupWorkflowService.TransitionRequest("switch", "active", "x".repeat(21)))
        }
        assertFailsWith<yangzhou.api.error.BadRequestException> {
            attempt(edge = GroupWorkflowService.TransitionRequest("switch", "active", icon = "x".repeat(5)))
        }
    }

    @Test
    fun statusTypeAndStatusNameByType() {
        every { groupStatuses.findByGroupTypeIdAndName(1L, "active") } returns row("active", StatusType.ACTIVE)
        every { groupStatuses.findByGroupTypeIdAndName(1L, "ghost") } returns null
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns workflowRows()
        assertEquals(StatusType.ACTIVE, service.statusType(sprintType, "active"))
        assertNull(service.statusType(sprintType, "ghost"))
        assertEquals("active", service.statusNameByType(sprintType, StatusType.ACTIVE))
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns listOf(row("planned", StatusType.START))
        assertNull(service.statusNameByType(sprintType, StatusType.FINAL))
    }

    @Test
    fun applyActionErrorsBecomeConflictOrIllegalState() {
        every { groupStatuses.findByGroupTypeIdAndName(1L, "ghost") } returns null
        assertFailsWith<IllegalStateException> { service.applyAction(sprintType, "ghost", "start") }
        every { groupStatuses.findByGroupTypeIdAndName(1L, "planned") } returns
            row("planned", StatusType.START, """[{"function":"start","target":"active"}]""")
        assertFailsWith<yangzhou.api.error.ConflictException> { service.applyAction(sprintType, "planned", "complete") }
        val dangling = row("active", StatusType.ACTIVE, """[{"function":"complete","target":"nowhere"}]""")
        every { groupStatuses.findByGroupTypeIdAndName(1L, "active") } returns dangling
        every { groupStatuses.findByGroupTypeIdAndName(1L, "nowhere") } returns null
        assertFailsWith<IllegalStateException> { service.applyAction(sprintType, "active", "complete") }
    }

    @Test
    fun `坏 transitions JSON 被吞,workflow DTO 无出边`() {
        // YPJ-342(spec 0211):parseTransitions 的 catch(_: Exception) —— 坏 JSON 不炛,当无出边
        every { groupStatuses.findByGroupTypeIdOrderByPosition(1L) } returns
            listOf(row("active", StatusType.ACTIVE, "{not-json"))
        val dto = service.workflow(sprintType).single()
        assertEquals("active", dto.name)
        assertTrue(dto.transitions.isEmpty())
    }

    private fun workflowRows() = listOf(
        row("planned", StatusType.START),
        row("active", StatusType.ACTIVE),
        row("completed", StatusType.FINAL),
    )
}
