import { render, screen, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { GOLDEN, XSS } from "@/lib/content/roundtripFixtures";
import { MarkdownBody } from "./MarkdownBody";

/** YPJ-614(spec 0379 §3.1):XSS 载荷回归矩阵——字面量可见、无危险元素/属性;载荷与 backend 侧 X1–X8 逐字一致。 */
const props = {
  onGetUrl: vi.fn().mockResolvedValue("http://x/presigned"),
  attachments: [],
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

const DANGEROUS =
  'script:not([data-literal]), iframe, [onclick], a[href^="javascript:"], a[href^="data:"]';

// 「字面量可见」口径:HTML 原文载荷转义后原样可见;markdown 语法载荷(X3/X4/X8)被解析器消化,断言其文本残余可见
const VISIBLE: Record<string, RegExp> = {
  X3: /^x$/,
  X4: /^x$/,
  X8: /未闭合/,
};

describe("MarkdownBody XSS 回归(X = spec 0379 §3.1 载荷矩阵)", () => {
  for (const [id, payload] of Object.entries(XSS)) {
    it(`${id}:字面量可见,无危险元素/属性(${payload.slice(0, 30)})`, () => {
      const { container } = render(<MarkdownBody {...props} text={payload} />);
      // 载荷可见性:HTML 原文载荷转义后分段可见(textContent 整体匹配);markdown 语法载荷断言文本残余
      if (id in VISIBLE) expect(screen.getByText(VISIBLE[id])).toBeTruthy();
      else expect(container.textContent).toContain(payload);
      expect(container.querySelector(DANGEROUS)).toBeNull();
      expect(container.querySelector("script, iframe, img")).toBeNull();
    });
  }

  it("X 组附注:G6 混合样例里合法语法照常渲染、载荷不破坏结构", () => {
    render(<MarkdownBody {...props} text={GOLDEN.G6} />);
    expect(screen.getByRole("table")).toBeTruthy();
    expect(
      screen
        .getAllByRole("checkbox")
        .every((b) => (b as HTMLInputElement).disabled),
    ).toBe(true);
    expect(document.querySelector("script")).toBeNull();
  });
});
