package yangzhou.api.business.workflow

import jakarta.validation.Validation
import jakarta.validation.Validator
import yangzhou.persistence.StatusType
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * YPJ-342(spec 0211)①:data class 三件套——全量构造逐字段赋值 + 缺省构造默认值 + `@field:` 注解用 Validator 验证。
 * 样板即用户日记 2026-12-02 给的 CreateStatusRequest / UpdateStatusRequest 四例。
 */
class WorkflowDtoTest {
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    // ---------- CreateStatusRequest(必填 name + 4 个默认值) ----------

    @Test
    fun `缺省构造 CreateStatusRequest 只给必填 name`() {
        val request = CreateStatusRequest(name = "Open")
        assertEquals("Open", request.name)
        assertNull(request.icon)
        assertEquals(StatusType.ACTIVE, request.statusType)
        assertNull(request.position)
        assertFalse(request.requireCloseReason)
    }

    @Test
    fun `全量构造 CreateStatusRequest 逐字段赋值`() {
        val request =
            CreateStatusRequest(
                name = "Closed",
                icon = "check",
                statusType = StatusType.START,
                position = 2,
                requireCloseReason = true,
            )
        assertEquals("Closed", request.name)
        assertEquals("check", request.icon)
        assertEquals(StatusType.START, request.statusType)
        assertEquals(2, request.position)
        assertTrue(request.requireCloseReason)
    }

    @Test
    fun `CreateStatusRequest name 空白被 NotBlank 拒`() {
        val violations = validator.validate(CreateStatusRequest(name = "   "))
        assertEquals(setOf("name"), violations.map { it.propertyPath.toString() }.toSet())
    }

    @Test
    fun `CreateStatusRequest 合法输入零违规`() {
        assertTrue(validator.validate(CreateStatusRequest(name = "Open")).isEmpty())
    }

    // ---------- UpdateStatusRequest(全可空默认) ----------

    @Test
    fun `缺省构造 UpdateStatusRequest 全部为 null`() {
        val request = UpdateStatusRequest()
        assertNull(request.name)
        assertNull(request.icon)
        assertNull(request.statusType)
        assertNull(request.position)
        assertNull(request.requireCloseReason)
    }

    @Test
    fun `全量构造 UpdateStatusRequest 逐字段赋值`() {
        val request =
            UpdateStatusRequest(
                name = "In Progress",
                icon = "clock",
                statusType = StatusType.ACTIVE,
                position = 3,
                requireCloseReason = true,
            )
        assertEquals("In Progress", request.name)
        assertEquals("clock", request.icon)
        assertEquals(StatusType.ACTIVE, request.statusType)
        assertEquals(3, request.position)
        assertEquals(true, request.requireCloseReason)
    }

    @Test
    fun `空串 UpdateStatusRequest 无注解约束不产生违规`() {
        // 部分更新语义:null = 不改,空串也合法地交给下游;data class 自身不设 NotBlank
        assertTrue(validator.validate(UpdateStatusRequest(name = "")).isEmpty())
    }

    // ---------- ReplaceTransitionsRequest ----------

    @Test
    fun `缺省构造 ReplaceTransitionsRequest transitions 为 emptyList`() {
        assertTrue(ReplaceTransitionsRequest().transitions.isEmpty())
    }

    @Test
    fun `全量构造 ReplaceTransitionsRequest 保留元素与默认 function`() {
        val request =
            ReplaceTransitionsRequest(
                listOf(
                    WorkflowService.TransitionDto(from = "Open", to = "Done"),
                    WorkflowService.TransitionDto(from = "Done", to = "Open", function = "backward"),
                ),
            )
        assertEquals(2, request.transitions.size)
        assertEquals("Open", request.transitions[0].from)
        assertEquals("Done", request.transitions[0].to)
        assertEquals("switch", request.transitions[0].function)
        assertEquals("backward", request.transitions[1].function)
    }

    // ---------- TransitionDto ----------

    @Test
    fun `TransitionDto function 默认 switch`() {
        val dto = WorkflowService.TransitionDto(from = "To Do", to = "In Progress")
        assertEquals("To Do", dto.from)
        assertEquals("In Progress", dto.to)
        assertEquals("switch", dto.function)
    }

    @Test
    fun `TransitionDto 显式 function 覆盖默认`() {
        val dto = WorkflowService.TransitionDto(from = "In Progress", to = "Done", function = "complete")
        assertEquals("complete", dto.function)
    }

    // ---------- StatusDto ----------

    @Test
    fun `全量构造 StatusDto 逐字段赋值`() {
        val statusId = UUID.randomUUID()
        val transition = WorkflowService.TransitionDto(from = "Open", to = "Done", function = "complete")
        val dto = WorkflowService.StatusDto(statusId, "Done", null, StatusType.FINAL, listOf(transition), 7, true)
        assertEquals(statusId, dto.statusId)
        assertEquals("Done", dto.name)
        assertNull(dto.icon)
        assertEquals(StatusType.FINAL, dto.statusType)
        assertEquals(listOf(transition), dto.transitions)
        assertEquals(7, dto.position)
        assertTrue(dto.requireCloseReason)
    }
}
