package yangzhou.api.business.item

import io.mockk.every
import io.mockk.mockk
import yangzhou.api.business.attachment.AttachmentService
import yangzhou.api.business.checklist.ChecklistService
import yangzhou.api.business.comment.CommentService
import yangzhou.api.business.dependency.DependencyService
import yangzhou.api.business.itemgroup.ItemGroupService
import yangzhou.api.business.release.ReleaseService
import yangzhou.api.business.time.TimeEntryService
import yangzhou.api.error.BadRequestException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * YPJ-580 S3(spec 0344):详情首屏聚合只做拼装——查得的分段原样带回,未请求的段不出现,未知 include 400。
 * 各段内容与既有端点的一致性由 ItemDetailApiTest(集成)兜底。
 */
class ItemDetailServiceUnitTest {
    private val items = mockk<ItemService>(relaxed = true)
    private val comments = mockk<CommentService>(relaxed = true)
    private val attachments = mockk<AttachmentService>(relaxed = true)
    private val checklists = mockk<ChecklistService>(relaxed = true)
    private val dependencies = mockk<DependencyService>(relaxed = true)
    private val time = mockk<TimeEntryService>(relaxed = true)
    private val releases = mockk<ReleaseService>(relaxed = true)
    private val groups = mockk<ItemGroupService>(relaxed = true)

    private val participants = mockk<yangzhou.api.business.participant.ParticipantService>(relaxed = true)
    private val service = ItemDetailService(items, comments, attachments, checklists, dependencies, time, releases, groups, participants)

    private val key = "P"
    private val me = itemDto(UUID(0, 1), "#1", "我")
    private val other = itemDto(UUID(0, 2), "#2", "别人")

    private fun itemDto(
        id: UUID,
        number: String,
        title: String,
    ) = ItemService.ItemDto(
        itemId = id,
        number = number,
        title = title,
        description = null,
        type = "task",
        status = "To Do",
        assignee = null,
        parentItemId = null,
        externalRef = null,
        requirements = emptyList(),
    )

    private fun stubCommon() {
        every { items.get(me.itemId) } returns me
        every { items.projectKeyOf(me.itemId) } returns key
        every { items.list(key) } returns listOf(me, other)
        every { groups.board(key) } returns
            ItemGroupService.BoardDto(activeGroups = emptyList(), items = listOf(ItemService.ItemCardDto.of(me)))
    }

    @Test
    fun `未知 include 400 并点名`() {
        stubCommon()
        val e = runCatching { service.detail(me.itemId, "comments,bogus") }.exceptionOrNull()
        assertTrue(e is BadRequestException, "应为 400,实际 $e")
        assertTrue("bogus" in e.message.orEmpty())
    }

    @Test
    fun `缺省与空白 include 都只返票本体`() {
        stubCommon()
        assertNull(service.detail(me.itemId, null).comments)
        val blank = service.detail(me.itemId, " , ")
        assertNull(blank.comments)
        assertNull(blank.subitems)
        assertNull(blank.nav)
        assertEquals(me.itemId, blank.item.itemId)
    }

    @Test
    fun `请求某段则带回该段,未请求的段为 null`() {
        stubCommon()
        val d = service.detail(me.itemId, "comments,subitems")
        assertEquals(emptyList<CommentService.CommentDto>(), d.comments)
        assertEquals(listOf(me.itemId, other.itemId), d.subitems?.map { it.itemId }) // 项目全量轻量投影
        assertNull(d.attachments)
        assertNull(d.time)
        assertNull(d.release)
        assertNull(d.nav)
    }

    @Test
    fun `release 段带挂接与项目 release 列表`() {
        stubCommon()
        every { releases.getMembership(me.itemId) } returns mockk(relaxed = true) { every { releaseId } returns null }
        val d = service.detail(me.itemId, "release")
        assertNull(d.release?.releaseId)
        assertEquals(emptyList<ReleaseService.ReleaseDto>(), d.release?.releases)
    }

    @Test
    fun `nav 在板上取看板桶`() {
        stubCommon()
        val nav = service.detail(me.itemId, "nav").nav
        assertEquals("board", nav?.source)
        assertEquals(listOf(me.itemId), nav?.items?.map { it.itemId })
        assertNull(nav?.groupId)
    }

    @Test
    fun `nav 依次回退 backlog 桶与未完成组内命中,都没有则 none`() {
        stubCommon()
        every { groups.board(key) } returns ItemGroupService.BoardDto(activeGroups = emptyList(), items = listOf(ItemService.ItemCardDto.of(other)))
        every { groups.backlog(key) } returns listOf(me)
        assertEquals("backlog", service.detail(me.itemId, "nav").nav?.source)

        val groupId = UUID(0, 7)
        every { groups.backlog(key) } returns listOf(other)
        every { groups.listGroups(key, typeKey = null, level = 1) } returns
            listOf(
                ItemGroupService.GroupDto(groupId = UUID(0, 6), typeKey = "sprint", name = "旧的", status = "completed"),
                ItemGroupService.GroupDto(groupId = groupId, typeKey = "sprint", name = "当前", status = "active"),
            )
        every { groups.items(key, groupId) } returns listOf(other, me)
        val group = service.detail(me.itemId, "nav").nav
        assertEquals("group", group?.source)
        assertEquals(groupId, group?.groupId)

        every { groups.items(key, groupId) } returns listOf(other)
        assertEquals("none", service.detail(me.itemId, "nav").nav?.source)
    }
}
