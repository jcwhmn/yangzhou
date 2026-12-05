#!/usr/bin/env node
// spec 0243:api.http 与 e2e 共用 setup-lock——两者都在 8082(e2e globalSetup 清库、api.http 登录 CLI 槽),
// 并发会互毁。本 wrapper 先持锁再跑 ijhttp,后到者显式报错。
// 用法: IJHTTP=C:/installed/ijhttp/ijhttp.bat node backend/script/run-api-http.mjs [额外 ijhttp 参数]
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { acquire, release } from "../../web/e2e/setup-lock.mjs";

const dir = fileURLToPath(new URL(".", import.meta.url));
const bin = process.env.IJHTTP ?? "ijhttp";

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
    "-v",
    "http-client.env.json",
    "-p",
    "http-client.private.env.json",
    ...process.argv.slice(2),
    "api.http",
  ];
  // Windows:ijhttp 是 .bat/.cmd,spawnSync 直接执行不了,走 shell(cmd 解析 PATHEXT)
  const r = spawnSync(bin, args, {
    cwd: dir,
    stdio: "inherit",
    shell: process.platform === "win32",
  });
  if (r.error) {
    console.error(`启动 ${bin} 失败:${r.error.message}(设 IJHTTP 指到 ijhttp 二进制)`);
  }
  code = r.status ?? 1;
} finally {
  release();
}
process.exit(code);