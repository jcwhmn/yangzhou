package yangzhou.api.guard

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
import yangzhou.api.cache.LookupCache
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectMember
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-299 单测(spec 0177 §5):ProjectGuard 四门判定矩阵。 */
class ProjectGuardUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberRepository>(relaxed = true)
    private val membersRepo = mockk<MemberRepository>(relaxed = true)
    private val memberRoles = mockk<MemberRoleRepository>(relaxed = true)
    private val adminGuard = mockk<AdminGuard>(relaxed = true)
    private val lookupCache = mockk<LookupCache>(relaxed = true)
    private val guard = ProjectGuard(projects, projectMembers, memberRoles, adminGuard, lookupCache)

    private val projectObjectId = UUID(0, 7)
    private val projectId = 100L
    private val memberId = 1L
    private val meObjectId = UUID(0, 1)
    private val otherObjectId = UUID(0, 2)

    private val project =
        Project(id = projectId, objectId = projectObjectId, workspaceObjectId = UUID(0, 9), key = "PAG", name = "PAG")

    @BeforeEach
    fun setUp() {
        SecurityContextHolder.clearContext()
        RequestContextHolder.resetRequestAttributes()
        // YPJ-574:guard 读经 LookupCache——委托到仓库 mock,既有 stub 继续生效;existsAnyRole 语义镜像
        every { lookupCache.projectByKey(any()) } answers { projects.findByKey(firstArg()) }
        // YPJ-588(spec 0352):guard 改走缓存的两条新入口
        every { lookupCache.projectByObjectId(any()) } answers { projects.findByObjectId(firstArg()) }
        every { lookupCache.memberByObjectId(any()) } answers { membersRepo.findByObjectId(firstArg()) }
        every { lookupCache.memberRolesByMember(any()) } answers { memberRoles.findByMemberId(firstArg()) }
        every { memberRoles.existsAnyRole(any(), any(), any()) } answers {
            memberRoles.findByMemberId(firstArg()).any { it.projectId == secondArg<Long>() && it.role in thirdArg<List<String>>() }
        }
        every { projects.findByKey("PAG") } returns project
        every { projects.findByObjectId(projectObjectId) } returns project
        every { adminGuard.isAdmin() } returns false
    }

    @AfterEach
    fun tearDown() {
        RequestContextHolder.resetRequestAttributes()
        SecurityContextHolder.clearContext()
    }

    /** YPJ-588(spec 0352):把成员放进请求属性(JwtAuthFilter 的生产形态),无属性时走缓存。 */
    private fun attributeMember(objectId: UUID = meObjectId): Member = Member(
        id = memberId,
        objectId = objectId,
        workspaceObjectId = UUID(0, 9),
        username = null,
        passwordHash = null,
        displayName = "m$objectId",
    )

    private fun givenRequestAttribute(member: Member) {
        MockHttpServletRequest().apply { setAttribute("yangzhou.member", member) }.let {
            RequestContextHolder.setRequestAttributes(ServletRequestAttributes(it))
        }
    }

    private fun loginAs(objectId: UUID = meObjectId) {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(objectId.toString(), null, emptyList())
        every { membersRepo.findByObjectId(objectId) } returns
            Member(
                id = memberId,
                objectId = objectId,
                workspaceObjectId = UUID(0, 9),
                username = null,
                passwordHash = null,
                displayName = "m$objectId",
            )
    }

    private fun roleRow(role: String, pid: Long? = projectId) = MemberRole(id = 21, memberId = memberId, role = role, projectId = pid)

    private fun givenPoolMember() {
        every {
            projectMembers.existsByProjectObjectIdAndMemberObjectId(projectObjectId, meObjectId)
        } returns true
    }

    private fun givenRoleRows(vararg roles: String) {
        every { memberRoles.findByMemberId(memberId) } returns roles.map { roleRow(it) }
    }

    // ---------- requireEditor ----------

    @Test
    fun `lead 行通过(key 与 objectId 双入口)`() {
        loginAs()
        givenRoleRows(Role.LEAD.value)
        guard.requireEditor("PAG")
        guard.requireEditor(projectObjectId)
    }

    @Test
    fun `member 即无角色行 管理门均 403`() {
        loginAs()
        givenRoleRows(Role.MEMBER.value) // member 不落库,防御性反证:任何非 lead 行都不该过管理门
        assertFailsWith<ForbiddenException> { guard.requireEditor("PAG") }
        givenRoleRows()
        assertFailsWith<ForbiddenException> { guard.requireEditor(projectObjectId) }
    }

    @Test
    fun `admin 兜底通过(无池行无角色行)`() {
        loginAs()
        every { adminGuard.isAdmin() } returns true
        guard.requireEditor("PAG")
        guard.requireEditor(projectObjectId)
    }

    @Test
    fun `按 key 访问的项目不存在——404`() {
        loginAs()
        every { projects.findByKey("NOPE") } returns null
        assertFailsWith<NotFoundException> { guard.requireMember("NOPE") }
        assertFailsWith<NotFoundException> { guard.requireEditor("NOPE") }
    }

    @Test
    fun `isEditor——admin 直接 true,无匹配角色 false`() {
        every { adminGuard.isAdmin() } returns true
        assertTrue(guard.isEditor(project))

        every { adminGuard.isAdmin() } returns false
        loginAs()
        givenRoleRows(Role.LEAD.value)
        every { memberRoles.findByMemberId(memberId) } returns
            listOf(MemberRole(id = 22, memberId = memberId, role = Role.LEAD.value, projectId = 99L))
        assertFalse(guard.isEditor(project))
    }

    @Test
    fun `按 objectId 访问的项目不存在——404`() {
        loginAs()
        every { projects.findByObjectId(projectObjectId) } returns null
        assertFailsWith<NotFoundException> { guard.requireMember(projectObjectId) }
        assertFailsWith<NotFoundException> { guard.requireEditor(projectObjectId) }
    }

    @Test
    fun `项目行无内部 id——角色判定假(保底不放过)`() {
        loginAs()
        every { projects.findByKey("PAG") } returns project.copy(id = null)
        every { projects.findByObjectId(projectObjectId) } returns project.copy(id = null)
        givenRoleRows(Role.LEAD.value)
        assertFailsWith<ForbiddenException> { guard.requireEditor("PAG") }
        assertFalse(guard.isEditor(project.copy(id = null)))
    }

    @Test
    fun `主体非 UUID 或成员已删——403`() {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken("not-a-uuid", null, emptyList())
        assertFailsWith<ForbiddenException> { guard.requireEditor("PAG") }

        loginAs()
        every { membersRepo.findByObjectId(meObjectId) } returns null
        assertFailsWith<ForbiddenException> { guard.requireEditor("PAG") }
        assertFailsWith<ForbiddenException> { guard.requireEditorAnywhere() }
    }

    @Test
    fun `poolEditor 无 lead 行 403,目标池行项目查不到时交集为空`() {
        loginAs()
        every { memberRoles.findByMemberId(memberId) } returns listOf(roleRow(Role.LEAD.value, pid = null))
        assertFailsWith<ForbiddenException> { guard.requirePoolEditor(UUID(0, 8)) }

        givenRoleRows(Role.LEAD.value)
        every { projectMembers.findByMemberObjectId(UUID(0, 8)) } returns
            listOf(ProjectMember(id = 1L, objectId = UUID(0, 21), projectObjectId = UUID(0, 7), memberObjectId = UUID(0, 8)))
        every { projects.findByObjectId(UUID(0, 7)) } returns null
        assertFailsWith<ForbiddenException> { guard.requirePoolEditor(UUID(0, 8)) }
    }

    @Test
    fun `项目不存在先于权限判 NotFound`() {
        every { projects.findByKey("NOPE") } returns null
        every { projects.findByObjectId(any()) } returns null
        assertFailsWith<NotFoundException> { guard.requireEditor("NOPE") }
        assertFailsWith<NotFoundException> { guard.requireEditor(UUID(9, 9)) }
    }

    @Test
    fun `无身份上下文 403`() {
        assertFailsWith<ForbiddenException> { guard.requireEditor("PAG") }
    }

    // ---------- requireMember ----------

    @Test
    fun `池行通过`() {
        loginAs()
        givenPoolMember()
        guard.requireMember(projectObjectId)
        guard.requireMember("PAG")
    }

    @Test
    fun `lead 行通过(requireMember)`() {
        loginAs()
        givenRoleRows(Role.LEAD.value)
        guard.requireMember(projectObjectId)
    }

    @Test
    fun `requireMember 全无行 403 admin 兜底通过`() {
        loginAs()
        givenRoleRows()
        assertFailsWith<ForbiddenException> { guard.requireMember(projectObjectId) }
        every { adminGuard.isAdmin() } returns true
        guard.requireMember(projectObjectId)
    }

    // ---------- requireEditorAnywhere ----------

    @Test
    fun `任一 lead 行通过 无行 403`() {
        loginAs()
        givenRoleRows(Role.LEAD.value)
        guard.requireEditorAnywhere()
        givenRoleRows(Role.MEMBER.value)
        assertFailsWith<ForbiddenException> { guard.requireEditorAnywhere() }
    }

    @Test
    fun `editorAnywhere admin 兜底通过`() {
        every { adminGuard.isAdmin() } returns true
        guard.requireEditorAnywhere()
    }

    // ---------- requirePoolEditor ----------

    @Test
    fun `目标池行与我 lead 行项目交集非空 通过`() {
        loginAs()
        val sharedProjectId = 200L
        val sharedProjectObjectId = UUID(0, 11)
        every { memberRoles.findByMemberId(memberId) } returns listOf(roleRow(Role.LEAD.value, sharedProjectId))
        every { projectMembers.findByMemberObjectId(otherObjectId) } returns
            listOf(ProjectMember(id = 31, projectObjectId = sharedProjectObjectId, memberObjectId = otherObjectId))
        every { projects.findByObjectId(sharedProjectObjectId) } returns
            Project(id = sharedProjectId, objectId = sharedProjectObjectId, workspaceObjectId = UUID(0, 9), key = "SHR", name = "SHR")
        guard.requirePoolEditor(otherObjectId)
    }

    @Test
    fun `无交集 403 我无 lead 行 403`() {
        loginAs()
        val foreignObjectId = UUID(0, 12)
        every { memberRoles.findByMemberId(memberId) } returns listOf(roleRow(Role.LEAD.value, projectId))
        every { projectMembers.findByMemberObjectId(otherObjectId) } returns
            listOf(ProjectMember(id = 32, projectObjectId = UUID(0, 13), memberObjectId = otherObjectId))
        every { projects.findByObjectId(UUID(0, 13)) } returns
            Project(id = 300L, objectId = UUID(0, 13), workspaceObjectId = UUID(0, 9), key = "FRN", name = "FRN")
        assertFailsWith<ForbiddenException> { guard.requirePoolEditor(otherObjectId) }

        every { memberRoles.findByMemberId(memberId) } returns emptyList()
        assertFailsWith<ForbiddenException> { guard.requirePoolEditor(foreignObjectId) }
    }

    @Test
    fun `poolEditor admin 兜底通过`() {
        every { adminGuard.isAdmin() } returns true
        guard.requirePoolEditor(otherObjectId)
    }

    // ---------- YPJ-588(spec 0352):请求属性复用 + 缓存收口 ----------

    @Test
    fun `有请求属性——成员零查库(不进仓库也不进缓存)`() {
        givenRequestAttribute(attributeMember())
        givenRoleRows(Role.LEAD.value)
        guard.requireEditor(projectObjectId)
        verify(exactly = 0) { membersRepo.findByObjectId(any()) }
        verify(exactly = 0) { lookupCache.memberByObjectId(any()) }
    }

    @Test
    fun `无请求属性——回退成员缓存(仓库只经缓存跌像调用)`() {
        loginAs()
        givenPoolMember()
        guard.requireMember(projectObjectId)
        verify(exactly = 1) { lookupCache.memberByObjectId(meObjectId) }
        verify(exactly = 1) { membersRepo.findByObjectId(meObjectId) }
    }

    @Test
    fun `项目三处入口均经缓存门面(不再直查仓库)`() {
        loginAs()
        givenPoolMember()
        givenRoleRows(Role.LEAD.value)
        guard.requireMember(projectObjectId)
        guard.requireEditor(projectObjectId)
        guard.requireEditor("PAG")
        verify(exactly = 2) { lookupCache.projectByObjectId(projectObjectId) }
        verify(exactly = 1) { lookupCache.projectByKey("PAG") }
    }

    @Test
    fun `无请求属性且成员不存在——仍 ForbiddenException(语义不变)`() {
        loginAs()
        every { membersRepo.findByObjectId(meObjectId) } returns null
        assertFailsWith<ForbiddenException> { guard.requireMember(projectObjectId) }
    }
}
