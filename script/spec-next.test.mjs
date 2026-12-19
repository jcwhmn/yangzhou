// spec 编号纯函数单测(2026-12-19 撞号两次后加的 git 全分支扫描)。
import assert from "node:assert/strict";
import test from "node:test";
import { collectNumbers, collectNumbersFromGit, collectNumbersFromPaths, nextNumber } from "./spec-next.mjs";

test("提取 docs/spec 根与 sprint 子目录的编号", () => {
  const lines = [
    "docs/spec/0356-YPJ-599-name-disambiguation.md",
    "docs/spec/V39/0340-YPJ-574-cache-infra.md",
    "",
    "backend/api/Foo.kt",
  ];
  assert.deepEqual(collectNumbersFromPaths(lines), [340, 356]);
});

test("同一号出现多次只算一次", () => {
  assert.deepEqual(collectNumbersFromPaths(["docs/spec/0351-a.md", "docs/spec/0351-b.md"]), [351]);
});

test("nextNumber 不小于工作区最大号", () => {
  const nums = collectNumbers();
  assert.ok(Number(nextNumber()) > (nums.at(-1) ?? 0));
});

test("nextNumber 不小于任一未合并分支上出现过的号(git 全分支历史)", () => {
  const next = Number(nextNumber());
  for (const n of collectNumbersFromGit()) assert.ok(next > n, `撞号:${n}`);
});