package yangzhou.api.guard

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import yangzhou.api.error.ForbiddenException
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-336:AdminGuard 单测(spec 0177 §5 三级守卫之 workspace admin 判定单缝)。此前零单测。 */
class AdminGuardUnitTest {
    private val members = mockk<MemberRepository>(relaxed = true)
    private val memberRoles = mockk<MemberRoleRepository>(relaxed = true)
    private val guard = AdminGuard(members, memberRoles)

    private val meObjectId = UUID(0, 5)
    private val me =
        Member(
            id = 5L,
            objectId = meObjectId,
            workspaceObjectId = UUID(0, 9),
            username = "me",
            passwordHash = "h",
            displayName = "me",
        )

    @BeforeEach
    fun setup() {
        clearMocks(members, memberRoles)
        SecurityContextHolder.clearContext()
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    private fun loginAs(principal: Any?) {
        if (principal == null) return
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(principal, null, emptyList())
    }

    @Test
    fun `workspace 级 admin 行——判为 admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.findByMemberId(5L) } returns
            listOf(MemberRole(memberId = 5L, role = Role.ADMIN.value, projectId = null))

        assertTrue(guard.isAdmin())
        guard.requireAdmin() // 不抛
    }

    @Test
    fun `仅项目级 admin——不算 workspace admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.findByMemberId(5L) } returns
            listOf(MemberRole(memberId = 5L, role = Role.ADMIN.value, projectId = 1L))

        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }
    }

    @Test
    fun `普通角色行——不算 admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.findByMemberId(5L) } returns
            listOf(MemberRole(memberId = 5L, role = Role.MEMBER.value, projectId = null))

        assertFalse(guard.isAdmin())
    }

    @Test
    fun `成员不存在——不算 admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns null

        assertFalse(guard.isAdmin())
        assertFalse(guard.isAdmin()) // 幂等:不因未找到而抛
    }

    @Test
    fun `无认证主体或主体不是 UUID——403`() {
        SecurityContextHolder.clearContext()
        assertFailsWith<ForbiddenException> { guard.isAdmin() }

        loginAs("not-a-uuid")
        assertFailsWith<ForbiddenException> { guard.isAdmin() }

        // 主体是别的类型(非 String)也拒
        loginAs(42)
        assertFailsWith<ForbiddenException> { guard.isAdmin() }
    }

    @Test
    fun `计数与成员 id 全集只认 workspace 级行`() {
        every { memberRoles.findByRoleAndProjectIdIsNull(Role.ADMIN.value) } returns
            listOf(
                MemberRole(memberId = 5L, role = Role.ADMIN.value, projectId = null),
                MemberRole(memberId = 7L, role = Role.ADMIN.value, projectId = null),
            )

        assertEquals(2, guard.countWorkspaceAdmins())
        assertEquals(setOf(5L, 7L), guard.workspaceAdminMemberIds())
    }
}
