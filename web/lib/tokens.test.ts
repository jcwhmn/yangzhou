import { describe, expect, it } from "vitest";

import { tokens } from "./tokens";

/**
 * tokens(spec 0017 / YPJ-17)= 视觉单一真相源:这里只钉「形状与合法性」,
 * 具体色值调参不属单测(走视觉走查)。
 */
describe("tokens 设计令牌", () => {
  it("三枚基色键存在(背景/纸面/近黑文字)", () => {
    expect(tokens.bg).toBeTruthy();
    expect(tokens.paper).toBeTruthy();
    expect(tokens.text).toBeTruthy();
  });

  it("所有颜色值为 #rrggbb(不走 rgb()/缩写,便于 MUI 主题直用)", () => {
    const colors = Object.entries(tokens).filter(
      ([, value]) => typeof value === "string",
    );
    expect(colors.length).toBeGreaterThan(0);
    for (const [, value] of colors) {
      expect(value).toMatch(/^#[0-9a-f]{6}$/i);
    }
  });

  it("尺寸类为正值(borderWidth/radius/spacing)", () => {
    expect(tokens.borderWidth).toBeGreaterThan(0);
    expect(tokens.radius).toBeGreaterThan(0);
    expect(tokens.spacing).toBeGreaterThan(0);
  });
});
