package yangzhou.api.business.nomination

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.attribute.AttributeService
import yangzhou.api.business.candidate.CandidateService
import yangzhou.api.business.item.PersonWipCounter
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.Item
import yangzhou.persistence.Nomination
import yangzhou.persistence.Project
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.NominationRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** spec 0427(YPJ-659):NomineeService 分支单测(mockk 样板,同 NominationServiceUnitTest)。 */
class NomineeServiceUnitTest {
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)
    private val attributeService = mockk<AttributeService>(relaxed = true)
    private val candidateService = mockk<CandidateService>(relaxed = true)
    private val nominations = mockk<NominationRepository>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val wipCounter = mockk<PersonWipCounter>(relaxed = true)

    private val itemId = UUID(0, 1)
    private val projectId = UUID(0, 2)
    private val workspaceId = UUID(0, 3)
    private val roleId = UUID(0, 30)
    private val qaRoleId = UUID(0, 31)
    private val memberA = UUID(0, 10)
    private val memberB = UUID(0, 11)

    private val project = Project(id = 1, objectId = projectId, workspaceObjectId = workspaceId, key = "NOM", name = "NOM")
    private val item = Item(id = 1, objectId = itemId, projectObjectId = projectId, number = 1, title = "票", statusObjectId = UUID(0, 40))
    private val role = AttributeDefinition(id = 1, objectId = roleId, workspaceObjectId = workspaceId, name = "developer", kind = "role")

    private fun candidate(
        rank: Int,
        memberId: UUID,
        name: String,
    ) = CandidateService.CandidateDto(
        rank = rank,
        memberId = memberId,
        displayName = name,
        virtual = false,
        signal = if (rank == 1) "GREEN" else "YELLOW",
        missingCount = rank - 1,
        totalDelta = (rank - 1) * 2,
        verdicts = emptyList(),
    )

    private fun nomination(
        nomineeId: UUID,
        roleObjectId: UUID,
        status: String = "pending",
    ) = Nomination(
        itemObjectId = itemId,
        nomineeMemberObjectId = nomineeId,
        nominatorMemberObjectId = UUID(0, 99),
        roleObjectId = roleObjectId,
        target = "participant",
        status = status,
    )

    private fun service() = NomineeService(items, projects, definitions, attributeService, candidateService, nominations, projectGuard, wipCounter)

    @BeforeEach
    fun reset() {
        clearMocks(items, projects, definitions, attributeService, candidateService, nominations, projectGuard, wipCounter)
        every { items.findByObjectId(itemId) } returns item
        every { projects.findByObjectId(projectId) } returns project
        every { projectGuard.requireMember(projectId) } returns Unit
        every { definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", "developer") } returns role
        every { definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", "") } returns null
        every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns emptyList()
        every { candidateService.candidates(itemId) } returns
            listOf(candidate(1, memberA, "老二"), candidate(2, memberB, "老三"))
        every { wipCounter.countActive(projectId, memberA) } returns 2
        every { wipCounter.countActive(projectId, memberB) } returns 0
    }

    @Nested
    inner class nominees {
        @Test
        fun `preserves candidate rank order and maps wip fields, wip warning boundary 2 vs 3`() {
            every { wipCounter.countActive(projectId, memberA) } returns 3
            every { wipCounter.countActive(projectId, memberB) } returns 2

            val rows = service().nominees(itemId, " developer ")

            assertEquals(listOf(memberA, memberB), rows.map { it.memberId })
            assertEquals(listOf(1, 2), rows.map { it.rank })
            assertEquals("老二", rows[0].displayName)
            assertEquals(3, rows[0].wipCount)
            assertTrue(rows[0].wipWarning)
            assertEquals(2, rows[1].wipCount)
            assertFalse(rows[1].wipWarning)
            assertFalse(rows[0].alreadyNominated)
        }

        @Test
        fun `alreadyNominated matches only same nominee and same role pending nomination`() {
            every { nominations.findByItemObjectIdAndStatus(itemId, "pending") } returns
                listOf(
                    nomination(memberA, roleId),
                    nomination(memberB, qaRoleId),
                    nomination(memberA, qaRoleId),
                )

            val rows = service().nominees(itemId, "developer")

            assertTrue(rows[0].alreadyNominated)
            assertFalse(rows[1].alreadyNominated)
            // 只查 pending:不写库、不产生活动
            verify(exactly = 0) { nominations.save(any<Nomination>()) }
        }

        @Test
        fun `unknown or blank role is bad request ROLE_NOT_FOUND`() {
            every { definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId, "role", "nope") } returns null

            val e = assertFailsWith<BadRequestException> { service().nominees(itemId, "nope") }
            assertTrue(e.message!!.startsWith("ROLE_NOT_FOUND"))
            val blank = assertFailsWith<BadRequestException> { service().nominees(itemId, "   ") }
            assertTrue(blank.message!!.startsWith("ROLE_NOT_FOUND"))
            verify(exactly = 0) { candidateService.candidates(any()) }
        }

        @Test
        fun `non member is forbidden and missing item is not found`() {
            every { projectGuard.requireMember(projectId) } throws ForbiddenException("非项目成员")
            assertFailsWith<ForbiddenException> { service().nominees(itemId, "developer") }

            every { items.findByObjectId(itemId) } returns null
            assertFailsWith<NotFoundException> { service().nominees(itemId, "developer") }
        }
    }
}
