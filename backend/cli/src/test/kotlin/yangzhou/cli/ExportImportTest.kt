package yangzhou.cli

import tools.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** spec 0090:parseCsv(RFC4180 子集)与 esc 的纯转换行为锁定——Linear CSV 导入正确性的地基。 */
class ExportImportTest {

    @Test
    fun `basic two rows map header to values`() {
        val rows = ExportImport.parseCsv("number,title\r\nYPJ-1,alpha\r\nYPJ-2,beta\r\n")
        assertEquals(2, rows.size)
        assertEquals("YPJ-1", rows[0]["number"])
        assertEquals("beta", rows[1]["title"])
    }

    @Test
    fun `quoted field keeps commas`() {
        val rows = ExportImport.parseCsv("a,b\r\n\"x,y\",z\r\n")
        assertEquals("x,y", rows[0]["a"])
        assertEquals("z", rows[0]["b"])
    }

    @Test
    fun `doubled quotes unescape inside quotes`() {
        val rows = ExportImport.parseCsv("a\r\n\"he said \"\"hi\"\"\"\r\n")
        assertEquals("he said \"hi\"", rows[0]["a"])
    }

    @Test
    fun `newline inside quotes stays in field`() {
        val rows = ExportImport.parseCsv("a,b\r\n\"l1\nl2\",c\r\n")
        assertEquals("l1\nl2", rows[0]["a"])
        assertEquals("c", rows[0]["b"])
    }

    @Test
    fun `fully empty line skipped and header trimmed`() {
        val rows = ExportImport.parseCsv(" a , b \r\n\r\n1,2\r\n")
        assertEquals(1, rows.size)
        assertEquals("1", rows[0]["a"])
        assertEquals("2", rows[0]["b"])
    }

    @Test
    fun `short data row pads missing columns`() {
        val rows = ExportImport.parseCsv("a,b,c\r\n1\r\n")
        assertEquals("", rows[0]["b"])
        assertEquals("", rows[0]["c"])
    }

    @Test
    fun `esc leaves plain value untouched`() {
        assertEquals("plain", ExportImport.esc("plain"))
    }

    @Test
    fun `esc wraps value containing comma quote or newline`() {
        assertEquals("\"a,b\"", ExportImport.esc("a,b"))
        assertEquals("\"a\"\"b\"", ExportImport.esc("a\"b"))
        assertEquals("\"a\nb\"", ExportImport.esc("a\nb"))
    }

    @Test
    fun `sanitizeDescription keeps valid markdown untouched`() {
        val md = "## 标题\n\n- 甲\n- 乙"
        assertEquals(md to false, ExportImport.sanitizeDescription(md))
        assertEquals(null to false, ExportImport.sanitizeDescription(null))
        assertEquals(null to false, ExportImport.sanitizeDescription("   "))
    }

    @Test
    fun `sanitizeDescription downgrades invalid markdown to plain text`() {
        val (desc, downgraded) = ExportImport.sanitizeDescription("#### 四级\n\n**粗** [x](javascript:alert(1))")
        assertEquals(true, downgraded)
        assertEquals("四级\n\n粗 x", desc)
    }

    // ---- YPJ-622(spec 0403 §4):renderProjectMarkdown 真值表 ----

    private val mapper = ObjectMapper()
    private fun item(
        ref: String,
        title: String,
        status: String? = "进行中",
        type: String = "task",
        description: String? = null,
    ) = mapper.readTree(
        """{"number":"$ref","title":"$title","status":${status?.let { "\"$it\"" } ?: "null"},"type":"$type","description":${description?.let { mapper.writeValueAsString(it) } ?: "null"}}""",
    )

    @Test
    fun `renderMd project header with items meta and raw description`() {
        val project = mapper.readTree("""{"key":"YPJ","name":"扬州"}""")
        val md = ExportImport.renderProjectMarkdown(
            project,
            listOf(item("YPJ-1", "甲", description = "## 小标题\n\n- 乙")),
        )
        assertTrue(md.startsWith("# 扬州(YPJ)"), md)
        assertTrue(md.contains("## YPJ-1 甲"), md)
        assertTrue(md.contains("状态:进行中 · 类型:task"), md)
        assertTrue(md.contains("## 小标题"), "描述应原文照贴:$md")
        assertTrue(md.contains("- 乙"), md)
    }

    @Test
    fun `renderMd skips meta and description when absent`() {
        val project = mapper.readTree("""{"key":"K","name":"N"}""")
        val md = ExportImport.renderProjectMarkdown(
            project,
            listOf(item("K-1", "无描述", status = null, description = null)),
        )
        assertTrue(!md.contains("状态:"), md)
        assertEquals("# N(K)\n\n## K-1 无描述\n类型:task\n", md)
    }

    @Test
    fun `renderMd empty project yields header only`() {
        val project = mapper.readTree("""{"key":"K","name":"N"}""")
        assertEquals("# N(K)\n", ExportImport.renderProjectMarkdown(project, emptyList()))
    }

    @Test
    fun `renderMd keeps attachment reference url verbatim`() {
        val project = mapper.readTree("""{"key":"K","name":"N"}""")
        val url = "/api/items/22222222-2222-2222-2222-222222222222/attachments/11111111-1111-1111-1111-111111111111"
        val md = ExportImport.renderProjectMarkdown(
            project,
            listOf(item("K-1", "带图", description = "![截图]($url)")),
        )
        assertTrue(md.contains("![截图]($url)"), "规范引用 URL 应原样保留:$md")
    }
}
