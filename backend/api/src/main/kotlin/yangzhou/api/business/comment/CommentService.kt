package yangzhou.api.business.comment

import jakarta.validation.constraints.NotBlank
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.general.requireValid
import yangzhou.markdown.ContentSurface
import yangzhou.markdown.MarkdownContentValidator
import yangzhou.persistence.Attachment
import yangzhou.persistence.Comment
import yangzhou.persistence.repository.AttachmentRepository
import yangzhou.persistence.repository.CommentRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import java.time.Instant
import java.util.UUID

/** item 评论(人工讨论,区别于自动留痕)。 */
private const val UNKNOWN_AUTHOR = "未知作者" // 列 NOT NULL + FK to member,正常不可达;只为脏数据不 500

@Service
class CommentService(
    private val comments: CommentRepository,
    private val itemRepo: ItemRepository,
    private val memberService: MemberService,
    private val members: MemberRepository,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val notificationService: yangzhou.api.business.notification.NotificationService,
    private val attachments: AttachmentRepository,
    // YPJ-612(spec 0373):评论走同一套内容校验
    private val contentValidator: MarkdownContentValidator,
) {
    data class CommentDto(
        val commentId: UUID,
        val body: String,
        val author: String,
        val createdAt: String,
        /** 0399:最后编辑时刻(ISO-8601,与 createdAt 同格式)。 */
        val updatedAt: String = createdAt,
        /** 0399:`editedAt != null`——显式列,不用 updatedAt 比较(同瞬写会误报)。 */
        val edited: Boolean = false,
        val attachments: List<CommentAttachmentRef> = emptyList(),
    )

    /** YPJ-500(spec 0301):评论携带的附件引用(缩略图/下载用,字节经 presign 直取)。 */
    data class CommentAttachmentRef(
        val attachmentId: UUID,
        val filename: String,
        val contentType: String,
        val sizeBytes: Long,
    )

    fun list(itemObjectId: UUID): List<CommentDto> {
        val item = itemRepo.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:项目内成员可读
        val rows = comments.findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!)
        // YPJ-487(spec 0375):作者是发表者,不是读取者——按 authorMemberObjectId 批量取名,不逐条查
        val names =
            members
                .findAllByObjectIdIn(rows.map { it.authorMemberObjectId }.toSet())
                .associate { it.objectId!! to it.displayName }
        return rows.map { c ->
            CommentDto(
                c.objectId,
                c.body,
                names[c.authorMemberObjectId] ?: UNKNOWN_AUTHOR,
                c.createdAt.toString(),
                c.updatedAt.toString(),
                isEdited(c),
                attachments.findByCommentObjectId(c.objectId).map(::toRef),
            )
        }
    }

    /** 0399 §2.1:编辑标记只认显式列(updatedAt 同瞬写不可靠)。 */
    private fun isEdited(c: Comment): Boolean = c.editedAt != null

    @Transactional
    fun create(
        itemObjectId: UUID,
        body: String,
        attachmentIds: List<UUID> = emptyList(),
    ): CommentDto {
        val item = itemRepo.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:评论项目内成员可作业
        contentValidator.requireValid(ContentSurface.COMMENT, body, "body") // YPJ-612:落库前 fail-fast
        val member = memberService.current()
        // 预挂附件校验:同 item 且未被其它评论占用(fail-fast;链接在评论落库后回填)
        val linked = attachmentIds.map { id ->
            val a = attachments.findByObjectId(id) ?: throw BadRequestException("附件不存在")
            if (a.itemObjectId != item.objectId) throw BadRequestException("附件不属于本 item")
            if (a.commentObjectId != null) throw BadRequestException("附件已属其它评论")
            a
        }
        val saved = comments.save(Comment(itemObjectId = item.objectId!!, authorMemberObjectId = member.objectId!!, body = body.trim()))
        linked.forEach { attachments.save(it.copy(commentObjectId = saved.objectId)) }
        notificationService.notifyComment(item, member.objectId!!, saved.body) // spec 0334:@ 解析需全文,take(200) 由通知侧做
        return CommentDto(saved.objectId, saved.body, member.displayName, saved.createdAt.toString(), saved.updatedAt.toString(), isEdited(saved), linked.map(::toRef))
    }

    /** 0399:评论编辑——成员即可改(与 delete 行 12 松读同口径);编辑不发任何通知(§4 D2)。 */
    @Transactional
    fun update(
        commentId: UUID,
        body: String,
    ): CommentDto {
        val c = comments.findByObjectId(commentId) ?: throw NotFoundException("评论不存在")
        val item = itemRepo.findByObjectId(c.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12:评论项目内成员可作业
        contentValidator.requireValid(ContentSurface.COMMENT, body, "body")
        val saved = comments.save(c.copy(body = body.trim(), editedAt = Instant.now())) // updatedAt 由 @LastModifiedDate 刷
        val author =
            members.findAllByObjectIdIn(setOf(saved.authorMemberObjectId)).firstOrNull()?.displayName
                ?: UNKNOWN_AUTHOR
        return CommentDto(
            saved.objectId,
            saved.body,
            author,
            saved.createdAt.toString(),
            saved.updatedAt.toString(),
            isEdited(saved),
            attachments.findByCommentObjectId(saved.objectId).map(::toRef),
        )
    }

    @Transactional
    fun delete(commentId: UUID) {
        val c = comments.findByObjectId(commentId) ?: throw NotFoundException("评论不存在")
        val item = itemRepo.findByObjectId(c.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 12 松读(spec 0182 开放决策 3):删除不设作者-only
        comments.delete(c) // 附件行由 FK on delete set null 留存为 item 级(spec 0301 D2)
    }

    private fun toRef(a: Attachment) = CommentAttachmentRef(a.objectId, a.filename, a.contentType, a.sizeBytes)
}

data class CreateCommentRequest(
    @field:NotBlank val body: String,
    val attachmentIds: List<UUID> = emptyList(),
)

/** 0399:编辑请求——附件不在编辑期增删(要改附件 = 删评论重发)。 */
data class UpdateCommentRequest(
    @field:NotBlank val body: String,
)
