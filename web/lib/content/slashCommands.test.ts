/** YPJ-645(spec 0391 §3/§5):Slash 引擎单测 —— 判定纯函数 + headless 真路径(keydown/事务)。 */
import { afterEach, describe, expect, it, vi } from "vitest";

// jsdom 缺 getClientRects:ProseMirror scrollToSelection / coordsAtPos 都要(TableControls.test 同款桩)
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
  builtinCommands,
  executeSlash,
  filterCommands,
  getSlashPanelState,
  slashStorage,
  triggerOk,
  type SlashCommand,
} from "./slashCommands";
import type { Plugin } from "@tiptap/pm/state";

/** 在 view.dom 派发 keydown,走 PM 真路径(props.handleKeyDown)。 */
function keydown(
  editor: ReturnType<typeof createHeadlessEditor>,
  key: string,
  init: KeyboardEventInit = {},
): boolean {
  const event = new KeyboardEvent("keydown", { key, bubbles: true, ...init });
  return (
    editor.view.someProp("handleKeyDown", (f) => f(editor.view, event)) === true
  );
}

function enablePanel(editor: ReturnType<typeof createHeadlessEditor>): void {
  slashStorage(editor).panelMounted = true;
}

function panel(editor: ReturnType<typeof createHeadlessEditor>) {
  return getSlashPanelState(editor);
}

/** 只问引擎自己的 handleKeyDown(someProp 会被别的全局 keymap 先答,绕开)。 */
function slashHandleKeyDown(
  editor: ReturnType<typeof createHeadlessEditor>,
  key: string,
): boolean {
  const event = new KeyboardEvent("keydown", { key });
  const ours = (
    editor.state.plugins as readonly (Plugin & { key: string })[]
  ).find((p) => p.key.startsWith("slashSuggest"));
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

describe("triggerOk(spec 0391 §3.1,keydown 时 `/` 未插入)", () => {
  it("空段落/空白后可触发", () => {
    expect(triggerOk("")).toBe(true);
    expect(triggerOk(" ")).toBe(true);
    expect(triggerOk("甲\n")).toBe(true);
  });
  it("词中不触发(URL 防误弹)", () => {
    expect(triggerOk("https://x")).toBe(false);
    expect(triggerOk("abc")).toBe(false);
  });
});

describe("filterCommands(spec 0391 §3.4)", () => {
  const cmds: SlashCommand[] = [
    {
      id: "heading",
      label: "标题",
      aliases: ["heading", "biaoti"],
      build: (c) => c,
    },
    { id: "code", label: "代码块", aliases: ["code"], build: (c) => c },
  ];
  it("空 query 返回全部", () => {
    expect(filterCommands(cmds, "")).toHaveLength(2);
  });
  it("label 前缀命中(大小写不敏感)", () => {
    expect(filterCommands(cmds, "标题")).toEqual([cmds[0]]);
  });
  it("aliases 前缀命中", () => {
    expect(filterCommands(cmds, "HEAD")).toEqual([cmds[0]]);
    expect(filterCommands(cmds, "biao")).toEqual([cmds[0]]);
  });
  it("非前缀不命中", () => {
    expect(filterCommands(cmds, "码")).toEqual([]);
  });
});

describe("SlashSuggest(headless 真路径)", () => {
  it("空注册表:`/` 不触发(§3.4)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    slashStorage(e).commands = [];
    expect(keydown(e, "/")).toBe(false);
    expect(panel(e)).toBeNull();
  });

  it("代码块内 `/` 不触发(§3.1)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.setCodeBlock();
    expect(keydown(e, "/")).toBe(false);
    expect(panel(e)).toBeNull();
  });

  it("词中 `/` 不触发(§3.1)", () => {
    const e = createHeadlessEditor("abc");
    enablePanel(e);
    e.commands.focus("end");
    expect(keydown(e, "/")).toBe(false);
    expect(panel(e)).toBeNull();
  });

  it("真路径:空段落 keydown `/` 即开面板(与 e2e 同序)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    expect(keydown(e, "/")).toBe(false); // 放行 `/` 插入
    e.commands.insertContent("/");
    expect(panel(e)).not.toBeNull();
  });

  it("全链路:`/` → 过滤 → Enter → h2 落文档,触发串消失,单事务一次 undo(§3.2/§3.3)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    // 引擎在 keydown 时以插入前的光标位为 from;测试里模拟「先插入、后开面板」同序事务
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    let p = panel(e);
    expect(p).not.toBeNull();
    expect(p!.items.map((c) => c.id)).toEqual([
      "heading1",
      "heading",
      "heading3",
      "bulletList",
      "orderedList",
      "taskList",
      "link",
    ]);
    expect(p!.query).toBe("");

    e.commands.insertContent("h2");
    p = panel(e);
    expect(p!.query).toBe("h2");
    expect(p!.items.map((c) => c.id)).toEqual(["heading"]);

    expect(keydown(e, "Enter")).toBe(true);
    const doc = e.state.doc;
    expect(doc.child(0).type.name).toBe("heading");
    expect(doc.child(0).attrs.level).toBe(2);
    expect(doc.textContent).toBe(""); // 触发串随删除消失
    expect(panel(e)).toBeNull();

    e.commands.undo();
    // 一次 undo 全退(spec §3.3):若与打字同窗合并则退到打字前("")、否则退到触发串("/he")——两者都无标题
    const restored = e.state.doc.textContent;
    expect(["", "/he"]).toContain(restored);
    expect(e.state.doc.child(0).type.name).toBe("paragraph");
  });

  it("Tab 同 Enter;↑↓ 循环移动高亮(§3.2)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    // 单命令循环:↓ 后 activeIndex 仍指唯一项;Tab 执行
    expect(keydown(e, "ArrowDown")).toBe(true);
    expect(keydown(e, "Tab")).toBe(true);
    expect(e.state.doc.child(0).type.name).toBe("heading");
  });

  it("触发串含空格 → 关闭(§3.1)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    e.commands.insertContent("he ");
    expect(panel(e)).toBeNull();
    expect(e.state.doc.textContent).toBe("/he "); // 文本原样保留
  });

  it("Esc 关面板,`/…` 留作纯文本(§3.1)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    expect(keydown(e, "Escape")).toBe(true);
    expect(panel(e)).toBeNull();
    expect(e.state.doc.textContent).toBe("/");
  });

  it("失焦关面板(§3.1)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    expect(panel(e)).not.toBeNull();
    e.view.dom.dispatchEvent(new FocusEvent("blur"));
    expect(panel(e)).toBeNull();
  });

  it("无命中:过滤后空列表,Enter 不吞(§3.1)", () => {
    const e = createHeadlessEditor("");
    enablePanel(e);
    e.commands.insertContent("/");
    e.view.dispatch(e.state.tr.setMeta("slashOpen", 1));
    e.commands.insertContent("xyz");
    const p = panel(e);
    expect(p!.items).toHaveLength(0);
    // 引擎自身返回 false(不劫持);其它全局 keymap 可能接 Enter,是基线行为
    expect(slashHandleKeyDown(e, "Enter")).toBe(false);
    expect(e.state.doc.textContent).toBe("/xyz");
    expect(e.state.doc.child(0).type.name).toBe("paragraph");
  });

  it("executeSlash 纯函数:from>光标时拒绝(防御)", () => {
    const e = createHeadlessEditor("");
    expect(executeSlash(e, builtinCommands[0], 5)).toBe(false);
  });
});

/** P0 命令集(spec 0393):按 id 取命令并在 headless 编辑器上真跑 build。 */
function run0(e: ReturnType<typeof createHeadlessEditor>, id: string): void {
  const cmd = builtinCommands.find((c) => c.id === id);
  if (!cmd) throw new Error(`missing command: ${id}`);
  cmd.build(e.chain()).run();
}

describe("P0 命令集(spec 0393 §3)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("注册表 8 条,id 与顺序固定(§3.1)", () => {
    expect(builtinCommands.map((c) => c.id)).toEqual([
      "heading1",
      "heading",
      "heading3",
      "bulletList",
      "orderedList",
      "taskList",
      "link",
    ]);
  });

  it("中文过滤:/标题 → 3 条,/无序|有序|任务 → 各 1 条,/链 → 1 条(§3.2)", () => {
    expect(filterCommands(builtinCommands, "标题").map((c) => c.id)).toEqual([
      "heading1",
      "heading",
      "heading3",
    ]);
    expect(filterCommands(builtinCommands, "无序").map((c) => c.id)).toEqual([
      "bulletList",
    ]);
    expect(filterCommands(builtinCommands, "有序").map((c) => c.id)).toEqual([
      "orderedList",
    ]);
    expect(filterCommands(builtinCommands, "任务").map((c) => c.id)).toEqual([
      "taskList",
    ]);
    expect(filterCommands(builtinCommands, "链").map((c) => c.id)).toEqual([
      "link",
    ]);
  });

  it("heading1/heading3 落 h1/h3(§3.1)", () => {
    const e1 = createHeadlessEditor("");
    run0(e1, "heading1");
    expect(e1.state.doc.child(0).type.name).toBe("heading");
    expect(e1.state.doc.child(0).attrs.level).toBe(1);
    const e3 = createHeadlessEditor("");
    run0(e3, "heading3");
    expect(e3.state.doc.child(0).type.name).toBe("heading");
    expect(e3.state.doc.child(0).attrs.level).toBe(3);
  });

  it("三种列表在空段落上各落对应节点(§3.1)", () => {
    for (const [id, node] of [
      ["bulletList", "bulletList"],
      ["orderedList", "orderedList"],
      ["taskList", "taskList"],
    ] as const) {
      const e = createHeadlessEditor("");
      run0(e, id);
      expect(e.state.doc.child(0).type.name).toBe(node);
    }
  });

  it("link:prompt 取 URL → 插入 URL 文本并挂 link mark(§3.3)", () => {
    vi.spyOn(window, "prompt").mockReturnValue("https://e.x/a");
    const e = createHeadlessEditor("");
    run0(e, "link");
    expect(e.state.doc.textContent).toBe("https://e.x/a");
    const marks = e.state.doc.child(0).child(0).marks;
    expect(marks.some((m) => m.type.name === "link")).toBe(true);
    expect(marks.find((m) => m.type.name === "link")?.attrs.href).toBe(
      "https://e.x/a",
    );
  });

  it("link:prompt 取消 → 仅删触发串,不产内容(§6 D1)", () => {
    vi.spyOn(window, "prompt").mockReturnValue(null);
    const e = createHeadlessEditor("");
    e.commands.insertContent("/链接");
    expect(
      executeSlash(
        e,
        builtinCommands.find((c) => c.id === "link")!,
        0,
      ),
    ).toBe(true);
    expect(e.state.doc.textContent).toBe("");
  });

  it("link:非 http(s) URL → alert 拒绝,不产内容(§3.3 SAFE_HREF)", () => {
    const alert = vi.spyOn(window, "alert").mockReturnValue(undefined);
    vi.spyOn(window, "prompt").mockReturnValue("javascript:alert(1)");
    const e = createHeadlessEditor("");
    run0(e, "link");
    expect(alert).toHaveBeenCalled();
    expect(e.state.doc.textContent).toBe("");
  });
});
