/** YPJ-614(spec 0379 §3.2):往返黄金夹具——G1–G6 黄金样例 + X1–X8 XSS 载荷。
 *  与 backend/markdown 测试侧用例编号对齐、内容逐字一致(漂移 = 双侧回归红);M2 编辑器往返按编号引用。 */

export const GOLDEN = {
  G1: "# 标题一\n\n正文段落,含**粗体**与*斜体*。",
  G2: "| 列A | 列B |\n|-----|-----|\n| 1   | 2   |\n| 3   | 4   |",
  G3: "# 行内 `code` 与代码块\n\n```js\nconst answer = 42;\n```",
  G4: "- [x] 已办\n- [ ] 待办",
  G5: "> 引用一行\n\n~~删除线~~ 与 [外链](https://example.com/a)",
  G6: "## 混合样例\n\n正文夹载荷:<script>alert(1)</script>\n\n| k | v |\n|---|---|\n| a | b |\n\n- [ ] 待办\n\n[x](javascript:alert(1))",
} as const;

export const XSS = {
  X1: "<script>alert(1)</script>",
  X2: "<img src=x onerror=alert(1)>",
  X3: "[x](javascript:alert(1))",
  X4: "[x](data:text/html,<script>)",
  X5: '<a href="javascript:alert(1)">y</a>',
  X6: "<iframe src=//evil></iframe>",
  X7: '<div onclick="alert(1)">z</div>',
  X8: "<b><i>未闭合",
} as const;

/** YPJ-644(spec 0390):CJK flanking 已知限制样本。
 *  `**` 紧贴中文(前接非标点)时非 left-flanking → CommonMark 不解析(Obsidian/micromark 同结论)。
 *  **不进 GOLDEN** —— 那里断言载入→序列化→再载入幂等,而本形态第一步就非幂等。 */
export const CJK_FLANKING = {
  /** 编辑器产出的、第一条即非 flanking 的序列化形态 */
  F1: '改为**"简谱 + 孔位标注"横排流动谱**（类似）',
  /** F1 再载入后的转义不动点 */
  F2: '改为\\*\\*"简谱 + 孔位标注"横排流动谱\\*\\*（类似）',
} as const;
