package yangzhou.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** YPJ-668(spec 0430):items branch 选项——选项全来自全局 flags(`--x` 被 run() 先剥走)。 */
class BranchArgsTest {
    @Test
    fun `默认 base=main 无补挂 切换开启`() {
        val a = parseBranchArgs(emptyMap())
        assertEquals("main", a.base)
        assertTrue(a.alsoItems.isEmpty())
        assertFalse(a.noSwitch)
    }

    @Test
    fun `--base 覆盖基线`() {
        assertEquals("release/2.0", parseBranchArgs(mapOf("base" to "release/2.0")).base)
    }

    @Test
    fun `--base 空值回落 main`() {
        assertEquals("main", parseBranchArgs(mapOf("base" to "")).base)
    }

    @Test
    fun `--items 同时接受逗号和顿号`() {
        assertEquals(listOf("YPJ-B", "YPJ-C", "YPJ-D"), parseBranchArgs(mapOf("items" to "YPJ-B,YPJ-C、YPJ-D")).alsoItems)
    }

    @Test
    fun `--no-switch 置位`() {
        val a = parseBranchArgs(mapOf("base" to "main", "no-switch" to ""))
        assertTrue(a.noSwitch)
        assertEquals("main", a.base)
    }
}
