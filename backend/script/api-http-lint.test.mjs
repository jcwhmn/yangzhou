// api-http-lint 自测(YPJ-375/spec 0242):真实文件绿 + 两类负例红。
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { lintText, parseCompleted } from "./api-http-lint.mjs";

const script = fileURLToPath(new URL("./api-http-lint.mjs", import.meta.url));
const apiHttp = fileURLToPath(new URL("./api.http", import.meta.url));

function run(args) {
  try {
    const stdout = execFileSync(process.execPath, [script, ...args], { encoding: "utf8" });
    return { status: 0, stdout, stderr: "" };
  } catch (e) {
    return { status: e.status, stdout: e.stdout ?? "", stderr: e.stderr ?? "" };
  }
}

function tmpFile(name, content) {
  const dir = mkdtempSync(join(tmpdir(), "api-http-lint-"));
  const path = join(dir, name);
  writeFileSync(path, content);
  return path;
}

test("真实 api.http:无违规且计数 = 请求行数", () => {
  const text = readFileSync(apiHttp, "utf8");
  const { count, errors } = lintText(text);
  const methodLines = text.split(/\r?\n/).filter((l) => /^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\s/.test(l)).length;
  assert.deepEqual(errors, []);
  assert.equal(count, methodLines);
  assert.equal(run([]).status, 0);
});

test("负例:删一个 ### 被抓到并报行号", () => {
  const ok = "### a\nGET http://x/a\n\n### b\nGET http://x/b\n";
  assert.deepEqual(lintText(ok).errors, []);
  const broken = "### a\nGET http://x/a\n\nGET http://x/b\n";
  const path = tmpFile("broken.http", broken);
  const { count, errors } = lintText(broken);
  assert.equal(count, 2);
  assert.equal(errors.length, 1);
  assert.equal(errors[0].line, 4);
  const r = run([path]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /broken\.http:4: 请求前缺 ###/);
});

test("负例:ijhttp 计数对账不等即红", () => {
  const one = "### a\nGET http://x/a\n";
  const path = tmpFile("one.http", one);
  const logMismatch = tmpFile("ijhttp-mismatch.log", "2 requests completed, 0 have failed tests\nRUN SUCCESSFUL\n");
  const logOk = tmpFile("ijhttp-ok.log", "1 requests completed, 0 have failed tests\nRUN SUCCESSFUL\n");
  assert.equal(parseCompleted(readFileSync(logMismatch, "utf8")), 2);
  assert.equal(run([path, "--ijhttp-log", logMismatch]).status, 1);
  assert.equal(run([path, "--ijhttp-log", logOk]).status, 0);
});