package yangzhou.api.guard

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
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

/** YPJ-336:AdminGuard 单测(spec 0177 §5 三级守卫之 workspace admin 判定单缝)。
 *  YPJ-597(spec 0364):isAdmin 复用请求属性 yangzhou.member + 定向 exists。 */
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
        RequestContextHolder.setRequestAttributes(null)
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
        RequestContextHolder.setRequestAttributes(null)
    }

    private fun loginAs(principal: Any?) {
        if (principal == null) return
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(principal, null, emptyList())
    }

    private fun bindRequestAttribute(member: Member?) {
        val request = MockHttpServletRequest()
        member?.let { request.setAttribute("yangzhou.member", it) }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
    }

    // —— 有请求属性:member 仓库 0 次调用,判定只走定向 exists ——

    @Test
    fun `有请求属性时——admin 行判为 admin 且 member 仓库零调用`() {
        loginAs(meObjectId.toString())
        bindRequestAttribute(me)
        every { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } returns true

        assertTrue(guard.isAdmin())
        guard.requireAdmin() // 不抛
        verify(exactly = 0) { members.findByObjectId(any()) }
        verify(exactly = 2) { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } // isAdmin + requireAdmin 各一次
    }

    @Test
    fun `有请求属性时——非 admin 判 false 且 member 仓库零调用`() {
        loginAs(meObjectId.toString())
        bindRequestAttribute(me)
        every { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } returns false

        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }
        verify(exactly = 0) { members.findByObjectId(any()) }
    }

    // —— 无请求属性:回退直查(回退路径不回归) ——

    @Test
    fun `workspace 级 admin 行——判为 admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } returns true

        assertTrue(guard.isAdmin())
        guard.requireAdmin() // 不抛
    }

    @Test
    fun `仅项目级 admin——不算 workspace admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } returns false

        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }
    }

    @Test
    fun `普通角色行——不算 admin`() {
        loginAs(meObjectId.toString())
        every { members.findByObjectId(meObjectId) } returns me
        every { memberRoles.existsWorkspaceAdmin(5L, Role.ADMIN.value) } returns false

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
    fun `无认证主体或主体不是 UUID——不算 admin`() {
        SecurityContextHolder.clearContext()
        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }

        loginAs("not-a-uuid")
        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }

        // 主体是别的类型(非 String)也拒
        loginAs(42)
        assertFalse(guard.isAdmin())
        assertFailsWith<ForbiddenException> { guard.requireAdmin() }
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
