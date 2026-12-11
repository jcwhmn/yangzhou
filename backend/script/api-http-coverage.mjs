#!/usr/bin/env node
// api.http 端点覆盖脚本(YPJ-432/spec 0283):对照 OpenAPI /v3/api-docs,输出手测脚本未覆盖的端点。
// 按需运行,不进 api.http 执行流程、不进 CI;只打 8082(test),可用 --openapi 覆盖。
// 用法: node api-http-coverage.mjs [--openapi <url>] [--json] [file]
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import process from "node:process";

const METHOD = /^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\s+(\S+)/;

/** .http 请求行解析(method+path;spec 0282 同款最小版,避免跨票依赖未合并分支) */
/** @returns {{method:string, path:string}[]} */
function parseHttpRequests(text) {
  const out = [];
  for (const line of text.split(/\r?\n/)) {
    if (!line.startsWith("###") && METHOD.test(line)) {
      const m = METHOD.exec(line);
      out.push({ method: m[1], path: m[2] });
    }
  }
  return out;
}

/** 归一化:去 {{host}} 前缀与绝对 URL、去 query;{{var}} 段与 {var} 段统一为 *;仅留 /api 开头。 */
export function normalizePath(rawPath) {
  let p = rawPath.split("?")[0].trim();
  const apiIdx = p.indexOf("/api/");
  if (p.startsWith("{{host}}")) p = p.slice("{{host}}".length);
  else if (apiIdx > 0) p = p.slice(apiIdx);
  if (!p.startsWith("/api")) return null;
  return p
    .split("/")
    .map((seg) => (/^\{\{.*\}\}$|^\{.*\}$/.test(seg) ? "*" : seg))
    .join("/");
}

/** OpenAPI JSON → [{method, path, tag, operationId}](仅写方法;path 归一化同侧)。 */
export function openapiOperations(doc) {
  const ops = [];
  for (const [path, item] of Object.entries(doc.paths ?? {})) {
    for (const method of ["get", "post", "put", "patch", "delete"]) {
      const op = item[method];
      if (!op) continue;
      ops.push({
        method: method.toUpperCase(),
        path: path,
        tag: (op.tags ?? [])[0] ?? "(无 tag)",
        operationId: op.operationId ?? "(无 operationId)",
      });
    }
  }
  return ops;
}

/**
 * 覆盖差集:api.http 请求归一化 key 集合 vs OpenAPI operations(按 method+归一化 path)。
 * @returns {{total:number, covered:number, missing:{method:string, path:string, tag:string, operationId:string}[]}}
 */
export function coverageOf(httpText, doc) {
  const ops = openapiOperations(doc).filter((o) => o.path.startsWith("/api"));
  const keys = new Set(
    parseHttpRequests(httpText)
      .map((r) => {
        const p = normalizePath(r.path);
        return p ? `${r.method} ${p}` : null;
      })
      .filter((k) => k !== null),
  );
  const missing = ops.filter(
    (o) => !keys.has(`${o.method} ${normalizePath(o.path)}`),
  );
  return { total: ops.length, covered: ops.length - missing.length, missing };
}

function main(argv) {
  const args = argv.slice(2);
  let url = "http://localhost:8082/v3/api-docs";
  let file = fileURLToPath(new URL("./api.http", import.meta.url));
  let json = false;
  for (let i = 0; i < args.length; i += 1) {
    if (args[i] === "--openapi") url = args[++i];
    else if (args[i] === "--json") json = true;
    else if (args[i] === "--help" || args[i] === "-h") {
      console.log(
        "用法: node api-http-coverage.mjs [--openapi <url>] [--json] [file]",
      );
      return 0;
    } else file = args[i];
  }

  const httpText = readFileSync(file, "utf8");
  return fetch(url)
    .then((r) => {
      if (!r.ok) throw new Error(`GET ${url} → ${r.status}(test 后端没跑?)`);
      return r.json();
    })
    .then((doc) => {
      const { total, covered, missing } = coverageOf(httpText, doc);
      if (json) {
        console.log(JSON.stringify({ total, covered, missing }, null, 2));
        return 0;
      }
      console.log(
        `api.http 端点覆盖:${covered}/${total}(${((covered / total) * 100).toFixed(1)}%)——未覆盖 ${missing.length} 个:`,
      );
      for (const m of missing)
        console.log(
          `  ${m.method.padEnd(6)} ${m.path}  [${m.tag} · ${m.operationId}]`,
        );
      return 0;
    })
    .catch((e) => {
      console.error(`覆盖分析失败:${e.message}`);
      return 1;
    });
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  main(process.argv).then((code) => {
    process.exitCode = code;
  });
}
