import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { refreshOnReturn } from "./refreshOnReturn";

/** YPJ-637(spec 0376):离开过才补一次,反复 focus 不重复请求,卸载后不再触发。 */
let hidden = false;
const orig = Object.getOwnPropertyDescriptor(document, "hidden");

beforeEach(() => {
  hidden = false;
  Object.defineProperty(document, "hidden", {
    configurable: true,
    get: () => hidden,
  });
});

afterEach(() => {
  if (orig) Object.defineProperty(document, "hidden", orig);
  else delete (document as { hidden?: boolean }).hidden;
});

function hide() {
  hidden = true;
  document.dispatchEvent(new Event("visibilitychange"));
}

function show() {
  hidden = false;
  document.dispatchEvent(new Event("visibilitychange"));
}

function blur() {
  window.dispatchEvent(new Event("blur"));
}

function focus() {
  window.dispatchEvent(new Event("focus"));
}

describe("refreshOnReturn", () => {
  it("失焦后回焦补一次", () => {
    const fn = vi.fn();
    const stop = refreshOnReturn(fn);
    blur();
    focus();
    expect(fn).toHaveBeenCalledTimes(1);
    stop();
  });

  it("标签隐藏后恢复可见补一次", () => {
    const fn = vi.fn();
    const stop = refreshOnReturn(fn);
    hide();
    show();
    expect(fn).toHaveBeenCalledTimes(1);
    stop();
  });

  it("同一次离开反复 focus 只补一次(不重复请求)", () => {
    const fn = vi.fn();
    const stop = refreshOnReturn(fn);
    blur();
    show(); // 隐藏与失焦混着来
    focus();
    focus();
    focus();
    expect(fn).toHaveBeenCalledTimes(1);
    stop();
  });

  it("没离开过就不触发", () => {
    const fn = vi.fn();
    const stop = refreshOnReturn(fn);
    focus();
    show();
    expect(fn).not.toHaveBeenCalled();
    stop();
  });

  it("卸载后不再触发", () => {
    const fn = vi.fn();
    const stop = refreshOnReturn(fn);
    stop();
    blur();
    focus();
    hide();
    show();
    expect(fn).not.toHaveBeenCalled();
  });
});
