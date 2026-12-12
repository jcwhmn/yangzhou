package yangzhou.api.business.github

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-333(spec 0207):Adapter 解析与错误归一(假 HttpClient,不出网)。 */
class GithubAdapterTest {
    private val http = mockk<HttpClient>()
    private val mapper = ObjectMapper()
    private val adapter = GithubAdapter(mapper, http)

    private fun respond(
        status: Int,
        body: String,
    ) {
        @Suppress("UNCHECKED_CAST")
        val res = mockk<HttpResponse<String>> {
            every { statusCode() } returns status
            every { this@mockk.body() } returns body
        }
        @Suppress("UNCHECKED_CAST")
        every { http.send(any(), any<HttpResponse.BodyHandler<String>>()) } returns res
    }

    private fun lastRequest(): HttpRequest {
        val cap = slot<HttpRequest>()
        verify { http.send(capture(cap), any<HttpResponse.BodyHandler<String>>()) }
        return cap.captured
    }

    @BeforeEach
    fun setUp() {
        respond(200, "[]")
    }

    // ---------- 解析 ----------

    @Nested
    inner class toRepoPr {
        @Test
        fun `should 判 merged_at 有值为 merged`() {
            val merged = mapper.readTree("""{"number":7,"head":{"ref":"f"},"state":"closed","merged_at":"2026-01-01T00:00:00Z","html_url":"u"}""")
            assertEquals("merged", GithubAdapter.toRepoPr(merged).state)
            assertEquals(7, GithubAdapter.toRepoPr(merged).number)
            assertEquals("u", GithubAdapter.toRepoPr(merged).url)
        }

        @Test
        fun `should 判显式 null merged_at 为 closed_GitHub 真实载荷形态不回归`() {
            val closed = mapper.readTree("""{"number":8,"head":{"ref":"f"},"state":"closed","merged_at":null}""")
            assertEquals("closed", GithubAdapter.toRepoPr(closed).state)
        }

        @Test
        fun `should 判显式 null merged_at 且 open 为 open`() {
            val open = mapper.readTree("""{"number":9,"head":{"ref":"f"},"state":"open","merged_at":null}""")
            assertEquals("open", GithubAdapter.toRepoPr(open).state)
            assertNull(GithubAdapter.toRepoPr(open).url)
        }

        @Test
        fun `should 判缺 merged_at 键且 closed 为 closed_不误判 merged_A74`() {
            // 网关省略 null 字段形态:merged_at 键完全不存在
            val closed = mapper.readTree("""{"number":10,"head":{"ref":"f"},"state":"closed"}""")
            assertEquals("closed", GithubAdapter.toRepoPr(closed).state)
        }

        @Test
        fun `should 判缺 merged_at 键且 open 为 open`() {
            val open = mapper.readTree("""{"number":11,"head":{"ref":"f"},"state":"open"}""")
            assertEquals("open", GithubAdapter.toRepoPr(open).state)
        }

        @Test
        fun `should 取 title 与 authorLogin_YPJ-376 topic map`() {
            val pr =
                mapper.readTree(
                    """{"number":12,"head":{"ref":"f"},"state":"open","title":"YPJ-7 + YPJ-8: x","user":{"login":"jcwhmn"}}""",
                )
            assertEquals("YPJ-7 + YPJ-8: x", GithubAdapter.toRepoPr(pr).title)
            assertEquals("jcwhmn", GithubAdapter.toRepoPr(pr).authorLogin)
        }
    }

    @Nested
    inner class parseCommit {
        @Test
        fun `should 取首行消息_author 优先 login 回退 name`() {
            respond(
                200,
                """[{"sha":"a1","commit":{"message":"首行\n\n正文","author":{"name":"张三","date":"2026-03-01T00:00:00Z"}},
                    "author":{"login":"zs"},"html_url":"u1"},
                   {"sha":"a2","commit":{"message":"没有 login","author":{"name":"李四"}}}]""",
            )

            val commits = adapter.listCommits("o/r", "main", null, "t")

            assertEquals(listOf("a1", "a2"), commits.map { it.sha })
            assertEquals("首行", commits[0].message)
            assertEquals("zs", commits[0].author)
            assertEquals("2026-03-01T00:00:00Z", commits[0].date)
            assertEquals("u1", commits[0].url)
            assertEquals("李四", commits[1].author) // login 缺失回退 commit.author.name
            assertNull(commits[1].date)
        }
    }

    // ---------- HTTP ----------

    @Test
    fun `listBranches 走 Authorization 与版本头`() {
        respond(200, """[{"name":"main"},{"name":"feat/x"}]""")

        assertEquals(listOf("main", "feat/x"), adapter.listBranches("o/r", "tok"))

        val req = lastRequest()
        assertEquals("https://api.github.com/repos/o/r/branches?per_page=100", req.uri().toString())
        assertEquals("Bearer tok", req.headers().firstValue("Authorization").orElse(null))
        assertEquals("2022-11-28", req.headers().firstValue("X-GitHub-Api-Version").orElse(null))
    }

    @Test
    fun `listPullRequests 归一三态`() {
        respond(
            200,
            """[{"number":1,"head":{"ref":"a"},"state":"open","merged_at":null},
               {"number":2,"head":{"ref":"b"},"state":"closed","merged_at":"2026-01-01T00:00:00Z"}]""",
        )

        assertEquals(listOf("open", "merged"), adapter.listPullRequests("o/r", "t").map { it.state })
    }

    @Test
    fun `findPrByHead 用 owner 前缀过滤并取首个`() {
        respond(200, """[{"number":3,"head":{"ref":"feat/x"},"state":"open"}]""")

        val pr = adapter.findPrByHead("owner/repo", "feat/x", "t")

        assertEquals(3, pr?.number)
        assertEquals(true, lastRequest().uri().toString().contains("head=owner:feat/x"))
    }

    @Test
    fun `findPrByHead 无匹配返回 null`() {
        respond(200, "[]")
        assertNull(adapter.findPrByHead("owner/repo", "nope", "t"))
    }

    @Test
    fun `listCommits 带 since 查询参数`() {
        respond(200, "[]")
        adapter.listCommits("o/r", "main", Instant.parse("2026-03-01T00:00:00Z"), "t")

        assertEquals(
            "https://api.github.com/repos/o/r/commits?sha=main&since=2026-03-01T00:00:00Z&per_page=20",
            lastRequest().uri().toString(),
        )
    }

    @Test
    fun `listCommits 与 PR 提交 404 归一空表_其他状态仍抛`() {
        respond(404, """{"message":"Not Found"}""")
        assertEquals(emptyList(), adapter.listCommits("o/r", "gone", null, "t"))
        assertEquals(emptyList(), adapter.listPullRequestCommits("o/r", 9, "t"))

        respond(500, """{"message":"boom"}""")
        val e409 = assertFailsWith<VcsApiException> { adapter.listCommits("o/r", "main", null, "t") }
        assertEquals(500, e409.status)
    }

    @Test
    fun `listPullRequestCommits 解析提交`() {
        respond(200, """[{"sha":"p1","commit":{"message":"fix","author":{"name":"a"}}}]""")

        val commits = adapter.listPullRequestCommits("o/r", 12, "t")

        assertEquals("p1", commits.single().sha)
        assertEquals("fix", commits.single().message)
    }

    @Test
    fun `createBranch 取基线 sha 后 POST refs`() {
        respond(200, """{"object":{"sha":"base-sha"}}""")
        adapter.createBranch("o/r", "feat/new", "main", "t")

        val posts = mutableListOf<HttpRequest>()
        verify { http.send(capture(posts), any<HttpResponse.BodyHandler<String>>()) }
        assertEquals(2, posts.size)
        assertEquals("GET", posts[0].method())
        val post = posts[1]
        assertEquals("POST", post.method())
        assertEquals("https://api.github.com/repos/o/r/git/refs", post.uri().toString())
    }

    @Test
    fun `statusCode 300 及以上抛 VcsApiException`() {
        respond(422, """{"message":"Reference already exists"}""")

        val e = assertFailsWith<VcsApiException> { adapter.createBranch("o/r", "dup", "main", "t") }
        assertEquals(422, e.status)
    }
    // ---------- 超时与网络异常(spec 0233,YPJ-136) ----------

    @Test
    fun `newHttpClient 带 connect 5s 超时`() {
        assertEquals(5L, GithubAdapter.newHttpClient().connectTimeout().get().toSeconds())
    }

    @Test
    fun `GET 请求带 15s 总超时`() {
        respond(200, "[]")

        adapter.listBranches("o/r", "t")

        assertEquals(15L, lastRequest().timeout().get().toSeconds())
    }

    @Test
    fun `发送超时归一 VcsApiException 504`() {
        every { http.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws HttpTimeoutException("timeout")

        val e = assertFailsWith<VcsApiException> { adapter.listBranches("o/r", "t") }
        assertEquals(504, e.status)
        assertTrue(e.message!!.contains("GitHub 网络超时"))
    }

    @Test
    fun `连不上归一 VcsApiException 504`() {
        every { http.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws IOException("connection refused")

        val e = assertFailsWith<VcsApiException> { adapter.createBranch("o/r", "b", "main", "t") }
        assertEquals(504, e.status)
    }
}
