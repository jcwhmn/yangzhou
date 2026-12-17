#!/usr/bin/env node
// 取下一个空闲 spec 编号 —— 扫 docs/spec 全部子目录(2026-12-18 起 spec 按 sprint 分目录)。
// 用法:node script/spec-next.mjs  → 打印 4 位号(如 0336)
// 为什么需要:旧口径「ls docs/spec | tail -3」在分目录后失效,且并行线曾多次取到同号(0290/0291/…/0334 共 12 组撞号)。
import { readdirSync, statSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const SPEC_DIR = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "docs", "spec");

/** 递归收集编号(文件名前缀 4 位数字);返回升序去重列表。 */
export function collectNumbers(dir = SPEC_DIR) {
  const nums = [];
  for (const entry of readdirSync(dir)) {
    const full = path.join(dir, entry);
    if (statSync(full).isDirectory()) {
      nums.push(...collectNumbers(full));
      continue;
    }
    const m = /^(\d{4})-/.exec(entry);
    if (m) nums.push(Number(m[1]));
  }
  return [...new Set(nums)].sort((a, b) => a - b);
}

export function nextNumber(dir = SPEC_DIR) {
  const nums = collectNumbers(dir);
  return String((nums.at(-1) ?? 0) + 1).padStart(4, "0");
}

if (process.argv[1] && import.meta.url === new URL(`file:///${process.argv[1].replace(/\\/g, "/")}`).href) {
  console.log(nextNumber());
}