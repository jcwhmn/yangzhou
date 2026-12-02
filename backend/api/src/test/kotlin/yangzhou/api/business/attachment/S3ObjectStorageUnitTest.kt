package yangzhou.api.business.attachment

import yangzhou.api.config.AttachmentProperties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-336:S3ObjectStorage 单测。此前零单测(47 行可执行、只有集成覆盖)。
 * presign 是本地签名,断链也能跑;断 URL 形状(path-style、key、签名参数)与 TTL。
 */
class S3ObjectStorageUnitTest {
    private val props =
        AttachmentProperties(
            enabled = true,
            endpoint = "http://localhost:9000",
            region = "us-east-1",
            bucket = "yangzhou-attachments",
            accessKey = "test-key",
            secretKey = "test-secret",
        )
    private val storage = S3ObjectStorage(props)

    @Test
    fun `presignPut——path-style 且带签名与 10 分钟有效期`() {
        val url = storage.presignPut("items/1/a.png", "image/png")

        assertTrue(url.startsWith("http://localhost:9000/yangzhou-attachments/items/1/a.png?"), url)
        assertTrue(url.contains("X-Amz-Signature="), url)
        assertTrue(url.contains("X-Amz-Expires=600"), url)
        assertTrue(url.contains("X-Amz-Credential="), url)
    }

    @Test
    fun `presignGet——同 bucket 与 key,并带签名`() {
        val url = storage.presignGet("items/1/b.pdf")

        assertTrue(url.startsWith("http://localhost:9000/yangzhou-attachments/items/1/b.pdf?"), url)
        assertTrue(url.contains("X-Amz-Signature="), url)
        assertTrue(url.contains("X-Amz-Expires=600"), url)
    }

    @Test
    fun `不同 key 得到不同签名`() {
        val a = storage.presignGet("items/1/a.png")
        val b = storage.presignGet("items/1/b.png")
        assertEquals(false, a == b)
    }
}
