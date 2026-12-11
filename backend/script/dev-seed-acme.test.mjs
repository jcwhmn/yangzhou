#!/usr/bin/env node
// dev-seed-acme 纯函数测试(node --test;不连库、不发请求)。
import test from "node:test";
import assert from "node:assert/strict";
import {
  assertDevTarget,
  day,
  localStamp,
  parseArgs,
  pickByName,
  ATTRIBUTES,
  ITEMS,
  MEMBERS,
  SELF_CAPS,
  SPRINTS,
} from "./dev-seed-acme.mjs";

test("day():相对今天偏移跨月/跨年不越界", () => {
  const today = new Date(2026, 11, 28); // 2026-12-28
  assert.equal(day(today, 0), "2026-12-28");
  assert.equal(day(today, 7), "2027-01-04");
  assert.equal(day(today, -7), "2026-12-21");
});

test("localStamp():本地时刻 → 带时区的 ISO-8601(回读仍是同一天同一时刻)", () => {
  const s = localStamp(new Date(2026, 0, 5), -1, "09:30");
  assert.match(s, /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
  const back = new Date(s);
  assert.equal(day(back, 0), "2026-01-04");
  assert.equal(`${back.getHours()}:${String(back.getMinutes()).padStart(2, "0")}`, "9:30");
});

test("assertDevTarget():只放行 localhost/127.0.0.1:8081", () => {
  assert.doesNotThrow(() => assertDevTarget("http://localhost:8081"));
  assert.doesNotThrow(() => assertDevTarget("http://127.0.0.1:8081"));
  assert.throws(() => assertDevTarget("http://localhost:8080"), /拒绝目标/);
  assert.throws(() => assertDevTarget("http://localhost:8082"), /拒绝目标/);
  assert.throws(() => assertDevTarget("https://example.com:8081"), /拒绝目标/);
  assert.throws(() => assertDevTarget("not-a-url"), /合法 URL/);
});

test("pickByName():按名字复用已有行,缺失返回 null", () => {
  const rows = [{ name: "后端开发", kind: "skill" }];
  assert.equal(pickByName(rows, "name", "后端开发").kind, "skill");
  assert.equal(pickByName(rows, "name", "前端开发"), null);
});

test("词表形状:名字唯一,label 不分级,skill 分级", () => {
  const names = ATTRIBUTES.map((a) => a.name);
  assert.equal(new Set(names).size, names.length);
  for (const a of ATTRIBUTES) {
    if (a.kind === "label") assert.equal(a.leveled, false);
  }
  assert.equal(ATTRIBUTES.filter((a) => a.kind === "skill" && a.leveled).length, 4);
});

test("成员等级都在 1–4 或未评级(null)", () => {
  const all = [...MEMBERS.flatMap((m) => Object.values(m.caps)), ...Object.values(SELF_CAPS)];
  for (const level of all) assert.ok(level === null || (level >= 1 && level <= 4), `非法等级 ${level}`);
});

test("item 计划表自洽:父键存在、需求引用词表、判定三态可覆盖", () => {
  const keys = new Set(ITEMS.map((i) => i.key));
  const attrNames = new Set(ATTRIBUTES.map((a) => a.name));
  for (const it of ITEMS) {
    if (it.parent) assert.ok(keys.has(it.parent), `父键不存在:${it.parent}`);
    for (const [attr] of it.req) assert.ok(attrNames.has(attr), `需求引用未定义词表:${attr}`);
    assert.ok(it.due >= it.start, `${it.key} 起止倒挂`);
  }
  // 对 SELF_CAPS 逐条判定:至少各出现一次 有余 / 差 N 级 / 未评级 / 缺能力
  const verdicts = new Set();
  for (const it of ITEMS) {
    for (const [attr, minLevel] of it.req) {
      const actual = Object.hasOwn(SELF_CAPS, attr) ? SELF_CAPS[attr] : undefined;
      if (actual === undefined) verdicts.add("missing");
      else if (minLevel === null) verdicts.add("satisfied");
      else if (actual === null) verdicts.add("unrated");
      else if (actual > minLevel) verdicts.add("surplus");
      else if (actual === minLevel) verdicts.add("satisfied");
      else verdicts.add("gap");
    }
  }
  assert.deepEqual([...verdicts].sort(), ["gap", "missing", "satisfied", "surplus", "unrated"]);
});

test("迭代成员都在 item 计划表里,且迭代 1 有且仅有一个 Done", () => {
  const byKey = new Map(ITEMS.map((i) => [i.key, i]));
  for (const s of SPRINTS) for (const k of s.members) assert.ok(byKey.has(k), `迭代成员不存在:${k}`);
  const doneInSprint1 = SPRINTS[0].members.filter((k) => byKey.get(k).status === "Done");
  assert.equal(doneInSprint1.length, 1);
});

test("parseArgs():缺省 dev 8081 / 今日,--today 覆盖", () => {
  const def = parseArgs(["node", "x"]);
  assert.equal(def.server, "http://localhost:8081");
  const fixed = parseArgs(["node", "x", "--today", "2026-03-01"]);
  assert.equal(day(fixed.today, 0), "2026-03-01");
  assert.throws(() => parseArgs(["node", "x", "--nope"]), /未知参数/);
});