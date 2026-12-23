import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { CommentsTab } from "./CommentsTab";
import type { AttachmentDto, CommentDto } from "../types";

/** spec 0388(YPJ-616):编辑器本体测试在 comments/CommentEditor.test.tsx;
 *  这里 mock 成 textarea,只测 CommentsTab 的接线(Enter 发送/粘贴/禁发)。 */
vi.mock("./comments/CommentEditor", () => ({
  default: ({
    value,
    onUpdate,
    onSubmit,
    onPasteFiles,
    disabled,
    placeholder,
  }: {
    value: string;
    onUpdate: (v: string) => void;
    onSubmit: () => void;
    onPasteFiles?: (f: FileList | File[]) => void;
    disabled?: boolean;
    placeholder?: string;
  }) => (
    <textarea
      placeholder={placeholder}
      aria-label={placeholder}
      disabled={disabled}
      value={value}
      onChange={(e) => onUpdate(e.target.value)}
      onPaste={(e) => {
        const files = e.clipboardData?.files;
        if (files && files.length > 0 && onPasteFiles) {
          e.preventDefault();
          onPasteFiles(files);
        }
      }}
      onKeyDown={(e) => {
        if (e.key === "Enter" && !e.shiftKey && value.trim()) {
          e.preventDefault();
          onSubmit();
        }
      }}
    />
  ),
}));

/** spec 0223 CM1–CM5:评论列表/空白禁发/Enter 与 Shift+Enter;YPJ-500 CM6–CM9:贴图链。 */
const comment = (over: Partial<CommentDto> = {}): CommentDto => ({
  commentId: "c1",
  body: "第一条",
  author: "甲",
  createdAt: "2026-11-20T10:00:00Z",
  attachments: [],
  ...over,
});

const att = (over: Partial<AttachmentDto> = {}): AttachmentDto => ({
  attachmentId: "a9",
  filename: "bug.png",
  contentType: "image/png",
  sizeBytes: 2048,
  ...over,
});

type Props = Parameters<typeof CommentsTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    comments: [],
    attachments: [],
    newComment: "",
    drafts: [],
    onCommentChange: vi.fn(),
    onAdd: vi.fn(),
    onRemove: vi.fn(),
    onPasteFiles: vi.fn(),
    onRemoveDraft: vi.fn(),
    onGetUrl: vi.fn().mockResolvedValue("http://s3/get"),
    onEdit: vi.fn().mockResolvedValue(undefined),
    pendingDraft: null,
    onRecoverDraft: vi.fn(),
    onDiscardDraft: vi.fn(),
    ...over,
  };
  const r = render(<CommentsTab {...props} />);
  return {
    props,
    container: r.container,
    rerender: (n: Partial<Props>) =>
      r.rerender(<CommentsTab {...props} {...n} />),
  };
}

afterEach(async () => {
  const { setUp } = await import("@/lib/connection-store");
  setUp(); // 连接态是模块级单例,逐例复位
  vi.restoreAllMocks();
});

describe("CommentsTab", () => {
  it("CM1:列表——作者/时间/正文/删除回调", () => {
    const { props } = setup({
      comments: [
        comment(),
        comment({ commentId: "c2", body: "第二条", author: "乙" }),
      ],
    });
    expect(screen.getByText("第一条")).toBeTruthy();
    expect(screen.getByText("第二条")).toBeTruthy();
    expect(screen.getByText(/甲 · /)).toBeTruthy();
    fireEvent.click(screen.getAllByRole("button", { name: "删除" })[1]);
    expect(props.onRemove).toHaveBeenCalledWith("c2");
  });

  it("YPJ-515:正文规范 URL 渲染行内附件 chip;普通 URL 不渲染", () => {
    setup({
      attachments: [
        {
          attachmentId: "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
          filename: "抄摘.md",
          contentType: "text/markdown",
          sizeBytes: 1,
        },
      ],
      comments: [
        comment({
          body: `看这个 http://localhost:3000/api/items/11111111-2222-3333-4444-555555555555/attachments/aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee 和 https://example.com/other`,
        }),
      ],
    });
    // YPJ-564:引用显文件名 link;普通 URL 不再是纯文本但也只是链接,不混入引用形态
    expect(screen.getByRole("button", { name: "抄摘.md" })).toBeTruthy();
    expect(screen.queryByText("📎 附件")).toBeNull();
    expect(
      screen.getByRole("link", { name: "https://example.com/other" }),
    ).toBeTruthy();
  });

  it("YPJ-515:引用 chip 点击走 onGetUrl 打开下载", async () => {
    const onGetUrl = vi.fn().mockResolvedValue("http://s3/get");
    const openSpy = vi.spyOn(window, "open").mockImplementation(() => null);
    setup({
      comments: [
        comment({
          body: `ref /api/items/11111111-2222-3333-4444-555555555555/attachments/aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee`,
        }),
      ],
      onGetUrl,
    });
    // YPJ-564:附件列表未命中 → 降级短 id,点击仍走 onGetUrl,失败出 missing
    fireEvent.click(screen.getByRole("button", { name: "aaaaaaaa" }));
    await waitFor(() => {
      expect(onGetUrl).toHaveBeenCalledWith(
        "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
      );
      expect(openSpy).toHaveBeenCalledWith("http://s3/get", "_blank");
    });
  });

  it("CM2:空列表只有输入区", () => {
    setup();
    expect(screen.getByText("评论")).toBeTruthy();
    expect(screen.queryAllByRole("button", { name: "删除" })).toHaveLength(0);
    expect(screen.getByPlaceholderText("写评论…")).toBeTruthy();
  });

  it("CM3:空白禁用发送、输入透传", () => {
    const { props, rerender } = setup();
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(true);
    fireEvent.change(screen.getByPlaceholderText("写评论…"), {
      target: { value: "hi" },
    });
    expect(props.onCommentChange).toHaveBeenCalledWith("hi");
    rerender({ newComment: "hi" });
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(false);
  });

  it("CM4:Enter 发送、Shift+Enter 不发送", () => {
    const { props } = setup({ newComment: "有内容" });
    const input = screen.getByPlaceholderText("写评论…");
    fireEvent.keyDown(input, { key: "Enter", shiftKey: false });
    expect(props.onAdd).toHaveBeenCalledTimes(1);
    fireEvent.keyDown(input, { key: "Enter", shiftKey: true });
    expect(props.onAdd).toHaveBeenCalledTimes(1);
  });

  it("CM5:空白内容按 Enter 不发送", () => {
    const { props } = setup({ newComment: "   " });
    fireEvent.keyDown(screen.getByPlaceholderText("写评论…"), { key: "Enter" });
    expect(props.onAdd).not.toHaveBeenCalled();
  });

  it("CM6:粘贴文件→onPasteFiles;无文件不调", () => {
    const { props } = setup();
    const input = screen.getByPlaceholderText("写评论…");

    const file = new File(["x"], "shot.png", { type: "image/png" });
    fireEvent.paste(input, { clipboardData: { files: [file] } });
    expect(props.onPasteFiles).toHaveBeenCalledTimes(1);

    fireEvent.paste(input, { clipboardData: { files: [] } });
    expect(props.onPasteFiles).toHaveBeenCalledTimes(1);
  });

  it("CM10:点选文件按钮——选文件→onPasteFiles,清空 input 可重选同文件(spec 0322/YPJ-514)", () => {
    const { props } = setup();
    fireEvent.click(screen.getByRole("button", { name: "点选文件" }));
    const input = document.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    expect(input).not.toBeNull();

    const file = new File(["x"], "doc.pdf", { type: "application/pdf" });
    Object.defineProperty(input, "files", { value: [file] });
    fireEvent.change(input);
    expect(props.onPasteFiles).toHaveBeenCalledTimes(1);
    expect(input.value).toBe(""); // 清空后可重选同文件
  });

  it("CM7:草稿 chip——上传中禁发,done 解禁,失败红显", () => {
    const { rerender } = setup({
      newComment: "hi",
      drafts: [{ key: "d1", filename: "shot.png", status: "uploading" }],
    });
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(true);
    expect(screen.getByText(/shot.png/)).toBeTruthy();

    rerender({
      drafts: [
        { key: "d1", attachmentId: "a9", filename: "shot.png", status: "done" },
      ],
    });
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(false);

    rerender({
      drafts: [{ key: "d1", filename: "shot.png", status: "failed" }],
    });
    expect(screen.getByText(/上传失败/)).toBeTruthy();
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(true);
  });

  it("CM8:评论附件缩略图渲染 img(alt=文件名),点击取新 URL 开原图", async () => {
    const openSpy = vi.spyOn(window, "open").mockImplementation(() => null);
    const onGetUrl = vi.fn().mockResolvedValue("http://s3/get");
    const { container } = setup({
      comments: [
        comment({
          attachments: [att({ attachmentId: "a9", filename: "bug.png" })],
        }),
      ],
      onGetUrl,
    });

    await waitFor(() => expect(container.querySelector("img")).toBeTruthy());
    expect((container.querySelector("img") as HTMLImageElement).alt).toBe(
      "bug.png",
    );
    expect(onGetUrl).toHaveBeenCalledWith("a9");

    fireEvent.click(container.querySelector("img") as HTMLElement);
    await waitFor(() =>
      expect(openSpy).toHaveBeenCalledWith("http://s3/get", "_blank"),
    );
    expect(onGetUrl).toHaveBeenCalledTimes(2); // 渲染取一次 + 点击取新一次
  });

  it("CM9:缩略图取 URL 失败降级文件名,不渲染 img", async () => {
    const onGetUrl = vi.fn().mockRejectedValue(new Error("gone"));
    const { container } = setup({
      comments: [comment({ attachments: [att()] })],
      onGetUrl,
    });

    await waitFor(() => expect(screen.getByText("bug.png")).toBeTruthy());
    expect(container.querySelector("img")).toBe(null);
  });

  it("CM10:输入区在评论列表上方(YPJ-532 置顶)", () => {
    const { container } = setup({ comments: [comment()] });
    const input = screen.getByPlaceholderText("写评论…");
    const firstCard = container.querySelector(".MuiBox-root");
    // 输入框所在 Stack 在任一评论卡之前(文档序)
    expect(
      input.closest(".MuiStack-root")!.compareDocumentPosition(firstCard!) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });
});

/** spec 0386(YPJ-633 S1):有草稿只提示(不自动回填),恢复/丢弃各自回调。 */
describe("CommentsTab 草稿提示", () => {
  it("C1:无草稿不显示提示", () => {
    setup();
    expect(screen.queryByText(t.item.draftPending)).toBeNull();
  });

  it("C2:有草稿显示提示,恢复/丢弃各自触发回调,输入框不被自动填", () => {
    const onRecoverDraft = vi.fn();
    const onDiscardDraft = vi.fn();
    const { props } = setup({
      pendingDraft: "未发完的草稿",
      onRecoverDraft,
      onDiscardDraft,
    });
    expect(screen.getByText(t.item.draftPending)).toBeTruthy();
    expect(props.newComment as string).toBe("");
    fireEvent.click(screen.getByRole("button", { name: t.item.draftRecover }));
    expect(onRecoverDraft).toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: t.item.draftDiscard }));
    expect(onDiscardDraft).toHaveBeenCalled();
  });
});

/** spec 0386(YPJ-633 S3):离线(后端不可达)禁发 + 提示;恢复后自动可用。 */
describe("CommentsTab 离线守卫", () => {
  it("C3:离线时发送禁用且显示提示;恢复在线后可发", async () => {
    const { setDown, setUp } = await import("@/lib/connection-store");
    setDown();
    const { props, rerender } = setup({ newComment: "要发的评论" });
    const send = screen.getByRole("button", { name: "发送" });
    expect((send as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(t.item.offlineSaveBlocked)).toBeTruthy();

    act(() => setUp());
    rerender({ newComment: props.newComment as string });
    await waitFor(() =>
      expect(
        (screen.getByRole("button", { name: "发送" }) as HTMLButtonElement)
          .disabled,
      ).toBe(false),
    );
    expect(screen.queryByText(t.item.offlineSaveBlocked)).toBeNull();
  });
});

describe("评论编辑(spec 0399 / YPJ-618)", () => {
  it("CE1:点编辑→内联框带原文→改后保存→onEdit 调用、退出编辑", async () => {
    const { props } = setup({
      comments: [comment({ commentId: "c1", body: "原文" })],
    });
    fireEvent.click(screen.getByTestId("comment-edit-c1"));
    const input = screen
      .getByTestId("comment-edit-input")
      .querySelector("textarea");
    expect((input as HTMLTextAreaElement).value).toBe("原文");
    fireEvent.change(input!, { target: { value: "改后" } });
    fireEvent.click(screen.getByTestId("comment-edit-save"));
    await waitFor(() =>
      expect(props.onEdit).toHaveBeenCalledWith("c1", "改后"),
    );
    await waitFor(() =>
      expect(screen.queryByTestId("comment-edit-input")).toBeNull(),
    );
  });

  it("CE2:保存失败——错误原地显示、仍处编辑态、内容不丢", async () => {
    const { props } = setup({
      comments: [comment({ commentId: "c1", body: "原文" })],
      onEdit: vi.fn().mockRejectedValue(new Error("403 无权")),
    });
    fireEvent.click(screen.getByTestId("comment-edit-c1"));
    const input = screen
      .getByTestId("comment-edit-input")
      .querySelector("textarea");
    fireEvent.change(input!, { target: { value: "改后" } });
    fireEvent.click(screen.getByTestId("comment-edit-save"));
    await waitFor(() => expect(screen.getByText("403 无权")).toBeTruthy());
    expect((input as HTMLTextAreaElement).value).toBe("改后");
    expect(screen.getByTestId("comment-edit-input")).toBeTruthy();
    expect(props.onEdit).toHaveBeenCalled();
  });

  it("CE3:edited=true 显示「已编辑」;未编辑不显示", () => {
    setup({
      comments: [
        comment({ commentId: "c1", body: "改过", edited: true }),
        comment({ commentId: "c2", body: "没改" }),
      ],
    });
    expect(screen.getAllByTestId("comment-edited")).toHaveLength(1);
  });

  it("CE4:取消——退出编辑且不调 onEdit", () => {
    const { props } = setup({ comments: [comment({ commentId: "c1" })] });
    fireEvent.click(screen.getByTestId("comment-edit-c1"));
    fireEvent.click(screen.getByTestId("comment-edit-cancel"));
    expect(screen.queryByTestId("comment-edit-input")).toBeNull();
    expect(props.onEdit).not.toHaveBeenCalled();
  });
});
