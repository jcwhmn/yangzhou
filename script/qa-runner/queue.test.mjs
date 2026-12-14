// YPJ-481:queue 纯函数 —— spec 0292 §5 A/B。
import assert from "node:assert/strict";
import test from "node:test";
import { alreadyDone, buildQueue, qaEntryAt, resolveDeveloper, reworkCount } from "./queue.mjs";

const A = (kind, newValue, at, oldValue = null) => ({ kind, oldValue, newValue, createdAt: at });

test("qaEntryAt:取最近一次进入 QA 的时刻", () => {
  const acts = [
    A("status_changed", "QA", "2026-12-14T01:00:00Z"),
    A("status_changed", "QA", "2026-12-14T03:00:00Z"),
    A("status_changed", "In Progress", "2026-12-14T04:00:00Z"),
  ];
  assert.equal(qaEntryAt(acts, "QA"), "2026-12-14T03:00:00Z");
});

test("qaEntryAt:无 QA 历史 → null(不猜,跳过该票)", () => {
  assert.equal(qaEntryAt([A("status_changed", "In Review", "2026-12-14T01:00:00Z")], "QA"), null);
});

test("reworkCount:进入 QA 次数 >=2 即返工", () => {
  assert.equal(reworkCount([A("status_changed", "QA", "a")], "QA"), 1);
  assert.equal(reworkCount([A("status_changed", "QA", "a"), A("status_changed", "QA", "b")], "QA"), 2);
});

test("resolveDeveloper:票仍挂在开发名下 → 就是当前 assignee", () => {
  const members = [{ memberId: "m1", displayName: "老大" }];
  const r = resolveDeveloper({
    item: { assignee: "老大" },
    activities: [],
    members,
    qaMemberName: "QA Agent",
  });
  assert.deepEqual(r, { memberId: "m1", name: "老大" });
});

test("resolveDeveloper:已挂在 QA 名下 → 取最近一次交接的 oldValue", () => {
  const members = [
    { memberId: "m1", displayName: "老大" },
    { memberId: "m2", displayName: "老二" },
    { memberId: "qa", displayName: "QA Agent" },
  ];
  const acts = [
    A("reassigned", "QA Agent", "2026-12-14T01:00:00Z", "老大"),
    A("reassigned", "QA Agent", "2026-12-14T02:00:00Z", "老二"),
  ];
  const r = resolveDeveloper({ item: { assignee: "QA Agent" }, activities: acts, members, qaMemberName: "QA Agent" });
  assert.deepEqual(r, { memberId: "m2", name: "老二" });
});

test("resolveDeveloper:B5 查不到(无交接记录/显示名歧义)→ null", () => {
  const members = [
    { memberId: "a", displayName: "老王" },
    { memberId: "b", displayName: "老王" },
  ];
  assert.equal(resolveDeveloper({ item: { assignee: "QA Agent" }, activities: [], members, qaMemberName: "QA Agent" }), null);
  assert.equal(
    resolveDeveloper({ item: { assignee: "老王" }, activities: [], members, qaMemberName: "QA Agent" }),
    null,
    "同名多人 → 不猜",
  );
});

test("buildQueue:A4 返工票优先,同批按 QA 入口时刻升序", () => {
  const members = [{ memberId: "m1", displayName: "老大" }];
  const mk = (n, at, times) => ({
    item: { itemId: n, number: n, title: n, assignee: "老大", description: "" },
    detail: { gitRefs: [{ kind: "branch", ref: `feat/${n}` }] },
    activities: Array.from({ length: times }, (_, i) => A("status_changed", "QA", `${at}${i}`)),
  });
  const rows = buildQueue({
    entries: [mk("YPJ-2", "2026-12-14T01:00:0", 1), mk("YPJ-3", "2026-12-14T00:00:0", 2), mk("YPJ-1", "2026-12-14T02:00:0", 1)],
    members,
    qaMemberName: "QA Agent",
  });
  assert.deepEqual(rows.map((r) => r.number), ["YPJ-3", "YPJ-2", "YPJ-1"]);
  assert.equal(rows[0].rework, true);
  assert.equal(rows[1].branch, "feat/YPJ-2");
});

test("alreadyDone:A3 同 (itemId, 入口时刻) 已跑过 → 跳过;返工换时刻 → 重跑", () => {
  const state = { items: { i1: { qaEntryAt: "t1" } } };
  assert.equal(alreadyDone(state, { itemId: "i1", entryAt: "t1" }), true);
  assert.equal(alreadyDone(state, { itemId: "i1", entryAt: "t2" }), false);
  assert.equal(alreadyDone(state, { itemId: "i2", entryAt: "t1" }), false);
});