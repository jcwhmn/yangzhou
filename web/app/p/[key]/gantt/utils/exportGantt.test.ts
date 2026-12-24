import { afterEach, describe, expect, it, vi } from "vitest";
import { captureGantt, downloadDataUrl, printDataUrl } from "./exportGantt";

// html-to-image 整模块 mock(真实现依赖 DOM 渲染管线,jsdom 不跑真截图)
vi.mock("html-to-image", () => ({ toPng: vi.fn() }));

import { toPng } from "html-to-image";

afterEach(() => {
  vi.mocked(toPng).mockReset();
  vi.restoreAllMocks();
});

describe("captureGantt", () => {
  it("调 toPng 并透传白底 + 2x 像素比", async () => {
    vi.mocked(toPng).mockResolvedValue("data:image/png;base64,x");
    const node = document.createElement("div");
    const url = await captureGantt(node);
    expect(url).toBe("data:image/png;base64,x");
    expect(toPng).toHaveBeenCalledWith(node, {
      backgroundColor: "white",
      pixelRatio: 2,
    });
  });

  it("toPng 拒绝时错误上抛(调用方 toast)", async () => {
    vi.mocked(toPng).mockRejectedValue(new Error("boom"));
    await expect(captureGantt(document.createElement("div"))).rejects.toThrow(
      "boom",
    );
  });
});

describe("downloadDataUrl", () => {
  it("建 <a download> 并 click", () => {
    const clicks: string[] = [];
    const sp = vi
      .spyOn(HTMLAnchorElement.prototype, "click")
      .mockImplementation(function (this: HTMLAnchorElement) {
        clicks.push(this.download);
      });
    downloadDataUrl("data:image/png;base64,x", "p-gantt.png");
    expect(clicks).toEqual(["p-gantt.png"]);
    sp.mockRestore();
  });
});

describe("printDataUrl", () => {
  const fakeWin = () => {
    const win = {
      document: {
        title: "",
        body: { style: {}, appendChild: vi.fn() },
        createElement: () => ({ style: {}, onload: null }),
      },
      print: vi.fn(),
    };
    return win as unknown as Window;
  };

  it("写标题 + 满宽图,onload 后 print", () => {
    const win = fakeWin();
    const open = vi.spyOn(window, "open").mockReturnValue(win);
    const ok = printDataUrl("data:image/png;base64,x", "甘特");
    expect(ok).toBe(true);
    expect(win.document.title).toBe("甘特");
    const img = (win.document.body.appendChild as ReturnType<typeof vi.fn>).mock
      .calls[0][0] as HTMLImageElement & { onload: () => void };
    expect(img.onload).toBeTruthy();
    img.onload();
    expect(win.print).toHaveBeenCalled();
    open.mockRestore();
  });

  it("弹窗被拦截(open 返回 null)→ 返回 false 不抛", () => {
    const open = vi.spyOn(window, "open").mockReturnValue(null);
    expect(printDataUrl("data:image/png;base64,x", "甘特")).toBe(false);
    open.mockRestore();
  });
});
