import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { CommentDto } from "../types";
import { useItemComments } from "./useItemComments";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const comment = (id: string, body: string): CommentDto => ({
  commentId: id,
  body,
  author: "alice",
  createdAt: "2026-12-02T09:00:00Z",
});

beforeEach(() => {
  apiMock.mockReset();
  // 默认所有 GET 返回空列表,DELETE/POST 返回 undefined;用例按 URL 覆盖
  apiMock.mockResolvedValue([]);
});

describe("useItemComments", () => {
  it("首拉落列表;itemId 为空不发请求", async () => {
    apiMock.mockImplementation(async (url) =>
      url === "/api/items/I1/comments" ? [comment("c1", "hi")] : undefined,
    );
    const { result, rerender } = renderHook(
      ({ itemId }) => useItemComments(itemId),
      { initialProps: { itemId: "I1" } },
    );
    await waitFor(() => expect(result.current.comments).toHaveLength(1));
    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/comments");

    apiMock.mockClear();
    rerender({ itemId: "" });
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("首拉失败静默(列表保持空)", async () => {
    apiMock.mockRejectedValueOnce(new Error("boom"));
    const { result } = renderHook(() => useItemComments("I1"));
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(result.current.comments).toEqual([]);
  });

  it("addComment:空白不请求;有值 POST trim 后 body、清输入、重拉", async () => {
    const { result } = renderHook(() => useItemComments("I1"));
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));
    const callsAfterMount = apiMock.mock.calls.length;

    await result.current.addComment();
    expect(apiMock.mock.calls.length).toBe(callsAfterMount);

    apiMock.mockImplementation(async (url, init) => {
      if (init?.method === "POST") return undefined;
      return [comment("c2", "hello")];
    });
    result.current.setNewComment("  hello  ");
    // addComment 是 useCallback 捕获 newComment:等状态刷入再调用(否则拿到空值闭包)
    await waitFor(() => expect(result.current.newComment).toBe("  hello  "));
    await result.current.addComment();

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/comments", {
      method: "POST",
      body: JSON.stringify({ body: "hello" }),
    });
    await waitFor(() => expect(result.current.newComment).toBe(""));
    expect(result.current.comments).toEqual([comment("c2", "hello")]);
  });

  it("removeComment:DELETE 后本地过滤", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.startsWith("/api/comments/")) return undefined;
      return [comment("c1", "a"), comment("c2", "b")];
    });
    const { result } = renderHook(() => useItemComments("I1"));
    await waitFor(() => expect(result.current.comments).toHaveLength(2));

    await result.current.removeComment("c1");

    expect(apiMock).toHaveBeenCalledWith("/api/comments/c1", {
      method: "DELETE",
    });
    await waitFor(() =>
      expect(result.current.comments.map((c) => c.commentId)).toEqual(["c2"]),
    );
  });
});
