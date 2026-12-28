package yangzhou.api.business.notification

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import yangzhou.api.business.member.MemberService
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.Comment
import yangzhou.persistence.Item
import yangzhou.persistence.Member
import yangzhou.persistence.Notification
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.repository.CommentRepository
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.NotificationRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-88 单测补齐:NotificationService(收件人推导/未读排序/下一列 action)。 */
class NotificationServiceUnitTest {
    private val notifications = mockk<NotificationRepository>(relaxed = true)
    private val items = mockk<ItemRepository>(relaxed = true)
    private val projects = mockk<ProjectRepository>(relaxed = true)
    private val statuses = mockk<StatusRepository>(relaxed = true)
    private val members = mockk<MemberRepository>(relaxed = true)
    private val comments = mockk<CommentRepository>(relaxed = true)
    private val memberService = mockk<MemberService>(relaxed = true)
    private val lookupCache = mockk<yangzhou.api.cache.LookupCache>(relaxed = true)

    init {
        // YPJ-574:status 读经 LookupCache——委托到仓库 mock,既有 stub 继续生效
        every { lookupCache.statusesByProject(any()) } answers { statuses.findByProjectObjectIdOrderByPosition(firstArg()) }
    }

    private val service =
        NotificationService(
            notifications,
            items,
            projects,
            statuses,
            members,
            comments,
            memberService,
            lookupCache,
        )

    private val projectObjectId = UUID(0, 1)
    private val assigneeId = UUID(0, 5)
    private val assignee =
        Member(
            id = 1,
            objectId = assigneeId,
            workspaceObjectId = UUID(0, 9),
            username = null,
            passwordHash = null,
            displayName = "assignee",
        )
    private val creatorObjectId = UUID(0, 6)
    private val creator =
        Member(
            id = 1,
            objectId = creatorObjectId,
            workspaceObjectId = UUID(0, 9),
            username = null,
            passwordHash = null,
            displayName = "creator",
        )
    private val openStatus = Status(id = 1L, objectId = UUID(0, 1), projectObjectId = projectObjectId, name = "To Do", position = 0)
    private val item =
        Item(
            id = 1L,
            objectId = UUID(0, 1),
            projectObjectId = projectObjectId,
            number = 3,
            title = "t",
            assigneeObjectId = assignee.objectId,
            statusObjectId = openStatus.objectId,
            createdByObjectId = creatorObjectId,
        )
    private val project = Project(id = 1, objectId = projectObjectId, workspaceObjectId = UUID(0, 9), key = "CHE", name = "CHE")

    @BeforeEach
    fun setup() {
        clearMocks(notifications, items, projects, statuses, members, comments, memberService)
        every { notifications.save(any<Notification>()) } answers { firstArg<Notification>() }
        every { memberService.current() } returns creator
        every { members.findByObjectId(assignee.objectId) } returns assignee
        every { comments.findByItemObjectId(UUID(0, 1)) } returns emptyList()
    }

    @Nested
    inner class Recipients {
        @Test
        fun assigneeAndCreatorNotifiedActorExcluded() {
            service.notifyStatusChange(item, actorMemberObjectId = creatorObjectId, "To Do", "Done")
            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }
            // assignee + creator,actor(creator)排除
            assertEquals(listOf(UUID(0, 5)), slots.map { it.recipientMemberObjectId })
            assertEquals(KIND_STATUS, slots[0].kind)
        }

        @Test
        fun reporterReplacesCreator() {
            // spec 0290(YPJ-470):报告人优先,创建人不再因 createdBy 收通知(代录场景)
            val reporterId = UUID(0, 8)
            val withReporter = item.copy(assigneeObjectId = null, reporterObjectId = reporterId)
            service.notifyStatusChange(withReporter, actorMemberObjectId = creatorObjectId, "To Do", "Done")
            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }
            assertEquals(listOf(reporterId), slots.map { it.recipientMemberObjectId })
        }

        @Test
        fun reporterMissingFallsBackToCreator() {
            // spec 0290:报告人空(历史行/成员被删)→ 回落到 createdBy
            val noReporter = item.copy(assigneeObjectId = null, reporterObjectId = null)
            service.notifyStatusChange(noReporter, actorMemberObjectId = UUID(0, 5), "To Do", "Done") // 第三方操作,避开自减
            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }
            assertEquals(listOf(creatorObjectId), slots.map { it.recipientMemberObjectId })
        }

        @Test
        fun commentersDedupedWithAssignee() {
            val commenter =
                Member(
                    id = 5L,
                    objectId = UUID(0, 5),
                    workspaceObjectId = UUID(0, 9),
                    username = null,
                    passwordHash = null,
                    displayName = "same-as-assignee",
                )
            every { comments.findByItemObjectId(UUID(0, 1)) } returns
                listOf(
                    Comment(
                        id = 1L,
                        objectId = UUID(0, 1),
                        itemObjectId = UUID(0, 1),
                        authorMemberObjectId = UUID(0, 5),
                        body = "c",
                    ), // 评论者 = assignee,去重
                    Comment(id = 2L, objectId = UUID(0, 2), itemObjectId = UUID(0, 1), authorMemberObjectId = UUID(0, 7), body = "c"),
                )
            service.notifyStatusChange(item, actorMemberObjectId = null, null, null) // actor null(GitHub 事件)不排除
            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }
            assertEquals(setOf(UUID(0, 5), UUID(0, 6), UUID(0, 7)), slots.map { it.recipientMemberObjectId }.toSet())
        }

        @Test
        fun selfAssignNotNotified() {
            val self = item.copy(assigneeObjectId = null)
            service.notifyAssigned(
                self,
                actorMemberObjectId = creatorObjectId,
                assigneeMemberObjectId = creatorObjectId,
                assigneeName = "me",
            )
            io.mockk.verify(exactly = 0) { notifications.save(any()) }
        }

        @Test
        fun `评论通知——摘要入 newValue,actor 不收自己`() {
            service.notifyComment(item, actorMemberObjectId = creatorObjectId, body = "看这个")

            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }

            assertTrue(slots.isNotEmpty())
            assertTrue(slots.all { it.kind == KIND_COMMENTED && it.newValue == "看这个" })
            assertTrue(slots.none { it.recipientMemberObjectId == creatorObjectId })
        }

        @Test
        fun `评论通知——摘要先剥离 Markdown 再截 200(YPJ-612)`() {
            val long = "**粗体** 开头\n\n```kt\nval a = 1\n```\n" + "尾".repeat(300)
            service.notifyComment(item, actorMemberObjectId = creatorObjectId, body = long)

            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }

            assertTrue(slots.isNotEmpty())
            val excerpt = slots.first().newValue!!
            assertTrue(!excerpt.contains("**"), "摘要不应含 Markdown 标记:$excerpt")
            assertTrue(!excerpt.contains("```"), "摘要不应含代码围栏:$excerpt")
            assertTrue(excerpt.length <= 200, "摘要应截断到 200 字符,实际 \${excerpt.length}")
            assertTrue(excerpt.startsWith("粗体 开头"), excerpt)
        }

        @Test
        fun assignedGoesToAssigneeOnly() {
            service.notifyAssigned(
                item,
                actorMemberObjectId = creatorObjectId,
                assigneeMemberObjectId = UUID(0, 5),
                assigneeName = "assignee",
            )
            val slot = slot<Notification>()
            verify { notifications.save(capture(slot)) }
            assertEquals(UUID(0, 5), slot.captured.recipientMemberObjectId)
            assertEquals(KIND_ASSIGNED, slot.captured.kind)
            assertEquals("assignee", slot.captured.newValue)
        }

        @Test
        fun githubEventAssignWithoutActorStillNotifies() {
            // YPJ-382:actor null(GitHub 事件)不触发自指派排除,照常通知
            service.notifyAssigned(item, actorMemberObjectId = null, assigneeMemberObjectId = UUID(0, 5), assigneeName = "assignee")
            val slot = slot<Notification>()
            verify { notifications.save(capture(slot)) }
            assertEquals(UUID(0, 5), slot.captured.recipientMemberObjectId)
        }
    }

    @Nested
    inner class ListView {
        private fun notif(
            id: Long,
            read: Boolean = false,
            createdAt: java.time.Instant = java.time.Instant.now(),
            objectId: UUID = UUID.randomUUID(),
        ) = Notification(
            id = id,
            objectId = objectId,
            recipientMemberObjectId = creatorObjectId,
            itemObjectId = UUID(0, 1),
            kind = KIND_STATUS,
            actorMemberObjectId = assigneeId,
            readAt = if (read) java.time.Instant.now() else null,
            createdAt = createdAt,
        )

        private fun stubListViews() {
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { members.findAllByObjectIdIn(any()) } returns listOf(assignee)
            every { projects.findAllByObjectIdIn(any()) } returns listOf(project)
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(openStatus)
        }

        @Test
        fun assemblesActionNumberAndActor() {
            // YPJ-576(spec 0341):排序 + LIMIT 50 已下推 SQL(集成 PushdownApiTest 覆盖);本测只管装配
            val open = Status(id = 1L, objectId = UUID(0, 1), projectObjectId = projectObjectId, name = "To Do", position = 0)
            val mid = Status(id = 2L, objectId = UUID(0, 2), projectObjectId = projectObjectId, name = "In Progress", position = 1)
            val final =
                Status(id = 3L, objectId = UUID(0, 3), projectObjectId = projectObjectId, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 2)
            every { notifications.findLatestForRecipient(creatorObjectId) } returns listOf(notif(1L))
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { members.findAllByObjectIdIn(any()) } returns listOf(assignee)
            every { projects.findAllByObjectIdIn(any()) } returns listOf(project)
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(open, mid, final)
            val dtos = service.list()
            assertEquals(1, dtos.size)
            assertTrue(!dtos[0].read)
            assertEquals("In Progress", dtos[0].action?.statusName) // 下一列
            assertEquals("CHE-3", dtos[0].number)
            assertEquals("assignee", dtos[0].actor)
        }

        @Test
        fun emptyListShortCircuitsWithoutAssembly() {
            // YPJ-576:排序/LIMIT 下推后空结果直接回,不再拉 item/actor/project
            every { notifications.findLatestForRecipient(creatorObjectId) } returns emptyList()
            assertEquals(emptyList(), service.list())
            verify(exactly = 0) { items.findAllByObjectIdIn(any()) }
        }

        @Test
        fun missingProjectAndActorDegradeToPlaceholders() {
            // 项目/成员装配缺失时容错:projectKey → "?",actor → null
            val n = notif(1L)
            every { notifications.findLatestForRecipient(creatorObjectId) } returns listOf(n)
            every { items.findAllByObjectIdIn(any()) } returns listOf(item)
            every { members.findAllByObjectIdIn(any()) } returns emptyList()
            every { projects.findAllByObjectIdIn(any()) } returns emptyList()
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(openStatus)
            val dto = service.list().single()
            assertEquals("?", dto.projectKey)
            assertEquals("?-3", dto.number)
            assertEquals(null, dto.actor)
            assertEquals(null, dto.action) // openStatus 已是唯一状态,无下一列
        }

        @Test
        fun finalStatusHasNoAction() {
            val final =
                Status(id = 3L, objectId = UUID(0, 3), projectObjectId = projectObjectId, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 2)
            item.statusObjectId.let { }
            val doneItem = item.copy(statusObjectId = final.objectId)
            every { notifications.findLatestForRecipient(creatorObjectId) } returns listOf(notif(1L))
            every { items.findAllByObjectIdIn(any()) } returns listOf(doneItem)
            every { members.findAllByObjectIdIn(any()) } returns emptyList()
            every { projects.findAllByObjectIdIn(any()) } returns listOf(project)
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(final)
            assertNull(service.list()[0].action)
        }

        @Test
        fun itemStatusMissingFromStatusTableHasNoAction() {
            // YPJ-382:current 查不到(状态漂移)→ 无下一列
            every { notifications.findLatestForRecipient(creatorObjectId) } returns listOf(notif(1L))
            every { items.findAllByObjectIdIn(any()) } returns listOf(item) // statusObjectId = openStatus
            every { members.findAllByObjectIdIn(any()) } returns emptyList()
            every { projects.findAllByObjectIdIn(any()) } returns listOf(project)
            every { statuses.findByProjectObjectIdOrderByPosition(projectObjectId) } returns listOf(
                Status(id = 3L, objectId = UUID(0, 3), projectObjectId = projectObjectId, name = "Done", statusType = yangzhou.persistence.StatusType.FINAL, position = 2),
            )
            assertNull(service.list()[0].action)
        }
    }

    @Nested
    inner class IncrementalList {
        @Test
        fun `since 非法 → BadRequestException`() {
            assertFailsWith<BadRequestException> { service.list("not-a-date", null) }
            verify(exactly = 0) { notifications.findByRecipientSince(any(), any(), any()) }
        }

        @Test
        fun `limit 非法或越界 → BadRequestException`() {
            for (bad in listOf("abc", "0", "-1", "201")) {
                assertFailsWith<BadRequestException> { service.list(null, bad) }
            }
            verify(exactly = 0) { notifications.findLatestForRecipient(any()) }
        }

        @Test
        fun `since 缺省时 limit 合法也忽略并从旧窗口读`() {
            every { notifications.findLatestForRecipient(creatorObjectId) } returns emptyList()
            assertEquals(emptyList(), service.list(null, "5"))
            verify(exactly = 1) { notifications.findLatestForRecipient(creatorObjectId) }
            verify(exactly = 0) { notifications.findByRecipientSince(any(), any(), any()) }
        }

        @Test
        fun `since 增量默认 limit 50`() {
            val since = java.time.Instant.parse("2026-01-01T00:00:00Z")
            every { notifications.findByRecipientSince(creatorObjectId, since, 50) } returns emptyList()
            assertEquals(emptyList(), service.list("2026-01-01T00:00:00Z", null))
            verify(exactly = 1) { notifications.findByRecipientSince(creatorObjectId, since, 50) }
        }

        @Test
        fun `since 增量 limit 200 上界可用`() {
            val since = java.time.Instant.parse("2026-01-01T00:00:00Z")
            every { notifications.findByRecipientSince(creatorObjectId, since, 200) } returns emptyList()
            assertEquals(emptyList(), service.list("2026-01-01T00:00:00Z", "200"))
        }
    }

    @Nested
    inner class AutoRescheduled {
        @Test
        fun `无指派人时 auto_rescheduled 不通知`() {
            service.notifyAutoRescheduled(item.copy(assigneeObjectId = null), creatorObjectId, "old", "new")
            verify(exactly = 0) { notifications.save(any()) }
        }

        @Test
        fun `触发者本人是被指派人时不通知`() {
            service.notifyAutoRescheduled(item, assigneeId, "old", "new")
            verify(exactly = 0) { notifications.save(any()) }
        }

        @Test
        fun `actor 为空时仍通知指派人并落 old-new`() {
            service.notifyAutoRescheduled(item, null, "old", "new")
            val slots = mutableListOf<Notification>()
            verify { notifications.save(capture(slots)) }
            assertEquals(1, slots.size)
            assertEquals(assignee.objectId, slots[0].recipientMemberObjectId)
            assertEquals(KIND_AUTO_RESCHEDULED, slots[0].kind)
            assertEquals("old", slots[0].oldValue)
            assertEquals("new", slots[0].newValue)
            assertNull(slots[0].actorMemberObjectId)
        }

        @Test
        fun `他人触发时通知指派人`() {
            service.notifyAutoRescheduled(item, creatorObjectId, "old", "new")
            verify(exactly = 1) {
                notifications.save(
                    match {
                        it.recipientMemberObjectId == assignee.objectId &&
                            it.actorMemberObjectId == creatorObjectId &&
                            it.kind == KIND_AUTO_RESCHEDULED
                    },
                )
            }
        }
    }

    @Nested
    inner class ReadOps {
        @Test
        fun unreadCountByMe() {
            every { notifications.countByRecipientMemberObjectIdAndReadAtIsNull(creatorObjectId) } returns 7
            assertEquals(7L, service.unreadCount())
        }

        @Test
        fun markReadOthersNotificationIs404() {
            val n =
                Notification(
                    id = 1L,
                    objectId = UUID(0, 1),
                    recipientMemberObjectId = UUID(0, 99),
                    itemObjectId = UUID(0, 1),
                    kind = KIND_STATUS,
                )
            every { notifications.findByObjectId(n.objectId) } returns n
            assertFailsWith<NotFoundException> { service.markRead(n.objectId) }
        }

        @Test
        fun markReadIdempotent() {
            var n =
                Notification(
                    id = 1L,
                    objectId = UUID(0, 1),
                    recipientMemberObjectId = creatorObjectId,
                    itemObjectId = UUID(0, 1),
                    kind = KIND_STATUS,
                )
            every { notifications.findByObjectId(n.objectId) } answers { n }
            every { notifications.save(any<Notification>()) } answers {
                n = firstArg()
                n
            }
            service.markRead(n.objectId)
            verify(exactly = 1) { notifications.save(any()) }
            service.markRead(n.objectId) // 已读 → 不再写
            verify(exactly = 1) { notifications.save(any()) }
        }

        @Test
        fun readAllStampsUnreadOnly() {
            val unread =
                Notification(
                    id = 1L,
                    objectId = UUID(0, 1),
                    recipientMemberObjectId = creatorObjectId,
                    itemObjectId = UUID(0, 1),
                    kind = KIND_STATUS,
                )
            val read =
                Notification(
                    id = 2L,
                    objectId = UUID(0, 2),
                    recipientMemberObjectId = creatorObjectId,
                    itemObjectId = UUID(0, 1),
                    kind = KIND_STATUS,
                    readAt = java.time.Instant.now(),
                )
            every { notifications.findByRecipientMemberObjectId(creatorObjectId) } returns listOf(unread, read)
            every { notifications.markAllRead(any(), any()) } returns 1
            service.readAll()
            // YPJ-590(spec 0353 §4-5):批量 UPDATE 一次,不再逐条 save
            verify(exactly = 1) { notifications.markAllRead(creatorObjectId, any()) }
            verify(exactly = 0) { notifications.save(any()) }
            verify(exactly = 0) { notifications.findByRecipientMemberObjectId(any()) }
        }
    }
}
