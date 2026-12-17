import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AttachmentsTab } from "./AttachmentsTab";
import { CommentsTab } from "./CommentsTab";
import type { AttachmentDto, CommentDto } from "../types";

/** YPJ-500 S1:附件 tab(空态/列表/上传链/下载/删除确认)。 */
const att = (over: Partial<AttachmentDto> = {}): AttachmentDto => ({
  attachmentId: "a1",
  filename: "bug.png",
  contentType: "image/png",
  sizeBytes: 2048,
  ...over,
});

type Props = Parameters<typeof AttachmentsTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    attachments: [],
    itemId: "it-1",
    onUpload: vi.fn().mockResolvedValue(undefined),
    onRemove: vi.fn().mockResolvedValue(undefined),
    onDownload: vi.fn().mockResolvedValue("http://s3/get"),
    ...over,
  };
  const r = render(<AttachmentsTab {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<AttachmentsTab {...props} {...n} />),
  };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("AttachmentsTab", () => {
  it("空态文案;有附件渲染文件名+体积与操作钮", () => {
    const { rerender } = setup();
    expect(screen.getByText("暂无附件")).toBeTruthy();

    rerender({ attachments: [att()] });
    expect(screen.getByText("bug.png(2 KB)")).toBeTruthy();
    expect(screen.getByRole("button", { name: "下载" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "删除" })).toBeTruthy();
  });

  it("YPJ-515:复制链接——剪贴板写入规范引用 URL", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    setup({ attachments: [att({ attachmentId: "att-9" })] });
    fireEvent.click(screen.getByRole("button", { name: "复制链接" }));
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith(
        "http://localhost:3000/api/items/it-1/attachments/att-9",
      ),
    );
  });

  it("上传:file input change 逐文件调 onUpload;失败显错误 Alert", async () => {
    const onUpload = vi
      .fn()
      .mockRejectedValueOnce(new Error("不允许的文件类型"));
    setup({ onUpload });
    const input = screen.getByTestId(
      "attachments-file-input",
    ) as HTMLInputElement;

    fireEvent.change(input, {
      target: { files: [new File(["x"], "a.txt", { type: "text/plain" })] },
    });
    await waitFor(() => expect(onUpload).toHaveBeenCalledTimes(1));
    expect(onUpload.mock.calls[0][0].name).toBe("a.txt");
    await waitFor(() =>
      expect(screen.getByText("不允许的文件类型")).toBeTruthy(),
    );
  });

  it("下载:取预签 URL 后 window.open", async () => {
    const openSpy = vi.spyOn(window, "open").mockImplementation(() => null);
    const onDownload = vi.fn().mockResolvedValue("http://s3/get");
    setup({ onDownload, attachments: [att()] });

    fireEvent.click(screen.getByRole("button", { name: "下载" }));
    await waitFor(() =>
      expect(openSpy).toHaveBeenCalledWith("http://s3/get", "_blank"),
    );
  });

  it("删除:confirm 取消不删;确认才调 onRemove", async () => {
    const confirmSpy = vi.spyOn(window, "confirm").mockReturnValue(false);
    const onRemove = vi.fn().mockResolvedValue(undefined);
    const { rerender } = setup({ onRemove, attachments: [att()] });

    fireEvent.click(screen.getByRole("button", { name: "删除" }));
    await waitFor(() => expect(confirmSpy).toHaveBeenCalled());
    expect(onRemove).not.toHaveBeenCalled();

    confirmSpy.mockReturnValue(true);
    rerender({});
    fireEvent.click(screen.getByRole("button", { name: "删除" }));
    await waitFor(() => expect(onRemove).toHaveBeenCalledWith("a1"));
  });
});
