package yangzhou.markdown

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0400(YPJ-619 §2.2):稳定 token 解析与渲染。 */
class MentionCodecTest {
    private val alice = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val bob = UUID.fromString("22222222-2222-2222-2222-222222222222")

    @Test
    fun `ids 取出稳定 token 并去重`() {
        val body = "请看 @{$alice} 和 @{$alice},还有 @{$bob}"
        assertEquals(setOf(alice, bob), MentionCodec.ids(body))
    }

    @Test
    fun `代码块与行内代码里的 token 不算提及`() {
        val body = "```\n@{$alice}\n```\n正文 `@{$bob}` 与 @{$alice}"
        assertEquals(setOf(alice), MentionCodec.ids(body))
    }

    @Test
    fun `非法 uuid 与普通 at 文本忽略`() {
        assertTrue(MentionCodec.ids("@{} @{not-a-uuid} @某人 @{11111111-1111-1111-1111-11111111111}").isEmpty())
    }

    @Test
    fun `legacy @显示名 不进稳定 token`() {
        assertTrue(MentionCodec.ids("@张三 你好").isEmpty())
    }

    @Test
    fun `render 用当前显示名,未知 id 回落 未知成员`() {
        val body = "@{$alice} 与 @{$bob}"
        assertEquals("@爱丽丝 与 @未知成员", MentionCodec.render(body, mapOf(alice to "爱丽丝")))
    }

    @Test
    fun `render 对 legacy 与代码块原样不动`() {
        val body = "```\n@{$alice}\n```\n@张三"
        assertEquals(body, MentionCodec.render(body, mapOf(alice to "爱丽丝")))
    }
}
