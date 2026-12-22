package yangzhou.cli

import tools.jackson.module.kotlin.jacksonObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** YPJ-466(spec 0397 §3.1/§3.2):CLI 附件的纯决策面(mime 猜测 / 入参解析 / 体积文案)。 */
class AttachmentsTest {
    private val mapper = jacksonObjectMapper()

    private fun list(vararg items: Pair<String, String>) = mapper.createArrayNode().also { array ->
        items.forEach { (id, name) ->
            array.addObject().put("attachmentId", id).put("filename", name).put("sizeBytes", 1).put("contentType", "text/plain")
        }
    }

    @Test
    fun `mime 按扩展名,未知回落 octet-stream`() {
        assertEquals("image/png", mimeOf("截图.png"))
        assertEquals("image/jpeg", mimeOf("A.JPG"))
        assertEquals("application/pdf", mimeOf("spec.pdf"))
        assertEquals("application/octet-stream", mimeOf("x.unknown"))
        assertEquals("application/octet-stream", mimeOf("无扩展名"))
    }

    @Test
    fun `objectId 直配优先于文件名`() {
        val body = list("11111111-1111-1111-1111-111111111111" to "a.png", "2222" to "2222")
        assertEquals("11111111-1111-1111-1111-111111111111", pickAttachment(body, "11111111-1111-1111-1111-111111111111")["attachmentId"].asString())
    }

    @Test
    fun `文件名唯一命中`() {
        val body = list("1" to "a.png", "2" to "b.png")
        assertEquals("2", pickAttachment(body, "b.png")["attachmentId"].asString())
    }

    @Test
    fun `文件名重名不猜`() {
        val body = list("1" to "a.png", "2" to "a.png")
        val e = assertFailsWith<IllegalStateException> { pickAttachment(body, "a.png") }
        assertEquals("文件名不唯一(同名 2 条),请用 objectId:a.png", e.message)
    }

    @Test
    fun `未命中报不存在`() {
        val e = assertFailsWith<IllegalStateException> { pickAttachment(list("1" to "a.png"), "zzz.png") }
        assertEquals("附件不存在:zzz.png", e.message)
    }

    @Test
    fun `体积文案三档`() {
        assertEquals("512 B", humanSize(512))
        assertEquals("2 KB", humanSize(2048))
        assertEquals("1.5 MB", humanSize(1572864))
    }
}
