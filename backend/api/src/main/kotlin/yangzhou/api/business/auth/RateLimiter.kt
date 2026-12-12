package yangzhou.api.business.auth

import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Component
import yangzhou.api.error.TooManyRequestsException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** 一个限流桶:窗口内允许的次数上限。YPJ-467:所有桶集中在此,端点不再各写各的数字。 */
data class RateLimit(
    val max: Int,
    val window: Duration,
)

/**
 * YPJ-450(spec 0284 §3.5):单实例内存滑动窗口(票面决策:轻量版,不引 Redis/Bucket4j)。
 * YPJ-467:同一实现服务登录/注册/改密/发邀请四个桶;key 由调用方拼(前缀区分用途),计「失败」还是「每次」由调用方决定。
 * IP 维度在容器 NAT 下依赖 X-Forwarded-For([clientIpOf] 提供);无反代背书时 XFF 可伪造绕过——轻量版接受此限制。
 */
@Component
class RateLimiter(
    private val clock: Clock,
) {
    companion object {
        /** 超限统一文案:不泄露端点/剩余次数/账号是否存在。 */
        const val MESSAGE = "尝试过于频繁,请稍后再试"

        /** spec 0284 §3.5(YPJ-450):登录失败 10 次/5 分钟。 */
        val LOGIN = RateLimit(10, Duration.ofMinutes(5))

        /** YPJ-467:同 IP 注册失败(邀请无效/过期/用户名占用),与登录同口径。 */
        val REGISTER = RateLimit(10, Duration.ofMinutes(5))

        /** YPJ-467:同一成员改密「旧密码错误」,与登录同口径。 */
        val PASSWORD_CHANGE = RateLimit(10, Duration.ofMinutes(5))

        /** YPJ-467:lead 发邀请 20 次/小时,防会话被劫持后批量刷邀请。 */
        val INVITE_CREATE = RateLimit(20, Duration.ofHours(1))
    }

    private val hits = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    /** 超窗口即抛 429(拒绝发生在 BCrypt/DB 之前,爆破者吃不到算力)。 */
    fun check(
        key: String,
        limit: RateLimit,
    ) {
        val dq = hits[key] ?: return
        val cutoff = clock.instant().minus(limit.window)
        synchronized(dq) { dq.removeAll { it.isBefore(cutoff) } }
        if (dq.size >= limit.max) throw TooManyRequestsException(MESSAGE)
    }

    fun record(key: String) {
        hits.computeIfAbsent(key) { ArrayDeque() }.let { dq ->
            synchronized(dq) { dq.addLast(clock.instant()) }
        }
    }

    fun reset(key: String) {
        hits.remove(key)
    }

    /** 计数是进程级内存,集成测试跨用例会串味 —— 基类 cleanDatabase 里清。 */
    fun clear() {
        hits.clear()
    }
}

/** 限流取 IP:X-Forwarded-For 首值优先,无则 remoteAddr——容器 NAT 下全体外部请求同网关 IP,不读 XFF 限流会退化成全局(可伪造,轻量版接受)。 */
internal fun clientIpOf(req: HttpServletRequest): String = req.getHeader("X-Forwarded-For")
    ?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    ?: req.remoteAddr
