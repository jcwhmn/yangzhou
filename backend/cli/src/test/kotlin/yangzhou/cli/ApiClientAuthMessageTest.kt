package yangzhou.cli

import kotlin.test.Test
import kotlin.test.assertTrue

/** YPJ-370(spec 0240 §8):401 文案——被踢与普通失效可区分,且都带重登指引。 */
class ApiClientAuthMessageTest {
    private val server = "http://localhost:8080"

    @Test
    fun `SESSION_REPLACED 文案说明已在别处登录并给重登指引`() {
        val msg = unauthorizedMessage(server, "SESSION_REPLACED")
        assertTrue(msg.contains("已在别处登录"), msg)
        assertTrue(msg.contains("yz login --server $server"), msg)
    }

    @Test
    fun `普通 401 也说会话失效,不误报为被踢`() {
        for (code in listOf(null, "UNAUTHORIZED")) {
            val msg = unauthorizedMessage(server, code)
            assertTrue(!msg.contains("已在别处登录"), msg)
            assertTrue(msg.contains("会话已失效"), msg)
            assertTrue(msg.contains("yz login --server $server"), msg)
        }
    }
}
