package yangzhou.api.business.mention

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import yangzhou.persistence.Member
import yangzhou.persistence.repository.MemberRepository
import java.util.UUID
import kotlin.test.assertEquals

/** spec 0400(YPJ-619):提及解析 —— 入参宽容、未知静默丢弃。 */
class MentionServiceUnitTest {
    private val members = mockk<MemberRepository>(relaxed = true)
    private val service = MentionService(members)

    private fun member(
        id: UUID,
        name: String,
    ) = Member(objectId = id, workspaceObjectId = UUID(0, 1), username = null, passwordHash = null, displayName = name)

    @BeforeEach
    fun setup() {
        clearMocks(members)
        every { members.findAllByObjectIdIn(any()) } returns emptyList()
    }

    @Test
    fun `should map known ids to display names`() {
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        every { members.findAllByObjectIdIn(any()) } returns listOf(member(a, "甲"), member(b, "乙"))

        val out = service.resolve(listOf(a.toString(), b.toString()))

        assertEquals(mapOf(a.toString() to "甲", b.toString() to "乙"), out)
    }

    @Test
    fun `should drop malformed and unknown ids`() {
        val known = UUID.randomUUID()
        every { members.findAllByObjectIdIn(any()) } returns listOf(member(known, "甲"))

        val out = service.resolve(listOf(known.toString(), "not-a-uuid", "", UUID.randomUUID().toString()))

        assertEquals(1, out.size)
        assertEquals("甲", out[known.toString()])
    }

    @Test
    fun `should return empty without touching repository for blank input`() {
        assertEquals(0, service.resolve(emptyList()).size)
        assertEquals(0, service.resolve(listOf("", "x")).size)
    }

    @Test
    fun `should cap ids at MAX_IDS`() {
        val ids = (1..(MentionService.MAX_IDS + 20)).map { UUID.randomUUID().toString() }
        service.resolve(ids)
        verify { members.findAllByObjectIdIn(match { it.size <= MentionService.MAX_IDS }) }
    }
}
