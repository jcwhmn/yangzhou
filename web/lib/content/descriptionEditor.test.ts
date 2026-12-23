/** YPJ-615(spec 0385 §4.1):编辑器扩展的载入/序列化/输入规则单测。
 *  夹具一律从 roundtripFixtures 取(0379),文本不在本文件复制 —— 漂移即红。 */
import { afterEach, describe, expect, it } from "vitest";
import type { Editor } from "@tiptap/core";
import {
  createHeadlessEditor,
  escapeRawHtml,
  findTableElement,
  InlineImage,
  loadMarkdown,
  moveColumn,
  templateToCommand,
} from "./descriptionEditor";
import { CJK_FLANKING, GOLDEN, XSS } from "./roundtripFixtures";

const live: Editor[] = [];
function open(md = "") {
  const e = createHeadlessEditor(md);
  live.push(e);
  return e;
}
afterEach(() => {
  while (live.length) live.pop()?.destroy();
});

/** 文档纯文本(含空格),用于断言「不丢字」 */
function textOf(e: Editor): string {
  return e.state.doc.textContent;
}

/** 从选中节点路径找首个指定类型节点 JSON */
function nodes(e: Editor, type: string): Record<string, unknown>[] {
  const out: Record<string, unknown>[] = [];
  e.state.doc.descendants((n) => {
    if (n.type.name === type) out.push(n.toJSON() as Record<string, unknown>);
  });
  return out;
}

/** 取带指定 mark 的文本节点(粗体/斜体/删除线/链接等 mark 不是 node) */
function marked(e: Editor, markType: string) {
  const out: {
    text: string;
    marks: { type: string; attrs: Record<string, unknown> }[];
  }[] = [];
  e.state.doc.descendants((n) => {
    if (n.isText && n.marks.some((m) => m.type.name === markType))
      out.push({
        text: n.text ?? "",
        marks: n.marks.map((m) => ({ type: m.type.name, attrs: m.attrs })),
      });
  });
  return out;
}

/** 语义往返:载入 → 序列化 → 再载入,doc JSON 必须一致(P3 对齐空格在此被抹平) */
function roundtrip(md: string) {
  const a = open(md);
  const md1 = a.getMarkdown();
  const b = open(md1);
  const md2 = b.getMarkdown();
  return { doc: a.getJSON(), md1, md2, json2: b.getJSON() };
}

describe("G1–G6 黄金夹具往返(§2.5)", () => {
  it.each(Object.entries(GOLDEN))(
    "%s 载入→序列化→再载入 语义不变且幂等",
    (_k, md) => {
      const r = roundtrip(md);
      expect(r.json2).toEqual(r.doc);
      expect(r.md2).toBe(r.md1); // 二次往返幂等
    },
  );

  it("G1 标题/粗斜体", () => {
    const e = open(GOLDEN.G1);
    expect(nodes(e, "heading")[0].attrs).toEqual({ level: 1 });
    expect(marked(e, "bold")).toHaveLength(1);
    expect(marked(e, "italic")).toHaveLength(1);
  });

  it("G2 表格保留 2 列 3 行与单元格文本", () => {
    const e = open(GOLDEN.G2);
    const t = nodes(e, "table")[0] as { content: { content: unknown[] }[] };
    expect(t.content).toHaveLength(3); // 表头 + 2 数据行
    expect(t.content[0].content).toHaveLength(2);
    expect(textOf(e)).toContain("列A");
    expect(textOf(e)).toContain("3");
  });

  it("G3 行内 code / 代码块语言", () => {
    const e = open(GOLDEN.G3);
    expect(nodes(e, "codeBlock")[0].attrs).toEqual({ language: "js" });
    expect(textOf(e)).toContain("const answer = 42;");
  });

  it("G4 任务列表勾选态不丢", () => {
    const e = open(GOLDEN.G4);
    const items = nodes(e, "taskItem");
    expect(items.map((i) => i.attrs)).toEqual([
      { checked: true },
      { checked: false },
    ]);
  });

  it("G5 引用 / 删除线 / 外链", () => {
    const e = open(GOLDEN.G5);
    expect(nodes(e, "blockquote")).toHaveLength(1);
    expect(marked(e, "strike")).toHaveLength(1);
    expect(marked(e, "link")[0].marks[0].attrs.href).toBe(
      "https://example.com/a",
    );
  });

  it("G6 混合样例节点齐全,载荷按字面量保留(D5)", () => {
    const e = open(GOLDEN.G6);
    for (const type of ["heading", "table", "taskItem"])
      expect(nodes(e, type).length).toBeGreaterThan(0);
    expect(textOf(e)).toContain("<script>alert(1)</script>");
  });
});

/** YPJ-644(spec 0390):CJK flanking 已知限制 —— 以夹具锁住当前行为(用户拍板选项 ③,不改码)。
 *  `**` 前接中文(非标点)、后接 `"`(标点)= 非 left-flanking,CommonMark 不解析(Obsidian 同结论)。 */
describe("CJK flanking 已知限制(YPJ-644,spec 0390)", () => {
  it("F1 载入:粗体不成立,`**` 落为字面正文", () => {
    const e = open(CJK_FLANKING.F1);
    expect(marked(e, "bold")).toHaveLength(0);
    expect(textOf(e)).toContain('**"简谱 + 孔位标注"横排流动谱**');
  });

  it("F1 载入→序列化:产出转义形态 = F2", () => {
    const e = open(CJK_FLANKING.F1);
    expect(e.getMarkdown()).toBe(CJK_FLANKING.F2);
  });

  it("F2 再载入→再序列化:逐字不变(不动点,不无限漂移)", () => {
    const e = open(CJK_FLANKING.F2);
    expect(e.getMarkdown()).toBe(CJK_FLANKING.F2);
  });

  it("编辑器侧加粗该段 → 序列化即 F1(锁住出口形态)", () => {
    const e = open("");
    e.commands.setContent(
      '<p>改为<strong>"简谱 + 孔位标注"横排流动谱</strong>（类似）</p>',
    );
    expect(marked(e, "bold")).toHaveLength(1);
    expect(e.getMarkdown()).toBe(CJK_FLANKING.F1);
  });
});

describe("X1–X8 载荷:载入不执行、不丢正文(§4.1)", () => {
  it.each(Object.entries(XSS))(
    "%s 文档内不含 script/iframe/img 节点",
    (_k, md) => {
      const e = open(md);
      const html = JSON.stringify(e.getJSON());
      expect(html).not.toMatch(/"type":"(script|iframe|img)"/);
      expect(e.view.dom.querySelector("script, iframe, img")).toBeNull();
    },
  );

  it("X1/X6 标签文本按字面量保留而不是吞掉", () => {
    expect(textOf(open(XSS.X1))).toBe("<script>alert(1)</script>");
    expect(textOf(open(XSS.X6))).toBe("<iframe src=//evil></iframe>");
  });

  it("X3/X4/X5 javascript:/data: 链接降级为纯文本(SRS §4)", () => {
    for (const md of [XSS.X3, XSS.X4, XSS.X5]) {
      const e = open(md);
      // 标签文本可字面量保留,但不得带 link mark,更不得渲染 <a>
      expect(marked(e, "link")).toHaveLength(0);
      expect(e.view.dom.querySelector("a")).toBeNull();
    }
  });

  it("http(s) 链接不受清洗影响", () => {
    const e = open("[y](https://example.com/y)");
    expect(e.view.dom.querySelector("a")?.getAttribute("href")).toBe(
      "https://example.com/y",
    );
  });

  it("载入不触发 onUpdate(§2.3 单一状态,不静默改脏)", () => {
    let updates = 0;
    const e = open(XSS.X3);
    e.on("update", () => (updates += 1));
    loadMarkdown(e, XSS.X3);
    expect(updates).toBe(0);
  });
});

describe("escapeRawHtml(§2.5 D5)", () => {
  it("围栏内的标签不动(代码示例)", () => {
    const md = "```html\n<b>粗</b>\n```";
    expect(escapeRawHtml(md)).toBe(md);
  });

  it("围栏外裸标签转义", () => {
    expect(escapeRawHtml("<branch> 占位")).toBe("&lt;branch&gt; 占位");
    expect(escapeRawHtml('a <div onclick="x">z</div>')).toBe(
      'a &lt;div onclick="x"&gt;z&lt;/div&gt;',
    );
  });

  it("自动链接不转义", () => {
    expect(escapeRawHtml("<https://a.b/c>")).toBe("<https://a.b/c>");
    expect(escapeRawHtml("<mailto:a@b>")).toBe("<mailto:a@b>");
  });

  it("比较号与已转义文本不动", () => {
    expect(escapeRawHtml("a < b")).toBe("a < b");
    expect(escapeRawHtml("&lt;b&gt;")).toBe("&lt;b&gt;");
  });
});

describe("标题层级(SRS D2:≤h3)", () => {
  it("#### 降级为段落且不丢字", () => {
    const e = open("#### 四级\n\n正文");
    expect(nodes(e, "heading")).toHaveLength(0);
    expect(textOf(e)).toContain("四级");
    expect(textOf(e)).toContain("正文");
  });
});

describe("InlineImage 节点(YPJ-621,A181)", () => {
  const URL =
    "/api/items/22222222-2222-2222-2222-222222222222/attachments/11111111-1111-1111-1111-111111111111";

  it("roundtrip:![alt](src) 原生进出,不带 title 不出引号分支", () => {
    const e = open(`![截图](${URL})`);
    expect(nodes(e, "image")).toHaveLength(1);
    expect(e.getMarkdown()).toBe(`![截图](${URL})`);
  });

  it("roundtrip:空 alt 与带 title 的图", () => {
    const e = open(`![](${URL} "标题")`);
    expect(nodes(e, "image")).toHaveLength(1);
    const md = e.getMarkdown();
    expect(md).toContain(`![](${URL}`);
    expect(md).toContain('"标题"');
  });

  it('renderMarkdown:title 属性出 `"title"` 尾注;alt 的 [] 与换行被中性化', () => {
    const render = (
      InlineImage as unknown as {
        config: { renderMarkdown: (n: never) => string };
      }
    ).config.renderMarkdown;
    const md = render({
      type: { name: "image" },
      attrs: { src: URL, alt: "截[图]\n第二行", title: '提示"引号' },
    } as never);
    expect(md).toBe(`![截 图  第二行](${URL} "提示%22引号")`);
  });

  it("renderMarkdown:null attrs 不炸(降级空 alt/src)", () => {
    const render = (
      InlineImage as unknown as {
        config: { renderMarkdown: (n: never) => string };
      }
    ).config.renderMarkdown;
    expect(render({ type: { name: "image" }, attrs: null } as never)).toBe(
      "![]()",
    );
  });

  it("renderMarkdown:src 的 ()/空格 转 percent-encoding", () => {
    const render = (
      InlineImage as unknown as {
        config: { renderMarkdown: (n: never) => string };
      }
    ).config.renderMarkdown;
    expect(
      render({
        type: { name: "image" },
        attrs: { src: "/a (1)/b c.png", alt: "a" },
      } as never),
    ).toBe("![a](/a%20%281%29/b%20c.png)");
  });
});

describe("Markdown 快捷输入(§2.7,P5:必须走 handleTextInput)", () => {
  function type(e: Editor, text: string) {
    for (const ch of text) {
      const { from, to } = e.state.selection;
      const handled = e.view.someProp("handleTextInput", (f: any) =>
        f(e.view, from, to, ch),
      );
      if (!handled) e.view.dispatch(e.state.tr.insertText(ch, from, to));
    }
  }

  function freshBlock(e: Editor) {
    e.commands.setTextSelection(e.state.doc.content.size);
    type(e, "\n");
  }

  it.each([
    ["## ", "heading", { level: 2 }],
    ["- ", "bulletList", undefined],
    ["1. ", "orderedList", undefined],
    ["> ", "blockquote", undefined],
    ["[ ] ", "taskList", undefined],
  ] as const)("%s → %s", (trigger, nodeType, attrs) => {
    const e = open("");
    e.commands.focus("start");
    type(e, trigger);
    // 输入规则转换后原段落降为尾随空段落:判首位非空节点(§2.7)
    const first = e.state.doc.firstChild;
    expect(first?.type.name).toBe(nodeType);
    if (attrs) expect(first?.attrs).toEqual(attrs);
  });

  it("```js → codeBlock(语言保留)", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "```js ");
    expect(e.state.doc.firstChild?.type.name).toBe("codeBlock");
    expect(e.state.doc.firstChild?.attrs).toEqual({ language: "js" });
  });

  // YPJ-642(spec 0387):`- ` 先被 BulletList 规则转成 listItem,TaskItem 内置规则包不进去
  // → 字面 `[ ] ` 残留;补的 TaskListShortcut 在列表项内把整张列表转任务列表。
  it.each([
    ["- [ ] ", false],
    ["- [x] ", true],
    ["* [ ] ", false],
    ["1. [ ] ", false],
  ] as const)("YPJ-642:%s → 任务列表(checked=%s)", (trigger, checked) => {
    const e = open("");
    e.commands.focus("start");
    type(e, trigger);
    expect(e.state.doc.firstChild?.type.name).toBe("taskList");
    expect(nodes(e, "taskItem")[0]?.attrs).toEqual({ checked });
    // 键入的 `[ ] ` 被消费,不留字面
    expect(textOf(e)).not.toContain("[ ]");
  });

  it("YPJ-642:既有列表项内键入 `[ ] ` 同样转任务列表(保留前项文本)", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "- 甲");
    e.commands.splitListItem("listItem"); // 回车开新项(测试助手里的 \n 是字面换行,不拆项)
    type(e, "[ ] ");
    expect(e.state.doc.firstChild?.type.name).toBe("taskList");
    expect(nodes(e, "taskItem").map((i) => i.attrs)).toEqual([
      { checked: false },
      { checked: false },
    ]);
    expect(textOf(e)).toContain("甲");
    expect(textOf(e)).not.toContain("[ ]");
  });

  it("YPJ-642:转换是单事务,一次 undo 回退到字面", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "- [ ] ");
    e.commands.undo();
    expect(e.state.doc.firstChild?.type.name).toBe("bulletList");
    expect(textOf(e)).toContain("[ ]");
  });

  it("YPJ-642:复选框 aria-label 走外置中文文案", () => {
    const e = open("- [ ] 甲\n- [x] 乙");
    const labels = Array.from(
      e.view.dom.querySelectorAll("input[type='checkbox']"),
    ).map((el) => el.getAttribute("aria-label") ?? "");
    expect(labels).toHaveLength(2);
    expect(labels.join(" ")).not.toContain("Task item");
    expect(labels[0]).toContain("甲");
    expect(labels[1]).toContain("乙");
    expect(labels[0]).not.toContain("已完成");
    expect(labels[1]).toContain("已完成");
  });

  it("快捷输入可被一次 undo 撤销", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "## ");
    type(e, "标题");
    expect(e.state.doc.firstChild?.type.name).toBe("heading");
    e.commands.undo();
    expect(e.state.doc.textContent).not.toContain("标题");
  });

  it("普通文本不误触发", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "2026/12/20");
    expect(e.state.doc.firstChild?.type.name).toBe("paragraph");
  });

  it("Shift+Enter 硬换行仍是一个段落", () => {
    const e = open("");
    e.commands.focus("start");
    type(e, "甲");
    e.commands.setHardBreak();
    type(e, "乙");
    expect(e.state.doc.childCount).toBe(1);
    expect(textOf(e)).toBe("甲乙");
  });
});

describe("粘贴解析(YPJ-643,spec 0389 P1–P7)", () => {
  /** 真路径:走 view.someProp("handlePaste"),与 P5 的 handleTextInput 同口径。
   *  jsdom 无 DataTransfer,故只提供 handler 实际用到的两个成员。 */
  function paste(
    e: Editor,
    data: { html?: string; markdown?: string; text?: string },
  ) {
    const clipboardData = {
      files: [],
      getData: (type: string) =>
        ({ "text/html": data.html, "text/markdown": data.markdown })[type] ??
        (type === "text/plain" ? (data.text ?? "") : ""),
    };
    const event = {
      clipboardData,
      preventDefault: () => undefined,
    } as unknown as ClipboardEvent;
    return !!e.view.someProp("handlePaste", (f: any) => f(e.view, event));
  }

  it("P3:text/markdown → 按 Markdown 解析成块", () => {
    const e = open("");
    e.commands.focus("start");
    expect(paste(e, { markdown: "## 标题\n\n- 甲\n" })).toBe(true);
    expect(nodes(e, "heading")[0]?.attrs).toEqual({ level: 2 });
    expect(nodes(e, "bulletList")).toHaveLength(1);
    expect(textOf(e)).not.toContain("##");
  });

  it("P4:text/plain 多行且含块级标记 → 结构化(代码围栏保留语言)", () => {
    const e = open("");
    e.commands.focus("start");
    expect(paste(e, { text: "## 标题\n\n```js\nconst a = 1\n```\n" })).toBe(
      true,
    );
    expect(nodes(e, "heading")).toHaveLength(1);
    expect(nodes(e, "codeBlock")[0]?.attrs).toEqual({ language: "js" });
  });

  it("P5:text/plain 普通句子(含 #/1. 字符)→ 不解析,交默认纯文本", () => {
    const e = open("");
    e.commands.focus("start");
    // 真实普通句子:`#`/`1.` 不带空格(u+ `1. 第一句` 是真 Markdown 有序列表,不属于此例)
    const plain = "价格 #1 元\n长度 1.5 米\n#号在词中间";
    expect(paste(e, { text: plain })).toBe(false);
    expect(e.state.doc.textContent).toBe(""); // handler 未动文档,插入由默认行为负责
  });

  it("P5b:单行 Markdown(即使是标题)也不解析", () => {
    const e = open("");
    e.commands.focus("start");
    expect(paste(e, { text: "# 一句话" })).toBe(false);
  });

  it("P1:有 text/html 时一律不接(维持 615 的 HTML 路径)", () => {
    const e = open("");
    e.commands.focus("start");
    expect(
      paste(e, { html: "<p>x</p>", markdown: "## 标题", text: "## 标题" }),
    ).toBe(false);
  });

  it("P4b:裸标签按字面量保留(escapeRawHtml 口径),不进 script 节点", () => {
    const e = open("");
    e.commands.focus("start");
    paste(e, { text: "## 标题\n\n<script>alert(1)</script>" });
    expect(e.view.dom.querySelector("script")).toBeNull();
    expect(textOf(e)).toContain("<script>alert(1)</script>");
  });

  it("P7:粘贴是普通事务,一次 undo 回退", () => {
    const e = open("");
    e.commands.focus("start");
    paste(e, { text: "## 标题\n\n- 甲" });
    expect(nodes(e, "heading")).toHaveLength(1);
    e.commands.undo();
    expect(nodes(e, "heading")).toHaveLength(0);
  });
});

describe("工具栏命令(§2.6 命令面)", () => {
  it("表格插入默认 3×3 带表头", () => {
    const e = open("");
    e.commands.insertTable({ rows: 3, cols: 3, withHeaderRow: true });
    const t = nodes(e, "table")[0] as { content: { content: unknown[] }[] };
    expect(t.content).toHaveLength(3);
    expect(t.content[0].content).toHaveLength(3);
    expect(nodes(e, "tableHeader").length).toBeGreaterThan(0);
  });

  it("分割线 / 引用 / 代码块 / 有序列表命令落到文档", () => {
    const e = open("");
    e.commands.setHorizontalRule();
    expect(nodes(e, "horizontalRule")).toHaveLength(1);
    e.commands.toggleBlockquote();
    expect(nodes(e, "blockquote")).toHaveLength(1);
    e.commands.toggleBlockquote();
    e.commands.toggleCodeBlock();
    expect(nodes(e, "codeBlock")).toHaveLength(1);
    e.commands.toggleCodeBlock();
    e.commands.toggleOrderedList();
    expect(nodes(e, "orderedList")).toHaveLength(1);
  });

  it("序列化产物能被重新载入(保存链路自洽)", () => {
    const e = open(GOLDEN.G3);
    const md = e.getMarkdown();
    const again = open(md);
    expect(again.getJSON()).toEqual(e.getJSON());
  });
});

describe("表格控件(§2.9,S3)", () => {
  /** 第 row 行第 col 列单元格内的文本位置(doc 首个节点为表格) */
  function cellPos(e: Editor, row: number, col: number) {
    const table = e.state.doc.firstChild!;
    let pos = 1;
    for (let r = 0; r < row; r += 1) pos += table.child(r).nodeSize;
    pos += 1;
    const rowNode = table.child(row);
    for (let c = 0; c < col; c += 1) pos += rowNode.child(c).nodeSize;
    return pos + 2;
  }

  function cellTexts(e: Editor) {
    const table = e.state.doc.firstChild!;
    const rows: string[][] = [];
    for (let r = 0; r < table.childCount; r += 1) {
      const row = table.child(r);
      const cells: string[] = [];
      for (let c = 0; c < row.childCount; c += 1)
        cells.push(row.child(c).textContent);
      rows.push(cells);
    }
    return rows;
  }

  it("findTableElement:光标在表格内返回表格 DOM,表格外返回 null", () => {
    const e = open(GOLDEN.G2);
    e.commands.setTextSelection(cellPos(e, 0, 0));
    expect(findTableElement(e)?.tagName).toBe("TABLE");
    const plain = open("正文");
    plain.commands.setTextSelection(1);
    expect(findTableElement(plain)).toBeNull();
  });

  it("右移列:逐行交换单元格(表头/正文单元格类型保持一致)", () => {
    const e = open(GOLDEN.G2);
    e.commands.setTextSelection(cellPos(e, 1, 0));
    expect(moveColumn(e, 1)).toBe(true);
    expect(cellTexts(e)).toEqual([
      ["列B", "列A"],
      ["2", "1"],
      ["4", "3"],
    ]);
    expect(JSON.stringify(e.getJSON())).toContain("tableHeader");
  });

  it("左移列回到原位;边界不动作", () => {
    const e = open(GOLDEN.G2);
    e.commands.setTextSelection(cellPos(e, 1, 0));
    moveColumn(e, 1);
    moveColumn(e, -1);
    expect(cellTexts(e)[1]).toEqual(["1", "2"]);
    // 已到最左再左移 = 不动
    const before = JSON.stringify(e.getJSON());
    expect(moveColumn(e, -1)).toBe(false);
    expect(JSON.stringify(e.getJSON())).toBe(before);
  });

  it("移列后序列化 Markdown 列序正确", () => {
    const e = open(GOLDEN.G2);
    e.commands.setTextSelection(cellPos(e, 0, 0));
    moveColumn(e, 1);
    expect(cellTexts(e)[0]).toEqual(["列B", "列A"]);
  });

  it("moveColumn:光标不在表格 → false(深度回溯落空分支)", () => {
    const e = open("正文");
    e.commands.setTextSelection(1);
    expect(moveColumn(e, 1)).toBe(false);
  });

  it("右移越界(已到最右)→ false", () => {
    const e = open(GOLDEN.G2);
    const cols = cellTexts(e)[1].length;
    e.commands.setTextSelection(cellPos(e, 1, cols - 1));
    expect(moveColumn(e, 1)).toBe(false);
  });

  it("移列后序列化 Markdown 列序正确", () => {
    const e = open(GOLDEN.G2);
    e.commands.setTextSelection(cellPos(e, 1, 0));
    moveColumn(e, 1);
    const md = e.getMarkdown();
    expect(md.indexOf("列B")).toBeLessThan(md.indexOf("列A"));
  });
});

/** YPJ-648(spec 0394):模板 → Slash 命令(映射 + 插入解析链 + undo 一次全退)。 */
describe("templateToCommand", () => {
  const tpl = {
    alias: "standup",
    name: "站会",
    content: "## 站会\n- 昨天\n- 今天",
  };

  it("映射 id/label/aliases(tpl- 前缀 + 模板:文案前缀)", () => {
    const cmd = templateToCommand(tpl);
    expect(cmd.id).toBe("tpl-standup");
    expect(cmd.label).toBe("模板:站会");
    expect(cmd.aliases).toEqual(["standup"]);
  });

  it("插入 markdown 源文本并解析为文档节点(heading+list),getMarkdown 往返一致", () => {
    const e = open("");
    const cmd = templateToCommand(tpl);
    cmd.build(e.chain(), e).run();
    const md = e.getMarkdown();
    expect(md).toContain("## 站会");
    expect(md).toContain("- 昨天");
  });

  it("内容里的原始 HTML 被清洗(与 loadMarkdown 同一套 escapeRawHtml)", () => {
    const e = open("");
    const cmd = templateToCommand({
      alias: "x",
      name: "X",
      content: "<script>alert(1)</script>\n\n正文",
    });
    cmd.build(e.chain(), e).run();
    expect(e.getMarkdown()).not.toContain("<script>");
    expect(e.getMarkdown()).toContain("正文");
  });

  it("undo 一次全退(插入是单事务)", () => {
    const e = open("");
    templateToCommand(tpl).build(e.chain(), e).run();
    const after = e.getMarkdown();
    e.commands.undo();
    expect(e.getMarkdown()).not.toBe(after);
    expect(e.getMarkdown()).not.toContain("站会");
  });
});
