package yangzhou.api.business.github

import tools.jackson.databind.ObjectMapper

/**
 * YPJ-484(spec 0294):GitHub `check_suite` 载荷解析(纯函数,可单测)。
 * 只认 `action=completed` 且 `conclusion=failure`;成功/取消/重跑请求一律由调用方忽略。
 */
object GithubCheckSuitePayload {
    data class Parsed(
        val action: String,
        val conclusion: String?,
        val headBranch: String?,
        val headSha: String?,
        val suiteId: Long?,
        val repoUrl: String?,
    ) {
        val isFailureCompleted: Boolean
            get() = action == "completed" && conclusion == "failure"
    }

    fun parse(
        body: String,
        mapper: ObjectMapper,
    ): Parsed? {
        val root = runCatching { mapper.readTree(body) }.getOrNull() ?: return null
        val suite = root.path("check_suite")
        return Parsed(
            action = root.path("action").asString(""),
            conclusion = suite.path("conclusion").asString(null),
            headBranch = suite.path("head_branch").asString(null),
            headSha = suite.path("head_sha").asString(null),
            suiteId = suite.path("id").asString(null)?.toLongOrNull(),
            repoUrl = root.path("repository").path("html_url").asString(null),
        )
    }
}
