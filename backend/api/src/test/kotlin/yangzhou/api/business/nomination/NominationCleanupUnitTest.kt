package yangzhou.api.business.nomination

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.general.event.PostCommitEffects
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.Nomination
import yangzhou.persistence.repository.AttributeDefinitionRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.NominationRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * spec 0428 §3(YPJ-660):提名作废单点(终态/软删/停用/移出项目)的分支单测。
 * 链路(HTTP 入口触发)归 NominationApiTest.expiryAndCleanup。
 */
class NominationCleanupUnitTest {
    private val nominations = mockk<NominationRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val definitions = mockk<AttributeDefinitionRepository>(relaxed = true)
    private val effects = mockk<PostCommitEffects>(relaxed = true)

    private val now: Instant = Instant.parse("2026-12-28T09:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private val itemId = UUID(0, 1)
    private val projectObjectId = UUID(0, 2)
    private val workspaceId = UUID(0, 10)
    private val nominatorId = UUID(0, 20)
    private val nomineeId = UUID(0, 21)
    private val roleId = UUID(0, 30)

    private val item = Item(id = 1, objectId = itemId, projectObjectId = projectObjectId, number = 1, title = "票", statusObjectId = UUID(0, 40))
    private val nominator = Member(id = 1, objectId = nominatorId, workspaceObjectId = workspaceId, username = "me", passwordHash = null, displayName = "老大")
    private val nominee = Member(id = 2, objectId = nomineeId, workspaceObjectId = workspaceId, username = "bob", passwordHash = null, displayName = "老二")
    private val role = AttributeDefinition(id = 1, objectId = roleId, workspaceObjectId = workspaceId, name = "qa", kind = "role")

    private fun cleanup() = NominationCleanup(nominations, items, members, definitions, effects, clock)

    private fun aNomination() = Nomination(
        itemObjectId = itemId,
        nomineeMemberObjectId = nomineeId,
        nominatorMemberObjectId = nominatorId,
        roleObjectId = roleId,
        target = "participant",
        expiresAt = now.plusSeconds(3600),
    )

    @BeforeEach
    fun reset() {
        clearMocks(nominations, items, members, definitions, effects)
        every { items.findByObjectId(itemId) } returns item
        every { members.findByObjectId(nominatorId) } returns nominator
        every { members.findByObjectId(nomineeId) } returns nominee
        every { definitions.findAllByObjectIdIn(any()) } returns listOf(role)
    }

    @Test
    fun `cancelForItems bulk-cancels, leaves one activity trace and notifies each nominator`() {
        val row = aNomination()
        every { nominations.findPendingByItemObjectIdIn(any()) } returns listOf(row)
        cleanup().cancelForItems(listOf(itemId), "item_closed", nominatorId)
        verify {
            nominations.cancelAllPendingByItemObjectIdIn(listOf(itemId), "item_closed", now)
            effects.activity(itemId, "nomination_cancelled", null, "老二", nominatorId, "item_closed")
            effects.nominationCancelled(item, nominatorId, nominatorId, "qa", row.objectId, "item_closed")
        }
    }

    @Test
    fun `cancelForItems is a no-op for empty input or no pending rows`() {
        cleanup().cancelForItems(emptyList(), "item_deleted", nominatorId)
        every { nominations.findPendingByItemObjectIdIn(any()) } returns emptyList()
        cleanup().cancelForItems(listOf(itemId), "item_deleted", nominatorId)
        verify(exactly = 0) { nominations.cancelAllPendingByItemObjectIdIn(any(), any(), any()) }
    }

    @Test
    fun `disabled member as nominee cancels with nominee_disabled and notifies the nominator`() {
        val row = aNomination()
        every { nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(nomineeId, "pending") } returns listOf(row)
        every { nominations.cancelIfPending(row.objectId, "nominee_disabled", now) } returns 1
        cleanup().cancelForMember(nomineeId, nominatorId)
        verify {
            effects.activity(itemId, "nomination_cancelled", null, "老二", nominatorId, "nominee_disabled")
            effects.nominationCancelled(item, nominatorId, nominatorId, "qa", row.objectId, "nominee_disabled")
        }
    }

    @Test
    fun `disabled member as nominator cancels with nominator_removed and notifies the nominee`() {
        val row = aNomination()
        every { nominations.findByNominatorMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(nominatorId, "pending") } returns listOf(row)
        every { nominations.cancelIfPending(row.objectId, "nominator_removed", now) } returns 1
        cleanup().cancelForMember(nominatorId, nominatorId)
        verify {
            effects.activity(itemId, "nomination_cancelled", null, "老二", nominatorId, "nominator_removed")
            effects.nominationCancelled(item, nominatorId, nomineeId, "qa", row.objectId, "nominator_removed")
        }
    }

    @Test
    fun `leaving the project cancels only that project's nominations with nominator_removed`() {
        val row = aNomination()
        every { nominations.findPendingByNominatorInProject(nominatorId, projectObjectId) } returns listOf(row)
        every { nominations.cancelIfPending(row.objectId, "nominator_removed", now) } returns 1
        cleanup().cancelForNominatorInProject(nominatorId, projectObjectId, nominatorId)
        verify { effects.nominationCancelled(item, nominatorId, nomineeId, "qa", row.objectId, "nominator_removed") }
    }

    @Test
    fun `conditional update that hits nothing writes no trace and no notification`() {
        val row = aNomination()
        every { nominations.findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(nomineeId, "pending") } returns listOf(row)
        every { nominations.cancelIfPending(row.objectId, "nominee_disabled", now) } returns 0
        cleanup().cancelForMember(nomineeId, nominatorId)
        verify(exactly = 0) {
            effects.activity(any(), "nomination_cancelled", any(), any(), any(), any())
            effects.nominationCancelled(any(), any(), any(), any(), any(), any())
        }
        assertEquals("pending", row.status)
    }
}
