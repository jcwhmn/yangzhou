import { renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { AttachmentDto } from "../types";
import { useItemAttachments } from "./useItemAttachments";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

/** YPJ-500 S1 附件 hook:首拉/上传(register→裸 fetch PUT→重拉)/删除/下载 URL。 */
const att = (id: string): AttachmentDto => ({
  attachmentId: id,
  filename: `f-${id}.png`,
  contentType: "image/png",
  sizeBytes: 123,
});

const makeFile = (): File => new File(["x"], "shot.png", { type: "image/png" });

const registered = () => ({
  attachmentId: "a9",
  filename: "shot.png",
  contentType: "image/png",
  sizeBytes: 1,
  uploadUrl: "http://s3/put",
});

afterEach(() => {
  apiMock.mockReset();
  vi.unstubAllGlobals();
});

describe("useItemAttachments", () => {
  // YPJ-567(spec 0332):reload 重拉覆盖列表(评论发送后附件区即时刷新的底座)
  it("reload 重新 GET 并覆盖列表", async () => {
    apiMock.mockImplementation(async (url) =>
      url === "/api/items/I1/attachments" ? [att("a1")] : undefined,
    );
    const { result } = renderHook(() => useItemAttachments("I1"));
    await waitFor(() => expect(result.current.attachments).toHaveLength(1));

    apiMock.mockImplementation(async (url) =>
      url === "/api/items/I1/attachments" ? [att("a1"), att("a2")] : undefined,
    );
    await result.current.reload();
    await waitFor(() => expect(result.current.attachments).toHaveLength(2));
  });

  it("首拉落列表;itemId 为空不发请求", async () => {
    apiMock.mockImplementation(async (url) =>
      url === "/api/items/I1/attachments" ? [att("a1")] : undefined,
    );
    const { result, rerender } = renderHook(
      ({ itemId }) => useItemAttachments(itemId),
      { initialProps: { itemId: "I1" } },
    );
    await waitFor(() => expect(result.current.attachments).toHaveLength(1));

    apiMock.mockClear();
    rerender({ itemId: "" });
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("upload:register POST 带 file 三元组,裸 fetch PUT 直传后重拉列表", async () => {
    const f = makeFile();
    const fetchMock = vi
      .fn()
      .mockResolvedValue(new Response(null, { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    apiMock.mockImplementation(async (_url, init) => {
      if (init?.method === "POST") return registered();
      return [att("a9")];
    });

    const { result } = renderHook(() => useItemAttachments("I1"));
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));

    await result.current.upload(f);

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/attachments", {
      method: "POST",
      body: JSON.stringify({
        filename: "shot.png",
        contentType: "image/png",
        sizeBytes: f.size,
      }),
    });
    expect(fetchMock).toHaveBeenCalledWith("http://s3/put", {
      method: "PUT",
      body: f,
      headers: { "Content-Type": "image/png" },
    });
    await waitFor(() => expect(result.current.attachments).toHaveLength(1));
  });

  it("upload:直传非 2xx 抛错且不重拉列表", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(new Response(null, { status: 403 })),
    );
    apiMock.mockImplementation(async (_url, init) =>
      init?.method === "POST" ? registered() : [],
    );
    const { result } = renderHook(() => useItemAttachments("I1"));
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));

    await expect(result.current.upload(makeFile())).rejects.toThrow(
      "上传失败(403)",
    );
    // 仅 mount GET + register POST,直传失败后不重拉
    expect(apiMock).toHaveBeenCalledTimes(2);
  });

  it("remove:DELETE 后本地过滤", async () => {
    apiMock.mockImplementation(async (_url, init) => {
      if (init?.method === "DELETE") return undefined;
      return [att("a1"), att("a2")];
    });
    const { result } = renderHook(() => useItemAttachments("I1"));
    await waitFor(() => expect(result.current.attachments).toHaveLength(2));

    await result.current.remove("a1");

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/attachments/a1", {
      method: "DELETE",
    });
    await waitFor(() =>
      expect(result.current.attachments.map((a) => a.attachmentId)).toEqual([
        "a2",
      ]),
    );
  });

  it("downloadUrl:GET 返回预签下载 URL", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url === "/api/items/I1/attachments/a1/download-url")
        return { downloadUrl: "http://s3/get" };
      return [];
    });
    const { result } = renderHook(() => useItemAttachments("I1"));
    await waitFor(() => expect(apiMock).toHaveBeenCalled());

    await expect(result.current.downloadUrl("a1")).resolves.toBe(
      "http://s3/get",
    );
  });
});
