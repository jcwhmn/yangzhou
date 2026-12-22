package yangzhou.api.business.comment

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.business.member.MemberService
import yangzhou.api.business.notification.NotificationService
import yangzhou.api.error.BadRequestException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Attachment
import yangzhou.persistence.Comment
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.repository.AttachmentRepository
import yangzhou.persistence.repository.CommentRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** YPJ-500(spec 0301):CommentService 评论带附件(预挂校验/回填/list 增改)。 */
class CommentServiceUnitTest {

/** YPJ-612:校验器用仓库策略的真实实例(纯函数,无需 mock)。 */
    private fun realContentValidator() = yangzhou.markdown.MarkdownContentValidator(yangzhou.markdown.ContentPolicy.load())

    private val comments = mockk<CommentRepository>(relaxed = true)
    private val itemRepo = mockk<ItemRepository>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val projectGuard = mockk<ProjectGuard>(relaxed = true)
    private val notificationService = mockk<NotificationService>(relaxed = true)
    private val attachments = mockk<AttachmentRepository>(relaxed = true)

    private val service =
        CommentService(comments, itemRepo, memberService, members, projectGuard, notificationService, attachments, realContentValidator())

    private val item =
        Item(
            id = 1L,
            objectId = UUID(0, 1),
            projectObjectId = UUID(0, 2),
            number = 1,
            title = "t",
            statusObjectId = UUID.randomUUID(),
        )
    private val member =
        Member(workspaceObjectId = UUID(0, 3), username = "me", passwordHash = null, displayName = "me")

    private fun anAttachment(
        objectId: UUID = UUID.randomUUID(),
        commentObjectId: UUID? = null,
        itemObjectId: UUID = item.objectId,
    ): Attachment = Attachment(
        objectId = objectId,
        itemObjectId = itemObjectId,
        commentObjectId = commentObjectId,
        filename = "shot.png",
        contentType = "image/png",
        sizeBytes = 2048,
        objectKey = "attachments/$objectId/shot.png",
    )

    @BeforeEach
    fun setup() {
        clearMocks(comments, itemRepo, memberService, members, projectGuard, notificationService, attachments)
        every { itemRepo.findByObjectId(item.objectId) } returns item
        every { memberService.current() } returns member
        every { comments.save(any()) } answers { firstArg<Comment>() }
        every { attachments.save(any()) } answers { firstArg<Attachment>() }
    }

    @Nested
    inner class create {
        @Test
        fun `should pass through with empty attachment ids`() {
            val dto = service.create(item.objectId, "普通评论")
            assertEquals(0, dto.attachments.size)
            verify { attachments wasNot io.mockk.called }
        }

        @Test
        fun `should reject unknown attachment`() {
            every { attachments.findByObjectId(any()) } returns null
            val ex =
                assertFailsWith<BadRequestException> {
                    service.create(item.objectId, "评论", listOf(UUID.randomUUID()))
                }
            assertEquals("附件不存在", ex.message)
        }

        @Test
        fun `should reject attachment of another item`() {
            val other = anAttachment(itemObjectId = UUID(0, 9))
            every { attachments.findByObjectId(other.objectId) } returns other
            val ex =
                assertFailsWith<BadRequestException> {
                    service.create(item.objectId, "评论", listOf(other.objectId))
                }
            assertEquals("附件不属于本 item", ex.message)
        }

        @Test
        fun `should reject attachment already claimed by another comment`() {
            val claimed = anAttachment(commentObjectId = UUID(0, 8))
            every { attachments.findByObjectId(claimed.objectId) } returns claimed
            val ex =
                assertFailsWith<BadRequestException> {
                    service.create(item.objectId, "评论", listOf(claimed.objectId))
                }
            assertEquals("附件已属其它评论", ex.message)
        }

        @Test
        fun `should backfill comment link and return refs`() {
            val a = anAttachment()
            every { attachments.findByObjectId(a.objectId) } returns a

            val dto = service.create(item.objectId, "带图评论", listOf(a.objectId))

            assertEquals(1, dto.attachments.size)
            assertEquals(a.objectId, dto.attachments[0].attachmentId)
            verify {
                attachments.save(
                    withArg { assertEquals(dto.commentId, it.commentObjectId) },
                )
            }
            verify { notificationService.notifyComment(item, member.objectId!!, "带图评论") }
        }
    }

    @Nested
    inner class list {
        @Test
        fun `should include attachment refs per comment`() {
            val c =
                Comment(itemObjectId = item.objectId!!, authorMemberObjectId = member.objectId!!, body = "带图")
            val a = anAttachment(commentObjectId = c.objectId)
            every { comments.findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!) } returns listOf(c)
            every { attachments.findByCommentObjectId(c.objectId) } returns listOf(a)

            val rows = service.list(item.objectId)

            assertEquals(1, rows.size)
            assertEquals(1, rows[0].attachments.size)
            assertEquals(a.objectId, rows[0].attachments[0].attachmentId)
            assertEquals("shot.png", rows[0].attachments[0].filename)
        }

        /** YPJ-487(spec 0375):author = 发表者,不随读取者变。 */
        @Test
        fun `should report poster as author not current reader`() {
            val poster = Member(workspaceObjectId = UUID(0, 3), username = "qa", passwordHash = null, displayName = "QA 老二")
            val c =
                Comment(itemObjectId = item.objectId!!, authorMemberObjectId = poster.objectId!!, body = "QA 实跑记录")
            every { comments.findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!) } returns listOf(c)
            every { members.findAllByObjectIdIn(setOf(poster.objectId!!)) } returns listOf(poster)
            // 读取者(me)是另一个人:修复前 author 会变成 "me"
            assertNotEquals("me", service.list(item.objectId)[0].author)
            assertEquals("QA 老二", service.list(item.objectId)[0].author)
            verify(exactly = 0) { memberService.current() }
        }

        @Test
        fun `should fall back to unknown author when member row is gone`() {
            val c =
                Comment(itemObjectId = item.objectId!!, authorMemberObjectId = UUID(0, 7), body = "脏数据")
            every { comments.findByItemObjectIdOrderByCreatedAtDesc(item.objectId!!) } returns listOf(c)
            every { members.findAllByObjectIdIn(setOf(UUID(0, 7))) } returns emptyList()
            assertEquals("未知作者", service.list(item.objectId)[0].author)
        }
    }

    @Nested
    inner class update {
        private fun aComment(
            objectId: UUID = UUID(0, 7),
            itemObjectId: UUID = item.objectId,
        ): Comment = Comment(objectId = objectId, itemObjectId = itemObjectId, authorMemberObjectId = UUID(0, 4), body = "原文")

        @Test
        fun `should save trimmed body and mark edited`() {
            val c = aComment()
            every { comments.findByObjectId(c.objectId) } returns c
            every { members.findAllByObjectIdIn(any()) } returns listOf(member)
            every { attachments.findByCommentObjectId(c.objectId) } returns emptyList()

            val dto = service.update(c.objectId, "  改后  ")

            assertEquals("改后", dto.body)
            assertEquals("me", dto.author)
            assertEquals(true, dto.edited)
        }

        @Test
        fun `should fall back to unknown author when member row missing`() {
            val c = aComment()
            every { comments.findByObjectId(c.objectId) } returns c
            every { members.findAllByObjectIdIn(any()) } returns emptyList()

            val dto = service.update(c.objectId, "改后")

            assertEquals("未知作者", dto.author)
        }

        @Test
        fun `should reject unknown comment`() {
            every { comments.findByObjectId(any()) } returns null
            val ex = assertFailsWith<yangzhou.api.error.NotFoundException> { service.update(UUID.randomUUID(), "x") }
            assertEquals("评论不存在", ex.message)
        }

        @Test
        fun `should reject comment whose item vanished`() {
            val c = aComment(itemObjectId = UUID(0, 99))
            every { comments.findByObjectId(c.objectId) } returns c
            every { itemRepo.findByObjectId(UUID(0, 99)) } returns null
            val ex = assertFailsWith<yangzhou.api.error.NotFoundException> { service.update(c.objectId, "x") }
            assertEquals("item 不存在", ex.message)
        }

        @Test
        fun `should reject invalid body via content validator`() {
            val c = aComment()
            every { comments.findByObjectId(c.objectId) } returns c
            assertFailsWith<BadRequestException> { service.update(c.objectId, "[x](javascript:alert(1))") }
        }

        @Test
        fun `should not notify on edit`() {
            val c = aComment()
            every { comments.findByObjectId(c.objectId) } returns c
            every { members.findAllByObjectIdIn(any()) } returns listOf(member)
            service.update(c.objectId, "改后 @me")
            verify(exactly = 0) { notificationService.notifyComment(any(), any(), any()) }
        }
    }
}
