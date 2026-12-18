import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { pollWhileVisible } from "./poll";

/** spec 0340 §2.2(YPJ-577):隐藏跳过 tick + 回前台补刷一次 + cleanup 清干净。 */
let hidden = false;
const orig = Object.getOwnPropertyDescriptor(document, "hidden");

beforeEach(() => {
  hidden = false;
  Object.defineProperty(document, "hidden", {
    configurable: true,
    get: () => hidden,
  });
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
  if (orig) Object.defineProperty(document, "hidden", orig);
  else delete (document as { hidden?: boolean }).hidden;
});

describe("pollWhileVisible", () => {
  it("可见时按周期调用", () => {
    const fn = vi.fn();
    const stop = pollWhileVisible(fn, 1000);
    vi.advanceTimersByTime(3000);
    expect(fn).toHaveBeenCalledTimes(3);
    stop();
  });

  it("隐藏期间 tick 不发请求", () => {
    const fn = vi.fn();
    const stop = pollWhileVisible(fn, 1000);
    hidden = true;
    vi.advanceTimersByTime(3000);
    expect(fn).not.toHaveBeenCalled();
    stop();
  });

  it("从隐藏切回可见即刻补刷一次(不等周期)", () => {
    const fn = vi.fn();
    const stop = pollWhileVisible(fn, 1000);
    hidden = true;
    vi.advanceTimersByTime(1000);
    hidden = false;
    document.dispatchEvent(new Event("visibilitychange"));
    expect(fn).toHaveBeenCalledTimes(1);
    stop();
  });

  it("未隐藏过时 visibilitychange 不额外触发(避免 focus 抖动重复打请求)", () => {
    const fn = vi.fn();
    const stop = pollWhileVisible(fn, 1000);
    document.dispatchEvent(new Event("visibilitychange"));
    expect(fn).not.toHaveBeenCalled();
    stop();
  });

  it("cleanup 清 timer 与监听", () => {
    const fn = vi.fn();
    const stop = pollWhileVisible(fn, 1000);
    stop();
    hidden = true;
    vi.advanceTimersByTime(5000);
    hidden = false;
    document.dispatchEvent(new Event("visibilitychange"));
    expect(fn).not.toHaveBeenCalled();
  });
});
