import { describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";

import { AttachmentRefBody } from "./AttachmentRefBody";
import type { AttachmentDto } from "../types";

const ATT = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
const ITEM = "11111111-2222-3333-4444-555555555555";
const REF = `http://x.example.com/api/items/${ITEM}/attachments/${ATT}`;

const att = (over: Partial<AttachmentDto> = {}): AttachmentDto => ({
  attachmentId: ATT,
  filename: "抄摘.md",
  contentType: "text/markdown",
  sizeBytes: 1,
  ...over,
});

/** YPJ-564(spec 0333):切段三型渲染——URL 可点 / 文件名 link / 降级短 id。 */
describe("AttachmentRefBody", () => {
  it("通用 URL 渲染为可点链接(target _blank + noopener)", () => {
    render(
      <AttachmentRefBody
        text="看 https://example.com/a 即可"
        onGetUrl={vi.fn()}
        attachments={[]}
      />,
    );
    const a = screen.getByRole("link", { name: "https://example.com/a" });
    expect(a.getAttribute("href")).toBe("https://example.com/a");
    expect(a.getAttribute("target")).toBe("_blank");
    expect(a.getAttribute("rel")).toBe("noopener noreferrer");
  });

  it("javascript: 不渲染为链接(纯文本)", () => {
    render(
      <AttachmentRefBody
        text="点我 javascript:alert(1)"
        onGetUrl={vi.fn()}
        attachments={[]}
      />,
    );
    expect(screen.queryByRole("link")).toBeNull();
    expect(screen.getByText(/javascript:alert\(1\)/)).toBeTruthy();
  });

  it("附件引用命中——显文件名,点击取下载直链", async () => {
    const onGetUrl = vi.fn().mockResolvedValue("https://dl.example.com/x");
    const opened = vi.spyOn(window, "open").mockReturnValue(null);
    render(
      <AttachmentRefBody
        text={`见 ${REF}`}
        onGetUrl={onGetUrl}
        attachments={[att()]}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "抄摘.md" }));
    await vi.waitFor(() => {
      expect(onGetUrl).toHaveBeenCalledWith(ATT);
      expect(opened).toHaveBeenCalledWith("https://dl.example.com/x", "_blank");
    });
  });

  it("附件引用未命中——降级短 id,取直链失败出 missing 提示", async () => {
    const onGetUrl = vi.fn().mockRejectedValue(new Error("404"));
    render(
      <AttachmentRefBody
        text={`见 /api/items/${ITEM}/attachments/${ATT}`}
        onGetUrl={onGetUrl}
        attachments={[]}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: ATT.slice(0, 8) }));
    await vi.waitFor(() => {
      expect(screen.getByText("附件不存在或已删除")).toBeTruthy();
    });
  });
});
