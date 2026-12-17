package yangzhou.api.config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class AttachmentPropertiesTest {

    @Test
    fun `缺省构造 AttachmentProperties 取默认值`() {
        val x = AttachmentProperties()
        assertFalse(x.enabled)
        assertEquals("", x.endpoint)
        assertEquals("us-east-1", x.region)
        assertEquals("", x.bucket)
        assertEquals("", x.accessKey)
        assertEquals("", x.secretKey)
        assertEquals(128, x.maxSizeMb)
        assertEquals(
            listOf(
                "pdf", "png", "jpg", "jpeg", "gif", "webp", "txt", "md", "csv", "xlsx", "docx", "pptx", "zip",
                "log", "json", "jsonl", "yaml", "yml", "sh", "py", "js", "ts", "xml",
            ),
            x.allowedExtensions,
        )
    }

    @Test
    fun `全量构造 AttachmentProperties 逐字段赋值`() {
        val x = AttachmentProperties(
            enabled = true,
            endpoint = "s",
            region = "s",
            bucket = "s",
            accessKey = "s",
            secretKey = "s",
            maxSizeMb = 7L,
            allowedExtensions = listOf("s"),
        )
        assertEquals(true, x.enabled)
        assertEquals("s", x.endpoint)
        assertEquals("s", x.region)
        assertEquals("s", x.bucket)
        assertEquals("s", x.accessKey)
        assertEquals("s", x.secretKey)
        assertEquals(7L, x.maxSizeMb)
        assertEquals(listOf("s"), x.allowedExtensions)
    }
}
