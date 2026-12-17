package yangzhou.api.business.attachment

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.config.AttachmentProperties
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Attachment
import yangzhou.persistence.Item
import yangzhou.persistence.repository.AttachmentRepository
import yangzhou.persistence.repository.ItemRepository
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** YPJ-88 单测补齐:AttachmentService(注册校验/预签名/删除容错)。 */
class AttachmentServiceUnitTest {
    private val attachments = mockk<AttachmentRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val storage = mockk<ObjectStorage>(relaxed = true)
    private val props =
        AttachmentProperties(
            enabled = true,
            endpoint = "http://localhost:9000",
            bucket = "yangzhou",
            maxSizeMb = 1,
            allowedExtensions = listOf("pdf", "png"),
        )
    private val service = AttachmentService(attachments, items, storage, props, mockk(relaxed = true))

    private val item =
        Item(id = 1L, objectId = UUID(0, 1), projectObjectId = UUID(0, 1), number = 1, title = "t", statusObjectId = UUID.randomUUID())

    @BeforeEach
    fun setup() {
        clearMocks(attachments, items, storage)
        every { items.findByObjectId(item.objectId) } returns item
    }

    @Nested
    inner class Register {
        @Test
        fun missingItemRejected() {
            every { items.findByObjectId(any()) } returns null
            assertFailsWith<NotFoundException> { service.register(UUID.randomUUID(), "a.pdf", "application/pdf", 10) }
        }

        @Test
        fun badFilenameRejected() {
            for (name in listOf("", "  ", "x".repeat(256))) {
                assertFailsWith<BadRequestException> { service.register(item.objectId, name, "application/pdf", 10) }
            }
        }

        @Test
        fun disallowedExtensionRejected() {
            assertFailsWith<BadRequestException> { service.register(item.objectId, "a.exe", "app/x", 10) }
            assertFailsWith<BadRequestException> { service.register(item.objectId, "noext", "app/x", 10) }
        }

        @Test
        fun sizeBoundsRejected() {
            // YPJ-563(spec 0327):空体积与超限分开说人话
            val empty =
                assertFailsWith<BadRequestException> { service.register(item.objectId, "a.pdf", "app", 0) }
            assertEquals("文件不能为空", empty.message)
            val over =
                assertFailsWith<BadRequestException> { service.register(item.objectId, "a.pdf", "app", 1024 * 1024 + 1) }
            assertContains(over.message ?: "", "文件大小超限")
        }

        // YPJ-565(spec 0334):白名单与上限可配——新类型在列表内即放行
        @Test
        fun newTypeAcceptedWhenWhitelisted() {
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            val svc =
                AttachmentService(
                    attachments,
                    items,
                    storage,
                    props.copy(allowedExtensions = props.allowedExtensions + "json"),
                    mockk(relaxed = true),
                )
            svc.register(item.objectId, "抄摘.JSON", "application/json", 1024)
            verify { attachments.save(withArg { assertEquals("抄摘.JSON", it.filename) }) }
        }

        @Test
        fun sizeLimitInclusiveAtBoundary() {
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            // > 比较:恰等于上限放行,多 1 字节拒(文案插值 maxSizeMb)
            service.register(item.objectId, "a.pdf", "app", propLimitBytes())
            val over =
                assertFailsWith<BadRequestException> {
                    service.register(item.objectId, "a.pdf", "app", propLimitBytes() + 1)
                }
            assertContains(over.message ?: "", "最大 1MB")
        }

        private fun propLimitBytes(): Long = props.maxSizeMb * 1024 * 1024

        @Test
        fun keySanitizedAndPresigned() {
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            every { storage.presignPut(any(), any()) } returns "http://put"
            val dto = service.register(item.objectId, "..a/b\\c.PDF", "application/pdf", 100)
            assertEquals("..a/b\\c.PDF", dto.filename) // 原名保留
            verify { storage.presignPut(withArg { assertTrue(it.endsWith("a_b_c.PDF")) }, "application/pdf") }
            verify { attachments.save(withArg { assertEquals(100, it.sizeBytes) }) }
        }

        @Test
        fun `clipboard generic name rewritten to readable name (spec 0323)`() {
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            every { storage.presignPut(any(), any()) } returns "http://put"
            val dto = service.register(item.objectId, "image.PNG", "image/png", 100)
            assertTrue(dto.filename.matches(Regex("截图-\\d{8}-\\d{6}-[0-9a-f]{4}\\.png")), dto.filename)
            verify { attachments.save(withArg { assertEquals(dto.filename, it.filename) }) }
        }

        @Test
        fun `two generic rewrites in same second differ by short code (spec 0323)`() {
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            every { storage.presignPut(any(), any()) } returns "http://put"
            val a = service.register(item.objectId, "image.png", "image/png", 1)
            val b = service.register(item.objectId, "image.png", "image/png", 1)
            org.junit.jupiter.api.Assertions.assertNotEquals(a.filename, b.filename)
        }
    }

    @Nested
    inner class ListAttachments {
        @Test
        fun mappedRows() {
            val row =
                Attachment(
                    id = 1L,
                    objectId = UUID(0, 1),
                    itemObjectId = UUID(0, 1),
                    filename = "a.pdf",
                    contentType = "application/pdf",
                    sizeBytes = 9,
                    objectKey = "k",
                )
            every { attachments.findByItemObjectId(UUID(0, 1)) } returns listOf(row)
            val dtos = service.list(item.objectId)
            assertEquals(1, dtos.size)
            assertEquals("a.pdf", dtos[0].filename)
        }
    }

    @Nested
    inner class DownloadAndDelete {
        private val row =
            Attachment(
                id = 1L,
                objectId = UUID(0, 1),
                itemObjectId = UUID(0, 1),
                filename = "a.pdf",
                contentType = "p",
                sizeBytes = 9,
                objectKey = "k1",
            )

        @BeforeEach
        fun stubRow() {
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
        }

        @Test
        fun downloadPresignsGet() {
            every { storage.presignGet("k1") } returns "http://get"
            assertEquals("http://get", service.downloadUrl(item.objectId, row.objectId).downloadUrl)
        }

        @Test
        fun crossItemAttachmentIs404() {
            val other = item.copy(id = 2L, objectId = UUID(0, 2))
            every { items.findByObjectId(other.objectId) } returns other
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 2)) } returns null
            assertFailsWith<NotFoundException> { service.downloadUrl(other.objectId, row.objectId) }
        }

        @Test
        fun s3DeleteFailureDoesNotBreakRowDelete() {
            every { storage.delete("k1") } throws RuntimeException("s3 down")
            service.delete(item.objectId, row.objectId) // 行删成功,S3 失败仅 WARN
            verify { attachments.delete(row) }
        }

        @Test
        fun `delete also removes thumbnail object when present`() {
            val row = aRow(thumbnailKey = "attachments/x/thumbnail-img.png")
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
            service.delete(item.objectId, row.objectId)
            verify {
                storage.delete(row.objectKey)
                storage.delete(row.thumbnailKey!!)
            }
        }
    }

    private fun aRow(
        filename: String = "img.png",
        contentType: String = "image/png",
        thumbnailKey: String? = null,
    ): Attachment = Attachment(
        id = 1L,
        objectId = UUID(0, 1),
        itemObjectId = UUID(0, 1),
        filename = filename,
        contentType = contentType,
        sizeBytes = 9,
        objectKey = "attachments/x/$filename",
        thumbnailKey = thumbnailKey,
    )

    private fun aPngBytes(w: Int = 64, h: Int = 32): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        ByteArrayOutputStream().use { out ->
            ImageIO.write(img, "png", out)
            return out.toByteArray()
        }
    }

    @Nested
    inner class ScaleToMaxSide {
        @Test
        fun `small image stays unenlarged`() {
            val out = AttachmentService.scaleToMaxSide(BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB), 256)
            assertEquals(64, out.width)
            assertEquals(32, out.height)
        }

        @Test
        fun `large image scales keeping aspect`() {
            val out = AttachmentService.scaleToMaxSide(BufferedImage(1024, 512, BufferedImage.TYPE_INT_RGB), 256)
            assertEquals(256, out.width)
            assertEquals(128, out.height)
        }

        @Test
        fun `portrait scales by height`() {
            val out = AttachmentService.scaleToMaxSide(BufferedImage(100, 512, BufferedImage.TYPE_INT_RGB), 256)
            assertEquals(50, out.width)
            assertEquals(256, out.height)
        }

        @Test
        fun `empty image rejected`() {
            assertFailsWith<IllegalArgumentException> { AttachmentService.scaleToMaxSide(BufferedImage(0, 0, BufferedImage.TYPE_INT_RGB), 256) }
        }
    }

    @Nested
    inner class GenerateThumbnail {
        private val row = aRow()

        @BeforeEach
        fun stubRow() {
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
        }

        @Test
        fun `non-image contentType rejected`() {
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns aRow(filename = "a.pdf", contentType = "application/pdf")
            assertFailsWith<BadRequestException> { service.generateThumbnail(item.objectId, row.objectId) }
        }

        @Test
        fun `unparsable bytes rejected`() {
            every { storage.get(any()) } returns "not an image".toByteArray()
            assertFailsWith<BadRequestException> { service.generateThumbnail(item.objectId, row.objectId) }
        }

        @Test
        fun `success scales writes and saves thumbnail key`() {
            every { storage.get(row.objectKey) } returns aPngBytes(1024, 512)
            every { storage.presignGet(any()) } returns "http://thumb"
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            val dto = service.generateThumbnail(item.objectId, row.objectId)
            assertEquals("http://thumb", dto.thumbnailUrl)
            verify {
                storage.put(withArg { assertTrue(it.contains("thumbnail-")) }, withArg { assertTrue(it.isNotEmpty()) }, "image/png")
                attachments.save(withArg { assertEquals("attachments/x/thumbnail-img.png", it.thumbnailKey) })
            }
        }

        @Test
        fun `ext whitelist matches when contentType is generic`() {
            val row = aRow(filename = "b.png", contentType = "application/octet-stream")
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
            every { storage.get(row.objectKey) } returns aPngBytes()
            every { storage.presignGet(any()) } returns "http://thumb"
            every { attachments.save(any()) } answers { firstArg<Attachment>() }
            service.generateThumbnail(item.objectId, row.objectId) // 走扩展名白名单分支,不抛
            verify { storage.put(any(), any(), "image/png") }
        }

        @Test
        fun `storage write failure is 400`() {
            every { storage.get(row.objectKey) } returns aPngBytes()
            every { storage.put(any(), any(), any()) } throws RuntimeException("s3 full")
            assertFailsWith<BadRequestException> { service.generateThumbnail(item.objectId, row.objectId) }
        }
    }

    @Nested
    inner class ThumbnailUrl {
        @Test
        fun `missing thumbnail is 404`() {
            val row = aRow()
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
            assertFailsWith<NotFoundException> { service.thumbnailUrl(item.objectId, row.objectId) }
        }

        @Test
        fun `presigns existing thumbnail key`() {
            val row = aRow(thumbnailKey = "attachments/x/thumbnail-img.png")
            every { attachments.findByObjectIdAndItemObjectId(row.objectId, UUID(0, 1)) } returns row
            every { storage.presignGet(row.thumbnailKey!!) } returns "http://thumb"
            assertEquals("http://thumb", service.thumbnailUrl(item.objectId, row.objectId).thumbnailUrl)
        }
    }
}
