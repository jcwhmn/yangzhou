package yangzhou.api.business.attachment

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.config.AttachmentProperties
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Attachment
import yangzhou.persistence.repository.AttachmentRepository
import yangzhou.persistence.repository.ItemRepository
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.imageio.ImageIO

/** YPJ-50:附件注册/列表/下载 URL/删除;校验(大小/扩展名)在此,字节不走后端。 */
@Service
class AttachmentService(
    private val attachments: AttachmentRepository,
    private val items: ItemRepository,
    private val storage: ObjectStorage,
    private val props: AttachmentProperties,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
) {
    private val log = LoggerFactory.getLogger(AttachmentService::class.java)

    @Transactional
    fun register(
        itemObjectId: UUID,
        filename: String,
        contentType: String,
        sizeBytes: Long,
    ): AttachmentUploadedResponse {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级作业
        val name = filename.trim()
        if (name.isEmpty() || name.length > 255) throw BadRequestException("文件名非法")
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty() || ext !in props.allowedExtensions) {
            throw BadRequestException("不允许的文件类型")
        }
        if (sizeBytes <= 0) throw BadRequestException("文件不能为空") // YPJ-563(spec 0327):空/负体积与超限分开说人话
        if (sizeBytes > props.maxSizeMb * 1024 * 1024) {
            throw BadRequestException("文件大小超限(最大 ${props.maxSizeMb}MB)")
        }
        val objectId = UUID.randomUUID()
        // YPJ-554(spec 0323):剪贴板通用名(image.png 等)→ 可读名「截图-时间戳-短码」,短码取 objectId 前 4 位防同秒连贴冲突;真名不动
        val displayName =
            if (name.lowercase() in CLIPBOARD_GENERIC_NAMES) {
                val ts =
                    java.time.format.DateTimeFormatter
                        .ofPattern("yyyyMMdd-HHmmss")
                        .withZone(java.time.ZoneId.systemDefault())
                        .format(java.time.Instant.now())
                "截图-$ts-${objectId.toString().take(4)}.$ext"
            } else {
                name
            }
        val key = "attachments/$objectId/${displayName.replace(Regex("[/\\\\]"), "_").trim('.')}"
        val entity =
            attachments.save(
                Attachment(
                    objectId = objectId,
                    itemObjectId = item.objectId!!,
                    filename = displayName,
                    contentType = contentType,
                    sizeBytes = sizeBytes,
                    objectKey = key,
                ),
            )
        return AttachmentUploadedResponse(
            attachmentId = entity.objectId,
            filename = displayName,
            contentType = contentType,
            sizeBytes = sizeBytes,
            uploadUrl = storage.presignPut(key, contentType),
        )
    }

    @Transactional(readOnly = true)
    fun list(itemObjectId: UUID): List<AttachmentResponse> {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        return attachments.findByItemObjectId(item.objectId!!).map { it.toResponse() }
    }

    @Transactional(readOnly = true)
    fun downloadUrl(
        itemObjectId: UUID,
        attachmentObjectId: UUID,
    ): AttachmentDownloadResponse {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        val row = requireRow(itemObjectId, attachmentObjectId)
        return AttachmentDownloadResponse(downloadUrl = storage.presignGet(row.objectKey))
    }

    /** YPJ-512(spec 0320):读原图字节 → 缩放 → 写缩略对象 → 回写 thumbnail_key;幂等(重复调 = 重生成覆盖)。 */
    @Transactional
    fun generateThumbnail(
        itemObjectId: UUID,
        attachmentObjectId: UUID,
    ): AttachmentThumbnailResponse {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级内容操作
        val row = requireRow(itemObjectId, attachmentObjectId)
        val ext = row.filename.substringAfterLast('.', "").lowercase()
        if (row.contentType !in THUMBNAILABLE_TYPES && ext !in THUMBNAILABLE_EXTS) {
            throw BadRequestException("仅图片附件可生成缩略图")
        }
        val source =
            runCatching { ImageIO.read(ByteArrayInputStream(storage.get(row.objectKey))) }
                .getOrElse { throw BadRequestException("缩略图生成失败") }
                ?: throw BadRequestException("缩略图生成失败")
        val scaled = scaleToMaxSide(source, THUMBNAIL_MAX_SIDE)
        val bytes =
            ByteArrayOutputStream().use { out ->
                ImageIO.write(scaled, "png", out)
                out.toByteArray()
            }
        val key = thumbnailKeyOf(row.objectKey)
        runCatching { storage.put(key, bytes, "image/png") }
            .onFailure { log.warn("缩略图写入存储失败: {}: {}", key, it.message) }
            .getOrElse { throw BadRequestException("缩略图生成失败") }
        attachments.save(row.copy(thumbnailKey = key))
        return AttachmentThumbnailResponse(thumbnailUrl = storage.presignGet(key))
    }

    /** YPJ-512(spec 0320):presign 现成缩略对象;未生成 = 404(与 download-url 同型)。 */
    @Transactional(readOnly = true)
    fun thumbnailUrl(
        itemObjectId: UUID,
        attachmentObjectId: UUID,
    ): AttachmentThumbnailResponse {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        val row = requireRow(itemObjectId, attachmentObjectId)
        val key = row.thumbnailKey ?: throw NotFoundException("缩略图不存在")
        return AttachmentThumbnailResponse(thumbnailUrl = storage.presignGet(key))
    }

    @Transactional
    fun delete(
        itemObjectId: UUID,
        attachmentObjectId: UUID,
    ) {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10 松读(spec 0182 开放决策 3):item 级内容操作
        val row = requireRow(itemObjectId, attachmentObjectId)
        attachments.delete(row)
        runCatching { storage.delete(row.objectKey) }
            .onFailure { log.warn("S3 对象删除失败(附件行已删): {}: {}", row.objectKey, it.message) }
        // spec 0320:缩略对象 best-effort 联动删,与原图同口径
        row.thumbnailKey?.let {
            runCatching { storage.delete(it) }
                .onFailure { log.warn("S3 缩略对象删除失败(附件行已删): {}: {}", it, it.message) }
        }
    }

    private fun requireRow(
        itemObjectId: UUID,
        attachmentObjectId: UUID,
    ): Attachment {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        return attachments.findByObjectIdAndItemObjectId(attachmentObjectId, item.objectId!!)
            ?: throw NotFoundException("附件不存在")
    }

    private fun Attachment.toResponse() = AttachmentResponse(
        attachmentId = objectId,
        filename = filename,
        contentType = contentType,
        sizeBytes = sizeBytes,
        hasThumbnail = thumbnailKey != null,
    )

    private fun thumbnailKeyOf(objectKey: String): String = objectKey.substringBeforeLast('/') + "/thumbnail-" + objectKey.substringAfterLast('/')

    internal companion object {
        /** spec 0323:浏览器剪贴板粘贴截图的默认文件名(大小写不敏感)。 */
        internal val CLIPBOARD_GENERIC_NAMES =
            setOf("image.png", "image.jpg", "image.jpeg", "image.gif", "image.webp")

        /** spec 0320:缩略图最大边长(px);只缩小不放大。 */
        internal const val THUMBNAIL_MAX_SIDE = 256

        /** spec 0320:可生成缩略的图片类型(白名单,与 properties.allowedExtensions 的图片子集一致)。 */
        internal val THUMBNAILABLE_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")
        internal val THUMBNAILABLE_EXTS = setOf("png", "jpg", "jpeg", "gif", "webp")

        /** 双线性缩放到最大边 ≤ maxSide,保比不放大;ARGB 保透明。 */
        internal fun scaleToMaxSide(
            source: BufferedImage,
            maxSide: Int,
        ): BufferedImage {
            val w = source.width
            val h = source.height
            require(w > 0 && h > 0) { "空图片" }
            val scale = minOf(1.0, maxSide.toDouble() / maxOf(w, h))
            val tw = maxOf(1, (w * scale).toInt())
            val th = maxOf(1, (h * scale).toInt())
            val target = BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB)
            val g = target.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(source, 0, 0, tw, th, null)
            g.dispose()
            return target
        }
    }
}

data class AttachmentResponse(
    val attachmentId: UUID,
    val filename: String,
    val contentType: String,
    val sizeBytes: Long,
    val hasThumbnail: Boolean = false,
)

data class AttachmentUploadedResponse(
    val attachmentId: UUID,
    val filename: String,
    val contentType: String,
    val sizeBytes: Long,
    val uploadUrl: String,
)

data class AttachmentDownloadResponse(
    val downloadUrl: String,
)

data class AttachmentThumbnailResponse(
    val thumbnailUrl: String,
)
