/** YPJ-615(spec 0385 §2.3/§2.5):描述编辑器的扩展清单与载入清洗真相源。
 *  纯逻辑(无 React):页面动态组件与 vitest 共用同一套扩展,测试与生产不许各写一份。 */
import { Editor, type Extensions } from "@tiptap/core";
import type { Node as PMNode } from "@tiptap/pm/model";
import { TextSelection } from "@tiptap/pm/state";
import { Markdown } from "@tiptap/markdown";
import { StarterKit } from "@tiptap/starter-kit";
import { TableKit } from "@tiptap/extension-table";
import { TaskItem, TaskList } from "@tiptap/extension-list";

/** 标题 ≤ h3(SRS D2):levels 之外(###+)在 Markdown 解析时落为段落。 */
export const descriptionExtensions: Extensions = [
  StarterKit.configure({ heading: { levels: [1, 2, 3] } }),
  Markdown,
  TableKit,
  TaskList,
  TaskItem,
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

const SAFE_HREF = /^https?:\/\//i;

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
