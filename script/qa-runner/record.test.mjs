// MIANYANG-22:QA Runner 留痕数据契约。
import assert from "node:assert/strict";
import { mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import test from "node:test";
import { appendRecord, failureList, newRecord } from "./record.mjs";

test("R1:骨架字段齐全且类型正确", () => {
  const rec = newRecord({ ticket: "YPJ-214", run: "2026-12-24T11-12-29", rework: true });
  assert.deepEqual(Object.keys(rec).sort(), [
    "buildMs", "checklist", "e2eMs", "env", "failures", "headSha", "rework", "run", "ticket", "verdict",
  ]);
  assert.equal(rec.ticket, "YPJ-214");
  assert.equal(rec.rework, true);
  assert.deepEqual(rec.checklist, { e2e: null, apiHttp: false });
  assert.equal(rec.verdict, "error");
  assert.equal(rec.env, false);
  assert.deepEqual(rec.failures, []);
});

test("R2:failureList 聚合 e2e 条目与 api.http 汇总", () => {
  const out = failureList({
    e2e: { ok: false, failed: [{ file: "web/e2e/a.spec.ts", title: "列表 › 排序" }] },
    apiHttp: { ok: false, summary: { failed: 2, executed: 10 } },
  });
  assert.deepEqual(out, ["e2e: web/e2e/a.spec.ts › 列表 › 排序", "api.http: 失败 2/10"]);
});

test("R3:全绿/无报告兜底", () => {
  assert.deepEqual(failureList({ e2e: { ok: true, failed: [] }, apiHttp: { ok: true } }), []);
  assert.deepEqual(failureList({ e2e: { ok: false, failed: [] }, apiHttp: null }), ["e2e: 失败(无报告)"]);
});

test("R4:appendRecord 每轮追加一行 JSONL(不覆盖旧行)", () => {
  const dir = mkdtempSync(path.join(tmpdir(), "qa-index-"));
  const a = newRecord({ ticket: "YPJ-1", run: "t1" });
  const b = newRecord({ ticket: "YPJ-2", run: "t2" });
  b.verdict = "create-pr";
  appendRecord(dir, a);
  appendRecord(dir, b);
  const lines = readFileSync(path.join(dir, "index.jsonl"), "utf8").trim().split("\n");
  assert.equal(lines.length, 2);
  assert.equal(JSON.parse(lines[0]).ticket, "YPJ-1");
  assert.equal(JSON.parse(lines[1]).verdict, "create-pr");
});
