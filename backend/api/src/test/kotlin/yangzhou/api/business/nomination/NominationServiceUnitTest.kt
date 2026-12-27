package yangzhou.api.business.nomination

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.participant.ParticipantService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ConflictException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.general.event.PostCommitEffects
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.Nomination
import yangzhou.persistence.Project
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.NominationRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-658(spec 0422):NominationService 分支单测(mockk 样板,同 ItemServiceUnitTest 惯例);链路语义归 NominationApiTest。 */
class NominationServiceUnitTest {
    private val nominations = mockk<NominationRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val memberRoles = mockk<MemberRoleRepository>(relaxed = true)
    private val cleanup = mockk<NominationCleanup>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberRepository>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val attributeService = mockk<AttributeService>(relaxed = true)
    private val participants = mockk<ParticipantService>(relaxed = true)
    private val effects = mockk<PostCommitEffects>(relaxed = true)

    private val now: Instant = Instant.parse("2026-12-28T09:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private val itemId = UUID(0, 1)
    private val projectObjectId = UUID(0, 2)
    private val workspaceId = UUID(0, 10)
    private val meId = UUID(0, 20)
    private val nomineeId = UUID(0, 21)
    private val roleId = UUID(0, 30)

    private val statusId = UUID(0, 40)

    private val project = Project(id = 1, objectId = projectObjectId, workspaceObjectId = workspaceId, key = "NOM", name = "NOM", lastItemNumber = 1)
    private val item = Item(id = 1, objectId = itemId, projectObjectId = projectObjectId, number = 1, title = "票", statusObjectId = statusId)
    private val me = Member(id = 1, objectId = meId, workspaceObjectId = workspaceId, username = "me", passwordHash = null, displayName = "老大")
    private val nominee = Member(id = 2, objectId = nomineeId, workspaceObjectId = workspaceId, username = "bob", passwordHash = null, displayName = "老二")
    private val role = AttributeDefinition(id = 1, objectId = roleId, workspaceObjectId = workspaceId, name = "qa", kind = "role")

    private fun aNomination(
        target: String = "participant",
        status: String = "pending",
        nomineeId: UUID = this.nomineeId,
        expiresAt: Instant? = now.plusSeconds(3600),
        nominatorId: UUID = meId,
    ): Nomination = Nomination(
        itemObjectId = itemId,
        nomineeMemberObjectId = nomineeId,
        nominatorMemberObjectId = nominatorId,
        roleObjectId = roleId,
        target = target,
        status = status,
        expiresAt = expiresAt,
    )

    private fun service(): NominationService {
        val real = NominationService(
            nominations, items, projects, definitions, members, memberRoles, projectMembers,
            memberService, projectGuard, attributeService, participants, effects, cleanup, clock,
            mockk(relaxed = true), // PlatformTransactionManager:TransactionTemplate 走 no-op 提交
        )
        return real
    }

    @BeforeEach
    fun reset() {
        clearMocks(nominations, items, projects, definitions, members, memberRoles, cleanup, projectMembers, memberService, projectGuard, attributeService, participants, effects)
        every { nominations.save(any()) } answers {
            val arg: Nomination = firstArg()
            arg
        }
        every { items.save(any()) } answers {
            val arg: Item = firstArg()
            arg
        }
        every { nominations.transitionIfPending(any(), any(), any(), any()) } returns 1
        every { items.findByObjectId(itemId) } returns item
        every { projects.findByObjectId(projectObjectId) } returns project
        every { projects.findByKey("NOM") } returns project
        every { memberService.current() } returns me
        every { members.findByObjectId(nomineeId) } returns nominee
        every { members.findByObjectId(meId) } returns me
        every { projectGuard.requireMember(projectObjectId) } returns Unit
        every { projectMembers.existsByProjectObjectIdAndMemberObjectId(projectObjectId, any()) } returns true
        every { definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", "qa") } returns role
        every { definitions.findAllByObjectIdIn(any()) } returns listOf(role)
        every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns emptyList()
    }

    @Nested
    inner class create {
        @Test
        fun `happy path saves pending with default 48h expiry, logs and notifies`() {
            val dto = service().create(itemId, nomineeId, "qa", "participant", replace = false, message = "帮我看看", expiresInHours = null)
            assertEquals("pending", dto.status)
            assertEquals("qa", dto.roleKey)
            verify {
                nominations.save(withArg { assertEquals(now.plusSeconds(48 * 3600), it.expiresAt) })
                effects.activity(itemId, "nominated", null, "老二(qa)", meId)
                effects.nominationCreated(item, meId, nomineeId, "qa", any())
            }
        }

        @Test
        fun `duplicate pending same item nominee role is idempotent without saving`() {
            val existing = aNomination()
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns listOf(existing)
            val dto = service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
            assertEquals(dto.nominationId, existing.objectId)
            verify(exactly = 0) { nominations.save(any<Nomination>()) }
        }

        @Test
        fun `nominate owner without editor is forbidden`() {
            every { projectGuard.isEditor(project) } returns false
            val e =
                assertFailsWith<ForbiddenException> {
                    service().create(itemId, nomineeId, "qa", "owner", replace = false, message = null, expiresInHours = null)
                }
            assertTrue(e.message!!.startsWith("NOMINATE_OWNER_FORBIDDEN"))
        }

        @Test
        fun `nominate owner on owned ticket without replace conflicts OWNER_EXISTS`() {
            every { projectGuard.isEditor(project) } returns true
            every { items.findByObjectId(itemId) } returns item.copy(assigneeObjectId = UUID(0, 99))
            val e =
                assertFailsWith<ConflictException> {
                    service().create(itemId, nomineeId, "qa", "owner", replace = false, message = null, expiresInHours = null)
                }
            assertTrue(e.message!!.startsWith("OWNER_EXISTS"))
        }

        @Test
        fun `nominee outside project pool is bad request NOMINEE_NOT_MEMBER`() {
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(projectObjectId, any()) } returns false
            val e =
                assertFailsWith<BadRequestException> {
                    service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
                }
            assertTrue(e.message!!.startsWith("NOMINEE_NOT_MEMBER"))
        }

        @Test
        fun `unknown role is bad request ROLE_NOT_FOUND and bad target rejected`() {
            every { definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", "qa") } returns null
            assertFailsWith<BadRequestException> {
                service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
            }
            assertFailsWith<BadRequestException> {
                service().create(itemId, nomineeId, "qa", "bogus", replace = false, message = null, expiresInHours = null)
            }
        }

        @Test
        fun `missing item is not found`() {
            every { items.findByObjectId(itemId) } returns null
            assertFailsWith<NotFoundException> {
                service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
            }
        }
    }

    @Nested
    inner class accept {
        @Test
        fun `accepting a nomination already lazily expired reports NOMINATION_EXPIRED`() {
            // 读路径已把行落 expired(用户随后从旧卡片点接受)→ 报过期而不是「已结束」,让前端给重提提示
            every { memberService.current() } returns nominee
            val n = aNomination(status = "expired", expiresAt = now.minusSeconds(60))
            every { nominations.findByObjectId(n.objectId) } returns n
            every { nominations.transitionIfPending(n.objectId, "accepted", null, now) } returns 0
            val e = assertFailsWith<ConflictException> { service().accept(n.objectId, null) }
            assertEquals("NOMINATION_EXPIRED", e.message)
        }

        @Test
        fun `owner target writes assignee, demotes old owner to developer participant and notifies`() {
            every { memberService.current() } returns nominee
            val oldOwnerId = UUID(0, 99)
            every { items.findByObjectId(itemId) } returns item.copy(assigneeObjectId = oldOwnerId)
            every { members.findByObjectId(oldOwnerId) } returns me
            val n = aNomination(target = "owner")
            every { nominations.findByObjectId(n.objectId) } returns n
            every { nominations.transitionIfPending(n.objectId, "accepted", null, now) } returns 1
            every { nominations.findPendingByItem(itemId) } returns listOf(aNomination(nomineeId = UUID(0, 42)))
            service().accept(n.objectId, null)
            verify {
                items.save(match { it.assigneeObjectId == nomineeId })
                participants.materializeMember(itemId, projectObjectId, oldOwnerId, "developer", nomineeId)
                effects.reassigned(match { it.assigneeObjectId == oldOwnerId }, nomineeId, oldOwnerId, "老大", "老二")
                effects.nominationAccepted(match { it.objectId == itemId }, nomineeId, meId, "qa", n.objectId)
            }
        }

        @Test
        fun `participant target materializes participant and does not touch assignee`() {
            every { memberService.current() } returns nominee
            val n = aNomination(target = "participant")
            every { nominations.findByObjectId(n.objectId) } returns n
            service().accept(n.objectId, null)
            verify {
                participants.materializeMember(itemId, projectObjectId, nomineeId, "qa", nomineeId)
            }
            verify(exactly = 0) { items.save(any<Item>()) }
        }

        @Test
        fun `lost race against concurrent accept returns current dto idempotently`() {
            every { memberService.current() } returns nominee
            val accepted = aNomination(status = "accepted")
            every { nominations.findByObjectId(accepted.objectId) } returns accepted
            every { nominations.transitionIfPending(accepted.objectId, "accepted", null, now) } returns 0
            val dto = service().accept(accepted.objectId, null)
            assertEquals("accepted", dto.status)
            verify(exactly = 0) { items.save(any<Item>()) }
        }

        @Test
        fun `non pending nomination is 409 NOMINATION_NOT_PENDING`() {
            every { memberService.current() } returns nominee
            val declined = aNomination(status = "declined")
            every { nominations.findByObjectId(declined.objectId) } returns declined
            every { nominations.transitionIfPending(declined.objectId, "accepted", null, now) } returns 0
            val e = assertFailsWith<ConflictException> { service().accept(declined.objectId, null) }
            assertEquals("NOMINATION_NOT_PENDING", e.message)
        }

        @Test
        fun `expired pending writes expired in new tx and throws NOMINATION_EXPIRED`() {
            every { memberService.current() } returns nominee
            val expired = aNomination(expiresAt = now.minusSeconds(60))
            every { nominations.findByObjectId(expired.objectId) } returns expired
            every { nominations.transitionIfPending(expired.objectId, "expired", null, now) } returns 1
            val e = assertFailsWith<ConflictException> { service().accept(expired.objectId, null) }
            assertEquals("NOMINATION_EXPIRED", e.message)
            verify {
                effects.activity(itemId, "nomination_expired", null, "老二", nomineeId)
                effects.nominationExpired(item, nomineeId, meId, "qa", expired.objectId)
            }
        }

        @Test
        fun `non nominee is forbidden`() {
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            assertFailsWith<ForbiddenException> { service().accept(n.objectId, null) }
        }

        @Test
        fun `accept supersedes sibling pendings and notifies their nominators`() {
            every { memberService.current() } returns nominee
            val n = aNomination()
            val sibling = aNomination(nomineeId = UUID(0, 42), nominatorId = UUID(0, 50))
            every { nominations.findByObjectId(n.objectId) } returnsMany listOf(n, n)
            every { nominations.findPendingByItem(itemId) } returns listOf(sibling)
            service().accept(n.objectId, null)
            verify {
                nominations.cancelAllPendingByItem(itemId, "superseded", now)
                effects.nominationCancelled(item, nomineeId, UUID(0, 50), "qa", sibling.objectId, "superseded")
            }
        }
    }

    @Nested
    inner class declineAndCancel {
        @Test
        fun `declining an already lazily expired nomination reports NOMINATION_EXPIRED`() {
            every { memberService.current() } returns nominee
            val n = aNomination(status = "expired", expiresAt = now.minusSeconds(60))
            every { nominations.findByObjectId(n.objectId) } returns n
            every { nominations.transitionIfPending(n.objectId, "declined", null, now) } returns 0
            val e = assertFailsWith<ConflictException> { service().decline(n.objectId, null) }
            assertEquals("NOMINATION_EXPIRED", e.message)
        }

        @Test
        fun `decline by nominee notifies nominator, by others forbidden`() {
            every { memberService.current() } returns nominee
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            service().decline(n.objectId, "忙")
            verify { effects.nominationDeclined(item, nomineeId, meId, "qa", n.objectId) }
            every { memberService.current() } returns Member(id = 9, objectId = UUID(0, 77), workspaceObjectId = workspaceId, username = "x", passwordHash = null, displayName = "他人")
            assertFailsWith<ForbiddenException> { service().decline(n.objectId, null) }
        }

        @Test
        fun `cancel by nominator notifies nominee, by plain member forbidden, lost race idempotent`() {
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            service().cancel(n.objectId, null)
            verify { effects.nominationCancelled(item, meId, nomineeId, "qa", n.objectId, null) }
            val strangerId = UUID(0, 88)
            every { memberService.current() } returns Member(id = 9, objectId = strangerId, workspaceObjectId = workspaceId, username = "x", passwordHash = null, displayName = "路人")
            every { projectGuard.isEditor(project) } returns false
            assertFailsWith<ForbiddenException> { service().cancel(n.objectId, null) }
            every { memberService.current() } returns me
            every { nominations.transitionIfPending(n.objectId, "cancelled", null, now) } returns 0
            val cancelled = aNomination(status = "cancelled")
            every { nominations.findByObjectId(n.objectId) } returns cancelled
            assertEquals("cancelled", service().cancel(n.objectId, null).status)
        }
    }

    @Nested
    inner class claimAndList {
        @Test
        fun `cancelPendingForItem cancels all pendings with reason and notifies nominators`() {
            val sibling = aNomination(nomineeId = UUID(0, 42), nominatorId = UUID(0, 50))
            every { nominations.findPendingByItem(itemId) } returns listOf(sibling)
            val siblingNomineeId = sibling.nomineeMemberObjectId
            every { members.findByObjectId(siblingNomineeId) } returns Member(id = 5, objectId = siblingNomineeId, workspaceObjectId = workspaceId, username = "sib", passwordHash = null, displayName = "小工")
            service().cancelPendingForItem(item, "claimed", meId)
            verify {
                nominations.cancelAllPendingByItem(itemId, "claimed", now)
                effects.activity(itemId, "nomination_cancelled", null, "小工", meId, "claimed")
                effects.nominationCancelled(item, meId, UUID(0, 50), "qa", sibling.objectId, "claimed")
            }
        }

        @Test
        fun `cancelPendingForItem with no pendings is a no-op`() {
            every { nominations.findPendingByItem(itemId) } returns emptyList()
            service().cancelPendingForItem(item, "claimed", meId)
            verify(exactly = 0) { nominations.cancelAllPendingByItem(any(), any(), any()) }
        }

        @Test
        fun `list mine nominee and nominator with status filter`() {
            val rows = listOf(aNomination())
            every { nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(meId, "pending") } returns rows
            every { nominations.findByNominatorMemberObjectIdOrderByCreatedAtDescIdDesc(meId) } returns rows
            assertEquals(1, service().list(mine = null, status = "pending").size)
            assertEquals(1, service().list(mine = "nominator", status = null).size)
        }

        @Test
        fun `listByItem and listByProject guard membership`() {
            val rows = listOf(aNomination())
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns rows
            every { nominations.findByProjectObjectIdAndStatus(projectObjectId, "pending") } returns rows
            assertEquals(1, service().listByItem(itemId, "pending").size)
            assertEquals(1, service().listByProject("NOM", "pending").size)
            every { items.findByObjectId(itemId) } returns null
            assertFailsWith<NotFoundException> { service().listByItem(itemId, null) }
            every { projects.findByKey("NOM") } returns null
            assertFailsWith<NotFoundException> { service().listByProject("NOM", "pending") }
        }
    }

    @Nested
    inner class branches {
        @Test
        fun `list covers all mine and status combinations`() {
            val rows = listOf(aNomination())
            every { nominations.findByNomineeMemberObjectIdOrderByCreatedAtDescIdDesc(meId) } returns rows
            every { nominations.findByNominatorMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(meId, "pending") } returns rows
            assertEquals(1, service().list(mine = null, status = null).size)
            assertEquals(1, service().list(mine = "nominator", status = "pending").size)
        }

        @Test
        fun `listByItem without status uses unfiltered query`() {
            every { nominations.findByItemObjectIdOrderByCreatedAtDescIdDesc(itemId) } returns listOf(aNomination())
            assertEquals(1, service().listByItem(itemId, null).size)
        }

        @Test
        fun `create with owner target no current owner and replace true saves with custom expiry`() {
            every { projectGuard.isEditor(project) } returns true
            val dto = service().create(itemId, nomineeId, "qa", "owner", replace = true, message = null, expiresInHours = 2)
            assertEquals("owner", dto.target)
            assertEquals(now.plusSeconds(2 * 3600), dto.expiresAt)
        }

        @Test
        fun `cancel by lead who is not nominator is allowed`() {
            val strangerId = UUID(0, 88)
            val n = aNomination(nominatorId = UUID(0, 50))
            every { nominations.findByObjectId(n.objectId) } returns n
            every { memberService.current() } returns Member(id = 9, objectId = strangerId, workspaceObjectId = workspaceId, username = "lead2", passwordHash = null, displayName = "另位lead")
            every { projectGuard.isEditor(project) } returns true
            service().cancel(n.objectId, null)
            verify { effects.nominationCancelled(item, strangerId, nomineeId, "qa", n.objectId, null) }
        }

        @Test
        fun `decline lost race against accept is 409 NOT_PENDING`() {
            every { memberService.current() } returns nominee
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            every { nominations.transitionIfPending(n.objectId, "declined", null, now) } returns 0
            every { nominations.findByObjectId(n.objectId) } returns aNomination(status = "accepted")
            val e = assertFailsWith<ConflictException> { service().decline(n.objectId, null) }
            assertEquals("NOMINATION_NOT_PENDING", e.message)
        }

        @Test
        fun `accept lost race with pending current is 409 EXPIRED`() {
            every { memberService.current() } returns nominee
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            every { nominations.transitionIfPending(n.objectId, "accepted", null, now) } returns 0
            every { nominations.findByObjectId(n.objectId) } returns aNomination()
            val e = assertFailsWith<ConflictException> { service().accept(n.objectId, null) }
            assertEquals("NOMINATION_EXPIRED", e.message)
        }

        @Test
        fun `accept owner where nominee already owner skips demote`() {
            every { memberService.current() } returns nominee
            every { items.findByObjectId(itemId) } returns item.copy(assigneeObjectId = nomineeId)
            val n = aNomination(target = "owner")
            every { nominations.findByObjectId(n.objectId) } returnsMany listOf(n, n)
            service().accept(n.objectId, null)
            verify { items.save(match { it.assigneeObjectId == nomineeId }) }
            verify(exactly = 0) { participants.materializeMember(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `accept without expiry never lazily expires`() {
            every { memberService.current() } returns nominee
            val n = aNomination(expiresAt = null)
            every { nominations.findByObjectId(n.objectId) } returnsMany listOf(n, n)
            service().accept(n.objectId, null)
            verify { participants.materializeMember(itemId, projectObjectId, nomineeId, "qa", nomineeId) }
        }

        @Test
        fun `create defensive paths - missing project and missing nominee member`() {
            every { projects.findByObjectId(projectObjectId) } returns null
            assertFailsWith<NotFoundException> {
                service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
            }
            every { projects.findByObjectId(projectObjectId) } returns project
            every { members.findByObjectId(nomineeId) } returns null
            val e =
                assertFailsWith<BadRequestException> {
                    service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
                }
            assertTrue(e.message!!.startsWith("NOMINEE_NOT_MEMBER"))
        }

        @Test
        fun `duplicate pending with same nominee but different role is not idempotent hit`() {
            val otherRole = aNomination()
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns listOf(otherRole.copy(roleObjectId = UUID(0, 31)))
            val dto = service().create(itemId, nomineeId, "qa", "participant", replace = false, message = null, expiresInHours = null)
            verify(exactly = 1) { nominations.save(any()) }
            assertEquals("pending", dto.status)
        }

        @Test
        fun `accept owner demote with missing old owner member logs null old name`() {
            every { memberService.current() } returns nominee
            val oldOwnerId = UUID(0, 99)
            every { items.findByObjectId(itemId) } returns item.copy(assigneeObjectId = oldOwnerId)
            every { members.findByObjectId(oldOwnerId) } returns null
            val n = aNomination(target = "owner")
            every { nominations.findByObjectId(n.objectId) } returnsMany listOf(n, n)
            every { nominations.findPendingByItem(itemId) } returns emptyList()
            service().accept(n.objectId, null)
            verify { effects.reassigned(any(), nomineeId, oldOwnerId, null, "老二") }
        }

        @Test
        fun `supersede and claim paths fall back to role key question mark when role definition missing`() {
            every { memberService.current() } returns nominee
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returnsMany listOf(n, n)
            val sibling = aNomination(nomineeId = UUID(0, 42), nominatorId = UUID(0, 50))
            every { nominations.findPendingByItem(itemId) } returns listOf(sibling)
            every { definitions.findAllByObjectIdIn(any()) } returns emptyList()
            service().accept(n.objectId, null)
            verify { effects.nominationCancelled(item, nomineeId, UUID(0, 50), "?", sibling.objectId, "superseded") }
        }

        @Test
        fun `expire race where another worker already expired is silent then 409`() {
            every { memberService.current() } returns nominee
            val expired = aNomination(expiresAt = now.minusSeconds(60))
            every { nominations.findByObjectId(expired.objectId) } returns expired
            every { nominations.transitionIfPending(expired.objectId, "expired", null, now) } returns 0
            assertFailsWith<ConflictException> { service().accept(expired.objectId, null) }
            verify(exactly = 0) { effects.nominationExpired(any(), any(), any(), any(), any()) }
        }

        @Test
        fun `loadForAction with deleted item is not found`() {
            val n = aNomination()
            every { nominations.findByObjectId(n.objectId) } returns n
            every { items.findByObjectId(itemId) } returns null
            assertFailsWith<NotFoundException> { service().accept(n.objectId, null) }
        }

        @Test
        fun `cancel on accepted nomination is 409 NOT_PENDING`() {
            val accepted = aNomination(status = "accepted")
            every { nominations.findByObjectId(accepted.objectId) } returns accepted
            every { nominations.transitionIfPending(accepted.objectId, "cancelled", null, now) } returns 0
            val e = assertFailsWith<ConflictException> { service().cancel(accepted.objectId, null) }
            assertEquals("NOMINATION_NOT_PENDING", e.message)
        }
    }

    @Nested
    inner class expiryAndCleanup {
        @Test
        fun `list lazily expires overdue pending, writes expired and drops it from pending filter`() {
            val overdue = aNomination(expiresAt = now.minusSeconds(60))
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns listOf(overdue)
            every { members.findByObjectId(any()) } returns nominee
            assertTrue(service().listByItem(itemId, "pending").isEmpty())
            verify {
                nominations.transitionIfPending(overdue.objectId, "expired", null, now)
                effects.nominationExpired(item, meId, meId, "qa", overdue.objectId)
            }
        }

        @Test
        fun `list without status returns lazily expired row as expired`() {
            val overdue = aNomination(expiresAt = now.minusSeconds(60))
            every { nominations.findByItemObjectIdOrderByCreatedAtDescIdDesc(itemId) } returns listOf(overdue)
            every { members.findByObjectId(any()) } returns nominee
            assertEquals("expired", service().listByItem(itemId, null).single().status)
        }

        @Test
        fun `list keeps a nomination whose expiry is still in the future`() {
            val fresh = aNomination(expiresAt = now.plusSeconds(60))
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns listOf(fresh)
            assertEquals(listOf("pending"), service().listByItem(itemId, "pending").map { it.status })
            verify(exactly = 0) { nominations.transitionIfPending(any(), any(), any(), any()) }
        }

        @Test
        fun `list of mine and project also lazily expire`() {
            val overdue = aNomination(expiresAt = now.minusSeconds(60))
            every { nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(meId, "pending") } returns listOf(overdue)
            every { nominations.findByProjectObjectIdAndStatus(projectObjectId, "pending") } returns listOf(overdue)
            every { members.findByObjectId(any()) } returns nominee
            assertTrue(service().list(mine = null, status = "pending").isEmpty())
            assertTrue(service().listByProject("NOM", "pending").isEmpty())
            verify(exactly = 2) { nominations.transitionIfPending(overdue.objectId, "expired", null, now) }
        }

        @Test
        fun `cancelPendingForItems delegates to the cancellation single point`() {
            service().cancelPendingForItems(listOf(itemId), "item_closed", meId)
            verify { cleanup.cancelForItems(listOf(itemId), "item_closed", meId) }
        }

        @Test
        fun `remindUnowned notifies project leads once past 24 work hours`() {
            val old = item.copy(createdAt = now.minus(30, ChronoUnit.HOURS))
            every { items.findUnownedForReminder(any()) } returns listOf(old)
            every { memberRoles.findByProjectIdAndRole(project.id!!, "lead") } returns listOf(MemberRole(memberId = me.id!!, role = "lead", projectId = project.id))
            every { members.findAllById(any()) } returns listOf(me)
            service().remindUnowned()
            verify {
                effects.activity(old.objectId!!, "nomination_reminder", null, null, null)
                effects.nominationReminder(old, meId)
            }
        }

        @Test
        fun `remindUnowned writes no reminder and no trace when the project has no lead`() {
            val old = item.copy(createdAt = now.minus(30, ChronoUnit.HOURS))
            every { items.findUnownedForReminder(any()) } returns listOf(old)
            every { memberRoles.findByProjectIdAndRole(project.id!!, "lead") } returns emptyList()
            service().remindUnowned()
            verify(exactly = 0) {
                effects.activity(any(), "nomination_reminder", any(), any(), any())
                effects.nominationReminder(any(), any())
            }
        }

        @Test
        fun `remindUnowned skips tickets younger than the work hour threshold`() {
            val fresh = item.copy(createdAt = now.minus(10, ChronoUnit.HOURS))
            every { items.findUnownedForReminder(any()) } returns listOf(fresh)
            service().remindUnowned()
            verify(exactly = 0) { effects.nominationReminder(any(), any()) }
        }

        @Test
        fun `remindUnowned counts work hours on the project calendar, not wall clock`() {
            // 9-18 工作窗 + 跳周末:周五 18:00 → 周一 09:00 看墙钟 63h,工作时段 0h → 不提醒
            every { projects.findByObjectId(projectObjectId) } returns
                project.copy(workMode = "work", workdayStart = "09:00", workdayEnd = "18:00")
            val weekday = item.copy(createdAt = Instant.parse("2026-12-25T18:00:00Z"))
            every { items.findUnownedForReminder(any()) } returns listOf(weekday)
            service().remindUnowned()
            verify(exactly = 0) { effects.nominationReminder(any(), any()) }
        }
    }
}
