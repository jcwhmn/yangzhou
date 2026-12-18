import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/**
 * notifications-store(V9-Q4)= 未读数单例 + 全局唯一 30s 定时器。
 * 每例 resetModules 重置单例;focus 监听退订成对移除(YPJ-359)后,
 * 每例保证 off() 即无跨例残留,dispatch 真实触发安全。
 */
const { apiMock } = vi.hoisted(() => ({ apiMock: vi.fn() }));
vi.mock("@/lib/api", () => ({ api: apiMock }));

let store: typeof import("./notifications-store");

/** 只推进微任务,不依赖真实时钟。 */
async function flush(): Promise<void> {
  for (let i = 0; i < 4; i++) await Promise.resolve();
}

beforeEach(async () => {
  apiMock.mockReset();
  localStorage.clear();
  vi.resetModules();
  store = await import("./notifications-store");
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("notifications-store(未读数单例)", () => {
  it("无 token:订阅收到 0,不发请求", async () => {
    const listener = vi.fn();
    const off = store.subscribeUnread(listener);
    await flush();
    expect(listener).toHaveBeenCalledWith(0);
    expect(apiMock).not.toHaveBeenCalled();
    off(); // 无 token 也建 timer/focus 监听,off 防跨例残留
  });

  it("有 token:订阅 → GET unread-count → 收到 count", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 7 });
    const seen: number[] = [];
    const off = store.subscribeUnread((c) => seen.push(c));
    await flush();
    // spec 0340 §2.1(YPJ-577):未读数轮询请求带 retries:0
    expect(apiMock).toHaveBeenCalledWith(
      "/api/notifications/unread-count",
      {},
      { retries: 0 },
    );
    expect(seen).toEqual([0, 7]);
    off();
  });

  it("同值去重:两次同 count 只通知一次", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 3 });
    const listener = vi.fn();
    const off = store.subscribeUnread(listener);
    await flush();
    store.bumpUnread();
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(2);
    expect(listener.mock.calls).toEqual([[0], [3]]);
    off();
  });

  it("bumpUnread(通知页已读后)→ 强制重拉并降数", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValueOnce({ count: 5 });
    apiMock.mockResolvedValueOnce({ count: 0 });
    const listener = vi.fn();
    const off = store.subscribeUnread(listener);
    await flush();
    store.bumpUnread();
    await flush();
    expect(listener).toHaveBeenLastCalledWith(0);
    off();
  });

  it("首个订阅建 30s 定时器:推进 30000ms 再拉一次", async () => {
    vi.useFakeTimers();
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 1 });
    const off = store.subscribeUnread(() => undefined);
    await vi.advanceTimersByTimeAsync(0);
    expect(apiMock).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(30000);
    expect(apiMock).toHaveBeenCalledTimes(2);
    off();
  });

  it("第二个订阅不重复建定时器(全局唯一)", async () => {
    vi.useFakeTimers();
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 1 });
    const offA = store.subscribeUnread(() => undefined);
    const offB = store.subscribeUnread(() => undefined);
    await vi.advanceTimersByTimeAsync(0);
    expect(apiMock).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(30000);
    expect(apiMock).toHaveBeenCalledTimes(2);
    offA();
    offB();
  });

  it("全部退订 → clearInterval,再推进 30s 无请求", async () => {
    vi.useFakeTimers();
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 1 });
    const offA = store.subscribeUnread(() => undefined);
    const offB = store.subscribeUnread(() => undefined);
    await vi.advanceTimersByTimeAsync(0);
    offA();
    offB();
    await vi.advanceTimersByTimeAsync(60000);
    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("window focus → 触发刷新(真实 dispatch,YPJ-359 修复后无残留干扰)", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 2 });
    const off = store.subscribeUnread(() => undefined);
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(1);
    apiMock.mockResolvedValue({ count: 9 });
    window.dispatchEvent(new Event("focus"));
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(2);
    off();
  });

  it("全部退订后 dispatch focus → 无请求(监听成对移除)", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 1 });
    const off = store.subscribeUnread(() => undefined);
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(1);
    off();
    window.dispatchEvent(new Event("focus"));
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("全退订→再订阅:dispatch focus 只 1 次请求(不叠加 handler)", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockResolvedValue({ count: 1 });
    const offA = store.subscribeUnread(() => undefined);
    await flush();
    offA();
    const offB = store.subscribeUnread(() => undefined);
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(2); // A 首拉 1 + B 首拉 1
    const before = apiMock.mock.calls.length;
    window.dispatchEvent(new Event("focus"));
    await flush();
    expect(apiMock.mock.calls.length).toBe(before + 1); // 缺陷版叠加 → +2
    offB();
  });

  it("无 window(SSR):订阅不抛、不发请求、不注册 focus", async () => {
    const realWindow: Window = window;
    const addSpy = vi.spyOn(globalThis, "addEventListener");
    Object.defineProperty(globalThis, "window", {
      value: undefined,
      configurable: true,
      writable: true,
    });
    localStorage.setItem("yz-token", "t");
    try {
      const listener = vi.fn();
      const off = store.subscribeUnread(listener);
      await flush();
      expect(listener).toHaveBeenCalledWith(0);
      expect(apiMock).not.toHaveBeenCalled();
      expect(addSpy).not.toHaveBeenCalled();
      off();
    } finally {
      Object.defineProperty(globalThis, "window", {
        value: realWindow,
        configurable: true,
        writable: true,
      });
    }
  });

  it("请求失败 → 静默:count 不变、不抛", async () => {
    localStorage.setItem("yz-token", "t");
    apiMock.mockRejectedValue(new Error("boom"));
    const listener = vi.fn();
    const off = store.subscribeUnread(listener);
    await flush();
    expect(listener.mock.calls).toEqual([[0]]);
    off();
  });

  it("inflight 期间重复触发 → 只 1 次请求", async () => {
    localStorage.setItem("yz-token", "t");
    let resolve: (v: { count: number }) => void = () => undefined;
    apiMock.mockReturnValue(
      new Promise<{ count: number }>((r) => {
        resolve = r;
      }),
    );
    const off = store.subscribeUnread(() => undefined);
    store.bumpUnread();
    store.bumpUnread();
    await flush();
    expect(apiMock).toHaveBeenCalledTimes(1);
    resolve({ count: 4 });
    await flush();
    off();
  });
});
