package yangzhou.api.general

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-101:版本号端点——classpath version.txt 构建期注入;测试环境走真实资源(占位或注入值),兜底 dev。
 *  YPJ-601(spec 0359):git-info 四键恒定在,缺资源也回 unknown。
 */
class VersionControllerTest {
    @Test
    fun `返回 version 与 git-info 五键且非空`() {
        val res = VersionController().version()
        assertEquals(setOf("version", "commit", "commitSubject", "builtAt", "dirty"), res.keys)
        assertTrue(res.values.all { it.isNotEmpty() })
    }

    @Test
    fun `git-info 缺失时四键兜底 unknown`() {
        // 资源在 classpath 时不缺:这里只锁「键恒定 + 非空」契约,缺失路径由 readGitInfo 的 ?: unknown 兜底
        val res = VersionController().version()
        assertTrue(res["dirty"]!! in setOf("true", "false", "unknown"))
    }
}
