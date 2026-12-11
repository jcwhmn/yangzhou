#!/usr/bin/env node
// spec 0243:api.http 与 e2e 共用 setup-lock——两者都在 8082(e2e globalSetup 清库、api.http 登录 CLI 槽),
// 并发会互毁。本 wrapper 先持锁再跑 ijhttp,后到者显式报错。
// spec 0282(YPJ-429):stdout/stderr tee 到 reports/api-http-<时间戳>.log(打码后落盘),
// ijhttp 加 -L VERBOSE + --report=<tmp>,跑完生成同名 .md 报告(失败/跳过 ≠0 退出 1)。
// 用法: IJHTTP=C:/installed/ijhttp/ijhttp.bat node backend/script/run-api-http.mjs [额外 ijhttp 参数]
import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import process from "node:process";

import { acquire, release } from "../../web/e2e/setup-lock.mjs";
import { generate, maskLine } from "./api-http-report.mjs";

const dir = fileURLToPath(new URL(".", import.meta.url));
const bin = process.env.IJHTTP ?? "ijhttp";
const reportsDir = path.join(dir, "reports");
mkdirSync(reportsDir, { recursive: true });
const stamp = new Date()
  .toISOString()
  .replaceAll(":", "-")
  .replaceAll(".", "-");
const logPath = path.join(reportsDir, `api-http-${stamp}.log`);
const reportDir = mkdtempSync(
  path.join(process.env.TEMP ?? "/tmp", "ijhttp-report-"),
);

try {
  acquire();
} catch (e) {
  console.error(`api.http 未启动:${e.message}`);
  process.exit(1);
}

let code = 1;
try {
  const args = [
    "--no-progress",
    "-e",
    "test",
    "-L",
    "VERBOSE", // spec 0282:响应头/体落 log,报告「响应」列用;token 值 tee 时打码
    "-v",
    "http-client.env.json",
    "-p",
    "http-client.private.env.json",
    "--report=" + reportDir, // picocli 可选值必须 = 连写,分参不生效(探针实锤)
    ...process.argv.slice(2),
    "api.http",
  ];
  // Windows:ijhttp 是 .bat/.cmd,spawnSync 直接执行不了,走 shell(cmd 解析 PATHEXT)
  const r = spawnSync(bin, args, {
    cwd: dir,
    stdio: ["ignore", "pipe", "pipe"],
    shell: process.platform === "win32",
    encoding: "utf8",
    maxBuffer: 512 * 1024 * 1024, // VERBOSE 全量 ~1MB(实测 925KB),留 512MB 余量防失控;默认 1MB 会 ENOBUFS 杀死 ijhttp(探针实锤)
  });

  // tee:console 原样,落盘打码(spec 0282)
  const raw = `${r.stdout ?? ""}${r.stderr ?? ""}`;
  console.log(r.stdout ?? "");
  console.error(r.stderr ?? "");
  writeFileSync(logPath, raw.split(/\r?\n/).map(maskLine).join("\n"));

  if (r.error) {
    console.error(
      `启动 ${bin} 失败:${r.error.message}(设 IJHTTP 指到 ijhttp 二进制)`,
    );
  }

  // 报告生成(main 失败也尽力:XML 缺失时报告留痕)
  let summary = null;
  try {
    const xmlPath = path.join(reportDir, "report.xml");
    const httpFiles = [
      ...new Set([
        ...process.argv.slice(2).filter((a) => a.endsWith(".http")),
        "api.http",
      ]),
    ].map((f) => (path.isAbsolute(f) ? f : path.join(dir, f)));
    const g = generate({ xmlPath, logPath, httpFiles });
    summary = g.summary;
    console.log(`报告:${g.mdPath}`);
  } catch (e) {
    console.error(`报告生成失败:${e.message}(日志:${logPath})`);
  }
  code = summary
    ? summary.failed > 0 || summary.skipped > 0
      ? 1
      : 0
    : (r.status ?? 1);
} finally {
  release();
  rmSync(reportDir, { recursive: true, force: true });
}
process.exit(code);
