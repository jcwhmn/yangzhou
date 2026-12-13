// YPJ-481:结果解析 —— spec 0292 §5 E(playwright json / api.http 摘要)。
import assert from "node:assert/strict";
import test from "node:test";
import { parseApiHttpSummary, parsePlaywrightJson } from "./verify.mjs";

test("playwright:全绿 → failed 为空,passed 取 expected", () => {
  const r = parsePlaywrightJson({ stats: { expected: 412, unexpected: 0, flaky: 0, skipped: 2 }, suites: [] });
  assert.deepEqual(r, { total: 414, passed: 412, failed: [], skipped: 2 });
});

test("playwright:嵌套 suites 里的失败用例被逐条收集(带 file/line/首行错误)", () => {
  const json = {
    stats: { expected: 10, unexpected: 1, flaky: 0, skipped: 0 },
    suites: [
      {
        title: "board",
        file: "board.spec.ts",
        suites: [
          {
            title: "拖拽",
            specs: [
              {
                title: "超限回弹",
                ok: false,
                line: 88,
                tests: [
                  {
                    ok: false,
                    results: [{ error: { message: "expect(409).toBe(200)\n  at board.spec.ts:88" } }],
                  },
                ],
              },
              { title: "正常拖动", ok: true, tests: [{ ok: true, results: [{}] }] },
            ],
          },
        ],
      },
    ],
  };
  const r = parsePlaywrightJson(json);
  assert.equal(r.failed.length, 1);
  assert.equal(r.failed[0].file, "board.spec.ts");
  assert.equal(r.failed[0].line, 88);
  assert.match(r.failed[0].title, /拖拽.*超限回弹/);
  assert.match(r.failed[0].error, /409/);
});

test("api.http:解析 run-api-http.mjs 末行摘要", () => {
  const out = "…若干行…\nC:/x/reports/api-http-2026-12-14T10-00-00.md: 执行 96/96,失败 0,跳过 0\n";
  assert.deepEqual(parseApiHttpSummary(out), {
    reportPath: "C:/x/reports/api-http-2026-12-14T10-00-00.md",
    executed: 96,
    total: 96,
    failed: 0,
    skipped: 0,
  });
});

test("api.http:失败/跳过也解析出数字(判定交给 ok 标记)", () => {
  const r = parseApiHttpSummary("D:/r/api-http-2026-12-14T10-00-00.md: 执行 90/96,失败 4,跳过 2");
  assert.equal(r.failed, 4);
  assert.equal(r.skipped, 2);
});

test("api.http:无摘要行 → null(调用方按未产出报告处理)", () => {
  assert.equal(parseApiHttpSummary("error: ijhttp 未启动"), null);
});