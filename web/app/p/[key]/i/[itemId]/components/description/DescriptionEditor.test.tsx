/** YPJ-615(spec 0385 §4.1):编辑器组件的接线(载入/工具栏/取消/Ctrl+Enter/链接协议)。
 *  命令与序列化语义在 lib/content/descriptionEditor.test.ts 里测,这里只测 DOM 接线。 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import DescriptionEditor from "./DescriptionEditor";
import { t } from "@/lib/texts";

function setup(value = "# 标题\n\n正文段落") {
  const onUpdate = vi.fn();
  const onCancel = vi.fn();
  const onSave = vi.fn();
  const utils = render(
    <DescriptionEditor
      projectKey="YPJ"
      value={value}
      onUpdate={onUpdate}
      onCancel={onCancel}
      onSave={onSave}
    />,
  );
  return { ...utils, onUpdate, onCancel, onSave };
}

const editorDom = (c: HTMLElement) =>
  c.querySelector<HTMLElement>(".ProseMirror")!;

/** 真粘贴事件(ProseMirror 读 clipboardData 的 getData/files,SRS §6.5) */
function paste(
  dom: HTMLElement,
  { html = "", files = [] as File[] }: { html?: string; files?: File[] } = {},
) {
  const ev = new Event("paste", { bubbles: true, cancelable: true });
  Object.defineProperty(ev, "clipboardData", {
    value: {
      types: files.length > 0 ? ["Files"] : ["text/html", "text/plain"],
      files,
      getData: (type: string) => (type === "text/html" ? html : ""),
    },
  });
  dom.dispatchEvent(ev);
  return ev;
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("DescriptionEditor", () => {
  beforeAll(() => {
    // jsdom 无布局:工具栏点击 → focus() → scrollIntoView → coordsAtPos 对 Range 取 rects(prosemirror textRange),jsdom Range 无此 API(否则 unhandled error)
    const zero = { top: 0, bottom: 0, left: 0, right: 0, width: 0, height: 0 };
    Range.prototype.getClientRects = () => [] as unknown as DOMRectList;
    Range.prototype.getBoundingClientRect = () => zero as DOMRect;
  });

  it("载入 Markdown 并按渲染形态呈现(载入不算一次编辑)", async () => {
    const { container, onUpdate } = setup();
    await waitFor(() => expect(container.querySelector("h1")).toBeTruthy());
    expect(container.textContent).toContain("正文段落");
    expect(onUpdate).not.toHaveBeenCalled();
  });

  it("工具栏 17 个按钮齐全且可访问(SRS §6.2)", async () => {
    const { container } = setup();
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    const bar = screen.getByRole("toolbar", { name: t.markdown.toolbar });
    const names = Array.from(bar.querySelectorAll("button")).map((b) =>
      b.getAttribute("aria-label"),
    );
    for (const label of Object.values(t.markdown.tool))
      expect(names).toContain(label);
  });

  it("工具栏按钮为原生 button 且 aria-pressed 随粗体激活翻转(spec 0391:键盘可达 + 按压态)", async () => {
    const { container } = setup();
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    const bold = screen.getByRole("button", {
      name: t.markdown.tool.bold,
    }) as HTMLButtonElement;
    expect(bold.getAttribute("aria-pressed")).toBe("false");
    fireEvent.click(bold);
    await waitFor(() => expect(bold.getAttribute("aria-pressed")).toBe("true"));
  });

  it("取消按钮回传 onCancel(保存由页面主列按钮/ Ctrl+Enter 触发)", async () => {
    const { container, onCancel } = setup();
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: t.markdown.cancel }));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it("Ctrl+Enter 触发保存(SRS §6.3)", async () => {
    const { container, onSave } = setup();
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    fireEvent.keyDown(editorDom(container), { key: "Enter", ctrlKey: true });
    expect(onSave).toHaveBeenCalledTimes(1);
  });

  it("表格按钮插入 3×3 并回传 Markdown", async () => {
    const { container, onUpdate } = setup("");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tool.table }),
    );
    await waitFor(() => expect(onUpdate).toHaveBeenCalled());
    expect(onUpdate.mock.calls.at(-1)![0]).toContain("| --- |");
    expect(container.querySelector("table")).toBeTruthy();
  });

  it("分割线/引用落到文档并回传 Markdown", async () => {
    const { container, onUpdate } = setup("正文");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tool.divider }),
    );
    await waitFor(() =>
      expect(onUpdate.mock.calls.at(-1)![0]).toContain("---"),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tool.quote }),
    );
    await waitFor(() => expect(onUpdate.mock.calls.at(-1)![0]).toMatch(/^>/m));
  });

  it("撤销真的回退上一次改动", async () => {
    const { container, onUpdate } = setup("正文");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tool.divider }),
    );
    await waitFor(() =>
      expect(onUpdate.mock.calls.at(-1)![0]).toContain("---"),
    );
    fireEvent.click(screen.getByRole("button", { name: t.markdown.tool.undo }));
    await waitFor(() =>
      expect(onUpdate.mock.calls.at(-1)![0]).not.toContain("---"),
    );
  });

  it("链接:非 http(s) 协议被拒并提示(SRS §4)", async () => {
    const { container, onUpdate } = setup("");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    vi.spyOn(window, "prompt").mockReturnValue("javascript:alert(1)");
    const alertSpy = vi.spyOn(window, "alert").mockImplementation(() => {});
    fireEvent.click(screen.getByRole("button", { name: t.markdown.tool.link }));
    expect(alertSpy).toHaveBeenCalledWith(t.markdown.linkInvalid);
    expect(container.querySelector("a")).toBeNull();
    expect(onUpdate).not.toHaveBeenCalled();
  });

  it("链接:https 插入为链接文本", async () => {
    const { container, onUpdate } = setup("");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    vi.spyOn(window, "prompt").mockReturnValue("https://example.com/a");
    fireEvent.click(screen.getByRole("button", { name: t.markdown.tool.link }));
    await waitFor(() => expect(onUpdate).toHaveBeenCalled());
    expect(onUpdate.mock.calls.at(-1)![0]).toBe(
      "[https://example.com/a](https://example.com/a)",
    );
    expect(container.querySelector("a")?.getAttribute("href")).toBe(
      "https://example.com/a",
    );
  });

  it("粘贴 HTML:结构保留、标题封顶 h3、危险标记被 schema 剥离(SRS §6.5)", async () => {
    const { container, onUpdate } = setup("");
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    paste(editorDom(container), {
      html: '<h4>四级</h4><h2>二级</h2><p style="color:red" class="x"><b onclick="alert(1)">粗</b>正文</p><ul><li>项</li></ul><table><tbody><tr><td>甲</td></tr></tbody></table><script>alert(1)</script><iframe src="//e"></iframe><img src="x" onerror="alert(1)"><meta name="a" content="b">',
    });
    await waitFor(() => expect(onUpdate).toHaveBeenCalled());
    // 标题:h4 → h3 封顶,h2 保留
    expect(container.querySelector("h3")?.textContent).toBe("四级");
    expect(container.querySelector("h4")).toBeNull();
    expect(container.querySelector("h2")?.textContent).toBe("二级");
    // 结构:粗体/列表/表格保留
    expect(container.querySelector("strong")?.textContent).toBe("粗");
    expect(container.querySelectorAll("li")).toHaveLength(1);
    expect(container.querySelector("table")).toBeTruthy();
    // 危险面:script/iframe/img/meta/on* 没进文档;粘贴带的 style/class 被剥离(表格的 min-width 是 PM 自己补的)
    for (const sel of ["script", "iframe", "img", "meta", "[onclick]", ".x"])
      expect(container.querySelector(sel)).toBeNull();
    expect(container.querySelector("p")?.hasAttribute("style")).toBe(false);
  });

  it("粘贴文件走附件链路而不进正文(SRS §6.5)", async () => {
    const onPasteFiles = vi.fn();
    const onUpdate = vi.fn();
    const { container } = render(
      <DescriptionEditor
        projectKey="YPJ"
        value=""
        onUpdate={onUpdate}
        onCancel={vi.fn()}
        onSave={vi.fn()}
        onPasteFiles={onPasteFiles}
      />,
    );
    await waitFor(() => expect(editorDom(container)).toBeTruthy());
    const file = new File(["x"], "抄摘.md", { type: "text/markdown" });
    const ev = paste(editorDom(container), { files: [file] });
    expect(onPasteFiles).toHaveBeenCalledTimes(1);
    expect(onPasteFiles.mock.calls[0][0][0].name).toBe("抄摘.md");
    expect(ev.defaultPrevented).toBe(true);
    expect(onUpdate).not.toHaveBeenCalled();
  });
});
