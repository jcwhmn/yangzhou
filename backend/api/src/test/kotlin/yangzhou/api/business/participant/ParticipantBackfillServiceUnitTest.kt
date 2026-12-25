package yangzhou.api.business.participant

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.persistence.repository.ItemParticipantRepository
import kotlin.test.Test
import kotlin.test.assertEquals

/** spec 0424(YPJ-657):回填服务把三条幂等 SQL 串起来。 */
class ParticipantBackfillServiceUnitTest {
    private val participants = mockk<ItemParticipantRepository>(relaxed = true)
    private val service = ParticipantBackfillService(participants)

    @BeforeEach
    fun setup() {
        clearMocks(participants)
    }

    @Nested
    inner class run {
        @Test
        fun `sums inserted rows and calls all three sources`() {
            every { participants.backfillFromAssignee() } returns 2
            every { participants.backfillFromActivity() } returns 3
            every { participants.backfillFromTimeEntries() } returns 1
            assertEquals(6, service.run())
            verify(exactly = 1) { participants.backfillFromAssignee() }
            verify(exactly = 1) { participants.backfillFromActivity() }
            verify(exactly = 1) { participants.backfillFromTimeEntries() }
        }

        @Test
        fun `zero change still runs all sources`() {
            every { participants.backfillFromAssignee() } returns 0
            every { participants.backfillFromActivity() } returns 0
            every { participants.backfillFromTimeEntries() } returns 0
            assertEquals(0, service.run())
            verify(exactly = 1) { participants.backfillFromActivity() }
        }
    }
}
