// 手工用例工具自检:node --test scripts/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { loadCases, mdToHtml, parseCase, renderHtml, renderMd } from './manual-cases.mjs';

const raw = `---
item: YPJ-999
spec: 0999
date: 2026-12-04
tags: [前端, e2e]
---

# 标题一

- [x] 做完的
- [ ] 没做的

| 列 | 值 |
|---|---|
| a | b |
`;

test('parseCase 拆头/标题/正文/tags', () => {
  const c = parseCase('t.md', raw);
  assert.equal(c.item, 'YPJ-999');
  assert.equal(c.spec, '0999');
  assert.equal(c.date, '2026-12-04');
  assert.deepEqual(c.tags, ['前端', 'e2e']);
  assert.equal(c.title, '标题一');
  assert.match(c.text, /没做的/);
});

test('parseCase 缺 item 或 front matter 直接抛', () => {
  assert.throws(() => parseCase('t.md', '# 无头\n'), /front matter/);
  assert.throws(() => parseCase('t.md', '---\ndate: 2026-01-01\n---\n# t\n'), /缺 item/);
});

test('tags 缺省按关键词推断', () => {
  const c = parseCase('t.md', '---\nitem: YPJ-1\ndate: 2026-12-04\n---\n# 甘特页 e2e 断言\n\n- [ ] x\n');
  assert.deepEqual(c.tags, ['甘特', 'e2e']);
});

test('mdToHtml:勾选框按 [x] 置 checked', () => {
  const html = mdToHtml('- [x] 做完\n- [ ] 没做');
  assert.match(html, /<input type="checkbox" disabled checked>/);
  assert.match(html, /<input type="checkbox" disabled>/);
});

test('mdToHtml:表格与行内码,HTML 被转义', () => {
  const html = mdToHtml('| a | b |\n|---|---|\n| `x` | <y> |');
  assert.match(html, /<th>a<\/th>/);
  assert.match(html, /<td><code>x<\/code><\/td>/);
  assert.match(html, /&lt;y&gt;/);
});

test('mdToHtml:围栏代码不渲染内部标记', () => {
  const html = mdToHtml('```\n**不加粗**\n```');
  assert.match(html, /<pre><code>\n\*\*不加粗\*\*\n<\/code><\/pre>/);
});

test('真实目录:55 票、字段齐全、按日期有序', () => {
  const cases = loadCases();
  assert.ok(cases.length >= 55, `实际 ${cases.length}`);
  for (const c of cases) {
    assert.match(c.item, /^YPJ-\d+$/, c.file);
    assert.match(c.date, /^\d{4}-\d{2}-\d{2}$/, c.file);
    assert.ok(c.tags.length > 0, c.file);
    assert.ok(c.text.length > 0, c.file);
  }
  const keys = cases.map((c) => c.date + c.item);
  assert.deepEqual(keys, [...keys].sort());
});

test('renderMd/renderHtml 覆盖全票且可跳转', () => {
  const cases = loadCases();
  const md = renderMd(cases, '# 头');
  const html = renderHtml(cases, '# 头');
  assert.equal((html.match(/<section /g) || []).length, cases.length);
  assert.equal((html.match(/<li data-tags/g) || []).length, cases.length);
  for (const c of cases) {
    assert.ok(md.includes(`## ${c.item} `), c.item);
    assert.ok(html.includes(`id="${c.item}"`), c.item);
  }
});