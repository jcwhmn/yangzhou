// spec 0335(YPJ-546):comment @mention 解析纯函数单测——精确显示名/长名优先/代码块屏蔽/去重/未知静默。
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import yangzhou.api.business.notification.NotificationService
import yangzhou.persistence.Member
import java.util.UUID

class NotificationMentionTest {
    private val ws = UUID.randomUUID()

    private fun member(name: String): Member = Member(workspaceObjectId = ws, username = null, passwordHash = null, displayName = name)

    @Test
    fun `精确显示名命中`() {
        val a = member("老大")
        val b = member("老二")
        assertEquals(setOf(b.objectId), NotificationService.extractMentions("请 @老二 看下", listOf(a, b)))
    }

    @Test
    fun `长名优先 - 含空格名不被短名抢夺`() {
        val short = member("QA")
        val long = member("QA Agent")
        // 若短名先扫,会吃掉「QA」部分,long 便不再命中
        assertEquals(
            setOf(long.objectId),
            NotificationService.extractMentions("请 @QA Agent 复核", listOf(short, long)),
        )
    }

    @Test
    fun `同一人多次 @ 只算一次`() {
        val a = member("老大")
        assertEquals(
            setOf(a.objectId),
            NotificationService.extractMentions("@老大 看这个,@老大 再看这个", listOf(a)),
        )
    }

    @Test
    fun `围栏代码块与行内反引号内的 @ 不解析`() {
        val a = member("老大")
        val body = """
            ```kotlin
            // @老大 示例
            ```
            行内 `` `@老大` `` 也不算,但正文 @老大 要算。
        """.trimIndent()
        assertEquals(setOf(a.objectId), NotificationService.extractMentions(body, listOf(a)))
        assertEquals(
            emptySet<UUID>(),
            NotificationService.extractMentions("```\n@老大\n```", listOf(a)),
        )
        assertEquals(emptySet<UUID>(), NotificationService.extractMentions("`@老大`", listOf(a)))
    }

    @Test
    fun `未知名字静默忽略 - 不报错不产通知`() {
        val a = member("老大")
        assertEquals(emptySet<UUID>(), NotificationService.extractMentions("@张三 请看", listOf(a)))
        // 无 @ 符号亦不命中(裸显示名不算)
        assertEquals(emptySet<UUID>(), NotificationService.extractMentions("老大 请看", listOf(a)))
    }
}
