package yangzhou.api.business.nomination

import yangzhou.api.error.ConflictException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** spec 0422 §5.1 真值表锁:状态机单点,每行一例(YPJ-658)。 */
class NominationStateMachineTest {
    private val now: Instant = Instant.parse("2026-12-28T09:00:00Z")
    private val future: Instant = now.plusSeconds(3600)
    private val past: Instant = now.minusSeconds(3600)

    @Test
    fun `pending accept declines cancels and expires to matching status`() {
        assertEquals(NominationStatus.ACCEPTED, NominationStateMachine.transition(NominationStatus.PENDING, NominationAction.ACCEPT, now, future))
        assertEquals(NominationStatus.DECLINED, NominationStateMachine.transition(NominationStatus.PENDING, NominationAction.DECLINE, now, future))
        assertEquals(NominationStatus.CANCELLED, NominationStateMachine.transition(NominationStatus.PENDING, NominationAction.CANCEL, now, future))
        assertEquals(NominationStatus.EXPIRED, NominationStateMachine.transition(NominationStatus.PENDING, NominationAction.EXPIRE, now, future))
    }

    @Test
    fun `non pending any action throws NOMINATION_NOT_PENDING`() {
        NominationStatus.entries
            .filter { it != NominationStatus.PENDING }
            .forEach { status ->
                NominationAction.entries.forEach { action ->
                    val e =
                        assertFailsWith<ConflictException> {
                            NominationStateMachine.transition(status, action, now, future)
                        }
                    assertEquals(NominationStateMachine.ERR_NOT_PENDING, e.message)
                }
            }
    }

    @Test
    fun `pending past expiry any action throws NOMINATION_EXPIRED`() {
        NominationAction.entries.forEach { action ->
            val e =
                assertFailsWith<ConflictException> {
                    NominationStateMachine.transition(NominationStatus.PENDING, action, now, past)
                }
            assertEquals(NominationStateMachine.ERR_EXPIRED, e.message)
        }
    }

    @Test
    fun `pending without expiry never lazily expires`() {
        assertEquals(NominationStatus.ACCEPTED, NominationStateMachine.transition(NominationStatus.PENDING, NominationAction.ACCEPT, now, null))
    }
}
