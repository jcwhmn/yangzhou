package yangzhou.api.business.github

import tools.jackson.databind.ObjectMapper

/**
 * YPJ-270(spec 0253):GitHub push 载荷解析(纯函数,可单测)。
 * 只认 refs/heads/ 前缀;commits[] 上限 20 由 GitHub 侧决定(known limit,超出不补拉)。
 */
internal object GithubPushPayload {
    private const val HEADS_PREFIX = "refs/heads/"

    data class Parsed(
        val ref: String,
        val commits: List<RepoCommit>,
    )

    fun parse(
        body: String,
        mapper: ObjectMapper,
    ): Parsed? {
        val root = runCatching { mapper.readTree(body) }.getOrNull() ?: return null
        val fullRef = root.path("ref").asString("")
        if (!fullRef.startsWith(HEADS_PREFIX)) return null
        val commits =
            root
                .path("commits")
                .mapNotNull { node ->
                    val sha = node.path("id").asString(null) ?: return@mapNotNull null
                    RepoCommit(
                        sha = sha,
                        message =
                        node
                            .path("message")
                            .asString("")
                            .lineSequence()
                            .firstOrNull()
                            .orEmpty(),
                        author =
                        node.path("author").path("username").asString(null)
                            ?: node.path("author").path("name").asString(null),
                        date = node.path("timestamp").asString(null),
                        url = node.path("url").asString(null),
                    )
                }.toList()
        return Parsed(fullRef.removePrefix(HEADS_PREFIX), commits)
    }
}
