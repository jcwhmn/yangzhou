// visual-lint 单测(YPJ-434):规则 + 白名单 + 测试文件豁免 + 字号规则开关
import assert from "node:assert/strict";
import { test } from "node:test";

import { WHITELIST, lintText, lintTree } from "./visual-lint.mjs";

test("裸色值 → 违规,行号准确", () => {
  const v = lintText(
    "app/x.tsx",
    'const a = 1;\n<Box sx={{ color: "#ff0000" }} />',
  );
  assert.deepEqual(v, [
    { file: "app/x.tsx", line: 2, kind: "裸色值", found: "#ff0000" },
  ]);
});

test("白名单文件豁免(设计令牌 / 甘特行底色真值表)", () => {
  for (const f of WHITELIST) {
    assert.deepEqual(lintText(f, 'const T = { a: "#ff0000" };'), [], f);
  }
});

test("测试文件豁免(断言里本就要写死色值)", () => {
  assert.deepEqual(
    lintText("components/x.test.tsx", 'expect(c).toBe("#ff0000")'),
    [],
  );
  assert.deepEqual(
    lintText("app/p/x/gantt/statusTint.test.ts", 'const T = "#EEF2F6"'),
    [],
  );
});

test("字号规则缺省关闭(存量归 YPJ-457),开启后裸数字违规、MUI 枚举不违规", () => {
  const src = '<Box sx={{ fontSize: 13 }} />\n<SaveIcon fontSize="small" />';
  assert.deepEqual(lintText("app/x.tsx", src), []); // 缺省关
  const on = lintText("app/x.tsx", src, [], { hex: true, fontSize: true });
  assert.deepEqual(on, [
    { file: "app/x.tsx", line: 1, kind: "裸字号", found: "fontSize: 13" },
  ]);
});

test("真实代码库 0 违规(当前基线绿)", () => {
  assert.deepEqual(
    lintTree(new URL("..", import.meta.url).pathname.replace(/^\/(\w:)/, "$1")),
    [],
  );
});
