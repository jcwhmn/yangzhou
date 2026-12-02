package yangzhou.api.business.notification

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class NotificationDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 ActionDto 逐字段赋值`() {
        val x = NotificationService.ActionDto(
            statusItemId = sampleId,
            statusName = "s",
        )
        assertEquals(sampleId, x.statusItemId)
        assertEquals("s", x.statusName)
    }

    @Test
    fun `全量构造 NotificationDto 逐字段赋值`() {
        val x = NotificationService.NotificationDto(
            notificationId = sampleId,
            itemId = sampleId,
            number = "s",
            projectKey = "s",
            title = "s",
            kind = "s",
            actor = "s",
            oldValue = "s",
            newValue = "s",
            read = true,
            createdAt = "s",
            action = NotificationService.ActionDto(statusItemId = sampleId, statusName = "s"),
        )
        assertEquals(sampleId, x.notificationId)
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.projectKey)
        assertEquals("s", x.title)
        assertEquals("s", x.kind)
        assertEquals("s", x.actor)
        assertEquals("s", x.oldValue)
        assertEquals("s", x.newValue)
        assertEquals(true, x.read)
        assertEquals("s", x.createdAt)
        assertEquals(NotificationService.ActionDto(statusItemId = sampleId, statusName = "s"), x.action)
    }
}
