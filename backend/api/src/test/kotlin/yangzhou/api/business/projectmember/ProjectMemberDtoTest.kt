package yangzhou.api.business.projectmember

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ProjectMemberDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 AddProjectMemberRequest 逐字段赋值`() {
        val x = AddProjectMemberRequest(
            memberId = sampleId,
        )
        assertEquals(sampleId, x.memberId)
    }

    @Test
    fun `AddProjectMemberRequest 全量合法值通过校验`() {
        val x = AddProjectMemberRequest(
            memberId = sampleId,
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `全量构造 SetRoleRequest 逐字段赋值`() {
        val x = SetRoleRequest(
            role = "s",
        )
        assertEquals("s", x.role)
    }

    @Test
    fun `SetRoleRequest 全量合法值通过校验`() {
        val x = SetRoleRequest(
            role = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `SetRoleRequest 的 role 被 NotBlank 拒`() {
        val x = SetRoleRequest(
            role = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "role" })
    }

    @Test
    fun `全量构造 MemberDto 逐字段赋值`() {
        val x = ProjectMemberService.MemberDto(
            memberId = sampleId,
            displayName = "s",
            virtual = true,
            role = "s",
            disabled = true,
            admin = true,
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals(true, x.virtual)
        assertEquals("s", x.role)
        assertEquals(true, x.disabled)
        assertEquals(true, x.admin)
    }
}
