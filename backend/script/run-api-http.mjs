#!/usr/bin/env node
// spec 0243:api.http 与 e2e 共用 setup-lock——两者都在 8082(e2e globalSetup 清库、api.http 登录 CLI 槽),
// 并发会互毁。本 wrapper 先持锁再跑 ijhttp,后到者显式报错。
// spec 0282(YPJ-429):ijhttp 加 -L VERBOSE + --report=<tmp>,输出同步落盘
// reports/api-http-<本地时间>.log(token 打码后写文件);console 精简为每请求一行(YPJ-455);
// 跑完生成同名 .md 报告(失败/跳过 ≠0 退出 1)。
// 用法: IJHTTP=C:/installed/ijhttp/ijhttp.bat node backend/script/run-api-http.mjs [额外 ijhttp 参数]
import { spawn } from "node:child_process";
import { createWriteStream, mkdirSync, mkdtempSync, rmSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import process from "node:process";
import readline from "node:readline";

import { acquire, release } from "../../web/e2e/setup-lock.mjs";
import { consoleRow, generate, maskLine } from "./api-http-report.mjs";

const dir = fileURLToPath(new URL(".", import.meta.url));
const bin = process.env.IJHTTP ?? "ijhttp";

try {
  acquire();
} catch (e) {
  console.error(`api.http 未启动:${e.message}`);
  process.exit(1);
}

// 临时目录在持锁成功后才建(review 5:锁失败不泄漏)
const reportsDir = path.join(dir, "reports");
mkdirSync(reportsDir, { recursive: true });
const now = new Date();
const stamp =
  [now.getFullYear(), now.getMonth() + 1, now.getDate()]
    .map((n) => String(n).padStart(2, "0"))
    .join("-") +
  "T" +
  [now.getHours(), now.getMinutes(), now.getSeconds()]
    .map((n) => String(n).padStart(2, "0"))
    .join("-");
const logPath = path.join(reportsDir, `api-http-${stamp}.log`);
const reportDir = mkdtempSync(
  path.join(process.env.TEMP ?? "/tmp", "ijhttp-report-"),
);

const startedAt = new Date();
const logStream = createWriteStream(logPath);
let sigintHandler = null;

try {
  const args = [
    "--no-progress",
    "-e",
    "test", // spec 0282:报告头部「环境」与此一致
    "-L",
    "VERBOSE", // 响应头/体落 log,报告「响应」列用;token 值 tee 时打码
    "-v",
    "http-client.env.json",
    "-p",
    "http-client.private.env.json",
    "--report=" + reportDir, // picocli 可选值必须 = 连写,分参不生效(探针实锤)
    ...process.argv.slice(2),
    "api.http",
  ];

  // 同步打码落盘(review 1:不再攒内存,Ctrl+C/崩溃时已有日志可查);console 走过滤器(YPJ-455)
  const tee = (src, out) => {
    readline.createInterface({ input: src }).on("line", (line) => {
      out(line);
      logStream.write(maskLine(line) + "\n");
    });
  };
  // console 每请求一行:流内状态机(Request '...' 行记节名/方法,Response code 行出结果);
  // 其余行静默(只落盘)。失败详情不在流内(XML 才有),看报告。
  const REQ_RE = /^Request '(.*)' ([A-Z]+) (\S+)\s*$/;
  const RESP_RE = /^Response code: (\d+)(?: \([^)]*\))?; Time: (\d+)ms/;
  let pending = null;
  const emitConsole = (line) => {
    const req = REQ_RE.exec(line);
    if (req) {
      pending = { section: req[1], method: req[2] };
      return;
    }
    const resp = RESP_RE.exec(line);
    if (resp && pending) {
      console.log(
        consoleRow({
          ...pending,
          status: Number(resp[1]),
          ms: Number(resp[2]),
        }),
      );
      pending = null;
    }
  };
  // Windows:ijhttp 是 .bat/.cmd,spawn 直接执行不了,走 shell(cmd 解析 PATHEXT)
  // JVM 子进程 stdout 编码跟随系统 locale(中文 Windows = GBK),与本文件 UTF-8 解码不匹配
  // → 经 ijhttp.bat 预留的 IJHTTP_JAVA_OPTS 强制 UTF-8(不然 console/log/报告全坏字节)
  const child = spawn(bin, args, {
    cwd: dir,
    stdio: ["ignore", "pipe", "pipe"],
    shell: process.platform === "win32",
    env: {
      ...process.env,
      IJHTTP_JAVA_OPTS: "-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8",
    },
  });
  tee(child.stdout, emitConsole);
  // stderr:JVM/netty 的 WARNING 每次固定刷几行,静默(落盘);真错误(启动失败等)仍透传
  tee(child.stderr, (l) => {
    if (!/^WARNING: /.test(l)) console.error(l);
  });

  sigintHandler = () => {
    console.error(`\n中断:已有输出保留在 ${logPath}`);
    process.exitCode = 130;
    child.kill();
  };
  process.on("SIGINT", sigintHandler);

  const code = await new Promise((resolve) => {
    child.on("close", (c) => resolve(c ?? 1));
    child.on("error", (e) => {
      console.error(
        `启动 ${bin} 失败:${e.message}(设 IJHTTP 指到 ijhttp 二进制)`,
      );
      resolve(1);
    });
  });

  // 报告生成(ijhttp 崩溃无 XML 时报错留痕,日志不丢)
  let summary = null;
  try {
    const xmlPath = path.join(reportDir, "report.xml");
    const httpFiles = [
      ...new Set([
        ...process.argv.slice(2).filter((a) => a.endsWith(".http")),
        "api.http",
      ]),
    ].map((f) => (path.isAbsolute(f) ? f : path.join(dir, f)));
    const g = generate({
      xmlPath,
      logPath,
      httpFiles,
      startedAt,
      endedAt: new Date(),
      env: "test(8082)",
    });
    summary = g.summary;
    console.log(`报告:${g.mdPath}`);
    console.log(
      `汇总:执行 ${summary.executed}/静态 ${summary.staticCount},通过 ${summary.passed},失败 ${summary.failed},跳过 ${summary.skipped}`,
    );
  } catch (e) {
    console.error(`报告生成失败:${e.message}(日志:${logPath})`);
  }
  process.exitCode = summary
    ? summary.failed > 0 || summary.skipped > 0
      ? 1
      : 0
    : code;
} finally {
  process.off("SIGINT", sigintHandler);
  logStream.end();
  release();
  rmSync(reportDir, { recursive: true, force: true });
}
