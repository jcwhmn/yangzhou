package yangzhou.api.config

import com.github.benmanes.caffeine.cache.Caffeine
import org.springframework.cache.CacheManager
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.caffeine.CaffeineCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

/**
 * YPJ-574(spec 0340):缓存装配。业务只经 LookupCache(Spring Cache 抽象),换 Redis 只换本类。
 * 每缓存独立 Caffeine spec(yml yangzhou.cache.specs.*,D3 拍板);缺配置 = fail-fast,不带默认值。
 */
@Configuration
@EnableCaching
class CacheConfig {
    companion object {
        val CACHE_NAMES = listOf("member", "project", "member_role", "status", "item_group_type")
    }

    @Bean
    fun cacheManager(env: Environment): CacheManager {
        val manager = CaffeineCacheManager()
        for (name in CACHE_NAMES) {
            val spec =
                env.getProperty("yangzhou.cache.specs.$name")
                    ?: error("yangzhou.cache.specs.$name 未配置(spec 0340 fail-fast)")
            manager.registerCustomCache(name, Caffeine.from(spec).build())
        }
        return manager
    }
}
