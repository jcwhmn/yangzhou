package yangzhou.api.business.auth

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.error.TooManyRequestsException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** YPJ-450:LoginRateLimiter 滑动窗口纯单测(fixed clock);AuthService 侧联动在 AuthServiceUnitTest verify。 */
class LoginRateLimiterUnitTest {
    private val clock = mockk<Clock>()
    private var now = Instant.parse("2026-01-01T00:00:00Z")
    private val limiter = LoginRateLimiter(clock)

    @BeforeEach
    fun setup() {
        clearMocks(clock)
        every { clock.instant() } answers { now }
    }

    @Test
    fun `ten failures then check rejects 429`() {
        repeat(10) { limiter.recordFailure("ip", "u") }
        now = now.plusSeconds(1)
        assertFailsWith<TooManyRequestsException> { limiter.check("ip", "u") }
    }

    @Test
    fun `nine failures still pass`() {
        repeat(9) { limiter.recordFailure("ip", "u") }
        limiter.check("ip", "u")
    }

    @Test
    fun `failures outside window expire`() {
        repeat(10) { limiter.recordFailure("ip", "u") }
        now = now.plus(LoginRateLimiter.WINDOW).plusSeconds(1)
        limiter.check("ip", "u")
    }

    @Test
    fun `sliding window partial expiry`() {
        repeat(6) { limiter.recordFailure("ip", "u") }
        now = now.plusSeconds(240) // +4min:旧 6 个仍在窗口内
        repeat(4) { limiter.recordFailure("ip", "u") } // 6+4=10 → 429
        assertFailsWith<TooManyRequestsException> { limiter.check("ip", "u") }
        now = now.plusSeconds(120) // 最早的 6 个(4+2=6min 前)已出窗
        limiter.check("ip", "u") // 只剩 4 个在窗 → 放行
    }

    @Test
    fun `reset clears counter`() {
        repeat(10) { limiter.recordFailure("ip", "u") }
        limiter.reset("ip", "u")
        limiter.check("ip", "u")
    }

    @Test
    fun `different username or ip independent`() {
        repeat(10) { limiter.recordFailure("ip", "u1") }
        limiter.check("ip", "u2")
        limiter.check("ip2", "u1")
        assertFailsWith<TooManyRequestsException> { limiter.check("ip", "u1") }
    }

    @Test
    fun `window is five minutes`() {
        // 票面决策 10 次/5 分钟;常量被服务层依赖,防误改
        assert(10 == LoginRateLimiter.MAX_FAILURES)
        assert(Duration.ofMinutes(5) == LoginRateLimiter.WINDOW)
    }
}
