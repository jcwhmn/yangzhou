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
  parseTableSize,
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
      "codeBlock",
      "quote",
      "divider",
      "table",
      "bold",
      "italic",
      "strike",
      "inlineCode",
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
  cmd.build(e.chain(), e).run();
}

describe("P0 命令集(spec 0393 §3)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("注册表 17 条(P0 7 + P1 8 + 0401 图片/附件 2),id 与顺序固定(§3.1 / 0398 §2 / 0401 S2)", () => {
    expect(builtinCommands.map((c) => c.id)).toEqual([
      "heading1",
      "heading",
      "heading3",
      "bulletList",
      "orderedList",
      "taskList",
      "link",
      "codeBlock",
      "quote",
      "divider",
      "table",
      "bold",
      "italic",
      "strike",
      "inlineCode",
      "image",
      "attachment",
    ]);
    expect(
      builtinCommands.filter((c) => c.needsUpload).map((c) => c.id),
    ).toEqual(["image", "attachment"]);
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

/** P1 命令集(spec 0398 §2/§3)。 */
describe("P1 命令集(spec 0398)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("表格参数真值表(§3.1):行x列,1–20,异形分隔符与空格", () => {
    expect(parseTableSize("3x3")).toEqual({ rows: 3, cols: 3 });
    expect(parseTableSize("2×4")).toEqual({ rows: 2, cols: 4 });
    expect(parseTableSize(" 5 X 6 ")).toEqual({ rows: 5, cols: 6 });
    for (const bad of ["", "3", "3x", "x3", "0x3", "21x1", "3.5x2", "abc"]) {
      expect(parseTableSize(bad)).toBeNull();
    }
  });

  it("别名在全注册表内无重复(双命中会让 Enter 目标不可预期,§2)", () => {
    const seen = new Map<string, string>();
    for (const c of builtinCommands) {
      for (const a of [c.label, ...(c.aliases ?? [])]) {
        const key = a.toLowerCase();
        const prev = seen.get(key);
        expect(
          prev === undefined || prev === c.id,
          `别名冲突:${a} 同时属于 ${prev} 与 ${c.id}`,
        ).toBe(true);
        seen.set(key, c.id);
      }
    }
  });

  it("code_block / quote / divider 空段落上落对应节点(§2)", () => {
    const cases = [
      ["codeBlock", "codeBlock"],
      ["quote", "blockquote"],
      ["divider", "horizontalRule"],
    ] as const;
    for (const [id, node] of cases) {
      const e = createHeadlessEditor("");
      run0(e, id);
      expect(e.state.doc.child(0).type.name).toBe(node);
    }
  });

  it("table:prompt 取 2x4 → 表头行 + 2 行 4 列(§3.1)", () => {
    vi.spyOn(window, "prompt").mockReturnValue("2x4");
    const e = createHeadlessEditor("");
    run0(e, "table");
    const table = e.state.doc.child(0);
    expect(table.type.name).toBe("table");
    expect(table.childCount).toBe(2);
    expect(table.child(0).childCount).toBe(4);
    expect(table.child(0).child(0).type.name).toBe("tableHeader");
  });

  it("table:prompt 取消/非法 → 不插表、不产内容(§3.1)", () => {
    const alert = vi.spyOn(window, "alert").mockReturnValue(undefined);
    for (const [prompt, expectAlert] of [
      [null, false],
      ["abc", true],
    ] as const) {
      vi.spyOn(window, "prompt").mockReturnValue(prompt);
      const e = createHeadlessEditor("");
      run0(e, "table");
      expect(e.state.doc.child(0).type.name).toBe("paragraph");
      expect(alert.mock.calls.length > 0).toBe(expectAlert);
      alert.mockClear();
    }
  });

  it("行内命令:有选区 → 包裹,文本不动(§3.2)", () => {
    for (const [id, mark] of [
      ["bold", "bold"],
      ["italic", "italic"],
      ["strike", "strike"],
      ["inlineCode", "code"],
    ] as const) {
      const e = createHeadlessEditor("abc");
      e.commands.selectAll();
      run0(e, id);
      expect(e.state.doc.textContent).toBe("abc");
      expect(
        e.state.doc
          .child(0)
          .child(0)
          .marks.some((m) => m.type.name === mark),
      ).toBe(true);
    }
  });

  it("行内命令:无选区 → 插占位并选中,占位带 mark(§3.2)", () => {
    const cases = [
      ["bold", "bold", "粗体"],
      ["italic", "italic", "斜体"],
      ["strike", "strike", "删除线"],
      ["inlineCode", "code", "行内代码"],
    ] as const;
    for (const [id, mark, placeholder] of cases) {
      const e = createHeadlessEditor("");
      run0(e, id);
      expect(e.state.doc.textContent).toBe(placeholder);
      const { from, to, empty } = e.state.selection;
      expect(empty).toBe(false);
      expect(to - from).toBe(placeholder.length);
      expect(
        e.state.doc
          .child(0)
          .child(0)
          .marks.some((m) => m.type.name === mark),
      ).toBe(true);
    }
  });

  it("行内命令走 executeSlash 时触发串消失、结果替换到位(端到端 §3.2)", () => {
    const e = createHeadlessEditor("");
    e.commands.insertContent("/粗体");
    const cmd = builtinCommands.find((c) => c.id === "bold")!;
    expect(executeSlash(e, cmd, 0)).toBe(true);
    expect(e.state.doc.textContent).toBe("粗体");
    expect(e.state.selection.empty).toBe(false);
  });
});

/** YPJ-621(spec 0401 S2):图片/附件命令 + storage.upload 注入用例矩阵。 */
describe("图片/附件命令(spec 0401 S2)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  /** 拦 document.createElement("input");build 触发后再调返回的安装函数喂 files */
  function captureFileInput(file: File): () => HTMLInputElement {
    const orig = document.createElement.bind(document);
    let captured: HTMLInputElement | null = null;
    vi.spyOn(document, "createElement").mockImplementation((tag) => {
      const el = orig(tag);
      if (tag === "input" && !captured) captured = el as HTMLInputElement;
      return el;
    });
    return () => {
      Object.defineProperty(captured, "files", { get: () => [file] });
      return captured as unknown as HTMLInputElement;
    };
  }

  it("无上传回调:build no-op,不弹文件选择", () => {
    const e = createHeadlessEditor("");
    const cmd = builtinCommands.find((c) => c.id === "image")!;
    expect(cmd.build(e.chain(), e).run()).toBe(true);
    expect(e.state.doc.textContent).toBe("");
  });

  it("文件取消(files 空):不上传不插内容", () => {
    const upload = vi.fn();
    const e = createHeadlessEditor("");
    slashStorage(e).upload = upload as never;
    const orig = document.createElement.bind(document);
    let captured: HTMLInputElement | null = null;
    vi.spyOn(document, "createElement").mockImplementation((tag) => {
      const el = orig(tag);
      if (tag === "input" && !captured) captured = el as HTMLInputElement;
      return el;
    });
    const cmd = builtinCommands.find((c) => c.id === "image")!;
    cmd.build(e.chain(), e);
    Object.defineProperty(captured, "files", { get: () => [] });
    captured!.onchange?.call(captured!, new Event("change"));
    expect(upload).not.toHaveBeenCalled();
    expect(e.state.doc.textContent).toBe("");
  });

  it("图片:上传成功 → 光标处插 image 节点,getMarkdown 回 `![文件名](规范URL)`(A181:必须真节点)", async () => {
    const e = createHeadlessEditor("前");
    e.commands.focus("end");
    slashStorage(e).upload = async () => ({
      itemObjectId: "22222222-2222-2222-2222-222222222222",
      attachmentObjectId: "11111111-1111-1111-1111-111111111111",
      filename: "截图.png",
    });
    const input = captureFileInput(new File(["x"], "截图.png"));
    const cmd = builtinCommands.find((c) => c.id === "image")!;
    cmd.build(e.chain(), e);
    const el = input();
    el.onchange?.call(el, new Event("change"));
    await vi.waitFor(() => {
      const found = e.state.doc.descendants?.((n) => n.type.name === "image");
      void found;
      expect(e.getMarkdown()).toBe(
        "前![截图.png](/api/items/22222222-2222-2222-2222-222222222222/attachments/11111111-1111-1111-1111-111111111111)",
      );
    });
  });

  it("附件:上传成功 → 插裸规范 URL 文本(0378 既有引用形态,非 img)", async () => {
    const e = createHeadlessEditor("");
    slashStorage(e).upload = async () => ({
      itemObjectId: "22222222-2222-2222-2222-222222222222",
      attachmentObjectId: "11111111-1111-1111-1111-111111111111",
      filename: "方案.pdf",
    });
    const input = captureFileInput(new File(["x"], "方案.pdf"));
    const cmd = builtinCommands.find((c) => c.id === "attachment")!;
    cmd.build(e.chain(), e);
    const el = input();
    el.onchange?.call(el, new Event("change"));
    await vi.waitFor(() => {
      expect(e.state.doc.textContent).toBe(
        "/api/items/22222222-2222-2222-2222-222222222222/attachments/11111111-1111-1111-1111-111111111111",
      );
    });
  });

  it("上传失败:alert 提示,不插内容", async () => {
    const alert = vi.spyOn(window, "alert").mockImplementation(() => {});
    const e = createHeadlessEditor("");
    slashStorage(e).upload = async () => {
      throw new Error("boom");
    };
    const input = captureFileInput(new File(["x"], "a.png"));
    const cmd = builtinCommands.find((c) => c.id === "image")!;
    cmd.build(e.chain(), e);
    const el = input();
    el.onchange?.call(el, new Event("change"));
    await vi.waitFor(() => {
      expect(alert).toHaveBeenCalled();
    });
    expect(e.state.doc.textContent).toBe("");
  });

  it("面板:无 upload 不列图片/附件;有 upload 列出(getSlashPanelState 过滤)", () => {
    const e = createHeadlessEditor("");
    slashStorage(e).panelMounted = true;
    e.commands.insertContent("/");
    e.view.dispatch(e.view.state.tr.setMeta("slashOpen", 0));
    const empty = getSlashPanelState(e);
    expect(empty?.items.some((c) => c.needsUpload)).toBe(false);
    slashStorage(e).upload = async () => ({
      itemObjectId: "i",
      attachmentObjectId: "a",
      filename: "f",
    });
    const full = getSlashPanelState(e);
    expect(full?.items.map((c) => c.id)).toContain("image");
    expect(full?.items.map((c) => c.id)).toContain("attachment");
  });
});
