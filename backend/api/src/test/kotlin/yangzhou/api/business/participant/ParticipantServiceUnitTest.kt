package yangzhou.api.business.participant

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.item.ItemActivityLogger
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.Item
import yangzhou.persistence.ItemParticipant
import yangzhou.persistence.Member
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemParticipantRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.ItemStatusHistoryRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.ProjectMemberRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** spec 0424(YPJ-657):ParticipantService 全分支单测。 */
class ParticipantServiceUnitTest {
    private val participants = mockk<ItemParticipantRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val history = mockk<ItemStatusHistoryRepository>(relaxed = true)
    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val projectMembers = mockk<ProjectMemberRepository>(relaxed = true)
    private val activityLogger = mockk<ItemActivityLogger>(relaxed = true)
    private val attributeService = mockk<AttributeService>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val clock = Clock.fixed(Instant.parse("2026-12-27T09:00:00Z"), ZoneOffset.UTC)
    private val service =
        ParticipantService(
            participants, items, projects, statuses, history, definitions, members, projectMembers,
            activityLogger, attributeService, memberService, projectGuard, clock,
        )

    private val ws = UUID(0, 9)
    private val projectOid = UUID(0, 1)
    private val itemOid = UUID(0, 2)
    private val actorOid = UUID(0, 3)
    private val otherOid = UUID(0, 4)
    private val roleDev = UUID(0, 5)
    private val roleQa = UUID(0, 6)
    private val statusStart = UUID(0, 7)
    private val statusActive = UUID(0, 8)

    private val project = Project(id = 1, objectId = projectOid, workspaceObjectId = ws, key = "CHE", name = "CHE")
    private val item = Item(id = 1, objectId = itemOid, projectObjectId = projectOid, number = 1, title = "t", statusObjectId = statusActive)
    private val actor = Member(id = 1, objectId = actorOid, workspaceObjectId = ws, username = "me", passwordHash = null, displayName = "me")
    private val other = Member(id = 2, objectId = otherOid, workspaceObjectId = ws, username = "o", passwordHash = null, displayName = "老二")
    private val devDef = AttributeDefinition(id = 5, objectId = roleDev, workspaceObjectId = ws, name = "developer", kind = "role")
    private val qaDef = AttributeDefinition(id = 6, objectId = roleQa, workspaceObjectId = ws, name = "qa", kind = "role")
    private val activeStatus = Status(id = 2, objectId = statusActive, projectObjectId = projectOid, name = "In Progress", position = 1, statusType = StatusType.ACTIVE)
    private val qaStatus = Status(id = 3, objectId = UUID(0, 10), projectObjectId = projectOid, name = "QA", position = 3, statusType = StatusType.ACTIVE)

    @BeforeEach
    fun setup() {
        clearMocks(participants, items, projects, statuses, history, definitions, members, projectMembers, activityLogger, attributeService, memberService, projectGuard)
        every { items.findByObjectId(itemOid) } returns item
        every { projects.findByObjectId(projectOid) } returns project
        every { memberService.current() } returns actor
        every { members.findByObjectId(any()) } answers { listOf(actor, other).firstOrNull { it.objectId == firstArg<UUID>() } }
        every { members.findAllByObjectIdIn(any()) } answers { listOf(actor, other).filter { it.objectId in firstArg<Collection<UUID>>() } }
        every { definitions.findAllByObjectIdIn(any()) } answers { listOf(devDef, qaDef).filter { it.objectId in firstArg<Collection<UUID>>() } }
        every { definitions.findByWorkspaceObjectIdAndKind(ws, "role") } returns listOf(devDef, qaDef)
        every { definitions.findByWorkspaceObjectIdAndKindAndName(ws, "role", "developer") } returns devDef
        every { definitions.findByWorkspaceObjectIdAndKindAndName(ws, "role", "qa") } returns qaDef
        every { participants.save(any()) } answers { firstArg() }
    }

    private fun row(
        memberId: UUID = actorOid,
        roleId: UUID = roleDev,
        source: String = "workflow",
        removed: Instant? = null,
    ) = ItemParticipant(
        objectId = UUID.randomUUID(),
        itemObjectId = itemOid,
        memberObjectId = memberId,
        roleObjectId = roleId,
        source = source,
        addedAt = Instant.parse("2026-12-27T08:00:00Z"),
        removedAt = removed,
    )

    @Nested
    inner class list {
        @Test
        fun `missing item 404`() {
            every { items.findByObjectId(itemOid) } returns null
            assertFailsWith<NotFoundException> { service.list(itemOid) }
        }

        @Test
        fun `empty returns empty`() {
            every { participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemOid) } returns emptyList()
            assertTrue(service.list(itemOid).isEmpty())
        }

        @Test
        fun `maps names and falls back to ids when missing`() {
            every { participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemOid) } returns
                listOf(row(actorOid, roleDev), row(otherOid, roleQa, source = "manual"))
            val dtos = service.list(itemOid)
            assertEquals(listOf("me", "老二"), dtos.map { it.memberName })
            assertEquals(listOf("developer", "qa"), dtos.map { it.roleKey })

            every { members.findAllByObjectIdIn(any()) } returns emptyList()
            every { definitions.findAllByObjectIdIn(any()) } returns emptyList()
            val fallback = service.list(itemOid)
            assertEquals(actorOid.toString(), fallback[0].memberName)
            assertEquals(roleDev.toString(), fallback[0].roleKey)
        }
    }

    @Nested
    inner class replace {
        @Test
        fun `missing item or project fails fast`() {
            every { items.findByObjectId(itemOid) } returns null
            assertFailsWith<NotFoundException> { service.replace(itemOid, emptyList()) }
            every { items.findByObjectId(itemOid) } returns item
            every { projects.findByObjectId(projectOid) } returns null
            assertFailsWith<NotFoundException> { service.replace(itemOid, emptyList()) }
        }

        @Test
        fun `unknown role, missing member, outsider and duplicate rejected`() {
            assertFailsWith<BadRequestException> { service.replace(itemOid, listOf(ParticipantService.ParticipantEntry(actorOid, "nope"))) }

            every { members.findByObjectId(otherOid) } returns null
            assertFailsWith<BadRequestException> { service.replace(itemOid, listOf(ParticipantService.ParticipantEntry(otherOid, "developer"))) }
            every { members.findByObjectId(otherOid) } returns other

            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(projectOid, otherOid) } returns false
            assertFailsWith<BadRequestException> { service.replace(itemOid, listOf(ParticipantService.ParticipantEntry(otherOid, "developer"))) }
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(projectOid, any()) } returns true

            assertFailsWith<BadRequestException> {
                service.replace(
                    itemOid,
                    listOf(ParticipantService.ParticipantEntry(actorOid, "developer"), ParticipantService.ParticipantEntry(actorOid, "developer")),
                )
            }
            verify(exactly = 0) { participants.save(any()) }
        }

        @Test
        fun `adds new, retains existing source, soft removes missing and logs activity`() {
            val existing = row(actorOid, roleDev)
            val removed = row(otherOid, roleQa, source = "workflow")
            every { participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemOid) } returnsMany
                listOf(listOf(existing, removed), listOf(existing, row(otherOid, roleDev, source = "manual")))
            every { projectMembers.existsByProjectObjectIdAndMemberObjectId(projectOid, any()) } returns true

            val dtos = service.replace(
                itemOid,
                listOf(
                    ParticipantService.ParticipantEntry(actorOid, "developer"),
                    ParticipantService.ParticipantEntry(otherOid, "developer"),
                ),
            )
            assertEquals(2, dtos.size)

            val saved = mutableListOf<ItemParticipant>()
            verify { participants.save(capture(saved)) }
            assertTrue(saved.any { it.memberObjectId == otherOid && it.roleObjectId == roleQa && it.removedAt == clock.instant() })
            val added = saved.first { it.memberObjectId == otherOid && it.roleObjectId == roleDev }
            assertEquals("manual", added.source)
            assertEquals(actorOid, added.createdByObjectId)
            // 既有 active 行不重存
            assertTrue(saved.none { it.objectId == existing.objectId })
            verify { activityLogger.log(itemOid, "participant_removed", "老二(qa)", null, actorOid) }
            verify { activityLogger.log(itemOid, "participant_added", null, "老二(developer)", actorOid) }
        }

        @Test
        fun `empty request soft removes all active`() {
            val existing = row(actorOid, roleDev)
            every { participants.findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemOid) } returnsMany
                listOf(listOf(existing), emptyList())

            assertTrue(service.replace(itemOid, emptyList()).isEmpty())
            verify { participants.save(match { it.objectId == existing.objectId && it.removedAt == clock.instant() }) }
            verify { activityLogger.log(itemOid, "participant_removed", "me(developer)", null, actorOid) }
        }
    }

    @Nested
    inner class materializeOnStatusChange {
        @Test
        fun `same status or missing project is noop`() {
            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusActive, activeStatus, actorOid)
            verify(exactly = 0) { participants.save(any()) }

            val otherStatus = activeStatus.copy(objectId = UUID(0, 99))
            every { projects.findByObjectId(projectOid) } returns null
            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusStart, otherStatus, actorOid)
            verify(exactly = 0) { participants.save(any()) }
        }

        @Test
        fun `first ACTIVE entry adds assignee developer once`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns listOf(activeStatus, qaStatus)
            every { history.existsByItemObjectIdAndToStatusObjectIdIn(itemOid, any()) } returns false
            every { participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(any(), any(), any()) } returns false

            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusStart, activeStatus, otherOid)

            val slot = slot<ItemParticipant>()
            verify { participants.save(capture(slot)) }
            assertEquals(actorOid, slot.captured.memberObjectId)
            assertEquals(roleDev, slot.captured.roleObjectId)
            assertEquals("workflow", slot.captured.source)
            assertEquals(otherOid, slot.captured.createdByObjectId)
            verify { activityLogger.log(itemOid, "participant_added", null, "me(developer)", otherOid) }
        }

        @Test
        fun `already had ACTIVE or null assignee or existing row skips`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns listOf(activeStatus)
            every { history.existsByItemObjectIdAndToStatusObjectIdIn(itemOid, any()) } returns true
            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusStart, activeStatus, actorOid)

            every { history.existsByItemObjectIdAndToStatusObjectIdIn(itemOid, any()) } returns false
            service.materializeOnStatusChange(itemOid, projectOid, null, statusStart, activeStatus, actorOid)

            every { participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(any(), any(), any()) } returns true
            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusStart, activeStatus, actorOid)
            verify(exactly = 0) { participants.save(any()) }
        }

        @Test
        fun `empty active status list still treats transition as first entry`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns emptyList()
            every { participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(any(), any(), any()) } returns false
            service.materializeOnStatusChange(itemOid, projectOid, actorOid, statusStart, activeStatus, actorOid)
            verify(exactly = 1) { participants.save(any()) }
        }

        @Test
        fun `QA entry adds actor qa and null actor skipped`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns listOf(activeStatus, qaStatus)
            every { history.existsByItemObjectIdAndToStatusObjectIdIn(itemOid, any()) } returns true
            every { participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(any(), any(), any()) } returns false

            service.materializeOnStatusChange(itemOid, projectOid, null, statusActive, qaStatus, otherOid)
            verify {
                participants.save(
                    match { it.memberObjectId == otherOid && it.roleObjectId == roleQa && it.source == "workflow" },
                )
            }
            verify { activityLogger.log(itemOid, "participant_added", null, "老二(qa)", otherOid) }

            clearMocks(participants)
            service.materializeOnStatusChange(itemOid, projectOid, null, statusActive, qaStatus, null)
            verify(exactly = 0) { participants.save(any()) }
        }

        @Test
        fun `missing role retries seed and logs warn when still missing`() {
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns emptyList()
            every { definitions.findByWorkspaceObjectIdAndKindAndName(ws, "role", "qa") } returnsMany listOf(null, qaDef)
            every { participants.existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(any(), any(), any()) } returns false
            service.materializeOnStatusChange(itemOid, projectOid, null, UUID(0, 90), qaStatus, actorOid)
            verify { attributeService.ensureDefaultRoles(ws) }
            verify { participants.save(any()) }

            clearMocks(definitions, attributeService, participants)
            every { definitions.findByWorkspaceObjectIdAndKindAndName(ws, "role", "qa") } returns null
            every { statuses.findByProjectObjectIdOrderByPosition(projectOid) } returns emptyList()
            service.materializeOnStatusChange(itemOid, projectOid, null, UUID(0, 90), qaStatus, actorOid)
            verify(exactly = 0) { participants.save(any()) }
        }
    }
}
