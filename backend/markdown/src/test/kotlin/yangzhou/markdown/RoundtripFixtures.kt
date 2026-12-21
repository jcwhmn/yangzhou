package yangzhou.markdown

/**
 * YPJ-614(spec 0379 §3.2):往返黄金夹具——G1–G6 黄金样例 + X1–X8 XSS 载荷。
 * 与 web/lib/content/roundtripFixtures.ts 用例编号对齐、内容逐字一致(漂移 = 双侧回归红);M2 编辑器往返按编号引用。
 */
object RoundtripFixtures {
    val GOLDEN: Map<String, String> = mapOf(
        "G1" to "# 标题一\n\n正文段落,含**粗体**与*斜体*。",
        "G2" to "| 列A | 列B |\n|-----|-----|\n| 1   | 2   |\n| 3   | 4   |",
        "G3" to "# 行内 `code` 与代码块\n\n```js\nconst answer = 42;\n```",
        "G4" to "- [x] 已办\n- [ ] 待办",
        "G5" to "> 引用一行\n\n~~删除线~~ 与 [外链](https://example.com/a)",
        "G6" to "## 混合样例\n\n正文夹载荷:<script>alert(1)</script>\n\n| k | v |\n|---|---|\n| a | b |\n\n- [ ] 待办\n\n[x](javascript:alert(1))",
    )

    val XSS: Map<String, String> = mapOf(
        "X1" to "<script>alert(1)</script>",
        "X2" to "<img src=x onerror=alert(1)>",
        "X3" to "[x](javascript:alert(1))",
        "X4" to "[x](data:text/html,<script>)",
        "X5" to "<a href=\"javascript:alert(1)\">y</a>",
        "X6" to "<iframe src=//evil></iframe>",
        "X7" to "<div onclick=\"alert(1)\">z</div>",
        "X8" to "<b><i>未闭合",
    )
}
