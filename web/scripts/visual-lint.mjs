#!/usr/bin/env node
// visual-lint(YPJ-434):禁止在令牌出口之外写裸色值/裸字号,把「视觉一致性」从靠人记变成机器拦。
// 规则:web 源码里只允许两个文件出现裸 `#rrggbb` —— lib/tokens.ts(设计令牌)与
// gantt/statusTint.ts(甘特行底色 = SRS §3.2 真值表,属领域语义,用户 2026-12-12 拍板不搬)。
// 字号:`fontSize: <数字>` 形式(sx 里的像素值)一律禁;`fontSize="small"` 是 MUI 枚举,不算。
// 用法:node scripts/visual-lint.mjs [--root <web 目录>]  退出码 1 = 有违规。
import { readdirSync, readFileSync, statSync } from "node:fs";
import path from "node:path";
import process from "node:process";
import { fileURLToPath } from "node:url";

export const WHITELIST = ["lib/tokens.ts", "app/p/[key]/gantt/statusTint.ts"];

// 字号规则暂关:存量 15 处裸 fontSize 归 YPJ-457(typography scale);该票落地时置 true 并清完存量。
// shortcut: 字号规则与色值规则分两步启用,457 开号;若 457 长期不做,色值守卫仍在生效
const RULES = { hex: true, fontSize: false };

const HEX = /#[0-9a-fA-F]{6}\b/g;
const BARE_FONT_SIZE = /fontSize:\s*[0-9.]+/g;
// 测试文件不扫:断言里本来就要写死色值
const isTest = (rel) => /\.(test|spec)\.[tj]sx?$/.test(rel);

/** 扫一个根目录 → 违规行数组。纯函数便于单测。 */
export function lintText(relPath, text, whitelist = WHITELIST, rules = RULES) {
  if (whitelist.includes(relPath) || isTest(relPath)) return [];
  const out = [];
  text.split(/\r?\n/).forEach((line, i) => {
    if (rules.hex) {
      for (const m of line.matchAll(HEX)) {
        out.push({ file: relPath, line: i + 1, kind: "裸色值", found: m[0] });
      }
    }
    if (rules.fontSize) {
      for (const m of line.matchAll(BARE_FONT_SIZE)) {
        out.push({ file: relPath, line: i + 1, kind: "裸字号", found: m[0] });
      }
    }
  });
  return out;
}

export function lintTree(root, whitelist = WHITELIST, rules = RULES) {
  const violations = [];
  const walk = (dir) => {
    for (const e of readdirSync(dir)) {
      if (e === "node_modules" || e.startsWith(".")) continue;
      const abs = path.join(dir, e);
      if (statSync(abs).isDirectory()) walk(abs);
      else if (/\.(ts|tsx)$/.test(e)) {
        const rel = path.relative(root, abs).replace(/\\/g, "/");
        violations.push(
          ...lintText(rel, readFileSync(abs, "utf8"), whitelist, rules),
        );
      }
    }
  };
  for (const sub of ["app", "components", "lib"]) walk(path.join(root, sub));
  return violations;
}

function main(argv) {
  const rootIdx = argv.indexOf("--root");
  // 缺省 = 本脚本所在 web 目录(与 CI/本机 cwd 无关)
  const root =
    rootIdx >= 0
      ? argv[rootIdx + 1]
      : fileURLToPath(new URL("..", import.meta.url));
  const violations = lintTree(root);
  if (violations.length === 0) {
    console.log("visual-lint: 0 违规 ✓");
    return 0;
  }
  console.error(
    `visual-lint: ${violations.length} 处违规(裸值只许出现在 ${WHITELIST.join(" / ")})`,
  );
  for (const v of violations) {
    console.error(`  ${v.file}:${v.line} ${v.kind} ${v.found}`);
  }
  return 1;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = main(process.argv.slice(2));
}
