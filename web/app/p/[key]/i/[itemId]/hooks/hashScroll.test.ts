import { beforeEach, describe, expect, it, vi } from "vitest";

import { scrollToHash } from "./hashScroll";

/** YPJ-632(spec 0382 §4)用例矩阵 DL1–DL3。 */
describe("scrollToHash", () => {
  const scrollIntoView = vi.fn();

  const container = () => {
    const el = document.createElement("div");
    el.innerHTML = `<h2 id="验收清单">验收清单</h2><h2 id="背景">背景</h2>`;
    el.querySelectorAll("[id]").forEach((n) =>
      Object.assign(n, { scrollIntoView }),
    );
    return el;
  };

  beforeEach(() => {
    scrollIntoView.mockClear();
  });

  it("DL1:中文标题命中 → 滚到顶", () => {
    expect(
      scrollToHash(container(), "#" + encodeURIComponent("验收清单")),
    ).toBe(true);
    expect(scrollIntoView).toHaveBeenCalledWith({ block: "start" });
  });

  it("DL2:hash 不命中 → 不滚动、不抛错", () => {
    expect(scrollToHash(container(), "#不存在的标题")).toBe(false);
    expect(scrollIntoView).not.toHaveBeenCalled();
  });

  it("DL3:无 hash / 空容器 / 畸形编码 → false", () => {
    expect(scrollToHash(container(), "")).toBe(false);
    expect(scrollToHash(container(), "#")).toBe(false);
    expect(scrollToHash(null, "#背景")).toBe(false);
    expect(scrollToHash(container(), "#%")).toBe(false);
    expect(scrollIntoView).not.toHaveBeenCalled();
  });

  it("DL4:目标不在容器内(评论区同 id)→ 不滚动", () => {
    const c = document.createElement("div");
    document.body.innerHTML = `<h2 id="背景">评论区</h2>`;
    c.innerHTML = `<p>无标题</p>`;
    expect(scrollToHash(c, "#背景")).toBe(false);
    expect(scrollIntoView).not.toHaveBeenCalled();
  });
});
