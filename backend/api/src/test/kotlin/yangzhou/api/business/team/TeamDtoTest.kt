package yangzhou.api.business.team

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class TeamDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 TeamMemberDto 逐字段赋值`() {
        val x = TeamService.TeamMemberDto(
            memberId = sampleId,
            displayName = "s",
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
    }

    @Test
    fun `全量构造 TeamDto 逐字段赋值`() {
        val x = TeamService.TeamDto(
            teamId = sampleId,
            name = "s",
            members = emptyList(),
        )
        assertEquals(sampleId, x.teamId)
        assertEquals("s", x.name)
        assertEquals(0, x.members.size)
    }

    @Test
    fun `全量构造 CreateTeamRequest 逐字段赋值`() {
        val x = CreateTeamRequest(
            name = "s",
        )
        assertEquals("s", x.name)
    }

    @Test
    fun `CreateTeamRequest 全量合法值通过校验`() {
        val x = CreateTeamRequest(
            name = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateTeamRequest 的 name 被 NotBlank 拒`() {
        val x = CreateTeamRequest(
            name = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `全量构造 AddTeamMemberRequest 逐字段赋值`() {
        val x = AddTeamMemberRequest(
            memberId = sampleId,
        )
        assertEquals(sampleId, x.memberId)
    }
}
