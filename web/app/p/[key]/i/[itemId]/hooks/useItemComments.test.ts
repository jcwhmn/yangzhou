import { renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import { useItemComments } from "./useItemComments";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

/** YPJ-563(spec 0327):上传失败原因透出——空文件前置拦截 + 后端 message 落到草稿 error。 */
afterEach(() => {
  apiMock.mockReset();
});

describe("useItemComments uploadDrafts 错误透出", () => {
  // mount 时 useEffect 首拉 comments;默认放行所有 api 调用,单测只断言自己的调用
  beforeEach(() => {
    apiMock.mockImplementation(() => Promise.resolve([]));
  });
  it("0 字节文件:直接 failed 草稿 error=文件不能为空,不发请求", async () => {
    const { result } = renderHook(() => useItemComments("I1"));
    apiMock.mockClear(); // mount 首拉已发生,只断言本动作不发新请求
    const empty = new File([], "share.txt", { type: "text/plain" });

    await result.current.uploadDrafts([empty]);
    await waitFor(() => expect(result.current.drafts).toHaveLength(1));

    const d = result.current.drafts[0];
    expect(d.status).toBe("failed");
    expect(d.error).toBe("文件不能为空");
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("register 400:草稿 error = 后端 message(不再笼统「上传失败」)", async () => {
    const { result } = renderHook(() => useItemComments("I1"));
    apiMock.mockRejectedValueOnce(new Error("文件大小超限(最大 20MB)"));
    const big = new File(["x".repeat(10)], "big.txt", { type: "text/plain" });

    await result.current.uploadDrafts([big]);
    await waitFor(() =>
      expect(result.current.drafts[0]?.status).toBe("failed"),
    );

    expect(result.current.drafts[0].error).toBe("文件大小超限(最大 20MB)");
  });

  it("成功路径:done 草稿带 attachmentId,error 为空", async () => {
    const { result } = renderHook(() => useItemComments("I1"));
    apiMock
      .mockResolvedValueOnce({
        attachmentId: "a9",
        filename: "shot.txt",
        contentType: "text/plain",
        sizeBytes: 1,
        uploadUrl: "http://s3/put",
      })
      .mockResolvedValue(undefined);
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({ ok: true, status: 200 }),
    );
    const f = new File(["x"], "shot.txt", { type: "text/plain" });

    await result.current.uploadDrafts([f]);
    await waitFor(() => expect(result.current.drafts[0]?.status).toBe("done"));

    expect(result.current.drafts[0].attachmentId).toBe("a9");
    expect(result.current.drafts[0].error).toBeUndefined();
  });
});
