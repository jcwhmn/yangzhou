// 比例门禁脚本自测(spec 0214):解析口径 + 阈值边界。跑法:node --test scripts/
import test from "node:test";
import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import {
  countBackend,
  countE2e,
  countVitest,
  evaluate,
} from "./unit-ratio.mjs";

function fixture(files) {
  const dir = mkdtempSync(join(tmpdir(), "ratio-"));
  for (const [rel, body] of Object.entries(files)) {
    const path = join(dir, rel);
    mkdirSync(dirname(path), { recursive: true });
    writeFileSync(path, body);
  }
  return dir;
}

test("evaluate:8:1 边界 1248 过 / 1247 红", () => {
  assert.deepEqual(evaluate(1248, 156, 8), { need: 1248, ratio: 8, ok: true });
  assert.equal(evaluate(1247, 156, 8).ok, false);
  assert.equal(evaluate(1302, 156, 8).ok, true);
});

test("evaluate:阈值小数按 ceil 取整,分母 0 报错", () => {
  assert.equal(evaluate(1326, 156, 8.5).need, 1326);
  assert.equal(evaluate(1325, 156, 8.5).ok, false);
  assert.throws(() => evaluate(1, 0, 8), /e2e 用例数为 0/);
});

test("countBackend:按模块归并,integrationTest 不计入", () => {
  const dir = fixture({
    "api/build/test-results/test/a.xml": "<testcase a/><testcase b/>",
    "domain/build/test-results/test/b.xml": "<testcase c/>",
    "api/build/test-results/integrationTest/c.xml":
      "<testcase d/><testcase e/>",
    "api/build/other/ignored.xml": "<testcase f/>",
  });
  assert.deepEqual(countBackend(dir), { api: 2, domain: 1 });
});

test("countVitest:读 numTotalTests,缺文件/缺字段报错", () => {
  const dir = fixture({ "report.json": '{"numTotalTests":129}' });
  assert.equal(countVitest(join(dir, "report.json")), 129);
  assert.throws(() => countVitest(join(dir, "nope.json")), /找不到/);
  const bad = fixture({ "bad.json": "{}" });
  assert.throws(() => countVitest(join(bad, "bad.json")), /缺 numTotalTests/);
});

test("countE2e:只算 test(,describe/skip/only 与非 spec 不计", () => {
  const dir = fixture({
    "a.spec.ts":
      'test("x", () => {});\ntest.describe("d", () => {\n  test("y", () => {});\n});\n',
    "b.spec.ts": 'test.skip("z", () => {});\ntest.only("w", () => {});\n',
    "support.ts": 'test("not-counted", () => {});',
  });
  assert.equal(countE2e(dir), 2);
});
