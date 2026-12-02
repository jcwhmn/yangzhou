package yangzhou.api.business.member

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class MemberDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `缺省构造 CreateMemberRequest 取默认值`() {
        val x = CreateMemberRequest(displayName = "s")
        assertEquals("s", x.displayName)
        assertNull(x.username)
        assertNull(x.password)
        assertNull(x.projectIds)
    }

    @Test
    fun `全量构造 CreateMemberRequest 逐字段赋值`() {
        val x = CreateMemberRequest(
            displayName = "s",
            username = "s",
            password = "s",
            projectIds = emptyList(),
        )
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertEquals(0, x.projectIds?.size)
    }

    @Test
    fun `CreateMemberRequest 全量合法值通过校验`() {
        val x = CreateMemberRequest(
            displayName = "s",
            username = "s",
            password = "xxxxxxxx",
            projectIds = emptyList(),
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateMemberRequest 的 displayName 被 NotBlank 拒`() {
        val x = CreateMemberRequest(
            displayName = " ",
            username = "s",
            password = "s",
            projectIds = emptyList(),
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "displayName" })
    }

    @Test
    fun `CreateMemberRequest 的 password 被 Size 拒`() {
        val x = CreateMemberRequest(
            displayName = "s",
            username = "s",
            password = "xxxxxxx",
            projectIds = emptyList(),
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `缺省构造 ResetCredentialsRequest 取默认值`() {
        val x = ResetCredentialsRequest(password = "s")
        assertNull(x.username)
        assertEquals("s", x.password)
    }

    @Test
    fun `全量构造 ResetCredentialsRequest 逐字段赋值`() {
        val x = ResetCredentialsRequest(
            username = "s",
            password = "s",
        )
        assertEquals("s", x.username)
        assertEquals("s", x.password)
    }

    @Test
    fun `ResetCredentialsRequest 全量合法值通过校验`() {
        val x = ResetCredentialsRequest(
            username = "s",
            password = "xxxxxxxx",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `ResetCredentialsRequest 的 password 被 NotBlank 拒`() {
        val x = ResetCredentialsRequest(
            username = "s",
            password = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `ResetCredentialsRequest 的 password 被 Size 拒`() {
        val x = ResetCredentialsRequest(
            username = "s",
            password = "xxxxxxx",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `全量构造 SetMemberStatusRequest 逐字段赋值`() {
        val x = SetMemberStatusRequest(
            status = "s",
        )
        assertEquals("s", x.status)
    }

    @Test
    fun `SetMemberStatusRequest 全量合法值通过校验`() {
        val x = SetMemberStatusRequest(
            status = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `SetMemberStatusRequest 的 status 被 NotBlank 拒`() {
        val x = SetMemberStatusRequest(
            status = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "status" })
    }

    @Test
    fun `全量构造 SetMemberAdminRequest 逐字段赋值`() {
        val x = SetMemberAdminRequest(
            admin = true,
        )
        assertEquals(true, x.admin)
    }

    @Test
    fun `全量构造 SetLastProjectRequest 逐字段赋值`() {
        val x = SetLastProjectRequest(
            key = "s",
        )
        assertEquals("s", x.key)
    }

    @Test
    fun `全量构造 SetGithubUsernameRequest 逐字段赋值`() {
        val x = SetGithubUsernameRequest(
            githubUsername = "s",
        )
        assertEquals("s", x.githubUsername)
    }

    @Test
    fun `缺省构造 ProjectAccountCreateRequest 取默认值`() {
        val x = ProjectAccountCreateRequest(displayName = "s", username = "s", password = "s")
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertFalse(x.grantEditor)
    }

    @Test
    fun `全量构造 ProjectAccountCreateRequest 逐字段赋值`() {
        val x = ProjectAccountCreateRequest(
            displayName = "s",
            username = "s",
            password = "s",
            grantEditor = true,
        )
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertEquals(true, x.grantEditor)
    }

    @Test
    fun `ProjectAccountCreateRequest 全量合法值通过校验`() {
        val x = ProjectAccountCreateRequest(
            displayName = "s",
            username = "s",
            password = "xxxxxxxx",
            grantEditor = true,
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `ProjectAccountCreateRequest 的 displayName 被 NotBlank 拒`() {
        val x = ProjectAccountCreateRequest(
            displayName = " ",
            username = "s",
            password = "s",
            grantEditor = true,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "displayName" })
    }

    @Test
    fun `ProjectAccountCreateRequest 的 username 被 NotBlank 拒`() {
        val x = ProjectAccountCreateRequest(
            displayName = "s",
            username = " ",
            password = "s",
            grantEditor = true,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "username" })
    }

    @Test
    fun `ProjectAccountCreateRequest 的 password 被 NotBlank 拒`() {
        val x = ProjectAccountCreateRequest(
            displayName = "s",
            username = "s",
            password = " ",
            grantEditor = true,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `ProjectAccountCreateRequest 的 password 被 Size 拒`() {
        val x = ProjectAccountCreateRequest(
            displayName = "s",
            username = "s",
            password = "xxxxxxx",
            grantEditor = true,
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `全量构造 ProjectCredentialResetRequest 逐字段赋值`() {
        val x = ProjectCredentialResetRequest(
            password = "s",
        )
        assertEquals("s", x.password)
    }

    @Test
    fun `ProjectCredentialResetRequest 全量合法值通过校验`() {
        val x = ProjectCredentialResetRequest(
            password = "xxxxxxxx",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `ProjectCredentialResetRequest 的 password 被 NotBlank 拒`() {
        val x = ProjectCredentialResetRequest(
            password = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `ProjectCredentialResetRequest 的 password 被 Size 拒`() {
        val x = ProjectCredentialResetRequest(
            password = "xxxxxxx",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `全量构造 ChangeMyPasswordRequest 逐字段赋值`() {
        val x = ChangeMyPasswordRequest(
            oldPassword = "s",
            newPassword = "s",
        )
        assertEquals("s", x.oldPassword)
        assertEquals("s", x.newPassword)
    }

    @Test
    fun `ChangeMyPasswordRequest 全量合法值通过校验`() {
        val x = ChangeMyPasswordRequest(
            oldPassword = "s",
            newPassword = "xxxxxxxx",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `ChangeMyPasswordRequest 的 oldPassword 被 NotBlank 拒`() {
        val x = ChangeMyPasswordRequest(
            oldPassword = " ",
            newPassword = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "oldPassword" })
    }

    @Test
    fun `ChangeMyPasswordRequest 的 newPassword 被 NotBlank 拒`() {
        val x = ChangeMyPasswordRequest(
            oldPassword = "s",
            newPassword = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "newPassword" })
    }

    @Test
    fun `ChangeMyPasswordRequest 的 newPassword 被 Size 拒`() {
        val x = ChangeMyPasswordRequest(
            oldPassword = "s",
            newPassword = "xxxxxxx",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "newPassword" })
    }

    @Test
    fun `缺省构造 MemberResponse 取默认值`() {
        val x = MemberService.MemberResponse(memberId = sampleId, displayName = "s", username = "s", virtual = true, admin = true, projectIds = listOf(sampleId))
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals(true, x.virtual)
        assertNull(x.githubUsername)
        assertNull(x.color)
        assertNull(x.lastProjectKey)
        assertEquals("active", x.status)
        assertEquals(true, x.admin)
        assertEquals(listOf(sampleId), x.projectIds)
    }

    @Test
    fun `全量构造 MemberResponse 逐字段赋值`() {
        val x = MemberService.MemberResponse(
            memberId = sampleId,
            displayName = "s",
            username = "s",
            virtual = true,
            githubUsername = "s",
            color = "s",
            lastProjectKey = "s",
            status = "s",
            admin = true,
            projectIds = listOf(sampleId),
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals(true, x.virtual)
        assertEquals("s", x.githubUsername)
        assertEquals("s", x.color)
        assertEquals("s", x.lastProjectKey)
        assertEquals("s", x.status)
        assertEquals(true, x.admin)
        assertEquals(listOf(sampleId), x.projectIds)
    }

    @Test
    fun `缺省构造 WhoamiResponse 取默认值`() {
        val x = MemberService.WhoamiResponse(memberId = sampleId, displayName = "s", username = "s", virtual = true, admin = true, projectRoles = emptyList())
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals(true, x.virtual)
        assertNull(x.githubUsername)
        assertNull(x.color)
        assertNull(x.lastProjectKey)
        assertEquals(true, x.admin)
        assertEquals(emptyList(), x.projectRoles)
    }

    @Test
    fun `全量构造 WhoamiResponse 逐字段赋值`() {
        val x = MemberService.WhoamiResponse(
            memberId = sampleId,
            displayName = "s",
            username = "s",
            virtual = true,
            githubUsername = "s",
            color = "s",
            lastProjectKey = "s",
            admin = true,
            projectRoles = emptyList(),
        )
        assertEquals(sampleId, x.memberId)
        assertEquals("s", x.displayName)
        assertEquals("s", x.username)
        assertEquals(true, x.virtual)
        assertEquals("s", x.githubUsername)
        assertEquals("s", x.color)
        assertEquals("s", x.lastProjectKey)
        assertEquals(true, x.admin)
        assertEquals(0, x.projectRoles.size)
    }

    @Test
    fun `全量构造 ProjectRoleDto 逐字段赋值`() {
        val x = MemberService.ProjectRoleDto(
            projectId = sampleId,
            role = "s",
        )
        assertEquals(sampleId, x.projectId)
        assertEquals("s", x.role)
    }
}
