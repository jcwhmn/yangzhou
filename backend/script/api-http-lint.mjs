#!/usr/bin/env node
// api.http 请求分隔符 lint(YPJ-375/spec 0242):
// 缺 ### 的第二条请求会被 ijhttp 静默跳过而整体仍 RUN SUCCESSFUL。
// 用法: node api-http-lint.mjs [file] [--ijhttp-log <log>]
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import process from "node:process";

const METHOD = /^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\s/;

/** @returns {{count:number, errors:{line:number, message:string}[]}} */
export function lintText(text) {
  const errors = [];
  let separated = false;
  let count = 0;
  text.split(/\r?\n/).forEach((line, index) => {
    const lineNo = index + 1;
    if (line.startsWith("###")) {
      separated = true;
    } else if (METHOD.test(line)) {
      count += 1;
      if (!separated) {
        errors.push({ line: lineNo, message: "请求前缺 ### 分隔符(会被 ijhttp 静默跳过)" });
      }
      separated = false;
    }
  });
  return { count, errors };
}

/** ijhttp 输出里的 `N requests completed`;找不到返回 null。 */
export function parseCompleted(logText) {
  const m = /(\d+)\s+requests?\s+completed/i.exec(logText);
  return m ? Number(m[1]) : null;
}

function main(argv) {
  const args = argv.slice(2);
  let file = fileURLToPath(new URL("./api.http", import.meta.url));
  let logPath = null;
  for (let i = 0; i < args.length; i += 1) {
    if (args[i] === "--ijhttp-log") {
      logPath = args[++i];
    } else if (args[i] === "--help" || args[i] === "-h") {
      console.log("用法: node api-http-lint.mjs [file] [--ijhttp-log <ijhttp 输出日志>]");
      return 0;
    } else {
      file = args[i];
    }
  }

  const { count, errors } = lintText(readFileSync(file, "utf8"));
  let failed = errors.length > 0;

  if (logPath) {
    const completed = parseCompleted(readFileSync(logPath, "utf8"));
    if (completed === null) {
      console.error(`${logPath}: 未找到 "N requests completed"(ijhttp 没跑完或输出文案变了)`);
      failed = true;
    } else if (completed !== count) {
      console.error(`请求数对账不等:静态 ${count} 条 vs ijhttp ${completed} 条(差 ${completed - count} 条=被静默跳过)`);
      failed = true;
    }
  }

  for (const e of errors) console.error(`${file}:${e.line}: ${e.message}`);
  if (failed) return 1;
  console.log(`api.http lint: ${count} requests, all separated${logPath ? " (ijhttp 对账一致)" : ""}`);
  return 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = main(process.argv);
}