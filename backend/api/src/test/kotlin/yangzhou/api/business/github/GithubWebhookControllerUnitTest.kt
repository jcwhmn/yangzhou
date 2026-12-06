package yangzhou.api.business.github

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import tools.jackson.databind.ObjectMapper
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.WorkspaceRepository
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-336:GithubWebhookController 单测(匿名回调入口,24 个分支此前零单测)。
 * 签名校验路径用真实 HMAC(WebhookSignature 本身就是被测面之一);同步走后台单线程池,用 latch 等。
 */
class GithubWebhookControllerUnitTest {
    private val workspaces = mockk<WorkspaceRepository>(relaxed = true)
    private val projectRepos = mockk<ProjectRepoRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val sync = mockk<GithubSyncService>(relaxed = true)
    private val mapper = ObjectMapper()
    private val secret = "s3cret"

    private val controller = GithubWebhookController(workspaces, projectRepos, projects, sync, mapper, secret)

    private val project = yangzhou.persistence.Project(id = 1L, objectId = UUID(0, 1), workspaceObjectId = UUID(0, 9), key = "YPJ", name = "YPJ")
    private val body = """{"repository":{"full_name":"jcwhmn/yangzhou"}}"""

    @BeforeEach
    fun setup() {
        clearMocks(workspaces, projectRepos, projects, sync)
        every { projectRepos.findByRepo("jcwhmn/yangzhou") } returns
            listOf(ProjectRepo(id = 1L, objectId = UUID(0, 2), projectObjectId = project.objectId!!, repo = "jcwhmn/yangzhou"))
        every { projects.findByObjectId(project.objectId!!) } returns project
        every { workspaces.findAll() } returns listOf(Workspace(id = 1L, objectId = UUID(0, 9), githubToken = "pat"))
    }

    private fun sig(
        secretKey: String = secret,
        content: String = body,
    ): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(secretKey.toByteArray(), "HmacSHA256"))
        return "sha256=" + mac.doFinal(content.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `secret 未配置——403`() {
        val open = GithubWebhookController(workspaces, projectRepos, projects, sync, mapper, "")
        val res = open.receive(sig(), "push", body)
        assertEquals(403, res.statusCode.value())
        assertEquals("forbidden", res.body!!["status"])
    }

    @Test
    fun `缺签名头——403`() {
        assertEquals(403, controller.receive(null, "push", body).statusCode.value())
    }

    @Test
    fun `签名不符——403,不触发同步`() {
        val res = controller.receive(sig(secretKey = "wrong"), "push", body)
        assertEquals(403, res.statusCode.value())
        verify(exactly = 0) { projectRepos.findByRepo(any()) }
    }

    @Test
    fun `签名头格式非法——403`() {
        assertEquals(403, controller.receive("md5=abc", "push", body).statusCode.value())
        assertEquals(403, controller.receive("sha256=zz", "push", body).statusCode.value())
    }

    @Test
    fun `非关注事件——ignored 且不查仓库`() {
        val res = controller.receive(sig(), "ping", body)
        assertEquals("ignored", res.body!!["status"])
        verify(exactly = 0) { projectRepos.findByRepo(any()) }
    }

    @Test
    fun `body 没有 repositoryfull_name——ignored`() {
        val noRepo = """{"zen":"x"}"""
        val res = controller.receive(sig(content = noRepo), "push", noRepo)
        assertEquals("ignored", res.body!!["status"])
    }

    @Test
    fun `仓库未挂载——ignored`() {
        every { projectRepos.findByRepo("jcwhmn/yangzhou") } returns emptyList()
        assertEquals("ignored", controller.receive(sig(), "push", body).body!!["status"])
    }

    @Test
    fun `workspace 无 PAT——202 accepted 且不同步`() {
        every { workspaces.findAll() } returns listOf(Workspace(id = 1L, objectId = UUID(0, 9), githubToken = null))
        val res = controller.receive(sig(), "push", body)
        assertEquals(202, res.statusCode.value())
        assertEquals("accepted", res.body!!["status"])
        verify(exactly = 0) { sync.syncRepo(any(), any(), any(), any()) }
    }

    @Test
    fun `命中挂载——202 并后台同步一次`() {
        val latch = CountDownLatch(1)
        every { sync.syncRepo(any(), any(), any(), any()) } answers {
            latch.countDown()
        }

        val res = controller.receive(sig(), "pull_request", body)

        assertEquals(202, res.statusCode.value())
        assertTrue(latch.await(5, TimeUnit.SECONDS), "后台同步未在 5s 内触发")
        verify { sync.syncRepo(project, "jcwhmn/yangzhou", "pat", "webhook") }
    }

    @Test
    fun `同步抛异常——后台吞掉,仍 202`() {
        val latch = CountDownLatch(1)
        every { sync.syncRepo(any(), any(), any(), any()) } answers {
            latch.countDown()
            throw IllegalStateException("boom")
        }

        assertEquals(202, controller.receive(sig(), "push", body).statusCode.value())
        assertTrue(latch.await(5, TimeUnit.SECONDS))
    }
}
