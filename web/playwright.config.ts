import { defineConfig } from "@playwright/test";
import { readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { config } from "./e2e/config";

/** 另一个 e2e 套件在跑时的产物目录。Playwright 在 globalSetup(加锁)之前就清 outputDir;
 *  若共用 test-results,后起的套件会先清掉前一套正在写的 trace,保险起见让后起套件落独立目录。
 *  主进程先算好写进 env,worker 进程直接继承,保证同一 run 的 outputDir 一致。 */
function contendedOutputDir(): string {
  try {
    const raw = readFileSync(join(tmpdir(), "yangzhou-e2e-setup.lock"), "utf8");
    const { pid } = JSON.parse(raw) as { pid?: number };
    if (!pid || pid === process.pid) return "test-results";
    try {
      process.kill(pid, 0);
    } catch (e) {
      if ((e as NodeJS.ErrnoException).code !== "EPERM") return "test-results";
    }
    return `test-results/contended-${pid}`;
  } catch {
    return "test-results";
  }
}

if (!process.env.YZ_E2E_OUTPUT_DIR) {
  process.env.YZ_E2E_OUTPUT_DIR = contendedOutputDir();
}

/**
 * E2E:并行、按用例隔离(project fixture 唯一 key,数据走 API 预置)。
 * 前置:本机 Postgres(共享 compose)+ test 容器(YPJ-118):D:/code/mianyang/flow-engine/script/app-infra.ps1 up test
 *   (api http://localhost:8082;调试也可 bootRun test profile,须 --server.port=8082)
 * 前端 prod server(next build && next start)由 webServer 拉起(已在跑则复用);
 * 构建走独立目录 .next-e2e(NEXT_DIST_DIR),不踩常驻 dev 的 .next。
 * 凭证/地址见 e2e/.env(模板 .env.example)。
 */
export default defineConfig({
  testDir: "./e2e",
  outputDir: process.env.YZ_E2E_OUTPUT_DIR,
  globalSetup: "./e2e/global-setup.mjs",
  globalTeardown: "./e2e/global-teardown.mjs",
  timeout: 30_000,
  // 本地 8 workers 下,POST 端点 JVM 首击(冷类加载+Defender 扫描)可达 4s+,5s 默认窗口踩线红(YPJ-160 手验实锤)
  expect: { timeout: 10_000 },
  retries: process.env.CI ? 1 : 0,
  fullyParallel: true,
  // YPJ-5:auth 断言依赖 me.last_project_key(用例池唯一共享可变态,任何 /p mount 都会覆盖它),
  // auth 独占串行先行;其余用例 dependencies 强制在 auth 全部完成后才跑,杜绝写入竞态
  projects: [
    { name: "auth", testMatch: /auth\.spec\.ts/, fullyParallel: false },
    { name: "e2e", testIgnore: /auth\.spec\.ts/, dependencies: ["auth"] },
  ],
  // 本地 8:48C 实测曲线 8=甜点、16 过载出超时(spec 0061 §4);用例数 >100 再复盘是否加
  workers: process.env.CI ? 2 : 8,
  use: {
    baseURL: config.baseURL,
    locale: "zh-CN",
    screenshot: "only-on-failure",
    trace: "retain-on-failure",
  },
  webServer: {
    // 双 profile 并存(YPJ-3):日常 3000→8081;E2E 可用 E2E_FRONT_PORT 另起临时前端(配 E2E_BASE_URL + BACKEND_URL 指 test profile)
    // YPJ-476:默认端口与 config.baseURL 同源(3003),防复用 3000 prod 容器
    command: `npx next build && npx next start -p ${process.env.E2E_FRONT_PORT ?? 3003}`,
    // BACKEND_URL 固化 127.0.0.1:localhost 的 ::1 回环对 docker 端口发布间歇 ECONNREFUSED(YPJ-118 实证)
    env: {
      ...process.env,
      BACKEND_URL: process.env.BACKEND_URL ?? "http://127.0.0.1:8082",
      NEXT_DIST_DIR: ".next-e2e",
    },
    url: config.baseURL,
    reuseExistingServer: !process.env.CI,
    timeout: 300_000,
  },
});
