package yangzhou.api.security

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Nested
import org.springframework.core.env.Environment
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-448(spec 0284 §3.3):AES-256-GCM 加解密 + 启动护栏。 */
class PatCipherTest {
    private fun env(vararg profiles: String): Environment = mockk { every { activeProfiles } returns profiles }

    private fun cipher(
        key: String = "unit-test-key-material",
        vararg profiles: String,
    ) = PatCipher(key, env(*profiles))

    @Nested
    inner class encryptDecrypt {
        @Test
        fun `should roundtrip plaintext with enc_v1 prefix`() {
            val c = cipher()
            val stored = c.encrypt("ghp_secret_value")
            assertTrue(stored.startsWith(PatCipher.PREFIX))
            assertEquals("ghp_secret_value", c.decrypt(stored))
        }

        @Test
        fun `should use random nonce so identical plaintext encrypts differently`() {
            val c = cipher()
            assertTrue(c.encrypt("same") != c.encrypt("same"))
        }

        @Test
        fun `should give actionable error on wrong key or bad storage`() {
            val stored = cipher().encrypt("ghp_x")
            val wrongKey = assertFailsWith<IllegalStateException> { cipher(key = "another-key").decrypt(stored) }
            assertTrue(wrongKey.message!!.contains("YANGZHOU_PAT_ENCRYPTION_KEY"))
            assertFailsWith<IllegalStateException> { cipher().decrypt("plaintext-legacy") }
            assertFailsWith<IllegalStateException> { cipher().decrypt(PatCipher.PREFIX + "%%%not-base64%%%") }
            // 合法 base64 但载荷短于 nonce 长度 → 长度分支
            assertFailsWith<IllegalStateException> {
                cipher().decrypt(PatCipher.PREFIX + Base64.getEncoder().encodeToString(ByteArray(5)))
            }
        }
    }

    @Nested
    inner class startupGuard {
        @Test
        fun `should fail-fast on prod with missing or builtin default key`() {
            assertFailsWith<IllegalStateException> { cipher(key = "", profiles = arrayOf("prod")) }
            assertFailsWith<IllegalStateException> { cipher(key = PatCipher.DEFAULT_DEV_KEY, profiles = arrayOf("prod")) }
            assertFailsWith<IllegalStateException> { cipher(key = "", profiles = arrayOf()) }
        }

        @Test
        fun `should exempt dev and test profiles`() {
            assertEquals(1, cipher(key = PatCipher.DEFAULT_DEV_KEY, profiles = arrayOf("dev")).keyVersion)
            assertEquals(1, cipher(key = "", profiles = arrayOf("test")).keyVersion)
        }
    }
}
