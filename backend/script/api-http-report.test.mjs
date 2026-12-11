// api-http-report.mjs 单测(YPJ-429/spec 0282):解析与组装修( fixtures 全内联,不碰真文件 )
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  buildMarkdown,
  consoleRow,
  extractLine,
  maskLine,
  parseLog,
  parseReportXml,
  parseRequests,
} from "./api-http-report.mjs";

test("parseRequests:节名/行号/方法路径", () => {
  const text = [
    "### 登录",
    "POST {{host}}/api/auth/login",
    "",
    "### 项目",
    "GET {{host}}/api/projects/{{pkey}}",
    "",
  ].join("\n");
  const reqs = parseRequests(text);
  assert.equal(reqs.length, 2);
  assert.deepEqual(
    [reqs[0].line, reqs[0].section, reqs[0].method, reqs[0].path],
    [2, "登录", "POST", "{{host}}/api/auth/login"],
  );
  assert.deepEqual([reqs[1].line, reqs[1].section], [5, "项目"]);
});

test("parseRequests:缺 ### 的请求归上一节名(lint 另行报错)", () => {
  const text = ["### A", "GET {{host}}/x", "POST {{host}}/y"].join("\n");
  const reqs = parseRequests(text);
  assert.equal(reqs.length, 2);
  assert.equal(reqs[1].section, "A");
});

test("parseReportXml:suite/case/failure 解析 + 实体反转义", () => {
  const xml = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<testsuites tests="3" name="IntelliJ IDEA HTTP Client">',
    '  <testsuite tests="3" name="probe" failures="1" errors="0" skip="0">',
    '    <testcase classname="http.__" name="Response" time="0.1" />',
    '    <testcase classname="http.__" name="Response" time="0.2">',
    '      <failure type="Error" message="AssertionError: 故意失败&#10;  :anonymous (at D:\\x\\probe.http:7)" />',
    "    </testcase>",
    '    <testcase classname="http.__" name="Response Handler" time="0.3" />',
    "  </testsuite>",
    "</testsuites>",
  ].join("\n");
  const { suites } = parseReportXml(xml);
  assert.equal(suites.length, 1);
  assert.equal(suites[0].file, "probe");
  assert.equal(suites[0].failures, 1);
  assert.equal(suites[0].cases.length, 3);
  assert.match(suites[0].cases[1].failure, /故意失败\n/);
});

test("parseLog:VERBOSE 块抽 status 与 body", () => {
  const log = [
    "Request '登录' POST http://localhost:8082/api/auth/login",
    "= request =>",
    "POST http://localhost:8082/api/auth/login",
    "Authorization: Bearer abc",
    "",
    "<= response =",
    "HTTP/1.1 200 ",
    "Content-Type: application/json",
    "",
    '{"token":"t1"}',
    "= request =>",
    "GET http://localhost:8082/api/x",
    "<= response =",
    "HTTP/1.1 500 ",
    "",
    '{"code":"E"}',
  ].join("\r\n");
  const { blocks } = parseLog(log);
  assert.equal(blocks.length, 2);
  assert.match(blocks[0].status, /HTTP\/1\.1 200/);
  assert.equal(blocks[0].body, '{"token":"t1"}');
  assert.match(blocks[1].status, /HTTP\/1\.1 500/);
});

test("extractLine:handler 断言带行号,连接失败无行号", () => {
  assert.equal(
    extractLine("AssertionError: x\n  :anonymous (at D:\\a\\api.http:123)"),
    123,
  );
  assert.equal(
    extractLine(
      "io.netty.channel.AbstractChannel$AnnotatedConnectException: Connection refused",
    ),
    null,
  );
});

test("maskLine:Authorization 与 token/password 打码", () => {
  assert.equal(
    maskLine("Authorization: Bearer eyJhbG9."),
    "Authorization: ***",
  );
  assert.equal(maskLine('"auth_token" = "abc123"'), '"auth_token" = "***"');
  assert.equal(
    maskLine("POST {{host}}/api/auth/login"),
    "POST {{host}}/api/auth/login",
  );
});

test("buildMarkdown:全绿场景 0 失败 0 跳过", () => {
  const xml =
    '<testsuite tests="2" name="api" failures="0" errors="0" skip="0"><testcase name="Response" /><testcase name="Response Handler" /></testsuite>';
  const { md, summary } = buildMarkdown({
    xml,
    staticByFile: { api: parseRequests("### 节\nGET {{host}}/x") },
    lintByFile: { api: { count: 1, errors: [] } },
    log: "= request =>\nGET {{host}}/x\n<= response =\nHTTP/1.1 200 \n\n{}",
  });
  assert.deepEqual(summary, {
    staticCount: 1,
    executed: 1,
    passed: 1,
    failed: 0,
    skipped: 0,
  });
  assert.match(md, /执行 1 \/ 静态 1,通过 1,失败\(请求\) 0,跳过 0/);
  assert.match(md, /失败清单/);
  assert.doesNotMatch(md, /5xx 失败/); // review 5:全绿不打印 5xx 提示
});

test("buildMarkdown:失败行号回退 + 响应体摘要 + 跳过≠0 红", () => {
  const xml = [
    '<testsuite tests="2" name="api" failures="1" errors="0" skip="0">',
    '<testcase name="Response" />',
    '<testcase name="必失败"><failure type="Error" message="AssertionError: 故意失败&#10;(at D:\\a\\api.http:7)" /></testcase>',
    "</testsuite>",
  ].join("\n");
  // 行 2 有 ###,行 4 缺 ###(lint 报 4,被静默跳过)——与 fixture 自洽
  const text = "### 红\nGET {{host}}/x\n\nGET {{host}}/y\n";
  const { md, summary } = buildMarkdown({
    xml,
    staticByFile: { api: parseRequests(text) },
    lintByFile: {
      api: {
        count: 2,
        errors: [
          { line: 4, message: "请求前缺 ### 分隔符(会被 ijhttp 静默跳过)" },
        ],
      },
    },
    log: '= request =>\nGET {{host}}/x\n<= response =\nHTTP/1.1 500 \n\n{"code":"X","message":"炸了"}',
  });
  assert.equal(summary.failed, 1);
  assert.equal(summary.skipped, 1);
  assert.match(md, /⛔ 跳过≠0/);
  assert.match(md, /api\.http:4|`api:4`/);
  assert.match(md, /故意失败/);
  assert.match(md, /HTTP\/1\.1 500/);
  assert.match(md, /炸了/);
});

test("buildMarkdown:同请求两条断言失败合一行,失败数按请求(review 3)", () => {
  const xml = [
    '<testsuite tests="3" name="api" failures="2" errors="0" skip="0">',
    '<testcase name="Response"><failure type="Error" message="Expected 200, actual 500" /></testcase>',
    '<testcase name="断言A"><failure type="Error" message="断言A挂" /></testcase>',
    '<testcase name="断言B"><failure type="Error" message="断言B挂" /></testcase>',
    "</testsuite>",
  ].join("\n");
  const { md, summary } = buildMarkdown({
    xml,
    staticByFile: { api: parseRequests("### 红\nGET {{host}}/x") },
    lintByFile: { api: { count: 1, errors: [] } },
    log: "",
  });
  assert.equal(summary.failed, 1); // 两条断言 → 一个请求
  assert.match(md, /断言A挂 ⏎ 断言B挂/);
});

test("buildMarkdown:响应块数与执行数不等出警示(review 4)", () => {
  const xml =
    '<testsuite tests="2" name="api" failures="0" errors="0" skip="0"><testcase name="Response" /><testcase name="Response" /></testsuite>';
  const { md } = buildMarkdown({
    xml,
    staticByFile: { api: parseRequests("GET {{host}}/x") },
    lintByFile: { api: { count: 1, errors: [] } },
    log: "= request =>\nGET {{host}}/x\n<= response =\nHTTP/1.1 200 \n\n{}",
  });
  assert.match(md, /响应块对齐失衡/);
});

test("buildMarkdown:映射失衡给警示行", () => {
  const xml =
    '<testsuite tests="1" name="api" failures="0" errors="0" skip="0"><testcase name="Response" /></testsuite>';
  const { md } = buildMarkdown({
    xml,
    staticByFile: { api: parseRequests("GET {{host}}/x\nGET {{host}}/y") },
    lintByFile: { api: { count: 2, errors: [] } },
    log: "",
  });
  assert.match(md, /映射失衡/);
});

test("consoleRow(YPJ-455):方法/状态/耗时/节名,去 ============ 装饰", () => {
  assert.equal(
    consoleRow({
      section: "============ 1. 登录(生成 token 与本轮唯一后缀) ============",
      method: "POST",
      status: 200,
      ms: 123,
    }),
    "POST 200 123ms 1. 登录(生成 token 与本轮唯一后缀)",
  );
});

test("consoleRow:[预期 N]/[负例] 节目标「预期」且不加 ⚠", () => {
  assert.equal(
    consoleRow({
      section: "[预期 400] 非法日期格式",
      method: "GET",
      status: 400,
      ms: 8,
    }),
    "GET 400 8ms [预期] 非法日期格式",
  );
  assert.equal(
    consoleRow({
      section: "[负例] 禁用成员授 lead 409",
      method: "POST",
      status: 409,
      ms: 9,
    }),
    "POST 409 9ms [预期] 禁用成员授 lead 409",
  );
});

test("consoleRow:无预期标注的 5xx 加 ⚠,4xx/2xx 不加", () => {
  assert.equal(
    consoleRow({ section: "登录", method: "POST", status: 500, ms: 9 }),
    "POST 500⚠ 9ms 登录",
  );
  assert.equal(
    consoleRow({ section: "入池", method: "POST", status: 409, ms: 9 }),
    "POST 409 9ms 入池",
  );
  assert.equal(
    consoleRow({ section: "登录", method: "POST", status: 200, ms: 9 }),
    "POST 200 9ms 登录",
  );
});

test("consoleRow:长节名截 60+…,空节名占位", () => {
  const long = "长".repeat(70);
  const row = consoleRow({ section: long, method: "GET", status: 204, ms: 1 });
  assert.match(row, /^GET 204 1ms .{60}…$/);
  assert.equal(
    consoleRow({
      section: "============ ============",
      method: "GET",
      status: 200,
      ms: 1,
    }),
    "GET 200 1ms (无节名)",
  );
});
