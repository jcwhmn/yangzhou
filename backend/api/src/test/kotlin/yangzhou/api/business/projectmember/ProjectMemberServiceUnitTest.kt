package yangzhou.api.business.projectmember

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectMember
import yangzhou.persistence.Role
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-87 单测补齐:ProjectMemberService(0047 严格化成员池)。 */
class ProjectMemberServiceUnitTest {
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberRepository>(relaxed = true)
    private val projectGuard = mockk<yangzhou.api.guard.ProjectGuard>(relaxed = true)
    private val memberRoles = mockk<yangzhou.persistence.repository.MemberRoleRepository>(relaxed = true)
    private val adminGuard = mockk<AdminGuard>(relaxed = true)
    private val memberService = mockk<yangzhou.api.business.member.MemberService>(relaxed = true)
    private val service = ProjectMemberService(projectGuard, projects, members, projectMembers, memberRoles, adminGuard, mockk<yangzhou.api.cache.LookupCache>(relaxed = true), memberService, mockk<yangzhou.api.business.nomination.NominationCleanup>(relaxed = true))

    private val project = Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")
    private val member =
        Member(
            id = 5L,
            objectId = UUID(0, 5),
            workspaceObjectId = UUID(0, 9),
            username = null,
            passwordHash = null,
            displayName = "alice",
        )

    /** YPJ-154(spec 0342 §4.3):留痕的 actor = 当前登录成员(与 target 区分)。 */
    private val actor =
        Member(
            id = 9L,
            objectId = UUID(0, 9),
            workspaceObjectId = UUID(0, 9),
            username = "boss",
            passwordHash = "x",
            displayName = "boss",
        )

    @BeforeEach
    fun setup() {
        clearMocks(projects, members, projectMembers)
        every { projects.findByKey("CHE") } returns project
        every { members.findByObjectId(member.objectId) } returns member
        every { memberService.current() } returns actor
    }

    @Nested
    inner class Add {
        @Test
        fun missingProjectRejected() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.add("NOPE", member.objectId) }
        }

        @Test
        fun missingMemberRejected() {
            every { members.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.add("CHE", UUID.randomUUID()) }
        }

        @Test
        fun duplicateRejected() {
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns true
            assertFailsWith<ConflictException> { service.add("CHE", member.objectId) }
        }

        @Test
        fun savedAndReturned() {
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns false
            every { projectMembers.save(any()) } answers { firstArg() }
            val dto = service.add("CHE", member.objectId)
            assertEquals("alice", dto.displayName)
            assertEquals(true, dto.virtual) // passwordHash 为空 = 虚拟
            verify { projectMembers.save(any()) }
        }
    }

    @Nested
    inner class ListPool {
        @Test
        fun orderedByJoin() {
            val other = member.copy(id = 6L, objectId = UUID(0, 6), displayName = "bob")
            every { projectMembers.findByProjectObjectIdOrderByIdAsc(UUID(0, 1)) } returns
                listOf(
                    ProjectMember(id = 10L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5)),
                    ProjectMember(id = 11L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 6)),
                )
            every { members.findAllByObjectIdIn(any()) } returns listOf(member, other)
            assertEquals(listOf("alice", "bob"), service.list("CHE").map { it.displayName })
        }

        @Test
        fun batchQueriesOnce() {
            val other = member.copy(id = 6L, objectId = UUID(0, 6), displayName = "bob")
            every { projectMembers.findByProjectObjectIdOrderByIdAsc(UUID(0, 1)) } returns
                listOf(
                    ProjectMember(id = 10L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5)),
                    ProjectMember(id = 11L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 6)),
                )
            every { members.findAllByObjectIdIn(any()) } returns listOf(member, other)
            every { memberRoles.findByMemberIdInAndProjectId(any(), 1L) } returns
                listOf(MemberRole(id = 21, memberId = 6L, role = Role.LEAD.value, projectId = 1L))
            assertEquals(listOf("member", "lead"), service.list("CHE").map { it.role })
            verify(exactly = 1) { members.findAllByObjectIdIn(any()) }
            verify(exactly = 1) { memberRoles.findByMemberIdInAndProjectId(any(), 1L) }
            verify(exactly = 0) { members.findByObjectId(any()) }
            verify(exactly = 0) { memberRoles.findByMemberIdAndProjectId(any(), any()) }
        }
    }

    @Nested
    inner class Remove {
        @Test
        fun notInPoolRejected() {
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns null
            assertFailsWith<NotFoundException> { service.remove("CHE", member.objectId) }
        }

        @Test
        fun rowDeleted() {
            val row = ProjectMember(id = 10L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5))
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns row
            service.remove("CHE", member.objectId)
            verify { projectMembers.delete(row) }
        }
    }

    /** YPJ-316(spec 0193):禁用成员授/收 409;add 不校验 status;disabled 透出。 */
    @Nested
    inner class Disabled {
        private val poolRow = ProjectMember(id = 10L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5))

        @Test
        fun disabledGrantRejected() {
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns poolRow
            every { members.findByObjectId(UUID(0, 5)) } returns member.copy(passwordHash = "hash", status = MemberStatus.DISABLED)
            assertFailsWith<ConflictException> { service.setRole("CHE", member.objectId, "lead") }
        }

        @Test
        fun disabledRevokeRejected() {
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns poolRow
            every { members.findByObjectId(UUID(0, 5)) } returns member.copy(passwordHash = "hash", status = MemberStatus.DISABLED)
            assertFailsWith<ConflictException> { service.setRole("CHE", member.objectId, "member") }
        }

        @Test
        fun addDisabledMemberSucceeds() {
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(UUID(0, 1), UUID(0, 5)) } returns false
            every { members.findByObjectId(UUID(0, 5)) } returns member.copy(status = MemberStatus.DISABLED)
            every { projectMembers.save(any()) } answers { firstArg() }
            assertEquals(true, service.add("CHE", member.objectId).disabled)
        }

        @Test
        fun dtoDisabledMapping() {
            every { projectMembers.findByProjectObjectIdOrderByIdAsc(UUID(0, 1)) } returns listOf(poolRow)
            every { members.findAllByObjectIdIn(any()) } returns listOf(member.copy(status = MemberStatus.DISABLED))
            assertEquals(true, service.list("CHE").single().disabled)
            every { members.findAllByObjectIdIn(any()) } returns listOf(member)
            assertEquals(false, service.list("CHE").single().disabled)
        }

        @Test
        fun dtoAdminMapping() {
            every { projectMembers.findByProjectObjectIdOrderByIdAsc(UUID(0, 1)) } returns listOf(poolRow)
            every { members.findAllByObjectIdIn(any()) } returns listOf(member)
            // YPJ-317:admin 透出真值,role 不虚报 lead
            every { adminGuard.workspaceAdminMemberIds() } returns setOf(5L)
            assertEquals(true, service.list("CHE").single().admin)
            assertEquals("member", service.list("CHE").single().role)
            every { adminGuard.workspaceAdminMemberIds() } returns emptySet()
            assertEquals(false, service.list("CHE").single().admin)
        }
    }

    @Nested
    inner class RestrictedPool {
        @Test
        fun poolMemberObjectIdsOnly() {
            every { projectMembers.findByProjectObjectId(UUID(0, 1)) } returns
                listOf(
                    ProjectMember(id = 10L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 5)),
                    ProjectMember(id = 11L, projectObjectId = UUID(0, 1), memberObjectId = UUID(0, 6)),
                )
            assertEquals(setOf(UUID(0, 5), UUID(0, 6)), service.restrictedPool(UUID(0, 1)))
        }

        @Test
        fun outsidePoolNotAssignable() {
            every { projectMembers.findByProjectObjectId(UUID(0, 1)) } returns emptyList()
            assertFailsWith<ConflictException> { service.assertAssignable(UUID(0, 1), UUID(0, 5)) }
        }

        @Test
        fun inPoolAssignable() {
            every { projectMembers.findByProjectObjectId(UUID(0, 1)) } returns listOf(ProjectMember(projectObjectId = UUID(0, 1), memberObjectId = member.objectId!!))
            service.assertAssignable(UUID(0, 1), member.objectId!!)
        }
    }

    @Nested
    inner class SetRole {
        private val real = member.copy(passwordHash = "h")
        private val poolRow = ProjectMember(projectObjectId = UUID(0, 1), memberObjectId = member.objectId!!)

        private fun stubPoolRow(m: Member = real) {
            every { members.findByObjectId(m.objectId!!) } returns m
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(UUID(0, 1), m.objectId!!) } returns poolRow
        }

        @Test
        fun `非法角色 400`() {
            assertFailsWith<BadRequestException> { service.setRole("CHE", member.objectId!!, "owner") }
        }

        @Test
        fun `项目或成员不在池 404`() {
            every { projects.findByKey("NOPE") } returns null
            assertFailsWith<NotFoundException> { service.setRole("NOPE", member.objectId!!, "lead") }
            every { members.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.setRole("CHE", UUID.randomUUID(), "lead") }
            every { members.findByObjectId(member.objectId!!) } returns real
            every { projectMembers.findByProjectObjectIdAndMemberObjectId(any(), any()) } returns null
            assertFailsWith<NotFoundException> { service.setRole("CHE", member.objectId!!, "lead") }
        }

        @Test
        fun `虚拟成员授 lead 400,停用成员变更 409`() {
            stubPoolRow(member) // passwordHash null
            assertFailsWith<BadRequestException> { service.setRole("CHE", member.objectId!!, "lead") }

            stubPoolRow(real.copy(status = MemberStatus.DISABLED))
            assertFailsWith<ConflictException> { service.setRole("CHE", member.objectId!!, "lead") }
        }

        @Test
        fun `授 lead——删旧 lead 行后落新行`() {
            stubPoolRow()
            val old = MemberRole(memberId = 5L, role = "lead", projectId = 1L)
            every { memberRoles.findByMemberIdAndProjectId(5L, 1L) } returns listOf(old)
            every { memberRoles.save(any()) } answers { firstArg() }
            val dto = service.setRole("CHE", member.objectId!!, "lead")
            assertEquals("lead", dto.role)
            verify { memberRoles.delete(old) }
            verify { memberRoles.save(match { it.memberId == 5L && it.role == "lead" && it.projectId == 1L }) }
        }

        @Test
        fun `收 lead 改 member——只删不增`() {
            stubPoolRow()
            val old = MemberRole(memberId = 5L, role = "lead", projectId = 1L)
            every { memberRoles.findByMemberIdAndProjectId(5L, 1L) } returns listOf(old)
            val dto = service.setRole("CHE", member.objectId!!, "member")
            assertEquals("member", dto.role)
            verify { memberRoles.delete(old) }
            verify(exactly = 0) { memberRoles.save(any()) }
        }
    }

    /** YPJ-154(spec 0342 §4.3):留痕行只含单行 key=value,能回答「谁把谁从什么改成什么」。 */
    @Nested
    inner class AuditLine {
        @Test
        fun `add——无旧角色,新角色为池基础 member`() {
            val line = auditLine("add", "CHE", actor, member, oldRole = null, newRole = "member")
            assertEquals(
                "action=project-member.add project=CHE actor=boss#00000000-0000-0000-0000-000000000009 " +
                    "target=alice#00000000-0000-0000-0000-000000000005 old_role=- new_role=member",
                line,
            )
        }

        @Test
        fun `remove——带出旧角色,新角色缺位记短横`() {
            val line = auditLine("remove", "CHE", actor, member, oldRole = "lead", newRole = null)
            assertTrue("old_role=lead new_role=-" in line)
        }

        @Test
        fun `set_role——首尾都记`() {
            val line = auditLine("set_role", "CHE", actor, member, oldRole = "member", newRole = "lead")
            assertTrue("old_role=member new_role=lead" in line)
        }
    }
}
