/** YPJ-615(spec 0385 §2.3/§2.5):描述编辑器的扩展清单与载入清洗真相源。
 *  纯逻辑(无 React):页面动态组件与 vitest 共用同一套扩展,测试与生产不许各写一份。 */
import { Editor, type Extensions } from "@tiptap/core";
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
