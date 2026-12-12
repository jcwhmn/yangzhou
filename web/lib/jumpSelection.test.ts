import { describe, expect, it } from "vitest";

import { selectionStartFor } from "./jumpSelection";

describe("selectionStartFor", () => {
  it("带前缀 → 从第一个 '-' 之后开始,前缀保留", () => {
    expect(selectionStartFor("YPJ-")).toBe(4);
    expect(selectionStartFor("YPJ-466")).toBe(4);
    expect(selectionStartFor("ROL116-12")).toBe(7);
  });

  it("无前缀(仅编号 → 全选)", () => {
    expect(selectionStartFor("466")).toBe(0);
  });

  it("空串 → 全选等效 0", () => {
    expect(selectionStartFor("")).toBe(0);
  });

  it("多连字符(格式非法,退化为全选不猜前缀)", () => {
    expect(selectionStartFor("YPJ-466-1")).toBe(0);
  });
});
