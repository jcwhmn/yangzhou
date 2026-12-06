package yangzhou.api.business.time

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import tools.jackson.databind.ObjectMapper
import yangzhou.api.business.github.RepoCommit
import yangzhou.api.business.github.RepoPr
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.repository.ItemGitRefRepository
import yangzhou.persistence.repository.WorkActivityEventRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-270(spec 0253):事件出口——幂等判存、时间解析、PR kind 映射、best-effort。 */
class WorkActivityEventServiceTest {
    private val events = mockk<WorkActivityEventRepository>(relaxed = true)
    private val gitRefs = mockk<ItemGitRefRepository>(relaxed = true)
    private val mapper = ObjectMapper()
    private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)
    private val service = WorkActivityEventService(events, gitRefs, mapper, clock)

    private val itemId = UUID(0, 270)
    private val saved = mutableListOf<WorkActivityEvent>()

    @BeforeEach
    fun setup() {
        clearMocks(events, gitRefs)
        saved.clear()
        every { events.findByDedupeKey(any()) } returns null
        every { events.save(capture(saved)) } answers { firstArg() }
    }

    @Nested
    inner class recordCommits {
        @Test
        fun `should save commit with parsed time, actor and payload`() {
            service.recordCommits(
                itemId,
                "octo/r",
                "CHE-1-x",
                listOf(aCommit(sha = "abc123", date = "2026-12-07T10:00:00Z", author = "alice")),
                source = "webhook",
            )

            val row = saved.single()
            assertEquals("commit", row.kind)
            assertEquals("webhook", row.source)
            assertEquals(Instant.parse("2026-12-07T10:00:00Z"), row.occurredAt)
            assertEquals("alice", row.actorLogin)
            assertEquals("commit:octo/r:abc123:$itemId", row.dedupeKey)
            assertEquals(clock.instant(), row.createdAt)
            val payload = mapper.readTree(row.payload!!)
            assertEquals("abc123", payload["sha"].asString())
            assertEquals("CHE-1-x", payload["ref"].asString())
        }

        @Test
        fun `should skip commit with unparseable date`() {
            service.recordCommits(itemId, "octo/r", "CHE-1-x", listOf(aCommit(date = "not-a-time")), source = "read")

            assertTrue(saved.isEmpty())
        }

        @Test
        fun `should skip when dedupe key already exists`() {
            every { events.findByDedupeKey("commit:octo/r:dup:$itemId") } returns aEvent(dedupeKey = "commit:octo/r:dup:$itemId")

            service.recordCommits(itemId, "octo/r", "CHE-1-x", listOf(aCommit(sha = "dup")), source = "read")

            assertTrue(saved.isEmpty())
        }

        @Test
        fun `should swallow repository failure`() {
            every { events.findByDedupeKey(any()) } throws RuntimeException("db down")

            service.recordCommits(itemId, "octo/r", "CHE-1-x", listOf(aCommit()), source = "read")

            assertTrue(saved.isEmpty())
        }
    }

    @Nested
    inner class recordPushedCommits {
        @Test
        fun `should resolve branch ref to item and record`() {
            every { gitRefs.findByRepoAndKindAndRef("octo/r", "branch", "CHE-1-x") } returns
                listOf(ItemGitRef(itemObjectId = itemId, kind = "branch", repo = "octo/r", ref = "CHE-1-x"))

            service.recordPushedCommits("octo/r", "CHE-1-x", listOf(aCommit(sha = "s1")))

            assertEquals(itemId, saved.single().itemObjectId)
        }

        @Test
        fun `should do nothing when no item tracks the ref`() {
            every { gitRefs.findByRepoAndKindAndRef(any(), any(), any()) } returns emptyList()

            service.recordPushedCommits("octo/r", "unrelated", listOf(aCommit()))

            assertTrue(saved.isEmpty())
        }
    }

    @Nested
    inner class recordPr {
        @Test
        fun `should map open to pr_opened with observation time`() {
            service.recordPr(itemId, "octo/r", aPr(number = 7, state = "open"), source = "sync")

            val row = saved.single()
            assertEquals("pr_opened", row.kind)
            assertEquals("sync", row.source)
            assertEquals(clock.instant(), row.occurredAt)
            assertEquals("alice", row.actorLogin)
            assertEquals("pr:octo/r:#7:open:$itemId", row.dedupeKey)
            assertEquals("CHE-1-x", mapper.readTree(row.payload!!)["headRef"].asString())
        }

        @Test
        fun `should map merged and closed states`() {
            service.recordPr(itemId, "octo/r", aPr(state = "merged"), source = "webhook")
            service.recordPr(itemId, "octo/r", aPr(state = "closed"), source = "webhook")

            assertEquals(listOf("pr_merged", "pr_closed"), saved.map { it.kind })
        }

        @Test
        fun `should swallow repository failure`() {
            every { events.findByDedupeKey(any()) } throws RuntimeException("db down")

            service.recordPr(itemId, "octo/r", aPr(), source = "sync")

            assertTrue(saved.isEmpty())
        }
    }
}

private fun aCommit(
    sha: String = "abc123",
    date: String? = "2026-12-07T10:00:00Z",
    author: String? = "alice",
) = RepoCommit(sha = sha, message = "YPJ-270: m", author = author, date = date, url = "https://example/commit/$sha")

private fun aPr(
    number: Int = 1,
    state: String = "open",
) = RepoPr(number = number, headRef = "CHE-1-x", state = state, url = "https://example/pull/$number", authorLogin = "alice", title = "t")

private fun aEvent(dedupeKey: String) = WorkActivityEvent(itemObjectId = UUID(0, 270), kind = "commit", source = "read", occurredAt = Instant.EPOCH, dedupeKey = dedupeKey)
