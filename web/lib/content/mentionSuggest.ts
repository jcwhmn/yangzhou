/** YPJ-619(spec 0400 §2.4):@ 候选引擎 —— 与 Slash 引擎(slashCommands.ts)同构的面板模式。
 *  `@` 触发、前缀过滤(显示名/用户名)、↑↓/Enter/Esc;选中插入稳定 token `@{uuid}`(存储权威形态)。
 *  降级:未挂面板(panelMounted=false,如无项目上下文)时 `@` 纯文本直出。 */
import { Extension, type Editor } from "@tiptap/core";
import { Plugin, PluginKey } from "@tiptap/pm/state";

export interface MentionCandidate {
  /** 成员 objectId(插入 `@{id}` 用) */
  id: string;
  /** 显示名(面板主文案 + 过滤目标) */
  label: string;
  /** 用户名(可选过滤别名,大小写不敏感前缀) */
  username?: string | null;
}

/** 过滤:label 与 username 前缀匹配,大小写不敏感;query 为空(仅 `@`)返回全部。 */
export function filterCandidates(
  candidates: MentionCandidate[],
  query: string,
): MentionCandidate[] {
  const q = query.toLowerCase();
  if (!q) return candidates;
  return candidates.filter(
    (c) =>
      c.label.toLowerCase().startsWith(q) ||
      (c.username ?? "").toLowerCase().startsWith(q),
  );
}

/** storage 类型化入口(同 slashStorage)。 */
export interface MentionStorage {
  panelMounted: boolean;
  candidates: MentionCandidate[];
}
export function mentionStorage(editor: Editor): MentionStorage {
  const all = editor.storage as Editor["storage"] &
    Record<string, MentionStorage>;
  return (all.mentionSuggest ?? {}) as MentionStorage;
}

interface MentionPluginState {
  active: boolean;
  /** 触发串起点(指向 `@` 字符) */
  from: number;
  query: string;
  activeIndex: number;
}

const mentionKey = new PluginKey<MentionPluginState>("mentionSuggest");

const inactive: MentionPluginState = {
  active: false,
  from: 0,
  query: "",
  activeIndex: 0,
};

/** 光标是否在代码块内(与 Slash 引擎同口径:代码块内 @ 不触发,通知侧也剥离代码块)。 */
function inCodeBlock(editor: Editor): boolean {
  const { $from } = editor.state.selection;
  for (let d = $from.depth; d > 0; d -= 1) {
    if ($from.node(d).type.name === "codeBlock") return true;
  }
  return false;
}

/** 读光标前文本:代码块内不触发(与通知侧剥离口径一致)。 */
function textBeforeCaret(editor: Editor): string {
  const { $from } = editor.state.selection;
  if ($from.parent.type.name === "codeBlock") return "";
  return $from.parent.textBetween(0, $from.parentOffset, undefined, " ");
}

/** 面板状态读取(React MentionMenu / 测试共用)。null = 未激活。 */
export function getMentionPanelState(editor: Editor): {
  query: string;
  items: MentionCandidate[];
  activeIndex: number;
  from: number;
  top: number;
  left: number;
  bottom: number;
} | null {
  const st = mentionKey.getState(editor.state);
  if (!st?.active) return null;
  const candidates = mentionStorage(editor).candidates ?? [];
  const items = filterCandidates(candidates, st.query);
  const activeIndex = items.length
    ? Math.min(st.activeIndex, items.length - 1)
    : 0;
  let coords = { top: 0, left: 0, bottom: 0, right: 0 };
  try {
    coords = editor.view.coordsAtPos(
      Math.min(st.from, editor.state.doc.content.size),
    );
  } catch {
    // jsdom 无布局:坐标失败不吞激活态(测试路径)
  }
  return { query: st.query, items, activeIndex, from: st.from, ...coords };
}

/** 选中候选:删触发串再插 `@{id} ` → 单笔事务(一次 undo 全退;尾随空格断开 token 便于继续键入)。 */
export function executeMention(
  editor: Editor,
  candidate: MentionCandidate,
  from: number,
): boolean {
  const to = editor.state.selection.from;
  if (to < from) return false;
  const ok = editor
    .chain()
    .deleteRange({ from, to })
    .insertContent(`@{${candidate.id}} `)
    .run();
  if (ok) editor.view.focus();
  return ok;
}

export const MentionSuggest = Extension.create({
  name: "mentionSuggest",
  addStorage() {
    return {
      /** 由 React MentionMenu 挂载时置 true;无面板(无项目上下文)时 `@` 纯文本直出 */
      panelMounted: false,
      candidates: [] as MentionCandidate[],
    };
  },
  addProseMirrorPlugins() {
    const ext = this;
    return [
      new Plugin<MentionPluginState>({
        key: mentionKey,
        state: {
          init: () => inactive,
          apply(tr, old) {
            const move = tr.getMeta("mentionMove") as number | undefined;
            if (move !== undefined && old.active) {
              return { ...old, activeIndex: move };
            }
            const open = tr.getMeta("mentionOpen") as number | undefined;
            if (open !== undefined) {
              return { active: true, from: open, query: "", activeIndex: 0 };
            }
            if (tr.getMeta("mentionClose")) return inactive;
            if (!old.active || !tr.docChanged) return old;
            const pos = tr.selection.from;
            if (pos <= old.from) return inactive;
            const text = tr.doc.textBetween(old.from, pos, "\n", " ");
            if (!text.startsWith("@") || /\s/.test(text.slice(1))) {
              return inactive;
            }
            return { ...old, query: text.slice(1), activeIndex: 0 };
          },
        },
        view(editorView) {
          const onBlur = () => {
            editorView.dispatch(
              editorView.state.tr.setMeta("mentionClose", true),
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
            const st = mentionKey.getState(view.state);
            const editor = ext.editor;
            const storage = mentionStorage(editor);
            if (event.key === "@" && !st?.active) {
              if (!storage.panelMounted) return false;
              if (event.isComposing || inCodeBlock(editor)) return false;
              // 触发口径与 Slash 一致:光标前为空或以空白结尾;词中 @ 不触发
              const before = textBeforeCaret(editor);
              if (!(before.length === 0 || /\s$/.test(before))) return false;
              view.dispatch(
                view.state.tr.setMeta("mentionOpen", view.state.selection.from),
              );
              return false; // 放行 `@` 本身的插入
            }
            if (!st?.active) return false;
            if (event.isComposing) return false;
            if (event.key === "Escape") {
              view.dispatch(view.state.tr.setMeta("mentionClose", true));
              return true;
            }
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              const items = filterCandidates(storage.candidates, st.query);
              if (items.length === 0) return false;
              const dir = event.key === "ArrowDown" ? 1 : -1;
              const next = (st.activeIndex + dir + items.length) % items.length;
              view.dispatch(view.state.tr.setMeta("mentionMove", next));
              return true;
            }
            if (event.key === "Enter" || event.key === "Tab") {
              const items = filterCandidates(storage.candidates, st.query);
              if (items.length === 0) return false;
              const cand = items[Math.min(st.activeIndex, items.length - 1)];
              view.dispatch(view.state.tr.setMeta("mentionClose", true));
              executeMention(editor, cand, st.from);
              return true;
            }
            return false;
          },
        },
      }),
    ];
  },
});
