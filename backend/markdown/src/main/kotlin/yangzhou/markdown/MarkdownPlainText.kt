package yangzhou.markdown

import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/**
 * Markdown → 纯文本(YPJ-612 / spec 0373 §3.7;SRS §9.3「收敛为单一后端函数」)。
 *
 * 目的只是「人读的摘要 / CLI 输出」,**不做渲染**:丢标记、保文本与结构近似:
 * 列表带 `- `/`1. ` 前缀、表格按 ` | ` 连行、代码块保留内容、链接优先显示文字。
 */
object MarkdownPlainText {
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

    fun render(markdown: String?): String {
        if (markdown.isNullOrEmpty()) return ""
        val out = StringBuilder()
        walk(parser.parse(markdown), out)
        return out
            .toString()
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun walk(
        node: Node,
        out: StringBuilder,
    ) {
        when (node) {
            is Heading, is Paragraph -> {
                inline(node, out)
                out.append("\n\n")
            }
            is BulletList -> list(node, out, ordered = false)
            is OrderedList -> list(node, out, ordered = true)
            is BlockQuote -> {
                children(node, out)
                out.append("\n")
            }
            is FencedCodeBlock -> {
                out.append((node as FencedCodeBlock).literal.orEmpty().trimEnd()).append("\n\n")
            }
            is IndentedCodeBlock -> {
                out.append((node as IndentedCodeBlock).literal.orEmpty().trimEnd()).append("\n\n")
            }
            is HtmlBlock -> out.append((node as HtmlBlock).literal.orEmpty().trimEnd()).append("\n\n")
            is ThematicBreak -> out.append("---\n\n")
            is TableBlock -> table(node, out)
            is ListItem -> {
                children(node, out)
            }
            else -> children(node, out)
        }
    }

    private fun list(
        node: Node,
        out: StringBuilder,
        ordered: Boolean,
    ) {
        var index = 0
        var cur = node.firstChild
        while (cur != null) {
            if (cur is ListItem) {
                index++
                val item = StringBuilder()
                children(cur, item)
                val text = item.toString().trim()
                if (text.isNotEmpty()) {
                    out.append(if (ordered) "$index. " else "- ")
                    out.append(text).append("\n")
                }
            }
            cur = cur.next
        }
        out.append("\n")
    }

    private fun table(
        node: Node,
        out: StringBuilder,
    ) {
        appendRows(node, out)
        out.append("\n")
    }

    /** TableBlock → (TableHead | TableBody) → TableRow;行按出现顺序落行。 */
    private fun appendRows(
        node: Node,
        out: StringBuilder,
    ) {
        var cur = node.firstChild
        while (cur != null) {
            when (cur) {
                is TableRow -> {
                    val cells = mutableListOf<String>()
                    var cellNode = cur.firstChild
                    while (cellNode != null) {
                        if (cellNode is TableCell) {
                            val cell = StringBuilder()
                            inline(cellNode, cell)
                            cells += cell.toString().trim()
                        }
                        cellNode = cellNode.next
                    }
                    out.append(cells.joinToString(" | ")).append("\n")
                }
                else -> appendRows(cur, out)
            }
            cur = cur.next
        }
    }

    /** 行内节点:丢标记,保留文字;链接/图片按文案规则降级。 */
    private fun inline(
        node: Node,
        out: StringBuilder,
    ) {
        var cur = node.firstChild
        while (cur != null) {
            when (cur) {
                is Text -> out.append(cur.literal)
                is Code -> out.append((cur as Code).literal)
                is SoftLineBreak, is HardLineBreak -> out.append("\n")
                is Link -> {
                    val label = textOf(cur)
                    out.append(label.ifEmpty { (cur as Link).destination })
                }
                is Image -> {
                    val alt = textOf(cur)
                    out.append(alt.ifEmpty { (cur as Image).destination })
                }
                is HtmlInline -> out.append((cur as HtmlInline).literal)
                is StrongEmphasis, is Emphasis, is org.commonmark.node.Node -> inline(cur, out)
            }
            cur = cur.next
        }
    }

    private fun textOf(node: Node): String {
        val sb = StringBuilder()
        inline(node, sb)
        return sb.toString().trim()
    }

    private fun children(
        node: Node,
        out: StringBuilder,
    ) {
        var cur = node.firstChild
        while (cur != null) {
            walk(cur, out)
            cur = cur.next
        }
    }
}
