import { defineConfig } from "vitest/config";
import { fileURLToPath } from "node:url";

// YPJ-337(spec 0212):前端单测 runner,lib 纯逻辑。
// YPJ-338(spec 0213):扩 hooks 行为(页面数据球,renderHook + mock @/lib/api)。
export default defineConfig({
  // tsconfig 的 "jsx": "preserve" 只给 Next 的 SWC 用;Vite(oxc)需显式 automatic,否则 .tsx 解析失败(YPJ-351)
  oxc: { jsx: { runtime: "automatic", importSource: "react" } },
  // tsconfig 的 "@/*" 只给 Next/tsc 用,Vite 需显式映射(YPJ-338)
  resolve: {
    alias: { "@": fileURLToPath(new URL(".", import.meta.url)) },
  },
  test: {
    environment: "jsdom",
    include: [
      "lib/**/*.test.ts",
      "app/**/*.test.ts",
      "app/**/*.test.tsx",
      "components/**/*.test.tsx",
    ],
    setupFiles: ["./test-setup.ts"],
    // YPJ-339(spec 0214):json 报告供比例门禁读 numTotalTests(与默认报告并存,不重跑测试)
    // YPJ-365:带文件过滤的单跑不产出 json 报告,不覆盖全量报告 → ratio 不再假红
    // (argv 含子命令,需剥掉再判位置参数)
    reporters: process.argv
      .slice(2)
      .filter(
        (a, i) => !(i === 0 && ["run", "watch", "dev", "test"].includes(a)),
      )
      .some((a) => !a.startsWith("-"))
      ? ["default"]
      : ["default", ["json", { outputFile: "coverage/vitest-report.json" }]],
    coverage: {
      provider: "v8",
      // YPJ-354(spec 0224):口径扩展为全源码 lib/components/app;阈值分阶段——先全量报告出基线,定数后单独开票进门禁
      include: [
        "lib/**/*.ts",
        "components/**/*.tsx",
        "app/**/*.ts",
        "app/**/*.tsx",
      ],
      // 票面排除:纯类型声明与外置文案(其余测试/配置走 vitest 默认排除)
      exclude: ["**/types.ts", "**/texts.ts"],
      // YPJ-360(spec 0225)方案甲:纯逻辑层门禁;组件/页面只报告
      thresholds: {
        "lib/**": { lines: 95, branches: 90 },
        "app/**/hooks/**": { lines: 95, branches: 90 },
        "app/**/utils/**": { lines: 95, branches: 90 },
        "**/shared.ts": { lines: 95, branches: 90 },
        "**/filter.ts": { lines: 95, branches: 90 },
        "**/statusTint.ts": { lines: 95, branches: 90 },
      },
      reporter: ["text-summary", "json-summary"],
      reportsDirectory: "./coverage",
    },
  },
});
