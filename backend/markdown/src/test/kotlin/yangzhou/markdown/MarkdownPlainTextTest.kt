package yangzhou.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownPlainTextTest {
    @Test
    fun `should strip inline markers and keep text`() {
        val out = MarkdownPlainText.render("**粗** *斜* ~~删~~ `code`")
        assertEquals("粗 斜 删 code", out)
    }

    @Test
    fun `should keep headings text without hashes`() {
        val out = MarkdownPlainText.render("# 一级\n\n正文")
        assertEquals("一级\n\n正文", out)
    }

    @Test
    fun `should render lists with prefixes`() {
        assertEquals("- 甲\n- 乙", MarkdownPlainText.render("- 甲\n- 乙"))
        assertEquals("1. 甲\n2. 乙", MarkdownPlainText.render("1. 甲\n2. 乙"))
    }

    @Test
    fun `should render tables row per line`() {
        val out = MarkdownPlainText.render("| 项 | 值 |\n|---|---|\n| a | 1 |")
        assertEquals("项 | 值\na | 1", out)
    }

    @Test
    fun `should keep code block content but drop fences`() {
        val out = MarkdownPlainText.render("```kt\nval a = 1\n```")
        assertEquals("val a = 1", out)
    }

    @Test
    fun `should show link text and fall back to destination`() {
        assertEquals("看这里", MarkdownPlainText.render("[看这里](https://a.b/c)"))
        assertTrue(MarkdownPlainText.render("[](https://a.b/c)").contains("https://a.b/c"))
    }

    @Test
    fun `should keep raw html literal`() {
        val out = MarkdownPlainText.render("<branch> 已合并")
        assertTrue(out.contains("<branch>"), out)
    }

    @Test
    fun `should drop emphasis markers in legacy mixed content`() {
        val out = MarkdownPlainText.render("### 验收清单\n\n- [ ] 甲 **粗**\n- [x] 乙")
        assertFalse(out.contains("**"), out)
        assertFalse(out.contains("###"), out)
        assertTrue(out.contains("验收清单"), out)
        assertTrue(out.contains("- 甲 粗"), out)
    }

    @Test
    fun `should handle empty input`() {
        assertEquals("", MarkdownPlainText.render(null))
        assertEquals("", MarkdownPlainText.render(""))
    }
}
