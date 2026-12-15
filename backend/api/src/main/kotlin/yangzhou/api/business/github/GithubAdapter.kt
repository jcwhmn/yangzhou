package yangzhou.api.business.github

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter

/** 真实现:java.net.http + Jackson 手写,不加依赖(spec 定案)。 */
@Component
class GithubAdapter(
    private val mapper: ObjectMapper,
    private val http: HttpClient,
) : VcsGateway {
    /** YPJ-333(spec 0207):测试缝——单参构造供 Spring(生产走 newHttpClient),双参供单测注入假 HttpClient。 */
    @Autowired constructor(mapper: ObjectMapper) : this(mapper, newHttpClient())

    /** YPJ-136(spec 0233):网络层失败(超时/不可达/中断)归一 504,复用既有「GitHub 错 → 400」。 */
    private fun send(
        request: HttpRequest,
        path: String,
    ): HttpResponse<String> = try {
        http.send(request, HttpResponse.BodyHandlers.ofString())
    } catch (e: IOException) {
        // 含 HttpTimeoutException/HttpConnectTimeoutException;归一 504 走既有「GitHub 错 → 400」
        throw VcsApiException(NETWORK_ERROR_STATUS, "GitHub 网络超时/不可达")
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw VcsApiException(NETWORK_ERROR_STATUS, "GitHub 请求被中断")
    }

    private fun get(
        repo: String,
        path: String,
        token: String,
    ): String {
        val request =
            HttpRequest
                .newBuilder(URI.create("https://api.github.com/repos/$repo$path"))
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build()
        val response = send(request, path)
        if (response.statusCode() >= 300) throw VcsApiException(response.statusCode(), "GitHub API ${response.statusCode()} on $path")
        return response.body()
    }

    // ponytail: 只取第一页(per_page=100/50)——团队仓库量级足够,翻页等真实需要再加
    override fun listBranches(
        repo: String,
        token: String,
    ): List<String> = mapper
        .readTree(get(repo, "/branches?per_page=100", token))
        .values()
        .map { it.get("name").asString() }

    override fun listPullRequests(
        repo: String,
        token: String,
    ): List<RepoPr> = mapper
        .readTree(get(repo, "/pulls?state=all&sort=updated&direction=desc&per_page=50", token))
        .values()
        .map { toRepoPr(it) }

    // head=owner:branch 平台侧过滤,不受首页窗口限制(老 PR 也能回溯,YPJ-52)
    override fun findPrByHead(
        repo: String,
        headRef: String,
        token: String,
    ): RepoPr? {
        val owner = repo.substringBefore('/')
        return mapper
            .readTree(get(repo, "/pulls?state=all&head=$owner:$headRef&per_page=1", token))
            .values()
            .map { toRepoPr(it) }
            .firstOrNull()
    }

    // ponytail: 只取第一页 per_page=20——按需查看量级足够,翻页等真实需要再加
    override fun listCommits(
        repo: String,
        sha: String,
        since: Instant?,
        token: String,
    ): List<RepoCommit> = try {
        val sinceQ = if (since != null) "&since=" + DateTimeFormatter.ISO_INSTANT.format(since) else ""
        mapper
            .readTree(get(repo, "/commits?sha=$sha$sinceQ&per_page=20", token))
            .values()
            .map { parseCommit(it) }
    } catch (e: VcsApiException) {
        if (e.status == 404) emptyList() else throw e // ref 已删 → 视为无提交
    }

    // ponytail: pulls commits 无 since 参数,过滤交给调用方;第一页 per_page=100 同量级假设
    override fun listPullRequestCommits(
        repo: String,
        number: Int,
        token: String,
    ): List<RepoCommit> = try {
        mapper
            .readTree(get(repo, "/pulls/$number/commits?per_page=100", token))
            .values()
            .map { parseCommit(it) }
    } catch (e: VcsApiException) {
        if (e.status == 404) emptyList() else throw e
    }

    // ponytail: 只取第一页 per_page=100;单次 suite 的 job 数远超 100 才需翻页
    override fun listCheckRuns(
        repo: String,
        suiteId: Long?,
        token: String,
    ): List<RepoCheckRun> {
        if (suiteId == null) return emptyList()
        return try {
            mapper
                .readTree(get(repo, "/check-suites/$suiteId/check-runs?per_page=100", token))
                .path("check_runs")
                .values()
                .filter { it.path("conclusion").asString(null) == "failure" }
                .map {
                    RepoCheckRun(
                        name = it.path("name").asString(""),
                        detailsUrl = it.path("details_url").asString(null),
                    )
                }.toList()
        } catch (e: VcsApiException) {
            if (e.status == 404) emptyList() else throw e
        }
    }

    private fun parseCommit(c: tools.jackson.databind.JsonNode) = RepoCommit(
        sha = c.get("sha").asString(),
        message =
        c
            .path("commit")
            .path("message")
            .asString()
            .lineSequence()
            .firstOrNull()
            .orEmpty(),
        author =
        c.path("author").path("login").asString(null)
            ?: c
                .path("commit")
                .path("author")
                .path("name")
                .asString(null),
        date =
        c
            .path("commit")
            .path("author")
            .path("date")
            .asString(null),
        url = c.path("html_url").asString(null),
    )

    companion object {
        /** request 总超时(read);connect 5s 单独设在客户端上(spec 0233)。 */
        private val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(15)

        /** 网络层失败(超时/不可达/中断)归一的伪 status,仅用于复用既有 4xx 映射。 */
        private const val NETWORK_ERROR_STATUS = 504

        /** 生产客户端:connect 5s(黑洞时不再无限挂);容器需代理时由 JAVA_TOOL_OPTIONS 注系统属性,无需改代码。 */
        fun newHttpClient(): HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

        /** 列表载荷无 merged 布尔,只有 merged_at(dogfood JCW-113 抓到的 NPE):非空即已合并。 */
        fun toRepoPr(pr: tools.jackson.databind.JsonNode): RepoPr = RepoPr(
            number = pr.get("number").asInt(),
            headRef = pr.get("head").get("ref").asString(),
            state =
            when {
                // YPJ-340(A74):Jackson3 下缺键 path 是 MissingNode,isNull() 恒 false —— 必须先排除缺键,否则省略 null 字段的网关载荷把 closed-unmerged 误判 merged
                !pr.path("merged_at").isMissingNode && !pr.path("merged_at").isNull() -> "merged"
                pr.get("state").asString() == "open" -> "open"
                else -> "closed"
            },
            url = pr.path("html_url").asString(null),
            title = pr.path("title").asString(null),
            authorLogin = pr.path("user").path("login").asString(null),
        )
    }

    override fun createBranch(
        repo: String,
        branch: String,
        fromBranch: String,
        token: String,
    ) {
        val sha =
            mapper
                .readTree(get(repo, "/git/ref/heads/$fromBranch", token))
                .path("object")
                .path("sha")
                .asString()
        val body = mapper.writeValueAsString(mapOf("ref" to "refs/heads/$branch", "sha" to sha))
        val request =
            HttpRequest
                .newBuilder(URI.create("https://api.github.com/repos/$repo/git/refs"))
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("Content-Type", "application/json")
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        val response = send(request, "git/refs")
        if (response.statusCode() >= 300) throw VcsApiException(response.statusCode(), "GitHub API ${response.statusCode()} on git/refs")
    }
}
