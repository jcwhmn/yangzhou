// vitest globals 关闭(显式 import),RTL 无法自动注册 cleanup:统一在此卸载,
// 否则前一个用例的 hook 仍挂着,事件/轮询/共享 mock 计数会串用例(YPJ-338 实测)。
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

afterEach(() => {
  cleanup();
});
