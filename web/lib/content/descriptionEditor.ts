/** YPJ-615(spec 0385 §2.3/§2.5):描述编辑器的扩展清单与载入清洗真相源。
 *  纯逻辑(无 React):页面动态组件与 vitest 共用同一套扩展,测试与生产不许各写一份。 */
import {
  Editor,
  Extension,
  InputRule,
  Node,
  type Extensions,
} from "@tiptap/core";
import type { Node as PMNode } from "@tiptap/pm/model";
import { Plugin, TextSelection } from "@tiptap/pm/state";
import { Markdown } from "@tiptap/markdown";
import { StarterKit } from "@tiptap/starter-kit";
import { TableKit } from "@tiptap/extension-table";
import { TaskItem, TaskList } from "@tiptap/extension-list";
import { t } from "@/lib/texts";
import { SAFE_HREF, SlashSuggest, type SlashCommand } from "./slashCommands";
import { MentionSuggest } from "./mentionSuggest";

/** YPJ-642(spec 0387):`- [ ] ` 失效的根因是 `- ` 先把段落换成 listItem,
 *  TaskItem 内置规则要把 listItem 包成 taskItem(内容模型不允许)→ 字面 `[ ] ` 残留。
 *  这里在列表项内补一条:命中时把整张列表转成 taskList(单事务 → 一次 undo 可退)。 */
export const TaskListShortcut = Extension.create({
  name: "taskListShortcut",
  addInputRules() {
    return [
      new InputRule({
        find: /^\s*\[([ xX])\]\s$/,
        handler: ({ state, match }) => {
          const { $from } = state.selection;
          let itemDepth = -1;
          for (let d = $from.depth; d > 0; d -= 1) {
            if ($from.node(d).type.name === "listItem") {
              itemDepth = d;
              break;
            }
          }
          if (itemDepth < 1) return null;
          const listDepth = itemDepth - 1;
          const list = $from.node(listDepth);
          if (
            list.type.name !== "bulletList" &&
            list.type.name !== "orderedList"
          )
            return null;
          const { schema } = state;
          const listPos = $from.before(listDepth);
          const index = $from.index(listDepth);
          const items: PMNode[] = [];
          list.forEach((li, _offset, i) => {
            const children: PMNode[] = [];
            li.forEach((child, _childOffset, j) => {
              children.push(
                // 命中项的首段就是刚键入的 `[ ] `:换成空段落,文字随整表替换一起消失
                i === index && j === 0 && child.type.name === "paragraph"
                  ? schema.nodes.paragraph.create()
                  : child,
              );
            });
            items.push(
              schema.nodes.taskItem.create(
                { checked: i === index ? match[1] !== " " : false },
                children,
              ),
            );
          });
          const tr = state.tr.replaceWith(
            listPos,
            listPos + list.nodeSize,
            schema.nodes.taskList.create(null, items),
          );
          let caret = listPos + 1;
          for (let i = 0; i < index; i += 1) caret += items[i].nodeSize;
          tr.setSelection(TextSelection.create(tr.doc, caret + 2));
          // handler 返回 void:state.tr 是 Tiptap 的 chainable state,改的就是将派发的那笔事务
          return;
        },
      }),
    ];
  },
});

/** YPJ-643(spec 0389 §2.2):「形如 Markdown」保守判定——单行一律不解析;
 *  标记必须带空格(`价格 #1 元` / `1.5 米` 天然不命中);表格需行 + 分隔行同时在场。 */
const MD_MARKERS = [
  /^ {0,3}#{1,6} \S/m,
  /^ {0,3}[-*+] \S/m,
  /^ {0,3}\d+\. \S/m,
  /^ {0,3}```/m,
  /^ {0,3}> \S/m,
];
export function looksLikeMarkdown(text: string): boolean {
  const t = text.trim();
  if (!t.includes("\n")) return false;
  if (/^ *\|.*\| *$/m.test(t) && /^ *\|[-:\s|]+\| *$/m.test(t)) return true;
  return MD_MARKERS.some((re) => re.test(t));
}

/** 粘贴 Markdown(§2.1 优先级):有 text/html 就不接(维持 615 的 HTML 路径 + h4→h3);
 *  否则 text/markdown 直接解析,text/plain 先过 looksLikeMarkdown。清洗与载入同一套(escapeRawHtml)。 */
export function handleDescPaste(
  editor: Editor,
  event: ClipboardEvent,
): boolean {
  const data = event.clipboardData;
  if (!data || (data.files && data.files.length > 0)) return false;
  if (data.getData("text/html")) return false;
  const markdown = data.getData("text/markdown");
  const plain = markdown ? "" : data.getData("text/plain");
  const source = markdown || (looksLikeMarkdown(plain) ? plain : "");
  if (!source) return false;
  const nodes = editor.storage.markdown.manager.parse(
    escapeRawHtml(source),
  ).content;
  if (!nodes || nodes.length === 0) return false; // 解析不出东西 → 交默认纯文本,不吞内容
  event.preventDefault();
  editor.chain().focus().insertContent(nodes).run();
  return true;
}

/** 挂在扩展里:组件 useEditor 未赋值时拿不到 editor,this.editor 才是惯用入口,
 *  且 createHeadlessEditor 与生产共用这套扩展(0385 §4.1)。 */
export const MarkdownPaste = Extension.create({
  name: "markdownPaste",
  addProseMirrorPlugins() {
    const editor = this.editor;
    return [
      new Plugin({
        props: {
          handlePaste: (_view, event) => handleDescPaste(editor, event),
        },
      }),
    ];
  },
});

/** YPJ-621 返工(A181):内联 image 节点——tiptap-markdown 序列化器对文本节点转义 `[]`,
 *  纯文本插入的图片语法落库成 `\![alt](url)` 必碎;真节点走 `markdownTokenName: "image"` 原生进出。 */
export const InlineImage = Node.create({
  name: "image",
  inline: true,
  group: "inline",
  atom: true,
  draggable: true,
  addAttributes() {
    return {
      src: { default: null },
      alt: { default: null },
      title: { default: null },
    };
  },
  parseHTML() {
    return [{ tag: "img[src]" }];
  },
  renderHTML({ node }) {
    return [
      "img",
      { src: node.attrs.src, alt: node.attrs.alt, title: node.attrs.title },
    ];
  },
  markdownTokenName: "image",
  parseMarkdown: (token, h) =>
    h.createNode("image", {
      src: token.href ?? null,
      alt: token.text ?? null,
      title: token.title ?? null,
    }),
  renderMarkdown: (node) => {
    const attrs = node.attrs ?? {};
    const alt = String(attrs.alt ?? "").replace(/[\[\]\r\n]/g, " ");
    const src = String(attrs.src ?? "")
      .replaceAll(" ", "%20")
      .replaceAll("(", "%28")
      .replaceAll(")", "%29");
    const title = attrs.title
      ? ` "${String(attrs.title).replaceAll('"', "%22")}"`
      : "";
    return `![${alt}](${src}${title})`;
  },
});

/** 标题 ≤ h3(SRS D2):levels 之外(###+)在 Markdown 解析时落为段落。 */
export const descriptionExtensions: Extensions = [
  StarterKit.configure({ heading: { levels: [1, 2, 3] } }),
  InlineImage,
  Markdown,
  TableKit,
  TaskList,
  TaskItem,
  MarkdownPaste,
  TaskItem.configure({
    // YPJ-642(spec 0387 §2.3):复选框 aria-label 走外置中文文案
    a11y: {
      checkboxLabel: (node, checked) =>
        t.markdown.taskCheckbox(
          node.textContent || t.markdown.taskCheckboxEmpty,
          checked,
        ),
    },
  }),
  TaskListShortcut,
  // YPJ-645(spec 0391):Slash 引擎;未挂 SlashMenu 面板(评论编辑器)时完全不拦截
  SlashSuggest,
  // YPJ-619(spec 0400):@ 候选引擎;未挂 MentionMenu 面板时 `@` 纯文本直出
  MentionSuggest,
];

/** marked 会吞掉原始 HTML(SRS D5 要求字面量转义):<script>/<style> 连内容整段丢、其它标签丢标签文本。
 *  → 围栏代码块之外先把裸标签尖括号转义,与渲染侧(0378 remarkRehypeOptions 补丁)同口径。
 *  `&lt;https://…&gt;` 这类自动链接不是标签,不转义。
 *  shortcut: 未闭合标签(如 `<b` 无 `>`)不拦,只丢标签本身、正文保留。 */
export function escapeRawHtml(md: string): string {
  let fenced = false;
  return md
    .split("\n")
    .map((line) => {
      if (/^\s*(```|~~~)/.test(line)) {
        fenced = !fenced;
        return line;
      }
      return fenced
        ? line
        : line.replace(/<\/?(?!https?:|mailto:)[a-zA-Z][^>]*>/g, (tag) =>
            tag.replace("<", "&lt;").replace(">", "&gt;"),
          );
    })
    .join("\n");
}

/** 非 http(s) 链接标记降级为纯文本(SRS §4;渲染侧本就不给 href,编辑器与渲染保持一致,且不让 javascript: 回写)。
 *  `preventUpdate` 让清洗不算一次编辑 —— 页面状态保持原值,用户真改了才带走清洗结果。 */
export function stripUnsafeLinks(editor: Editor): void {
  const link = editor.schema.marks.link;
  if (!link) return;
  const ranges: [number, number][] = [];
  editor.state.doc.descendants((node, pos) => {
    const mark = link.isInSet(node.marks);
    if (mark && !SAFE_HREF.test(String(mark.attrs.href ?? "")))
      ranges.push([pos, pos + node.nodeSize]);
  });
  if (ranges.length === 0) return;
  const tr = editor.state.tr.setMeta("preventUpdate", true);
  for (const [from, to] of ranges) tr.removeMark(from, to, link);
  editor.view.dispatch(tr);
}

/** 载入:Markdown → 编辑器文档(§2.5)。emitUpdate:false → 载入不触发 onUpdate。 */
export function loadMarkdown(editor: Editor, md: string): void {
  editor.commands.setContent(escapeRawHtml(md), {
    contentType: "markdown",
    emitUpdate: false,
  });
  stripUnsafeLinks(editor);
}

/** 测试入口:jsdom 里挂一个无 React 的编辑器(§4.1)。 */
export function createHeadlessEditor(md = ""): Editor {
  const element = document.createElement("div");
  document.body.appendChild(element);
  const editor = new Editor({
    element,
    extensions: descriptionExtensions,
    content: "<p></p>",
  });
  if (md) loadMarkdown(editor, md);
  return editor;
}

/** 当前光标所在的表格 DOM 元素(null = 不在表格内,spec 0385 §2.9)。
 *  prosemirror-tables 把表格包在 `.tableWrapper` div 里,取里层的 `<table>` 定位。 */
export function findTableElement(editor: Editor): HTMLElement | null {
  const { $from } = editor.state.selection;
  for (let depth = $from.depth; depth > 0; depth -= 1) {
    if ($from.node(depth).type.name !== "table") continue;
    const dom = editor.view.nodeDOM($from.before(depth));
    if (!(dom instanceof HTMLElement)) return null;
    return dom.tagName === "TABLE"
      ? dom
      : dom.querySelector<HTMLElement>("table");
  }
  return null;
}

/** 列左/右移(Tiptap 无内置命令,spec 0385 §2.9):逐行整行重建交换两格。
 *  单元格类型不一致(表头 ↔ 正文)时不换,避免破坏 schema;换完把光标放回同一格的新位置。 */
export function moveColumn(editor: Editor, dir: -1 | 1): boolean {
  const { $from } = editor.state.selection;
  let depth = -1;
  for (let d = $from.depth; d > 0; d -= 1) {
    if ($from.node(d).type.name === "table") {
      depth = d;
      break;
    }
  }
  if (depth < 0) return false;
  const table = $from.node(depth);
  const tablePos = $from.before(depth);
  const rowIndex = $from.index(depth);
  const index = $from.index(depth + 1); // table > row > cell:取行内列号
  const caret = $from.parentOffset;
  const target = index + dir;
  const tr = editor.state.tr;
  let rowPos = tablePos + 1;
  for (let r = 0; r < table.childCount; r += 1) {
    const row = table.child(r);
    if (target < 0 || target >= row.childCount) return false;
    const cells: PMNode[] = [];
    for (let c = 0; c < row.childCount; c += 1) cells.push(row.child(c));
    if (cells[index].type !== cells[target].type) return false;
    [cells[index], cells[target]] = [cells[target], cells[index]];
    tr.replaceWith(
      rowPos,
      rowPos + row.nodeSize,
      row.type.create(row.attrs, cells),
    );
    rowPos += row.nodeSize; // 交换后行尺寸不变,后续行位置稳定
  }
  editor.view.dispatch(tr);

  // 整行被 replace → 原光标位置失效:显式放回同一格、同列偏移处(仅选区事务,不算编辑)
  const after = editor.state.doc.nodeAt(tablePos);
  const row = after?.child(rowIndex);
  const cell = row?.child(target);
  if (!after || !row || !cell) return true;
  let pos = tablePos + 1;
  for (let r = 0; r < rowIndex; r += 1) pos += after.child(r).nodeSize;
  pos += 1;
  for (let c = 0; c < target; c += 1) pos += row.child(c).nodeSize;
  const inner = cell.childCount > 0 ? cell.child(0).content.size : 0;
  const next = TextSelection.create(
    editor.state.doc,
    pos + 1 + Math.min(caret, inner),
  );
  editor.view.dispatch(
    editor.state.tr.setSelection(next).setMeta("addToHistory", false),
  );
  return true;
}

/** YPJ-648(spec 0394):模板 → Slash 命令。插入走与 loadMarkdown 同一套
 *  escapeRawHtml + markdown contentType 解析链(tiptap markdown 扩展对
 *  InsertContentOptions 的 contentType augment,实现时实锤);与触发串删除
 *  同一 chain 事务 → undo 一次全退(0391 引擎保证)。 */
export function templateToCommand(tpl: {
  alias: string;
  name: string;
  content: string;
}): SlashCommand {
  return {
    id: `tpl-${tpl.alias}`,
    label: `${t.templates.commandPrefix}${tpl.name}`,
    aliases: [tpl.alias],
    build: (chain) =>
      chain.insertContent(escapeRawHtml(tpl.content), {
        contentType: "markdown",
      }),
  };
}
