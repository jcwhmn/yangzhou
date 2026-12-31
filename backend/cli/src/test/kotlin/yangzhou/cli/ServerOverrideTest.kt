package yangzhou.cli

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-671(spec 0433):命令 --server / YZ_SERVER 只对本命令生效,绝不改写全局当前 server。 */
class ServerOverrideTest {
    private val home: File = Files.createTempDirectory("yz-server-override-test").toFile()
    private val dev = "http://localhost:8081"
    private val prod = "http://localhost:8080"

    @AfterTest
    fun cleanup() {
        home.deleteRecursively()
    }

    private fun currentBytes(): ByteArray? = File(home, ".yangzhou/current").takeIf { it.exists() }?.readBytes()

    @Test
    fun `命令 --server 优先于 YZ_SERVER,空值视同未设,尾斜杠归一`() {
        assertEquals("http://x:1", serverOverride("http://x:1/", "http://y:2"))
        assertEquals("http://y:2", serverOverride(null, "http://y:2"))
        assertEquals("http://y:2", serverOverride("", "http://y:2"))
        assertEquals("http://y:2", serverOverride("   ", "http://y:2"))
        assertNull(serverOverride(null, null))
        assertNull(serverOverride("", ""))
    }

    @Test
    fun `同进程交替对两 server 取数_current 字节不变且全局默认不污染`() {
        val store = SessionStore(home)
        store.save(Session(dev, "tok-dev"))
        store.save(Session(prod, "tok-prod")) // 最后 login 的是当前 = prod
        assertEquals(prod, store.currentServer())
        val before = currentBytes()

        val devClient = ApiClient.create(dev, store)
        assertEquals("tok-dev", devClient.requireSession().token)
        assertEquals(prod, store.currentServer())
        val prodClient = ApiClient.create(prod, store)
        assertEquals("tok-prod", prodClient.requireSession().token)
        assertEquals(dev, ApiClient.create(dev, store).requireSession().server)

        assertEquals(before?.toList(), currentBytes()?.toList(), "显式 --server 不得写 ~/.yangzhou/current")

        // 不带 --server 时仍跟随全局当前值(未被上两步改动)
        assertEquals("tok-prod", ApiClient.create(null, store).requireSession().token)
    }

    @Test
    fun `未登录该 server 报错指向 yz login --server 且不改 current`() {
        val store = SessionStore(home)
        store.save(Session(dev, "tok-dev"))
        val before = currentBytes()

        val client = ApiClient.create("http://localhost:8082", store)
        val e = assertFailsWith<IllegalStateException> { client.requireSession() }

        val msg = e.message.orEmpty()
        assertTrue(msg.contains("未登录:http://localhost:8082"), "应指明哪台未登录:$msg")
        assertTrue(msg.contains("yz login --server http://localhost:8082"), "应给重登指引:$msg")
        assertEquals(before?.toList(), currentBytes()?.toList())
    }

    @Test
    fun `无显式 server 时的错误文案与现状一致`() {
        val client = ApiClient.create(null, SessionStore(home))
        val msg = assertFailsWith<IllegalStateException> { client.requireSession() }.message.orEmpty()
        assertEquals("未登录,先运行:yz login --server <URL> -u <用户名> -p <密码>", msg)
    }
}
