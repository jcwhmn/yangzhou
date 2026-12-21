package yangzhou.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownContentValidatorTest {
    private val validator = MarkdownContentValidator(ContentPolicy.load())

    private fun check(
        surface: ContentSurface,
        text: String?,
    ) = validator.validate(surface, text)

    @Test
    fun `should pass empty and plain text`() {
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, null))
        assertEquals(emptyList(), check(ContentSurface.COMMENT, ""))
        assertEquals(emptyList(), check(ContentSurface.COMMENT, "普通一段话,含 snake_case_标识符 与 2026-12-21"))
    }

    @Test
    fun `should reject over-long text by code points`() {
        val tooLong = "好".repeat(20_001)
        val messages = check(ContentSurface.COMMENT, tooLong)
        assertEquals(1, messages.size)
        assertTrue(messages[0].contains("最多 20000 字"), messages[0])
        assertTrue(messages[0].contains("20001"), messages[0])
    }

    @Test
    fun `should count code points not utf16 units`() {
        // 20000 个 emoji = 40000 个 UTF-16 单元,但只有 20000 个 code point → 放行
        assertEquals(emptyList(), check(ContentSurface.COMMENT, "😀".repeat(20_000)))
        // 20001 个 emoji 超限
        assertTrue(check(ContentSurface.COMMENT, "😀".repeat(20_001)).isNotEmpty())
    }

    @Test
    fun `should reject heading deeper than allowed`() {
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, "### 三级"))
        val messages = check(ContentSurface.DESCRIPTION, "#### 四级")
        assertTrue(messages[0].contains("h3"), messages[0])
    }

    @Test
    fun `should reject list nesting deeper than five`() {
        val five = (1..5).joinToString("\n") { "  ".repeat(it - 1) + "- 第 $it 层" }
        assertEquals(emptyList(), check(ContentSurface.COMMENT, five))
        val six = (1..6).joinToString("\n") { "  ".repeat(it - 1) + "- 第 $it 层" }
        assertTrue(check(ContentSurface.COMMENT, six)[0].contains("5 层"))
    }

    @Test
    fun `should reject tables with too many rows`() {
        val header = "| a | b |\n|---|---|\n"
        val rows = (1..100).joinToString("") { "| $it | x |\n" }
        // comment 上限 100 行(含表头 → 101 行超限)
        assertTrue(check(ContentSurface.COMMENT, header + rows).isNotEmpty())
        // description 上限 200 行 → 放行
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, header + rows))
    }

    @Test
    fun `should allow wide tables since column count is unlimited`() {
        val cols = (1..60).joinToString("|") { "c$it" }
        val sep = (1..60).joinToString("|") { "---" }
        val line = (1..60).joinToString("|") { "v" }
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, "|$cols|\n|$sep|\n|$line|"))
    }

    @Test
    fun `should reject too many links`() {
        val ok = (1..50).joinToString(" ") { "[$it](https://a.b/$it)" }
        assertEquals(emptyList(), check(ContentSurface.COMMENT, ok))
        val tooMany = (1..51).joinToString(" ") { "[$it](https://a.b/$it)" }
        assertTrue(check(ContentSurface.COMMENT, tooMany)[0].contains("链接最多 50"))
    }

    @Test
    fun `should reject dangerous link protocols and allow relative ones`() {
        assertTrue(check(ContentSurface.COMMENT, "[x](javascript:alert(1))")[0].contains("链接协议"))
        assertTrue(check(ContentSurface.COMMENT, "[x](data:text/html;base64,AAA)")[0].contains("链接协议"))
        assertEquals(emptyList(), check(ContentSurface.COMMENT, "[x](/p/YPJ/i/uuid)"))
        assertEquals(emptyList(), check(ContentSurface.COMMENT, "[x](https://a.b/c)"))
    }

    @Test
    fun `should allow only platform attachment images`() {
        val attachment = "/api/items/3f7c1a52-1e2b-4f09-9a3c-5b6d7e8f9a0b/attachments/1c2d3e4f-5a6b-7c8d-9e0f-1a2b3c4d5e6f"
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, "![图]($attachment)"))
        assertTrue(check(ContentSurface.DESCRIPTION, "![图](https://evil.example/x.png)")[0].contains("外链图片"))
    }

    @Test
    fun `should reject too many mentions and ignore code blocks`() {
        val twenty = (1..21).joinToString(" ") { "@user$it" }
        assertTrue(check(ContentSurface.COMMENT, twenty)[0].contains("@提及 最多 20"))
        val inCode = "```\n" + (1..30).joinToString(" ") { "@user$it" } + "\n```"
        assertEquals(emptyList(), check(ContentSurface.COMMENT, inCode))
    }

    @Test
    fun `should not reject raw html because rendering escapes it`() {
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, "分支 <branch> 已合并;见 <YPJ-123>"))
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, "<script>alert(1)</script>"))
    }

    @Test
    fun `should not reject the same-shaped legacy content`() {
        val legacy = "# 背景\n- 甲\n  - 乙\n\n| 项 | 值 |\n|---|---|\n| a | 1 |\n\n```kt\nval a = 1\n```\n\n- [ ] 待办"
        assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, legacy))
    }

    // ---- YPJ-614(spec 0379 §2.2):XSS 载荷矩阵与黄金夹具(与 web/lib/content/roundtripFixtures.ts 编号逐字对齐) ----

    @Test
    fun `should pass html payloads and reject dangerous protocols in the XSS matrix`() {
        // 边界分工:原始 HTML(script/img/iframe/事件属性)放行——转义归渲染层;危险协议(javascript:/data:)归校验器 400
        val pass = listOf("X1", "X2", "X5", "X6", "X7", "X8")
        val reject = listOf("X3", "X4")
        for (id in pass) {
            val payload = RoundtripFixtures.XSS.getValue(id)
            assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, payload), "$id 应放行")
            assertEquals(emptyList(), check(ContentSurface.COMMENT, payload), "$id 应放行")
        }
        for (id in reject) {
            val messages = check(ContentSurface.DESCRIPTION, RoundtripFixtures.XSS.getValue(id))
            assertTrue(messages[0].contains("不允许的链接协议"), "$id 应被协议负则拒:$messages")
        }
    }

    @Test
    fun `should keep golden fixtures stable through plainText and validation`() {
        for ((id, sample) in RoundtripFixtures.GOLDEN) {
            val plain = MarkdownPlainText.render(sample)
            assertTrue(plain.isNotEmpty(), "$id plainText 不应为空")
            // D5:原始 HTML 按字面量保留(可读文本,非可执行标签);G6 夹 X1 → 字面量必须在场
            if (id == "G6") assertTrue(plain.contains("<script>alert(1)</script>"), "$id plainText 应保留 HTML 字面量")
            // G6 夹 javascript: 载荷,按设计被协议负则拒(其余 G 组合规)
            if (id == "G6") {
                assertTrue(check(ContentSurface.DESCRIPTION, sample)[0].contains("不允许的链接协议"), "$id 应被协议负则拒")
            } else {
                assertEquals(emptyList(), check(ContentSurface.DESCRIPTION, sample), "$id 应合规")
            }
        }
        // X 载荷经 plainText 同样按字面量保留(D5;与 G6 断言同口径,不再重复)
    }
}
