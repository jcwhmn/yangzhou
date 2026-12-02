import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

/**
 * me-store(spec 0184 §2.1)= whoami 模块级单例:每例 resetModules 重置单例,
 * 否则前一例缓存的 Me 会让「无 token 不发请求」等断言失真。
 */
const { apiMock } = vi.hoisted(() => ({ apiMock: vi.fn() }));
vi.mock("@/lib/api", () => ({ api: apiMock }));

let store: typeof import("./me-store");

const ME = {
  memberId: "m-1",
  displayName: "张三",
  admin: false,
  lastProjectKey: "YPJ",
  projectRoles: [],
};

beforeEach(async () => {
  apiMock.mockReset();
  localStorage.clear();
  vi.resetModules();
  store = await import("./me-store");
});

describe("me-store(whoami 单例)", () => {
  it("无 token:订阅同步收到 null,且不发请求", () => {
    const listener = vi.fn();
    store.subscribeMe(listener);
    expect(listener).toHaveBeenCalledWith(null);
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("有 token:订阅 → GET /api/members/me → 收到 Me", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue(ME);
    const seen: unknown[] = [];
    store.subscribeMe((me) => seen.push(me));
    await waitFor(() => expect(seen).toContainEqual(ME));
    expect(apiMock).toHaveBeenCalledWith("/api/members/me");
    expect(seen[0]).toBeNull();
  });

  it("并发两订阅只发 1 次请求(inflight 去重)", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue(ME);
    store.subscribeMe(() => undefined);
    store.subscribeMe(() => undefined);
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));
    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("请求失败 → 静默,订阅者保持 null(fail-closed)", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockRejectedValue(new Error("boom"));
    const seen: unknown[] = [];
    store.subscribeMe((me) => seen.push(me));
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(seen).toEqual([null]);
  });

  it("已有缓存:再订阅立即收到缓存值且不重复请求", () => {
    store.setMe(ME);
    const listener = vi.fn();
    store.subscribeMe(listener);
    expect(listener).toHaveBeenCalledWith(ME);
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("setMe 广播给全部订阅者", () => {
    const a = vi.fn();
    const b = vi.fn();
    store.subscribeMe(a);
    store.subscribeMe(b);
    store.setMe(ME);
    expect(a).toHaveBeenLastCalledWith(ME);
    expect(b).toHaveBeenLastCalledWith(ME);
  });

  it("clearMe 广播 null", () => {
    store.setMe(ME);
    const listener = vi.fn();
    store.subscribeMe(listener);
    store.clearMe();
    expect(listener).toHaveBeenLastCalledWith(null);
  });

  it("退订后不再收到广播", () => {
    store.setMe(ME);
    const listener = vi.fn();
    const off = store.subscribeMe(listener);
    off();
    store.setMe({ ...ME, displayName: "李四" });
    expect(listener).toHaveBeenCalledTimes(1); // 仅订阅时那次
  });

  it("useMe(renderHook):初值 null → 请求回来重渲染为 Me", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue(ME);
    const { result } = renderHook(() => store.useMe());
    expect(result.current).toBeNull();
    await waitFor(() => expect(result.current).toEqual(ME));
  });
});
