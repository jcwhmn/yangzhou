#!/usr/bin/env node
// api.http 执行结果 Markdown 报告(YPJ-429/spec 0282):
// 解析 ijhttp --report 的 JUnit XML + tee 日志 + 各 .http 静态解析 → reports/api-http-<时间戳>.md。
// 纯函数可 import(测试同 api-http-lint.mjs 零依赖风),generate() 供 run-api-http.mjs 调用。
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import process from "node:process";

import { lintText } from "./api-http-lint.mjs";

const METHOD = /^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\s+(\S+)/;

/** .http 静态解析:每个请求一行记录(### 节名 + METHOD 行号 + 方法/路径)。 */
/** @returns {{line:number, section:string, method:string, path:string}[]} */
export function parseRequests(text) {
  const out = [];
  let section = "(无节名)";
  text.split(/\r?\n/).forEach((line, index) => {
    if (line.startsWith("###")) {
      section = line.replace(/^#+\s*/, "").trim() || "(无节名)";
    } else if (METHOD.test(line)) {
      const m = METHOD.exec(line);
      out.push({ line: index + 1, section, method: m[1], path: m[2] });
    }
  });
  return out;
}

function unescapeXml(s) {
  return s
    .replaceAll("&#10;", "\n")
    .replaceAll("&lt;", "<")
    .replaceAll("&gt;", ">")
    .replaceAll("&quot;", '"')
    .replaceAll("&apos;", "'")
    .replaceAll("&amp;", "&");
}

/** JUnit XML(testsuites)→ suite 数组(文件名=stem,tests/failures/errors/skip,cases 保持出现序)。 */
/** @returns {{suites:{file:string, tests:number, failures:number, errors:number, skipped:number, cases:{name:string, failure:string|null}[]}[]}} */
export function parseReportXml(xml) {
  const suites = [];
  const suiteRe =
    /<testsuite tests="(\d+)" name="([^"]*)" failures="(\d+)" errors="(\d+)" skip="(\d+)">([\s\S]*?)<\/testsuite>/g;
  let sm;
  while ((sm = suiteRe.exec(xml))) {
    const [, tests, name, failures, errors, skipped, body] = sm;
    const cases = [];
    const caseRe = /<testcase ([^>]*?)(?:\/>|>([\s\S]*?)<\/testcase>)/g;
    let cm;
    while ((cm = caseRe.exec(body))) {
      const attrs = Object.fromEntries(
        [...cm[1].matchAll(/(\w+)="([^"]*)"/g)].map((m) => [m[1], m[2]]),
      );
      const fm = cm[2]
        ? /<failure type="[^"]*" message="([^"]*)"/.exec(cm[2])
        : null;
      cases.push({
        name: attrs.name ?? "",
        failure: fm ? unescapeXml(fm[1]) : null,
      });
    }
    suites.push({
      file: name,
      tests: Number(tests),
      failures: Number(failures),
      errors: Number(errors),
      skipped: Number(skipped),
      cases,
    });
  }
  return { suites };
}

/** ijhttp VERBOSE 日志:`Request '<节名>'` 序列 + 每 请求 的 request/response 块(status+body 摘要)。 */
/** @returns {{requestLines:number, blocks:{status:string, body:string}[]}} */
export function parseLog(logText) {
  const requestLines = [
    ...logText.matchAll(/^Request '.*' ([A-Z]+) (\S+)\s*$/gm),
  ].length;
  const blocks = [];
  const blockRe = /= request =>\r?\n([\s\S]*?)(?== request =>|$)/g;
  let bm;
  while ((bm = blockRe.exec(logText))) {
    // 逐行找 "<= response" 状态行;body = 其后第一个空行之后的所有行(VERBOSE 形态:状态行 → 响应头 → 空行 → body)
    const lines = bm[1].split(/\r?\n/);
    const idx = lines.findIndex((l) => l.startsWith("<= response"));
    let status = "";
    let body = "";
    if (idx >= 0 && idx + 1 < lines.length) {
      status = lines[idx + 1].trim();
      const bodyLines = [];
      let blankSeen = false;
      for (let i = idx + 2; i < lines.length; i += 1) {
        const t = lines[i].trim();
        // ijhttp 摘要行与下一请求行不算 body(VERBOSE 形态:body 后跟 Response code/Request 行)
        if (
          /^Request '/.test(t) ||
          /^Response code:/.test(t) ||
          /^<t>/i.test(t)
        )
          break;
        if (t === "") blankSeen = true;
        else if (blankSeen) bodyLines.push(lines[i]);
      }
      body = bodyLines.join("\n").trim();
    }
    blocks.push({ status, body });
  }
  return { requestLines, blocks };
}

/** 失败 message 里的行号(handler 断言带 `at …\.http:<行号>`);连接级失败无行号 → null。 */
export function extractLine(message) {
  const m = /\.http:(\d+)/.exec(message ?? "");
  return m ? Number(m[1]) : null;
}

/** 落盘打码(spec 0282:Authorization/token/密码值 → ***)。 */
export function maskLine(line) {
  return line
    .replace(/^(Authorization\s*:)\s*.*/i, "$1 ***")
    .replace(/((?:token|password|secret)"?\s*[:=]\s*")[^"]+/gi, "$1***")
    .replace(/((?:token|password|secret)=)[^&\s]+/gi, "$1***");
}

/**
 * YPJ-455:console 每请求一行(方法 状态 耗ms [预期] 节名)。
 * 节名去 ijhttp 的 ============ 装饰并截 60 字符;节名带 [预期 N]/[负例] 惯例 → 统一前缀「[预期]」
 * (剔除原标记避免重复)避免误读为失败;5xx 且无预期标注 → ⚠(服务器错,基本必败);
 * 4xx 不标(多为负例,节名无惯例标注也属预期内);是否真失败以 XML/报告为准,流内无测试结果。
 */
export function consoleRow({ section, method, status, ms }) {
  const tagged = /\[预期|\[负例\]/.test(section);
  const name =
    section
      .replace(/^=+\s*/, "")
      .replace(/\s*=+$/, "")
      .replace(/\[(?:预期 ?\d*|负例)\]\s*/g, "")
      .trim() || "(无节名)";
  const tag = tagged ? "[预期] " : "";
  const warn = status >= 500 && !tag ? "⚠" : "";
  const short = name.length > 60 ? `${name.slice(0, 60)}…` : name;
  return `${method} ${status}${warn} ${ms}ms ${tag}${short}`;
}

function excerpt(s, max = 300) {
  const one = (s ?? "").replaceAll("\n", " ⏎ ").trim();
  return one.length > max ? `${one.slice(0, max)}…` : one;
}

/**
 * 组装 Markdown。zip 逻辑:每 suite(=文件)按「静态请求 − lint 跳过行」与 XML Response 顺序 1:1;
 * 失败按请求去重(review 3:同请求多条断言合并一行);失败行号 = XML message 内行号,缺则回退 .http 行号;
 * 响应块 = 全局第 beforeSuites + localRespIndex 个 VERBOSE 块;块数与执行数不等时出警示(review 4)。
 * @returns {{md:string, summary:{staticCount:number, executed:number, passed:number, failed:number, skipped:number}}}
 */
export function buildMarkdown({
  xml,
  staticByFile,
  lintByFile,
  log,
  startedAt = null,
  endedAt = null,
  env = null,
}) {
  const { suites } = parseReportXml(xml);
  const { blocks } = parseLog(log);
  const rows = [];
  let staticCount = 0;
  let skippedTotal = 0;
  let failedTotal = 0;
  let beforeResponses = 0;
  let totalExecuted = 0;

  for (const suite of suites) {
    const staticReqs = staticByFile[suite.file] ?? [];
    const skipLines = (lintByFile[suite.file] ?? []).errors.map((e) => e.line);
    const zipable = staticReqs.filter((r) => !skipLines.includes(r.line));
    const executedInSuite = suite.cases.filter(
      (c) => c.name === "Response",
    ).length;
    staticCount += staticReqs.length;
    skippedTotal += staticReqs.length - zipable.length;
    totalExecuted += executedInSuite;
    if (zipable.length !== executedInSuite) {
      rows.push(
        `| — | ${suite.file} | — | 映射失衡:静态 ${zipable.length} vs 执行 ${executedInSuite} | — |`,
      );
    }

    // 失败按请求分桶:Response 计数器即当前请求号,非 Response 失败归入当前桶(review 3)
    const buckets = new Map(); // localResp -> messages[]
    let localResp = 0;
    for (const c of suite.cases) {
      if (c.name === "Response") localResp += 1;
      if (!c.failure) continue;
      const list = buckets.get(localResp) ?? [];
      list.push(c.failure);
      buckets.set(localResp, list);
    }
    failedTotal += buckets.size;
    for (const [localIdx, messages] of buckets) {
      const req = zipable[localIdx - 1];
      const block = blocks[beforeResponses + localIdx - 1] ?? {
        status: "",
        body: "",
      };
      const joined = messages.join(" ⏎ ");
      const lineNo =
        messages.map((m) => extractLine(m)).find((l) => l !== null) ??
        req?.line ??
        null;
      rows.push(
        `| ${lineNo ?? "—"} | ${req?.section ?? "(映射失败)"} | ${req ? `${req.method} ${req.path}` : "—"} | ${excerpt(joined, 200)} | ${block.status ? excerpt(block.status, 60) : "—"} · ${excerpt(block.body, 200) || "—"} |`,
      );
    }
    beforeResponses += executedInSuite;
  }

  const executed = suites.reduce(
    (n, s) => n + s.cases.filter((c) => c.name === "Response").length,
    0,
  );
  if (blocks.length !== totalExecuted) {
    // review 4:响应块与执行数不等 → 「响应」列静默错位,必须显式警示
    rows.push(
      `| — | — | — | ⚠ 响应块对齐失衡:log 块 ${blocks.length} vs 执行 ${executed},下方响应列不可信 | — |`,
    );
  }
  const duration =
    startedAt && endedAt
      ? `${((endedAt - startedAt) / 1000).toFixed(1)}s`
      : "—";
  const passed = executed - failedTotal;
  const lines = ["# api.http 执行报告", ""];
  lines.push(
    `- 时间:${startedAt ? `${startedAt.toLocaleString("zh-CN", { hour12: false })} · 耗时 ${duration}` : "—"}${env ? ` · 环境:${env}` : ""}`,
  );
  lines.push(
    `- 结果:**执行 ${executed} / 静态 ${staticCount},通过 ${passed},失败(请求) ${failedTotal},跳过 ${skippedTotal}**${skippedTotal > 0 ? " ⛔ 跳过≠0(缺 ### 分隔符)" : ""}`,
  );
  if (failedTotal > 0) {
    // review 5:全绿时不打印 5xx 提示噪音
    lines.push(`- 5xx 失败:到后端日志按 path/traceId 查(测试容器日志)。`);
  }
  lines.push(
    `## 失败清单`,
    "",
    `| 行号 | 节名 | 请求 | 断言消息 | 响应 |`,
    `|---|---|---|---|---|`,
    ...(rows.length > 0 ? rows : ["(无)"]),
    "",
  );
  const lintEntries = Object.entries(lintByFile).flatMap(([f, l]) =>
    l.errors.map((e) => `- \`${f}:${e.line}\` ${e.message}`),
  );
  if (lintEntries.length > 0) {
    lines.push(`## 分隔符 lint`, "", ...lintEntries, "");
  }
  return {
    md: lines.join("\n"),
    summary: {
      staticCount,
      executed,
      passed,
      failed: failedTotal,
      skipped: skippedTotal,
    },
  };
}

/** run-api-http.mjs 入口:读 xml/log/各 .http 文件 → 写同名 .md → 返回 summary。 */
export function generate({
  xmlPath,
  logPath,
  httpFiles,
  startedAt = null,
  endedAt = null,
  env = null,
}) {
  const stem = (p) =>
    p
      .replace(/\\/g, "/")
      .split("/")
      .pop()
      .replace(/\.http$/, "");
  const staticByFile = {};
  const lintByFile = {};
  for (const f of httpFiles) {
    const text = readFileSync(f, "utf8");
    staticByFile[stem(f)] = parseRequests(text);
    lintByFile[stem(f)] = lintText(text);
  }
  const { md, summary } = buildMarkdown({
    xml: readFileSync(xmlPath, "utf8"),
    staticByFile,
    lintByFile,
    log: readFileSync(logPath, "utf8"),
    startedAt,
    endedAt,
    env,
  });
  const mdPath = logPath.replace(/\.log$/, ".md");
  writeFileSync(mdPath, md);
  return { mdPath, summary };
}

function main(argv) {
  if (argv.length < 3) {
    console.log(
      "用法: node api-http-report.mjs <report.xml> <log> <http 文件...>",
    );
    return 2;
  }
  const { mdPath, summary } = generate({
    xmlPath: argv[0],
    logPath: argv[1],
    httpFiles: argv.slice(2),
  });
  console.log(
    `${mdPath}: 执行 ${summary.executed}/${summary.staticCount},失败 ${summary.failed},跳过 ${summary.skipped}`,
  );
  return summary.failed > 0 || summary.skipped > 0 ? 1 : 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = main(process.argv.slice(2));
}
