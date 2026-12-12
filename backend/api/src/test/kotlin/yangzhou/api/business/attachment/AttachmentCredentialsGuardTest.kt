package yangzhou.api.business.attachment

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Nested
import org.springframework.core.env.Environment
import yangzhou.api.config.AttachmentProperties
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** YPJ-447(spec 0284 §3.7):prod 附件凭据护栏——缺失/内置默认启动即拒,dev/test 豁免,disabled 不校验。 */
class AttachmentCredentialsGuardTest {
    private fun props(
        enabled: Boolean = true,
        accessKey: String = "",
        secretKey: String = "",
    ) = AttachmentProperties(enabled = enabled, endpoint = "http://localhost:9000", bucket = "b", accessKey = accessKey, secretKey = secretKey)

    @Nested
    inner class requireExplicitAttachmentCredentials {
        @Test
        fun `should fail-fast on prod when keys blank or builtin default`() {
            assertFailsWith<IllegalStateException> { requireExplicitAttachmentCredentials(listOf("prod"), props()) }
            assertFailsWith<IllegalStateException> {
                requireExplicitAttachmentCredentials(listOf("prod"), props(accessKey = "rustfsadmin", secretKey = "rustfsadmin"))
            }
            assertFailsWith<IllegalStateException> {
                requireExplicitAttachmentCredentials(emptyList(), props(secretKey = "k")) // accessKey 缺
            }
        }

        @Test
        fun `should pass on prod with explicit keys and on dev test or disabled`() {
            requireExplicitAttachmentCredentials(listOf("prod"), props(accessKey = "real", secretKey = "real"))
            requireExplicitAttachmentCredentials(listOf("dev"), props(accessKey = "rustfsadmin", secretKey = "rustfsadmin"))
            requireExplicitAttachmentCredentials(listOf("test"), props()) // 缺省在 test 豁免
            requireExplicitAttachmentCredentials(listOf("prod"), props(enabled = false)) // disabled 不校验
        }
    }

    /** 调用点断言:bean 方法必须真调护栏——删调用不会让上面两例变红(安全护栏不容静默失效)。 */
    @Nested
    inner class s3ObjectStorage {
        private fun env(vararg profiles: String): Environment =
            mockk { every { activeProfiles } returns profiles }

        @Test
        fun `should reject prod and build dev when wired via config`() {
            assertFailsWith<IllegalStateException> { AttachmentConfig().s3ObjectStorage(props(), env("prod")) }
            AttachmentConfig().s3ObjectStorage(props(accessKey = "rustfsadmin", secretKey = "rustfsadmin"), env("dev"))
        }
    }
}
