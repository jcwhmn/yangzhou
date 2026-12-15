package yangzhou.api.business.github

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper
import yangzhou.persistence.repository.ProjectRepoRepository
import yangzhou.persistence.repository.ProjectRepository
import java.util.concurrent.Executors

/** YPJ-85:GitHub webhook 匿名回调,秒级触发既有同步;签名不符/secret 未配置一律 403 全拒。 */
@RestController
@RequestMapping("/api")
class GithubWebhookController(
    private val workspaceService: yangzhou.api.business.workspace.WorkspaceService,
    private val projectRepos: ProjectRepoRepository,
    private val projects: ProjectRepository,
    private val syncService: GithubSyncService,
    private val mapper: ObjectMapper,
    @Value("\${yangzhou.github.webhook-secret:}") private val secret: String,
) {
    private val log = LoggerFactory.getLogger(GithubWebhookController::class.java)

    @PostMapping("/github/webhook")
    fun receive(
        @RequestHeader(value = "X-Hub-Signature-256", required = false) signature: String?,
        @RequestHeader("X-GitHub-Event") event: String,
        @RequestBody rawBody: String,
    ): ResponseEntity<Map<String, String>> {
        if (secret.isBlank() || signature == null || !WebhookSignature.verify(secret, rawBody, signature)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(mapOf("status" to "forbidden"))
        }
        if (event !in EVENTS) return ResponseEntity.ok(mapOf("status" to "ignored"))
        // YPJ-484(spec 0294):check_suite 只认 completed + failure,其余结论/动作同步 200 ignored(不排队)
        val checkSuite = if (event == "check_suite") GithubCheckSuitePayload.parse(rawBody, mapper) else null
        if (event == "check_suite" && checkSuite?.isFailureCompleted != true) {
            return ResponseEntity.ok(mapOf("status" to "ignored"))
        }
        val repo =
            mapper
                .readTree(rawBody)
                .path("repository")
                .path("full_name")
                .asString(null)
        if (repo.isNullOrEmpty()) return ResponseEntity.ok(mapOf("status" to "ignored"))
        val mounts = projectRepos.findByRepo(repo)
        if (mounts.isEmpty()) return ResponseEntity.ok(mapOf("status" to "ignored"))
        val token = workspaceService.plainToken()
        if (token == null) {
            log.warn("webhook 命中挂载 {} 但 workspace 未配置 PAT,跳过同步", repo)
            return ResponseEntity.accepted().body(mapOf("status" to "accepted"))
        }
        // GitHub webhook 10s 超时:syncRepo 全量拉 branches+PRs 可能超时 → 后台执行,立即 202
        val targets =
            mounts.mapNotNull { m ->
                projects.findByObjectId(m.projectObjectId)?.let { m.repo to it }
            }
        // YPJ-270(spec 0253):push 载荷自带 commits(≤20),先同步建 ref 再记事件,不额外调 GitHub API
        val pushed = if (event == "push") GithubPushPayload.parse(rawBody, mapper) else null
        executor.submit {
            if (checkSuite != null) {
                // YPJ-484:CI 红不做全量 sync(与 PR/分支状态无关),只走通知/指派
                for ((r, project) in targets) {
                    try {
                        syncService.handleCheckSuiteFailure(project, r, checkSuite, token)
                    } catch (e: Exception) {
                        log.warn("check_suite 处理失败:{}:{}", r, e.message)
                    }
                }
                return@submit
            }
            for ((r, project) in targets) {
                try {
                    syncService.syncRepo(project, r, token, source = "webhook")
                } catch (e: Exception) {
                    log.warn("webhook 同步失败,等下轮兜底:{}:{}", r, e.message)
                }
            }
            if (pushed != null && targets.isNotEmpty()) {
                try {
                    syncService.recordPushedCommits(repo, pushed.ref, pushed.commits)
                } catch (e: Exception) {
                    log.warn("push commit 事件记录失败(忽略):{}:{}", repo, e.message)
                }
            }
        }
        return ResponseEntity.accepted().body(mapOf("status" to "accepted"))
    }

    companion object {
        private val EVENTS = setOf("push", "pull_request", "check_suite")
        private val executor =
            Executors.newSingleThreadExecutor { r ->
                Thread(r, "github-webhook-sync").apply { isDaemon = true }
            }
    }
}
