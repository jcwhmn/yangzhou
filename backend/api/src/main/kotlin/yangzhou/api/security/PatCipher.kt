package yangzhou.api.security

import org.springframework.beans.factory.annotation.Value
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * YPJ-448(spec 0284 §3.3):workspace PAT AES-256-GCM 加密落库。
 * 存储格式 `enc_v1:<base64(nonce||ciphertext+tag)>`,12 字节随机 nonce,密文含 tag。
 * 密钥:env 任意字符串经 SHA-256 派生 AES-256;非 dev/test 缺失或内置默认 → 启动即拒(对齐 JWT 护栏,YPJ-117)。
 */
@Component
class PatCipher(
    @Value("\${yangzhou.pat.encryption-key}") private val keyMaterial: String,
    profiles: Environment,
) {
    init {
        if (profiles.activeProfiles.none { it == "test" || it == "dev" } &&
            (keyMaterial.isBlank() || keyMaterial == DEFAULT_DEV_KEY)
        ) {
            throw IllegalStateException("检测到 PAT 加密密钥缺失或内置默认值:请设置 YANGZHOU_PAT_ENCRYPTION_KEY(test/dev profile 豁免)")
        }
    }

    /** 当前加密版本;轮换 = 新 key + 版本递增,旧版本行按需重写(流程归后续票)。 */
    val keyVersion: Int = 1

    private val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(keyMaterial.toByteArray()), "AES")

    fun encrypt(plain: String): String {
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        val sealed = cipher.doFinal(plain.toByteArray())
        return PREFIX + Base64.getEncoder().encodeToString(nonce + sealed)
    }

    fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) {
            throw IllegalStateException("PAT 存储格式未知(非 $PREFIX 前缀):存量迁移未完成或存储已损坏")
        }
        val bytes =
            try {
                Base64.getDecoder().decode(stored.removePrefix(PREFIX))
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("PAT 密文 base64 解码失败:存储已损坏", e)
            }
        if (bytes.size <= NONCE_BYTES) throw IllegalStateException("PAT 密文长度非法:存储已损坏")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, NONCE_BYTES)))
        return try {
            String(cipher.doFinal(bytes.copyOfRange(NONCE_BYTES, bytes.size)))
        } catch (e: AEADBadTagException) {
            throw IllegalStateException("PAT 解密失败:YANGZHOU_PAT_ENCRYPTION_KEY 与加密存储时不一致(密钥丢失/已轮换?)", e)
        }
    }

    companion object {
        const val PREFIX = "enc_v1:"
        const val DEFAULT_DEV_KEY = "yangzhou-dev-pat-key-0123456789abcdef"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val NONCE_BYTES = 12
    }
}
