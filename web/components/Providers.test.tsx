import { render } from "@testing-library/react";
import { afterEach, expect, it } from "vitest";
import { Providers } from "./Providers";

/** spec 0272(YPJ-401):根壳水合硬信号 —— e2e 全部导航等待都依赖它,删了要立刻红。 */
afterEach(() => {
  delete document.documentElement.dataset.hydrated;
});

it("挂载后给 <html> 置 data-hydrated=1(SSR 输出里没有)", () => {
  expect(document.documentElement.dataset.hydrated).toBeUndefined();
  render(
    <Providers>
      <span>页面内容</span>
    </Providers>,
  );
  expect(document.documentElement.dataset.hydrated).toBe("1");
});
