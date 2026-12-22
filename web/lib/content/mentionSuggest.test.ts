/** YPJ-619(spec 0400 §2.4):@ 候选引擎单测 —— 过滤纯函数 + headless 真路径(keydown/插入)。 */
import { afterEach, describe, expect, it } from "vitest";

// jsdom 缺 getClientRects:coordsAtPos 要(slashCommands.test 同款桩)
const zeroRect = {
  x: 0,
  y: 0,
  top: 0,
  left: 0,
  right: 0,
  bottom: 0,
  width: 0,
  height: 0,
  toJSON: () => ({}),
};
const rects = () =>
  [zeroRect] as unknown as DOMRectList & { item: () => DOMRect };
if (!Element.prototype.getClientRects)
  Element.prototype.getClientRects = rects as never;
if (!Range.prototype.getClientRects) Range.prototype.getClientRects = rects;
if (!Range.prototype.getBoundingClientRect)
  Range.prototype.getBoundingClientRect = () => zeroRect as DOMRect;
import { createHeadlessEditor } from "./descriptionEditor";
import {
  executeMention,
  filterCandidates,
  getMentionPanelState,
  mentionStorage,
  type MentionCandidate,
} from "./mentionSuggest";
import type { Plugin } from "@tiptap/pm/state";

const A: MentionCandidate = {
  id: "aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb",
  label: "老二",
};
const B: MentionCandidate = {
  id: "cccccccc-1111-2222-3333-bbbbbbbbbbbb",
  label: "老三",
};
const QA: MentionCandidate = {
  id: "dddddddd-1111-2222-3333-bbbbbbbbbbbb",
  label: "测试员",
};

/** 只问引擎自己的 handleKeyDown(同 slashCommands.test)。 */
function mentionHandleKeyDown(
  editor: ReturnType<typeof createHeadlessEditor>,
  key: string,
): boolean {
  const event = new KeyboardEvent("keydown", { key });
  const ours = (
    editor.state.plugins as readonly (Plugin & { key: string })[]
  ).find((p) => p.key.startsWith("mentionSuggest"));
  const props = ours?.spec.props as
    | {
        handleKeyDown?: (
          view: import("@tiptap/pm/view").EditorView,
          event: KeyboardEvent,
        ) => boolean;
      }
    | undefined;
  if (!props?.handleKeyDown) return false;
  return props.handleKeyDown(editor.view, event) === true;
}

function enable(editor: ReturnType<typeof createHeadlessEditor>): void {
  mentionStorage(editor).panelMounted = true;
  mentionStorage(editor).candidates = [A, B, QA];
}

function panel(editor: ReturnType<typeof createHeadlessEditor>) {
  return getMentionPanelState(editor);
}

afterEach(() => {
  document.body.innerHTML = "";
});

describe("filterCandidates(spec 0400 §2.4)", () => {
  it("空 query 返回全部", () => {
    expect(filterCandidates([A, B], "")).toHaveLength(2);
  });
  it("显示名前缀命中(大小写不敏感)", () => {
    expect(filterCandidates([A, QA], "老")).toEqual([A]);
  });
  it("无命中返回空", () => {
    expect(filterCandidates([A], "z")).toEqual([]);
  });
});

describe("MentionSuggest(headless 真路径)", () => {
  it("未挂面板:`@` 不拦截、纯文本直出", () => {
    const e = createHeadlessEditor("");
    expect(mentionHandleKeyDown(e, "@")).toBe(false);
    expect(panel(e)).toBeNull();
  });

  it("行首 `@` 触发;词中 `@` 不触发", () => {
    const e = createHeadlessEditor("");
    enable(e);
    expect(mentionHandleKeyDown(e, "@")).toBe(false); // 放行插入,但面板开
    e.commands.insertContent("@");
    expect(panel(e)).not.toBeNull();
    const e2 = createHeadlessEditor("abc");
    enable(e2);
    mentionHandleKeyDown(e2, "@");
    expect(panel(e2)).toBeNull();
  });

  it("键入过滤串缩小候选;Esc 关面板", () => {
    const e = createHeadlessEditor("");
    enable(e);
    mentionHandleKeyDown(e, "@");
    e.commands.insertContent("@");
    e.commands.insertContent("测试");
    expect(panel(e)?.items.map((c) => c.label)).toEqual(["测试员"]);
    mentionHandleKeyDown(e, "Escape");
    expect(panel(e)).toBeNull();
  });

  it("Enter 插入稳定 token + 尾随空格;↑↓ 移动高亮", () => {
    const e = createHeadlessEditor("");
    enable(e);
    mentionHandleKeyDown(e, "@");
    expect(mentionHandleKeyDown(e, "ArrowDown")).toBe(true);
    expect(mentionHandleKeyDown(e, "Enter")).toBe(true);
    expect(e.state.doc.textContent).toBe(`@{${B.id}} `);
  });

  it("点击候选经 executeMention:删触发串再插 token(单笔可 undo)", () => {
    const e = createHeadlessEditor("");
    enable(e);
    mentionHandleKeyDown(e, "@");
    const st = panel(e);
    expect(executeMention(e, st!.items[0], st!.from)).toBe(true);
    expect(e.state.doc.textContent).toBe(`@{${A.id}} `);
    e.commands.undo();
    expect(e.state.doc.textContent).toBe("");
  });

  it("代码块内 `@` 不触发(与通知剥离口径一致)", () => {
    const e = createHeadlessEditor("```\nabc\n```");
    enable(e);
    // 光标显式放进代码块内容内(pos 2 = codeBlock 内 "a" 之前)
    e.commands.setTextSelection(2);
    expect(mentionHandleKeyDown(e, "@")).toBe(false);
    expect(panel(e)).toBeNull();
  });
});
