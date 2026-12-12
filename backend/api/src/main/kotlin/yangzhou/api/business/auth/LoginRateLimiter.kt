package yangzhou.api.business.auth

import org.springframework.stereotype.Component
import yangzhou.api.error.TooManyRequestsException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * YPJ-450(spec 0284 §3.5):登录失败限流,单实例内存滑动窗口(票面决策:轻量版,不引 Redis/Bucket4j)。
 * key = ip|username;失败计数、成功清零。IP 维度在容器 NAT 下依赖 X-Forwarded-For(controller 提供);
 * 无反代背书时 XFF 可伪造绕过——轻量版接受此限制,上反代后由反代覆写 XFF。
 */
@Component
class LoginRateLimiter(
    private val clock: Clock,
) {
    companion object {
        /** 票面决策:10 次/5 分钟,常量写死(同 InviteService.VALIDITY 先例)。 */
        const val MAX_FAILURES = 10
        val WINDOW: Duration = Duration.ofMinutes(5)
    }

    private val failures = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    /** 超窗口即抛 429(拒绝发生在密码验证前,爆破者吃不到 BCrypt 开销)。 */
    fun check(
        ip: String,
        username: String,
    ) {
        val dq = failures["$ip|$username"] ?: return
        val cutoff = clock.instant().minus(WINDOW)
        synchronized(dq) { dq.removeAll { it.isBefore(cutoff) } }
        if (dq.size >= MAX_FAILURES) throw TooManyRequestsException("尝试过于频繁,请稍后再试")
    }

    fun recordFailure(
        ip: String,
        username: String,
    ) {
        failures.computeIfAbsent("$ip|$username") { ArrayDeque() }.let { dq ->
            synchronized(dq) { dq.addLast(clock.instant()) }
        }
    }

    fun reset(
        ip: String,
        username: String,
    ) {
        failures.remove("$ip|$username")
    }
}
