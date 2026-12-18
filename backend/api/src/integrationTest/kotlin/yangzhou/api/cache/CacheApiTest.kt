package yangzhou.api.cache

import org.springframework.beans.factory.annotation.Autowired
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-574(spec 0340 §5):缓存写路径逐出——改后立即可见,不陈旧。
 * 读侧命中(cache)与回源(clearAll)行为一并覆盖。
 */
class CacheApiTest : AbstractApiTest() {
    @Autowired
    private lateinit var lookupCache: LookupCache

    @Test
    fun `member 更新后立即回读新值(逐出生效)`() {
        val authed = bootstrapAndAuth()
        val meId = meMemberId(authed)
        // 暖缓存:current() 走 @Cacheable member
        authed
            .get()
            .uri("/api/members/me")
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .put()
            .uri("/api/members/$meId/github-username")
            .body(mapOf("githubUsername" to "cache-e2e"))
            .exchange()
            .expectStatus()
            .isOk()
        val body =
            authed
                .get()
                .uri("/api/members/me")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue(body.contains("cache-e2e"), "github 用户名应立即回读新值,实际=$body")
    }

    @Test
    fun `project 改设置后同 key 立即回读(逐出生效)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CH")
        authed
            .get()
            .uri("/api/projects/CH")
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/projects/CH/settings")
            .body(mapOf("releaseEnabled" to true))
            .exchange()
            .expectStatus()
            .isOk()
        val body =
            authed
                .get()
                .uri("/api/projects/CH")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue(body.contains("\"releaseEnabled\":true"), "project 设置应立即回读新值,实际=$body")
    }

    @Test
    fun `group 类型改名后 list 立即回读(逐出生效)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CG")
        authed
            .get()
            .uri("/api/projects/CG/group-types")
            .exchange()
            .expectStatus()
            .isOk()
        authed
            .patch()
            .uri("/api/projects/CG/group-types/sprint")
            .body(mapOf("name" to "迭代"))
            .exchange()
            .expectStatus()
            .isOk()
        val body =
            authed
                .get()
                .uri("/api/projects/CG/group-types")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertTrue(body.contains("迭代"), "类型名应立即回读新值,实际=$body")
    }

    @Test
    fun `缓存命中与回源——memberRoles 读两遍等价且 clearAll 后仍等价`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CR")
        val first = lookupCache.memberRolesByMember(0L)
        assertEquals(emptyList(), first)
        lookupCache.clearAll()
        val second = lookupCache.memberRolesByMember(0L)
        assertEquals(first, second)
    }
}
