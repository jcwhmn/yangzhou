/** YPJ-645(spec 0391):Slash 命令引擎 —— 注册表 + 触发判定 + ProseMirror plugin 状态。
 *  纯逻辑与判定函数导出供 headless 测试直测;面板渲染在 SlashMenu.tsx(仅挂了面板的编辑器才拦截按键)。
 *  降级:未挂面板(评论编辑器)或注册表为空时,`/` 不触发,纯文本直出(spec 0391 §3.4)。 */
import { Extension, type ChainedCommands, type Editor } from "@tiptap/core";
import { Plugin, PluginKey, TextSelection } from "@tiptap/pm/state";
import type { EditorView } from "@tiptap/pm/view";
import { t } from "@/lib/texts";

export interface SlashCommand {
  id: string;
  /** 中文主文案(面板显示 + 过滤目标) */
  label: string;
  /** 过滤别名(可含拼音/英文,大小写不敏感前缀匹配) */
  aliases?: string[];
  /** YPJ-621(spec 0401):需页面注入上传回调;storage.upload 为空时面板不列出 */
  needsUpload?: boolean;
  /** 向 chain 追加命令产物;引擎先在 chain 上删除触发串 → build 与删除合为一笔事务(一次 undo 全退)。
   *  0398:第二参给 editor(行内命令需区分选区/无选区,而 chain 不暴露 selection)。 */
  build: (chain: ChainedCommands, editor: Editor) => ChainedCommands;
}

/** 非 http(s) URL 一律拒绝(615 §7.3 同口径;descriptionEditor 清洗共用此规,0393 §3.3)。 */
export const SAFE_HREF = /^https?:\/\//i;

/** 表格参数解析(spec 0398 §3.1):`行x列`,默认 3x3;任一侧非 1–20 整数 → null。 */
export function parseTableSize(
  input: string,
): { rows: number; cols: number } | null {
  const m = /^\s*(\d{1,2})\s*[x×X]\s*(\d{1,2})\s*$/.exec(input);
  if (!m) return null;
  const rows = Number(m[1]);
  const cols = Number(m[2]);
  if (rows < 1 || rows > 20 || cols < 1 || cols > 20) return null;
  return { rows, cols };
}

/** 行内命令(spec 0398 §3.2):有选区包裹;无选区插占位并选中 → 直接键入即替换。 */
function inlineBuild(mark: "bold" | "italic" | "strike" | "code") {
  const toggle = {
    bold: "toggleBold",
    italic: "toggleItalic",
    strike: "toggleStrike",
    code: "toggleCode",
  } as const;
  return (chain: ChainedCommands, editor: Editor): ChainedCommands => {
    if (!editor.state.selection.empty) return chain[toggle[mark]]();
    const placeholder = t.markdown.tool[mark];
    return chain
      .insertContent({
        type: "text",
        text: placeholder,
        marks: [{ type: mark }],
      })
      .command(({ tr }) => {
        const to = tr.selection.from;
        tr.setSelection(
          TextSelection.create(tr.doc, to - placeholder.length, to),
        );
        return true;
      });
  };
}

/** 表格命令(spec 0398 §3.1):阻塞式输入(与链接命令同款),取消/非法 → 仅删触发串。 */
function tableBuild(chain: ChainedCommands): ChainedCommands {
  const raw = window.prompt(t.markdown.tablePrompt, "3x3");
  if (raw === null) return chain;
  const size = parseTableSize(raw);
  if (!size) {
    window.alert(t.markdown.tableInvalid);
    return chain;
  }
  return chain.insertTable({
    rows: size.rows,
    cols: size.cols,
    withHeaderRow: true,
  });
}

/** YPJ-621(spec 0401 S2):Markdown URL 转义——括号/空白断链,alt 里的 `]` 提前闭 alt */
function mdEscapeUrl(url: string): string {
  return url
    .replaceAll("(", "%28")
    .replaceAll(")", "%29")
    .replaceAll(" ", "%20");
}

/** 附件/图片命令(spec 0401 S2):文件选择 → 页面上传回调 → 光标处插入引用。
 *  异步插入:触发串已由 executeSlash 同步删除,上传完成后再插(期间键入不受影响)。
 *  图片插 `![文件名](规范URL)`;附件插裸 URL 文本(0378 既有引用形态,渲染层出文件名按钮)。 */
function pickAndInsert(editor: Editor, kind: "image" | "file"): void {
  const upload = slashStorage(editor).upload;
  if (!upload) return;
  const input = document.createElement("input");
  input.type = "file";
  // 游离 input 在 Chrome 不弹选择框(Playwright filechooser 也拦不到)→ 挂 DOM,选完清场
  input.style.position = "fixed";
  input.style.left = "-9999px"; // 不用 display:none:部分 Chrome 对不渲染元素不弹选择框
  input.style.opacity = "0";
  document.body.appendChild(input);
  input.onchange = () => {
    input.remove();
    const file = input.files?.[0];
    if (!file) return;
    void upload(file)
      .then((a) => {
        const url = mdEscapeUrl(attachmentRefUrlFromUpload(a));
        if (kind === "image") {
          // A181:图片必须是真节点——纯文本 `![alt](url)` 会被序列化器转义成 `\![...]` 落库即碎
          const node = editor.schema.nodes.image?.create({
            src: url,
            alt: file.name,
          });
          editor
            .chain()
            .focus()
            .insertContent(
              node ?? { type: "text", text: `![${file.name}](${url})` },
            )
            .run();
          return;
        }
        editor.chain().focus().insertContent({ type: "text", text: url }).run();
      })
      .catch(() => {
        window.alert(t.markdown.uploadFailed);
      });
  };
  input.click();
}

/** 上传回调返回附件标识 → 规范引用 URL(origin 形态,lib/attachmentRefs 同规) */
export type SlashUpload = (file: File) => Promise<{
  itemObjectId: string;
  attachmentObjectId: string;
  filename: string;
}>;
function attachmentRefUrlFromUpload(a: {
  itemObjectId: string;
  attachmentObjectId: string;
}): string {
  return `/api/items/${a.itemObjectId}/attachments/${a.attachmentObjectId}`;
}

/** P0 命令集(YPJ-646,spec 0393 §3.1):标题 h1-h3 + 三种列表 + 链接。 */
export const builtinCommands: SlashCommand[] = [
  {
    id: "heading1",
    label: "标题1",
    aliases: ["h1", "yiji", "biaoti1"],
    build: (chain) => chain.setHeading({ level: 1 }),
  },
  {
    id: "heading",
    label: "标题2",
    aliases: ["h2", "biaoti"],
    build: (chain) => chain.setHeading({ level: 2 }),
  },
  {
    id: "heading3",
    label: "标题3",
    aliases: ["h3", "sanji", "biaoti3"],
    build: (chain) => chain.setHeading({ level: 3 }),
  },
  {
    id: "bulletList",
    label: "无序列表",
    aliases: ["ul", "wuxu", "liebiao"],
    build: (chain) => chain.toggleBulletList(),
  },
  {
    id: "orderedList",
    label: "有序列表",
    aliases: ["ol", "youxu"],
    build: (chain) => chain.toggleOrderedList(),
  },
  {
    id: "taskList",
    label: "任务列表",
    aliases: ["todo", "renwu"],
    build: (chain) => chain.toggleTaskList(),
  },
  {
    id: "link",
    label: "链接",
    aliases: ["a", "lianjie", "url"],
    build: (chain) => {
      // 615 同款 prompt 阻塞式;取消/非法 → 仅删触发串、不产内容(spec 0393 §6 D1)
      const href = window.prompt(t.markdown.linkPrompt, "") ?? "";
      if (!href) return chain;
      if (!SAFE_HREF.test(href)) {
        window.alert(t.markdown.linkInvalid);
        return chain;
      }
      // 空选区口径(615 §7.3):插入 URL 文本本身并挂 link mark
      return chain.insertContent({
        type: "text",
        text: href,
        marks: [{ type: "link", attrs: { href } }],
      });
    },
  },
  // ---- P1(0398 §2):结构化块 + 行内命令 ----
  {
    id: "codeBlock",
    label: t.markdown.tool.codeBlock,
    aliases: ["codeblock", "daimakuai"],
    build: (chain) => chain.toggleCodeBlock(),
  },
  {
    id: "quote",
    label: t.markdown.tool.quote,
    aliases: ["quote", "yinyong"],
    build: (chain) => chain.toggleBlockquote(),
  },
  {
    id: "divider",
    label: t.markdown.tool.divider,
    aliases: ["hr", "fengexian"],
    build: (chain) => chain.setHorizontalRule(),
  },
  {
    id: "table",
    label: t.markdown.tool.table,
    aliases: ["table", "biaoge"],
    build: (chain) => tableBuild(chain),
  },
  {
    id: "bold",
    label: t.markdown.tool.bold,
    aliases: ["b", "bold", "cuti"],
    build: inlineBuild("bold"),
  },
  {
    id: "italic",
    label: t.markdown.tool.italic,
    aliases: ["i", "italic", "xieti"],
    build: inlineBuild("italic"),
  },
  {
    id: "strike",
    label: t.markdown.tool.strike,
    aliases: ["s", "strike", "shanchuxian"],
    build: inlineBuild("strike"),
  },
  // `code` 归行内(行内更常用);代码块用 codeblock,避免双命中(0398 §2)
  {
    id: "inlineCode",
    label: t.markdown.tool.code,
    aliases: ["code", "inlinecode", "hangneidaima"],
    build: inlineBuild("code"),
  },
  // ---- YPJ-621(spec 0401 S2):附件内联图入口(需页面注入上传回调) ----
  {
    id: "image",
    label: t.markdown.slashImage,
    aliases: ["image", "tupian", "img"],
    needsUpload: true,
    build: (chain, editor) => {
      pickAndInsert(editor, "image");
      return chain;
    },
  },
  {
    id: "attachment",
    label: t.markdown.slashAttachment,
    aliases: ["attachment", "fujian", "file"],
    needsUpload: true,
    build: (chain, editor) => {
      pickAndInsert(editor, "file");
      return chain;
    },
  },
];

/** 触发判定(spec 0391 §3.1):keydown 时 `/` 尚未插入,看光标前文本 —— 为空或以空白结尾才可触发。
 *  词中 `/`(如 URL)不触发。 */
export function triggerOk(textBefore: string): boolean {
  return textBefore.length === 0 || /\s$/.test(textBefore);
}

/** 过滤(spec 0391 §3.4):label 与 aliases 前缀匹配,大小写不敏感;query 为空(仅 `/`)返回全部。 */
export function filterCommands(
  commands: SlashCommand[],
  query: string,
): SlashCommand[] {
  const q = query.toLowerCase();
  if (!q) return commands;
  return commands.filter(
    (c) =>
      c.label.toLowerCase().startsWith(q) ||
      (c.aliases ?? []).some((a) => a.toLowerCase().startsWith(q)),
  );
}

/** storage 类型化入口(editor.storage 的 Tiptap 类型不含自定义扩展字段)。 */
export interface SlashStorage {
  panelMounted: boolean;
  commands: SlashCommand[];
  /** YPJ-621(spec 0401 S2):页面注入的上传回调;null/缺省 = 无附件上下文,图片/附件命令不进面板 */
  upload?: SlashUpload | null;
}
export function slashStorage(editor: Editor): SlashStorage {
  const all = editor.storage as Editor["storage"] &
    Record<string, SlashStorage>;
  return (all.slashCommands ?? {}) as SlashStorage;
}

/** 面板可用命令:无上传回调时不出图片/附件(列出但点了无效不如不列,spec 0401 S2) */
function panelCommands(storage: SlashStorage): SlashCommand[] {
  return (storage.commands ?? []).filter(
    (c) => !c.needsUpload || storage.upload,
  );
}

interface SlashPluginState {
  /** 面板激活中 */
  active: boolean;
  /** 触发串起点(指向 `/` 字符) */
  from: number;
  /** `/` 之后的过滤串 */
  query: string;
  /** 面板高亮项(过滤后列表下标) */
  activeIndex: number;
}

const slashKey = new PluginKey<SlashPluginState>("slashSuggest");

const inactive: SlashPluginState = {
  active: false,
  from: 0,
  query: "",
  activeIndex: 0,
};

/** 光标是否在代码块内(spec 0391 §3.1:不触发)。 */
function inCodeBlock(view: EditorView): boolean {
  const { $from } = view.state.selection;
  for (let d = $from.depth; d > 0; d -= 1) {
    if ($from.node(d).type.name === "codeBlock") return true;
  }
  return false;
}

/** 读光标前文本(当前文本块内),供触发判定。 */
function textBeforeCaret(view: EditorView): string {
  const { $from } = view.state.selection;
  if ($from.parent.type.name === "codeBlock") return "";
  return $from.parent.textBetween(0, $from.parentOffset, undefined, " ");
}

/** 面板状态读取(React SlashMenu / 测试共用)。null = 未激活。 */
export function getSlashPanelState(editor: Editor): {
  query: string;
  items: SlashCommand[];
  activeIndex: number;
  from: number;
  top: number;
  left: number;
  bottom: number;
} | null {
  const st = slashKey.getState(editor.state);
  if (!st?.active) return null;
  const storage = slashStorage(editor);
  const items = filterCommands(panelCommands(storage), st.query);
  const activeIndex = items.length
    ? Math.min(st.activeIndex, items.length - 1)
    : 0;
  let coords = { top: 0, left: 0, bottom: 0, right: 0 };
  try {
    coords = editor.view.coordsAtPos(
      Math.min(st.from, editor.state.doc.content.size),
    );
  } catch {
    // jsdom 无布局:坐标失败不吞激活态(测试路径);真实浏览器不会走这里
  }
  return { query: st.query, items, activeIndex, from: st.from, ...coords };
}

/** 执行高亮命令:chain 上先删触发串再 build → 单笔事务(spec 0391 §3.3,一次 undo 全退)。
 *  不用 chain().focus():它带 scrollIntoView → jsdom 无布局时抛 getClientRects(CI 未处理异常);
 *  run 后改用 view.focus()(纯 DOM focus,无滚动计算)。 */
export function executeSlash(
  editor: Editor,
  command: SlashCommand,
  from: number,
): boolean {
  const to = editor.state.selection.from;
  if (to < from) return false;
  const ok = command
    .build(editor.chain().deleteRange({ from, to }), editor)
    .run();
  if (ok) editor.view.focus();
  return ok;
}

export const SlashSuggest = Extension.create({
  name: "slashCommands",
  addStorage() {
    return {
      /** 由 React SlashMenu 挂载时置 true:无面板的编辑器(评论 616)不拦截任何键(spec 0391 §3.4) */
      panelMounted: false,
      commands: builtinCommands as SlashCommand[],
    };
  },
  addProseMirrorPlugins() {
    const ext = this;
    return [
      new Plugin<SlashPluginState>({
        key: slashKey,
        state: {
          init: () => inactive,
          apply(tr, old) {
            const move = tr.getMeta("slashMove") as number | undefined;
            if (move !== undefined && old.active) {
              return { ...old, activeIndex: move };
            }
            const open = tr.getMeta("slashOpen") as number | undefined;
            if (open !== undefined) {
              return { active: true, from: open, query: "", activeIndex: 0 };
            }
            if (tr.getMeta("slashClose")) return inactive;
            if (!old.active || !tr.docChanged) return old;
            // 文档变化后重算过滤串:from 到光标之间文本;出现空白或 `/` 被删光 → 关闭(spec 0391 §3.1)
            const pos = tr.selection.from;
            if (pos <= old.from) return inactive;
            const text = tr.doc.textBetween(old.from, pos, "\n", " ");
            if (!text.startsWith("/") || /\s/.test(text.slice(1))) {
              return inactive;
            }
            const query = text.slice(1);
            return { ...old, query, activeIndex: 0 };
          },
        },
        view(editorView) {
          // 失焦关面板(spec 0391 §3.1);回调里 state 可能已变,统一走 meta
          const onBlur = () => {
            editorView.dispatch(
              editorView.state.tr.setMeta("slashClose", true),
            );
          };
          editorView.dom.addEventListener("blur", onBlur);
          return {
            destroy() {
              editorView.dom.removeEventListener("blur", onBlur);
            },
          };
        },
        props: {
          handleKeyDown(view, event) {
            const st = slashKey.getState(view.state);
            const editor = ext.editor;
            const storage = slashStorage(editor);
            if (event.key === "/" && !st?.active) {
              // 无面板或空注册表 → 完全不拦截,纯文本直出(spec 0391 §3.4)
              if (!storage.panelMounted || storage.commands.length === 0) {
                return false;
              }
              if (event.isComposing || inCodeBlock(view)) return false;
              if (!triggerOk(textBeforeCaret(view))) return false;
              view.dispatch(
                view.state.tr.setMeta("slashOpen", view.state.selection.from),
              );
              return false; // 放行 `/` 本身的插入
            }
            if (!st?.active) return false;
            if (event.isComposing) return false;
            if (event.key === "Escape") {
              view.dispatch(view.state.tr.setMeta("slashClose", true));
              return true;
            }
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              const items = filterCommands(panelCommands(storage), st.query);
              if (items.length === 0) return false;
              const dir = event.key === "ArrowDown" ? 1 : -1;
              const next = (st.activeIndex + dir + items.length) % items.length;
              view.dispatch(view.state.tr.setMeta("slashMove", next));
              return true;
            }
            if (event.key === "Enter" || event.key === "Tab") {
              const items = filterCommands(panelCommands(storage), st.query);
              if (items.length === 0) return false;
              const cmd = items[Math.min(st.activeIndex, items.length - 1)];
              view.dispatch(view.state.tr.setMeta("slashClose", true));
              executeSlash(editor, cmd, st.from);
              return true;
            }
            return false;
          },
        },
      }),
    ];
  },
});
