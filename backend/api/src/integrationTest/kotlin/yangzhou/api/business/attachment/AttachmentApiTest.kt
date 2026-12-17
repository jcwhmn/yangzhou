package yangzhou.api.business.attachment

import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** YPJ-50:附件端点黑盒(fake storage seam + Testcontainers 真 DB;presign 参数断言在 fake)。fake 在单测侧 FakeObjectStorage.kt,集成 classpath 复用。 */
@Import(FakeStorageConfig::class)
class AttachmentApiTest : AbstractApiTest() {
    @Autowired
    lateinit var fake: FakeObjectStorage

    private lateinit var authed: RestTestClient

    @BeforeEach
    fun resetFake() {
        fake.puts.clear()
        fake.gets.clear()
        fake.deletes.clear() // fake 不随 cleanDatabase 复位;别依赖用例序
    }

    private fun setup(): String {
        authed = bootstrapAndAuth()
        createProject(authed, "CHE")
        return createItem(authed, "CHE", "x")["itemId"].asText()
    }

    @Test
    fun `注册——落行并返回上传 URL——列表——下载 URL——删除`() {
        val itemId = setup()

        val created =
            json.readTree(
                authed
                    .post()
                    .uri("/api/items/$itemId/attachments")
                    .body(mapOf("filename" to "报告.pdf", "contentType" to "application/pdf", "sizeBytes" to 1024))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(1, fake.puts.size)
        assertEquals("application/pdf", fake.puts[0].second)
        assertContains(fake.puts[0].first, "报告.pdf")
        assertEquals("http://fake/put/${fake.puts[0].first}", created["uploadUrl"].asText())

        val rows = jdbc.queryForList("select filename, size_bytes, object_key from attachment")
        assertEquals(1, rows.size)
        assertEquals("报告.pdf", rows[0]["filename"])
        assertEquals(rows[0]["object_key"], fake.puts[0].first)

        val list =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/attachments")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(1, list.size())
        assertEquals("报告.pdf", list[0]["filename"].asText())

        val objectId = created["attachmentId"].asText()
        val dl =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/attachments/$objectId/download-url")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("http://fake/get/${fake.puts[0].first}", dl["downloadUrl"].asText())

        authed
            .delete()
            .uri("/api/items/$itemId/attachments/$objectId")
            .exchange()
            .expectStatus()
            .isNoContent()
        assertEquals(1, fake.deletes.size)
        assertEquals(0, jdbc.queryForList("select id from attachment").size)
    }

    @Test
    fun `规范引用 URL——302 到 presigned,不存在 = 404——spec 0324`() {
        val itemId = setup()

        val created =
            json.readTree(
                authed
                    .post()
                    .uri("/api/items/$itemId/attachments")
                    .body(mapOf("filename" to "shot.png", "contentType" to "image/png", "sizeBytes" to 10))
                    .exchange()
                    .expectStatus()
                    .isCreated()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        val objectId = created["attachmentId"].asText()

        val result =
            authed
                .get()
                .uri("/api/items/$itemId/attachments/$objectId")
                .exchange()
                .expectStatus()
                .isFound()
                .expectBody(Void::class.java)
                .returnResult()
        assertEquals("http://fake/get/${fake.puts[0].first}", result.responseHeaders.location!!.toString())

        val unknown = UUID.randomUUID()
        authed
            .get()
            .uri("/api/items/$itemId/attachments/$unknown")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    @Test
    fun `负例——404 未知 item 与未知附件、400 超限与非法扩展`() {
        val itemId = setup()
        val unknown = UUID.randomUUID().toString()

        authed
            .post()
            .uri("/api/items/$unknown/attachments")
            .body(mapOf("filename" to "a.pdf", "contentType" to "application/pdf", "sizeBytes" to 1))
            .exchange()
            .expectStatus()
            .isNotFound()

        authed
            .post()
            .uri("/api/items/$itemId/attachments")
            .body(mapOf("filename" to "big.pdf", "contentType" to "application/pdf", "sizeBytes" to 999_999_999_999L))
            .exchange()
            .expectStatus()
            .isEqualTo(400)

        // YPJ-563(spec 0327):空文件不再被 Bean Validation 拦成笼统话,service 给明确文案
        val emptyMsg =
            authed
                .post()
                .uri("/api/items/$itemId/attachments")
                .body(mapOf("filename" to "empty.pdf", "contentType" to "application/pdf", "sizeBytes" to 0))
                .exchange()
                .expectStatus()
                .isEqualTo(400)
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        assertContains(emptyMsg, "文件不能为空")

        authed
            .post()
            .uri("/api/items/$itemId/attachments")
            .body(mapOf("filename" to "virus.exe", "contentType" to "application/x-msdownload", "sizeBytes" to 1))
            .exchange()
            .expectStatus()
            .isEqualTo(400)
        assertEquals(0, fake.puts.size)

        authed
            .get()
            .uri("/api/items/$itemId/attachments/$unknown/download-url")
            .exchange()
            .expectStatus()
            .isNotFound()
    }

    /** spec 0320:生成一张真 PNG 的字节(集成侧无需 mockk,直接 ImageIO 编码)。 */
    private fun pngBytes(w: Int = 1024, h: Int = 512): ByteArray {
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    private fun registerAttachment(itemId: String, filename: String, contentType: String): String = json
        .readTree(
            authed
                .post()
                .uri("/api/items/$itemId/attachments")
                .body(mapOf("filename" to filename, "contentType" to contentType, "sizeBytes" to pngBytes().size))
                .exchange()
                .expectStatus()
                .isCreated()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!,
        )["attachmentId"].asText()

    @Test
    fun `YPJ-512 finalize 生成缩略图落 key 并返回 URL thumbnail-url 回读 非图400 未生成404`() {
        val itemId = setup()
        val imgId = registerAttachment(itemId, "截图.png", "image/png")
        val pdfId = registerAttachment(itemId, "报告.pdf", "application/pdf")

        // 未生成先取 → 404(list 里 hasThumbnail=false)
        authed
            .get()
            .uri("/api/items/$itemId/attachments/$imgId/thumbnail-url")
            .exchange()
            .expectStatus()
            .isNotFound()

        // 非图片 → 400
        authed
            .post()
            .uri("/api/items/$itemId/attachments/$pdfId/thumbnail")
            .exchange()
            .expectStatus()
            .isEqualTo(400)

        // 伪造原图字节后 finalize:fake.objects 供 get 读回
        fake.objects[fake.puts[0].first] = pngBytes()
        val gen =
            json.readTree(
                authed
                    .post()
                    .uri("/api/items/$itemId/attachments/$imgId/thumbnail")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(1, fake.bytePuts.size)
        assertContains(fake.bytePuts[0].first, "thumbnail-")
        assertEquals("image/png", fake.bytePuts[0].second)
        assertContains(gen["thumbnailUrl"].asText(), fake.bytePuts[0].first)

        // 库内 thumbnail_key 落值,list hasThumbnail=true
        assertEquals(fake.bytePuts[0].first, jdbc.queryForList("select thumbnail_key from attachment where object_id = ?::uuid", imgId)[0]["thumbnail_key"])
        val list =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/attachments")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals(true, list.find { it["attachmentId"].asText() == imgId }!!["hasThumbnail"].asBoolean())
        assertEquals(false, list.find { it["attachmentId"].asText() == pdfId }!!["hasThumbnail"].asBoolean())

        // 回读 presign
        val url =
            json.readTree(
                authed
                    .get()
                    .uri("/api/items/$itemId/attachments/$imgId/thumbnail-url")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String::class.java)
                    .returnResult()
                    .responseBody!!,
            )
        assertEquals("http://fake/get/${fake.bytePuts[0].first}", url["thumbnailUrl"].asText())
    }
}
