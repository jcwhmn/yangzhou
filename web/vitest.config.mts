import { defineConfig } from "vitest/config";

// YPJ-337(spec 0212):前端单测 runner。只收 lib 纯逻辑用例;e2e 仍归 Playwright。
export default defineConfig({
  test: {
    environment: "jsdom",
    include: ["lib/**/*.test.ts"],
    coverage: {
      provider: "v8",
      // 只统计首批有断言的模块;api/store/tokens 归 S7(YPJ-338)
      include: [
        "lib/estimate.ts",
        "lib/dates.ts",
        "lib/closeReason.ts",
        "lib/roles.ts",
        "lib/groupWorkflow.ts",
        "lib/sprints.ts",
      ],
      reporter: ["text-summary", "json-summary"],
      reportsDirectory: "./coverage",
    },
  },
});
