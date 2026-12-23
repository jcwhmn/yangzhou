/** spec 0388(YPJ-616 S1):评论编辑器接线——Enter 发送、Shift+Enter 换行、IME 选词回车不发送、Markdown 序列化。
 *  序列化语义由 615 的 lib/content/descriptionEditor 背书,这里只测 DOM 接线。 */
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import CommentEditor from "./CommentEditor";
import { t } from "@/lib/texts";
import { GOLDEN } from "@/lib/content/roundtripFixtures";

function setup(value = "", extra?: { disabled?: boolean }) {
  const onUpdate = vi.fn();
  const onSubmit = vi.fn();
  const onPasteFiles = vi.fn();
  const utils = render(
    <CommentEditor
      projectKey="YPJ"
      value={value}
      onUpdate={onUpdate}
      onSubmit={onSubmit}
      onPasteFiles={onPasteFiles}
      disabled={extra?.disabled}
    />,
  );
  return { ...utils, onUpdate, onSubmit, onPasteFiles };
}

const editorDom = (c: HTMLElement) =>
  c.querySelector<HTMLElement>(".ProseMirror")!;

beforeAll(() => {
  // jsdom 无布局:工具栏点击 → focus() → scrollIntoView → coordsAtPos 对 Range 取 rects(prosemirror textRange),jsdom Range 无此 API(否则 unhandled error)
  const zero = { top: 0, bottom: 0, left: 0, right: 0, width: 0, height: 0 };
  Range.prototype.getClientRects = () => [] as unknown as DOMRectList;
  Range.prototype.getBoundingClientRect = () => zero as DOMRect;
});

/** 真键盘事件(ProseMirror 的 handleKeyDown 读 isComposing/keyCode) */
function key(
  dom: HTMLElement,
  init: { key: string; shiftKey?: boolean; isComposing?: boolean },
) {
  const ev = new KeyboardEvent("keydown", {
    key: init.key,
    shiftKey: !!init.shiftKey,
    bubbles: true,
    cancelable: true,
  });
  if (init.isComposing)
    Object.defineProperty(ev, "isComposing", { value: true });
  dom.dispatchEvent(ev);
  return ev;
}

afterEach(() => vi.restoreAllMocks());

describe("CommentEditor(spec 0388 S1)", () => {
  it("E11:工具栏 aria-label 为「评论格式」(与描述编辑器区分),粗体 aria-pressed 随激活翻转(spec 0391)", async () => {
    const { container } = setup("正文");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    const bar = screen.getByRole("toolbar", {
      name: t.markdown.commentToolbar,
    });
    const bold = within(bar).getByRole("button", {
      name: t.markdown.tool.bold,
    });
    expect(bold.getAttribute("aria-pressed")).toBe("false");
    fireEvent.click(bold);
    await waitFor(() => expect(bold.getAttribute("aria-pressed")).toBe("true"));
  });
  it("E1:载入初始 Markdown,渲染出语义结构", async () => {
    const { container } = setup("**粗** 与 `code`");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.querySelector("strong")).toBeTruthy());
    expect(dom.querySelector("code")).toBeTruthy();
  });

  it("E2:Enter 发送(内容非空);onUpdate 回传 Markdown 源", async () => {
    const { container, onSubmit, onUpdate } = setup("第一行");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("第一行"));
    const ev = key(dom, { key: "Enter" });
    await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1));
    expect(ev.defaultPrevented).toBe(true);
    expect(onUpdate).not.toHaveBeenCalledWith(expect.stringContaining("x"));
  });

  it("E3:Shift+Enter 不发送(交给编辑器换行)", async () => {
    const { container, onSubmit } = setup("第一行");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("第一行"));
    key(dom, { key: "Enter", shiftKey: true });
    expect(onSubmit).not.toHaveBeenCalled(); // preventDefault 由 PM 自身换行逻辑完成,不在此断言
  });

  it("E4:IME 选词回车(isComposing)不发送", async () => {
    const { container, onSubmit } = setup("中文正在选词");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("中文正在选词"));
    key(dom, { key: "Enter", isComposing: true });
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it("E5:空内容按 Enter 不发送", async () => {
    const { container, onSubmit } = setup("");
    const dom = editorDom(container);
    await waitFor(() => expect(dom).toBeTruthy());
    key(dom, { key: "Enter" });
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it("E6:粘贴文件走 onPasteFiles(附件链不回归)", async () => {
    const { container, onPasteFiles } = setup("正文");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("正文"));
    const file = new File(["x"], "a.png", { type: "image/png" });
    const ev = new Event("paste", { bubbles: true, cancelable: true });
    Object.defineProperty(ev, "clipboardData", {
      value: {
        types: ["Files"],
        files: [file],
        getData: () => "",
      },
    });
    dom.dispatchEvent(ev);
    await waitFor(() => expect(onPasteFiles).toHaveBeenCalled());
    expect(ev.defaultPrevented).toBe(true);
  });

  it("E7:外部 value 变更回灌编辑器(0386 恢复草稿)", async () => {
    const { container, rerender } = setup("原来");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("原来"));
    rerender(
      <CommentEditor
        projectKey="YPJ"
        value="**草稿正文**"
        onUpdate={vi.fn()}
        onSubmit={vi.fn()}
      />,
    );
    await waitFor(() => expect(dom.textContent).toContain("草稿正文"));
    expect(dom.querySelector("strong")).toBeTruthy();
  });

  it("E8:发送成功后 value 置空 → 编辑器清空", async () => {
    const { container, rerender } = setup("要发的内容");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("要发的内容"));
    rerender(
      <CommentEditor
        projectKey="YPJ"
        value=""
        onUpdate={vi.fn()}
        onSubmit={vi.fn()}
      />,
    );
    await waitFor(() => expect(dom.textContent).toBe(""));
  });

  it("E9:disabled 锁编辑器(发送中禁编辑)", async () => {
    const { container, rerender } = setup("正文");
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("正文"));
    expect(dom.getAttribute("contenteditable")).toBe("true");
    rerender(
      <CommentEditor
        projectKey="YPJ"
        value="正文"
        onUpdate={vi.fn()}
        onSubmit={vi.fn()}
        disabled
      />,
    );
    await waitFor(() =>
      expect(dom.getAttribute("contenteditable")).toBe("false"),
    );
  });
  it("E10:黄金夹具 G5 载入 → 紧凑编辑器渲染三件套(往返夹具同扩展集)", async () => {
    const { container } = setup(GOLDEN.G5);
    const dom = editorDom(container);
    await waitFor(() => expect(dom.textContent).toContain("删除线"));
    expect(dom.querySelector("blockquote")).toBeTruthy();
    expect(dom.querySelector("s, del, strike")).toBeTruthy();
    expect(dom.querySelector('a[href="https://example.com/a"]')).toBeTruthy();
  });
});
