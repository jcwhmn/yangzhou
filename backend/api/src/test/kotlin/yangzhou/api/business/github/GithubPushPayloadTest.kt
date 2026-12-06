package yangzhou.api.business.github

import org.junit.jupiter.api.Nested
import tools.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-270(spec 0253):push 载荷解析——只认 heads、跳过坏条、首行消息。 */
class GithubPushPayloadTest {
    private val mapper = ObjectMapper()

    @Nested
    inner class parse {
        @Test
        fun `should strip heads prefix and keep commit fields`() {
            val body =
                """
                {"ref":"refs/heads/CHE-1-x","commits":[
                  {"id":"abc123","message":"YPJ-270: 加事件\n\n正文","timestamp":"2026-12-07T10:00:00Z",
                   "url":"https://github.com/octo/r/commit/abc123","author":{"username":"alice","name":"Alice"}}
                ]}
                """.trimIndent()

            val parsed = GithubPushPayload.parse(body, mapper)

            assertEquals("CHE-1-x", parsed?.ref)
            assertEquals(1, parsed?.commits?.size)
            val commit = parsed!!.commits.single()
            assertEquals("abc123", commit.sha)
            assertEquals("YPJ-270: 加事件", commit.message)
            assertEquals("alice", commit.author)
            assertEquals("2026-12-07T10:00:00Z", commit.date)
            assertEquals("https://github.com/octo/r/commit/abc123", commit.url)
        }

        @Test
        fun `should fall back to author name when username absent`() {
            val body =
                """
                {"ref":"refs/heads/CHE-1-x","commits":[
                  {"id":"a1","message":"m","timestamp":"2026-12-07T10:00:00Z","author":{"name":"Alice"}}
                ]}
                """.trimIndent()

            assertEquals("Alice", GithubPushPayload.parse(body, mapper)!!.commits.single().author)
        }

        @Test
        fun `should ignore non heads ref`() {
            assertNull(GithubPushPayload.parse("""{"ref":"refs/tags/v1","commits":[]}""", mapper))
            assertNull(GithubPushPayload.parse("""{"ref":"main","commits":[]}""", mapper))
        }

        @Test
        fun `should ignore malformed body`() {
            assertNull(GithubPushPayload.parse("not json", mapper))
            assertNull(GithubPushPayload.parse("{}", mapper))
        }

        @Test
        fun `should return empty commits when array missing`() {
            val parsed = GithubPushPayload.parse("""{"ref":"refs/heads/x"}""", mapper)

            assertEquals("x", parsed?.ref)
            assertEquals(emptyList(), parsed?.commits)
        }

        @Test
        fun `should skip commit without id`() {
            val body =
                """
                {"ref":"refs/heads/x","commits":[
                  {"message":"no sha","timestamp":"2026-12-07T10:00:00Z"},
                  {"id":"ok","message":"m","timestamp":"2026-12-07T10:00:00Z"}
                ]}
                """.trimIndent()

            val commits = GithubPushPayload.parse(body, mapper)!!.commits

            assertEquals(listOf("ok"), commits.map { it.sha })
        }
    }
}
