package yangzhou.api.business.auth

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.error.TooManyRequestsException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-450/467:滑动窗口纯单测(fixed clock);各端点侧联动在各自 Service 单测 verify。 */
class RateLimiterUnitTest {
    private val clock = mockk<Clock>()
    private var now = Instant.parse("2026-01-01T00:00:00Z")
    private val limiter = RateLimiter(clock)
    private val limit = RateLimiter.LOGIN

    @BeforeEach
    fun setup() {
        clearMocks(clock)
        every { clock.instant() } answers { now }
    }

    @Nested
    inner class check {
        @Test
        fun `ten failures then check rejects 429`() {
            repeat(10) { limiter.record("ip|u") }
            now = now.plusSeconds(1)
            assertFailsWith<TooManyRequestsException> { limiter.check("ip|u", limit) }
        }

        @Test
        fun `nine failures still pass`() {
            repeat(9) { limiter.record("ip|u") }
            limiter.check("ip|u", limit)
        }

        @Test
        fun `failures outside window expire`() {
            repeat(10) { limiter.record("ip|u") }
            now = now.plus(limit.window).plusSeconds(1)
            limiter.check("ip|u", limit)
        }

        @Test
        fun `sliding window partial expiry`() {
            repeat(6) { limiter.record("ip|u") }
            now = now.plusSeconds(240) // +4min:旧 6 个仍在窗口内
            repeat(4) { limiter.record("ip|u") } // 6+4=10 → 429
            assertFailsWith<TooManyRequestsException> { limiter.check("ip|u", limit) }
            now = now.plusSeconds(120) // 最早的 6 个(4+2=6min 前)已出窗
            limiter.check("ip|u", limit) // 只剩 4 个在窗 → 放行
        }

        @Test
        fun `different key independent`() {
            repeat(10) { limiter.record("ip|u1") }
            limiter.check("ip|u2", limit)
            limiter.check("ip2|u1", limit)
            assertFailsWith<TooManyRequestsException> { limiter.check("ip|u1", limit) }
        }

        @Test
        fun `window follows the bucket passed in`() {
            // 同一 key 用不同桶:邀请桶 20 次/小时,登录桶 10 次/5 分钟
            repeat(10) { limiter.record("lead") }
            limiter.check("lead", RateLimiter.INVITE_CREATE)
            assertFailsWith<TooManyRequestsException> { limiter.check("lead", RateLimiter.LOGIN) }
        }
    }

    @Nested
    inner class reset {
        @Test
        fun `reset clears counter`() {
            repeat(10) { limiter.record("ip|u") }
            limiter.reset("ip|u")
            limiter.check("ip|u", limit)
        }
    }

    @Nested
    inner class buckets {
        @Test
        fun `constants match ticket decisions and stay in one place`() {
            // 常量集中此处,防各端点语义分叉(YPJ-467 票面要求)
            assertEquals(RateLimit(10, Duration.ofMinutes(5)), RateLimiter.LOGIN)
            assertEquals(RateLimit(10, Duration.ofMinutes(5)), RateLimiter.REGISTER)
            assertEquals(RateLimit(10, Duration.ofMinutes(5)), RateLimiter.PASSWORD_CHANGE)
            assertEquals(RateLimit(20, Duration.ofHours(1)), RateLimiter.INVITE_CREATE)
        }
    }
}
