package yangzhou.api.general

import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import yangzhou.api.cache.LookupCache
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.repository.ProjectRepository
import java.security.MessageDigest

/**
 * YPJ-593(spec 0362 §2):/items、/board 的条件 GET——弱 ETag + If-None-Match 命中回 304 无体。
 * 版本元组走 ProjectRepository 一条聚合 SQL(§3);命中时不执行 body 装配,只付版本查询这一笔。
 * 契约纯加法:不带 If-None-Match 的请求体逐字同现状,只多一个 ETag / Cache-Control 头。
 */
@Component
class ConditionalGet(
    private val projects: ProjectRepository,
    private val lookupCache: LookupCache,
) {
    fun <T : Any> respond(
        projectKey: String,
        projection: String,
        ifNoneMatch: String?,
        body: () -> T,
    ): ResponseEntity<T> {
        // 读门(projectGuard.requireMember)已先行;这里只取 key/objectId,不存在则 404 同现状
        val project = lookupCache.projectByKey(projectKey) ?: throw NotFoundException("无权访问该项目")
        val etag = etagOf(project.key, projection, projects.responseVersionTuple(project.objectId!!) ?: "")
        val cache = CacheControl.noStore().cachePrivate()
        if (matches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).header(ETAG, etag).cacheControl(cache).build()
        }
        return ResponseEntity.ok().header(ETAG, etag).cacheControl(cache).body(body())
    }

    companion object {
        const val ETAG = "ETag"

        /** 弱校验 RFC 9110 §13.1.2:两边去 `W/` 与引号后按字面比较;`*` 命中任意。 */
        fun matches(ifNoneMatch: String?, etag: String): Boolean {
            if (ifNoneMatch == null) return false
            val target = normalize(etag)
            return ifNoneMatch.split(',').any { raw ->
                val value = raw.trim()
                value == "*" || normalize(value) == target
            }
        }

        /** `W/"<projectKey>-<投影标记>-<16 位 hex>"`:同项目 key 不同投影(全量 / nav / board)互不串用。 */
        fun etagOf(
            projectKey: String,
            projection: String,
            versionTuple: String,
        ): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(versionTuple.toByteArray(Charsets.UTF_8))
            return "W/\"$projectKey-$projection-${digest.take(8).joinToString("") { "%02x".format(it) }}\""
        }

        private fun normalize(value: String) = value.trim().removePrefix("W/").trim().removeSurrounding("\"")

        /** 投影标记(spec 0362 §2):全量列表 / nav 轻量投影 / 看板三套版本元组语义不同。 */
        const val PROJECTION_ITEMS = "items"
        const val PROJECTION_NAV = "nav"
        const val PROJECTION_BOARD = "board"
    }
}
