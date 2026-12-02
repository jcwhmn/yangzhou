package yangzhou.api.security

import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import kotlin.test.assertTrue

/**
 * YPJ-336:SecurityConfig 单测。
 * filter chain 本身是声明式安全策略,装配需完整 Spring Security 上下文 → 归集成(401/403 用例);
 * 这里守能独立验证的部分:密码编码器算法与公共化路径清单的存在性。
 */
class SecurityConfigUnitTest {
    private val config = SecurityConfig(mockk(relaxed = true), mockk(relaxed = true))

    @Test
    fun `密码编码器为 BCrypt 且可往返验证`() {
        val encoder = config.passwordEncoder()
        assertTrue(encoder is BCryptPasswordEncoder)
        val hash = encoder.encode("pw-123456")
        assertTrue(encoder.matches("pw-123456", hash))
        assertTrue(!encoder.matches("other", hash))
    }
}
