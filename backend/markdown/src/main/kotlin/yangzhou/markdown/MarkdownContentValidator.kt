package yangzhou.markdown

import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.OrderedList
import org.commonmark.node.Text
import org.commonmark.parser.Parser

/** 四个内容表面(SRS §1.2);policyKey 对应 content-policy.json 的 surfaces 键。 */
enum class ContentSurface(
    val policyKey: String,
    val label: String,
) {
    DESCRIPTION("description", "描述"),
    COMMENT("comment", "评论"),
    MILESTONE("milestone", "里程碑描述"),
    CLOSE_NOTE("closeNote", "关闭说明"),
}

/**
 * 内容规范校验(YPJ-612 / spec 0373 §3.4):commonmark-java 解析 AST 后按策略判限。
 *
 * - 只读不改写(D22);`MarkdownPlainText` 是另一条读路径。
 * - 原始 HTML **不拒绝**(SRS D5:渲染侧按字面量转义;硬拒会让存量 39 条 `<branch>` 描述不可编辑)。
 * - 返回人话消息列表;HTTP 映射与字段级错误由 api 层负责(本模块零 Spring)。
 */
class MarkdownContentValidator(
    private val policy: ContentPolicy,
) {
    private val parser =
        Parser
            .builder()
            .extensions(
                listOf(
                    TablesExtension.create(),
                    StrikethroughExtension.create(),
                    TaskListItemsExtension.create(),
                ),
            ).build()
    private val attachmentImage = Regex(policy.attachmentImagePattern)
    private val allowedProtocols = policy.linkProtocols.map { it.lowercase() }.toSet()

    /** 校验并返回违规消息(空 = 通过)。 */
    fun validate(
        surface: ContentSurface,
        text: String?,
    ): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        val limits = policy.surface(surface.policyKey)
        val chars = text.codePointCount(0, text.length)
        if (chars > limits.maxChars) {
            return listOf("${surface.label}最多 ${limits.maxChars} 字(当前 $chars)")
        }
        val collector = Collector(limits, allowedProtocols, attachmentImage)
        parser.parse(text).accept(collector)
        return collector.messages(surface.label)
    }

    private class Collector(
        private val limits: SurfacePolicy,
        private val allowedProtocols: Set<String>,
        private val attachmentImage: Regex,
    ) : AbstractVisitor() {
        // spec 0400(YPJ-619):稳定形态 @{uuid} 与 legacy @显示名 同计入上限
        private val mentionPattern =
            Regex("(?<![\\p{L}\\p{N}_])@(\\{[0-9a-fA-F-]{36}\\}|[\\p{L}\\p{N}_.-]{1,40})")
        private val forbiddenProtocols = setOf("javascript", "data", "vbscript", "file", "ftp")
        private var listDepth = 0
        private var deepestList = 0
        private var deepestHeading = 0
        private var links = 0
        private var images = 0
        private var mentions = 0
        private var badLinks = 0
        private var badImages = 0
        private var tablesOverRows = 0
        private var tableRows = 0
        private var widestTable = 0

        override fun visit(heading: Heading) {
            if (heading.level > deepestHeading) deepestHeading = heading.level
            visitChildren(heading)
        }

        override fun visit(bulletList: BulletList) = visitList(bulletList)

        override fun visit(orderedList: OrderedList) = visitList(orderedList)

        private fun visitList(list: org.commonmark.node.Node) {
            listDepth++
            if (listDepth > deepestList) deepestList = listDepth
            visitChildren(list)
            listDepth--
        }

        override fun visit(link: Link) {
            links++
            val scheme = link.destination?.substringBefore(':')?.lowercase()
            // 无 scheme(相对路径、#anchor)放行:无 XSS 面,且存量可能有
            if (scheme != null && scheme in forbiddenProtocols && scheme !in allowedProtocols) badLinks++
            visitChildren(link)
        }

        override fun visit(image: Image) {
            images++
            if (!attachmentImage.matches(image.destination ?: "")) badImages++
            visitChildren(image)
        }

        override fun visit(text: Text) {
            mentions += mentionPattern.findAll(text.literal).count()
        }

        // 代码块/行内代码内的内容不算提及,也不当链接
        override fun visit(fencedCodeBlock: FencedCodeBlock) = Unit

        override fun visit(indentedCodeBlock: IndentedCodeBlock) = Unit

        override fun visit(code: Code) = Unit

        override fun visit(htmlBlock: HtmlBlock) = Unit

        override fun visit(htmlInline: HtmlInline) = Unit

        override fun visit(customBlock: CustomBlock) {
            if (customBlock !is TableBlock) {
                visitChildren(customBlock)
                return
            }
            val rowsBefore = tableRows
            visitChildren(customBlock)
            if (tableRows - rowsBefore > limits.maxTableRows) tablesOverRows++
        }

        override fun visit(customNode: CustomNode) {
            if (customNode !is TableRow) {
                visitChildren(customNode)
                return
            }
            tableRows++
            var cells = 0
            var cur = customNode.firstChild
            while (cur != null) {
                if (cur is TableCell) cells++
                cur = cur.next
            }
            if (cells > widestTable) widestTable = cells
            visitChildren(customNode)
        }

        fun messages(label: String): List<String> {
            val out = mutableListOf<String>()
            if (deepestHeading > limits.maxHeadingLevel) {
                out += "$label 的标题最多到 h${limits.maxHeadingLevel}(发现 h$deepestHeading)"
            }
            if (deepestList > limits.maxListDepth) {
                out += "$label 的列表嵌套最多 ${limits.maxListDepth} 层(发现 $deepestList 层)"
            }
            limits.maxTableCols?.let { max ->
                if (widestTable > max) out += "$label 的表格最多 $max 列(发现 $widestTable 列)"
            }
            if (tablesOverRows > 0) {
                out += "$label 的表格最多 ${limits.maxTableRows} 行(发现超限 $tablesOverRows 个表格)"
            }
            if (links > limits.maxLinks) out += "$label 的链接最多 ${limits.maxLinks} 个(发现 $links 个)"
            if (images > limits.maxImages) out += "$label 的图片最多 ${limits.maxImages} 张(发现 $images 张)"
            limits.maxMentions?.let { max ->
                if (mentions > max) out += "$label 的 @提及 最多 $max 个(发现 $mentions 个)"
            }
            if (badLinks > 0) out += "$label 含不允许的链接协议 $badLinks 处(仅 ${allowedProtocols.joinToString("/")})"
            if (badImages > 0) out += "$label 含外链图片 $badImages 张(仅支持平台附件)"
            return out
        }
    }
}
