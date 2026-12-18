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
    private val config = SecurityConfig(mockk(relaxed = true), mockk(relaxed = true), docsPublic = true)

    @Test
    fun `密码编码器为 BCrypt 且可往返验证`() {
        val encoder = config.passwordEncoder()
        assertTrue(encoder is BCryptPasswordEncoder)
        val hash = encoder.encode("pw-123456")
        assertTrue(encoder.matches("pw-123456", hash))
        assertTrue(!encoder.matches("other", hash))
    }

    @Test
    fun `文档公开时 permitAll 含 scalar 与 api-docs`() {
        val paths = SecurityConfig.permitAllPaths(docsPublic = true)
        assertTrue(paths.contains("/scalar/**"))
        assertTrue(paths.contains("/v3/api-docs/**"))
        assertTrue(paths.contains("/api/version"))
    }

    @Test
    fun `prod 关闭文档时 permitAll 不含 scalar 与 api-docs`() {
        // YPJ-451(spec 0284 §3.6):prod 行为由 yml(yangzhou.security.docs-public=false)+ 本纯函数保证;
        // prod-profile 全链路集成不在此展开(启动一个 prod context 成本高,等价于同函数分支)
        val paths = SecurityConfig.permitAllPaths(docsPublic = false)
        assertTrue(!paths.contains("/scalar/**"))
        assertTrue(!paths.contains("/v3/api-docs/**"))
        assertTrue(paths.contains("/api/version")) // 健康检查依赖,保持公开
    }

    @Test
    fun `指标端点不经 JWT(YPJ-430)`() {
        // 独立管理端口也走本链(Boot 4 实测 401)→ 白名单必须有 /actuator/**,否则 Prometheus 抓不到
        assertTrue(SecurityConfig.permitAllPaths(docsPublic = false).contains("/actuator/**"))
    }
}
