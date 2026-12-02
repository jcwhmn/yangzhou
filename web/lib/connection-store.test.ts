import { beforeEach, describe, expect, it, vi } from "vitest";

/**
 * connection-store = 模块级单例 pub/sub(0104):**每例重置模块**,
 * 否则前一例的 down=true 会串到后一例。
 */
let store: typeof import("./connection-store");

beforeEach(async () => {
  vi.resetModules();
  store = await import("./connection-store");
});

describe("connection-store(API 不可达横幅状态)", () => {
  it("订阅即刻收到当前值 false", () => {
    const seen: boolean[] = [];
    store.subscribeConnection((down) => seen.push(down));
    expect(seen).toEqual([false]);
  });

  it("setDown 广播 true", () => {
    const seen: boolean[] = [];
    store.subscribeConnection((down) => seen.push(down));
    store.setDown();
    expect(seen).toEqual([false, true]);
  });

  it("重复 setDown 不重复通知(去重)", () => {
    const listener = vi.fn();
    store.subscribeConnection(listener);
    store.setDown();
    store.setDown();
    expect(listener.mock.calls).toEqual([[false], [true]]);
  });

  it("setUp 自愈 + 重复 setUp 不重复通知", () => {
    const listener = vi.fn();
    store.subscribeConnection(listener);
    store.setDown();
    store.setUp();
    store.setUp();
    expect(listener.mock.calls).toEqual([[false], [true], [false]]);
  });

  it("退订后不再收到广播;多订阅者各收一份", () => {
    const a = vi.fn();
    const b = vi.fn();
    const offA = store.subscribeConnection(a);
    store.subscribeConnection(b);
    offA();
    store.setDown();
    expect(a).toHaveBeenCalledTimes(1); // 仅订阅时那次
    expect(b).toHaveBeenLastCalledWith(true);
  });
});
