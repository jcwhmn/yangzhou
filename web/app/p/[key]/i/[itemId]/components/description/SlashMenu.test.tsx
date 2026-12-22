/** YPJ-648(spec 0394):SlashMenu 挂载拉取模板 → storage.commands 追加命令组;
 *  失败静默降级为仅内置(0391 §3.4)。引擎拦截语义归 slashCommands.test,这里只测接线。 */
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

// jsdom 缺 getClientRects(slashCommands.test 同款桩)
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

const { listContentTemplatesMock } = vi.hoisted(() => ({
  listContentTemplatesMock: vi.fn(),
}));
vi.mock("@/lib/api", () => ({
  listContentTemplates: listContentTemplatesMock,
}));

import { createHeadlessEditor } from "@/lib/content/descriptionEditor";
import { builtinCommands, slashStorage } from "@/lib/content/slashCommands";
import SlashMenu from "./SlashMenu";

beforeEach(() => {
  listContentTemplatesMock.mockReset();
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("SlashMenu 挂载", () => {
  it("拉取成功 → storage.commands 追加模板命令(enabled=false 不进)", async () => {
    const editor = createHeadlessEditor("");
    const before = slashStorage(editor).commands.length;
    listContentTemplatesMock.mockResolvedValue([
      {
        templateId: "t1",
        alias: "standup",
        name: "站会",
        content: "## 站会",
        sortOrder: 0,
        enabled: true,
        createdAt: "",
        updatedAt: "",
      },
      {
        templateId: "t2",
        alias: "off",
        name: "停用",
        content: "x",
        sortOrder: 0,
        enabled: false,
        createdAt: "",
        updatedAt: "",
      },
    ]);
    render(<SlashMenu editor={editor} />);
    await waitFor(() => {
      const cmds = slashStorage(editor).commands;
      expect(cmds.length).toBe(before + 1);
      expect(cmds.some((c) => c.id === "tpl-standup")).toBe(true);
      expect(cmds.some((c) => c.id === "tpl-off")).toBe(false);
    });
    editor.destroy();
  });

  it("点按条目:mousedown 默认被拦(编辑器 blur 会关面板 → 条目 mouseup 前消失,click 永不触发)", async () => {
    const editor = createHeadlessEditor("");
    listContentTemplatesMock.mockResolvedValue([]);
    render(<SlashMenu editor={editor} />);
    // 开面板:光标停在触发串末尾(from = `/` 的位置)
    editor.commands.insertContent("/heading");
    editor.view.dispatch(editor.state.tr.setMeta("slashOpen", 1));
    const item = await screen.findByTestId("slash-item-heading");
    expect(fireEvent.mouseDown(item)).toBe(false);
    editor.destroy();
  });

  it("P1 命令进面板(0398 §2):空 query 出 codeBlock/table/bold/inlineCode 等八条", async () => {
    const editor = createHeadlessEditor("");
    listContentTemplatesMock.mockResolvedValue([]);
    render(<SlashMenu editor={editor} />);
    editor.commands.insertContent("/");
    editor.view.dispatch(editor.state.tr.setMeta("slashOpen", 1));
    for (const id of [
      "codeBlock",
      "quote",
      "divider",
      "table",
      "bold",
      "italic",
      "strike",
      "inlineCode",
    ]) {
      expect(await screen.findByTestId(`slash-item-${id}`)).toBeTruthy();
    }
    editor.destroy();
  });

  it("点按表格命令(0398 §3.1):prompt 取值 → 插表;取消 → 不插", async () => {
    const prompt = vi.spyOn(window, "prompt").mockReturnValue("2x2");
    const editor = createHeadlessEditor("");
    listContentTemplatesMock.mockResolvedValue([]);
    render(<SlashMenu editor={editor} />);
    editor.commands.insertContent("/表格");
    editor.view.dispatch(editor.state.tr.setMeta("slashOpen", 1));
    fireEvent.click(await screen.findByTestId("slash-item-table"));
    expect(editor.state.doc.child(0).type.name).toBe("table");
    expect(editor.state.doc.child(0).childCount).toBe(2);

    prompt.mockReturnValue(null);
    const e2 = createHeadlessEditor("");
    cleanup();
    render(<SlashMenu editor={e2} />);
    e2.commands.insertContent("/表格");
    e2.view.dispatch(e2.state.tr.setMeta("slashOpen", 1));
    fireEvent.click(await screen.findByTestId("slash-item-table"));
    expect(e2.state.doc.child(0).type.name).toBe("paragraph");
    expect(e2.state.doc.textContent).toBe("");
    editor.destroy();
    e2.destroy();
  });

  it("拉取失败 → 静默降级,commands 仍为内置", async () => {
    const editor = createHeadlessEditor("");
    listContentTemplatesMock.mockRejectedValue(new Error("boom"));
    render(<SlashMenu editor={editor} />);
    await waitFor(() => {
      expect(listContentTemplatesMock.mock.calls.length).toBeGreaterThan(0);
    });
    await new Promise((r) => setTimeout(r, 0));
    expect(slashStorage(editor).commands).toEqual(builtinCommands);
    editor.destroy();
  });
});
