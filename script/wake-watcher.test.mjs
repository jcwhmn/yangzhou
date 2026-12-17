// YPJ-544(spec 0332):watcher 纯函数单测——幂等/消解/节流退避/唤醒语禁区。
import assert from "node:assert/strict";
import test from "node:test";
import {
  parseMailbox,
  pendingPings,
  pingsFromNotifications,
  resolvedIds,
  shouldWake,
  wakeText,
  baselineRows,
} from "./wake-watcher.mjs";

test("mailbox:坏行跳过不抛(半写容错)", () => {
  const rows = parseMailbox('{"id":"a"}\n{broken\n\n{"id":"b","resolved":true}');
  assert.equal(rows.length, 2);
  assert.deepEqual(resolvedIds(rows), new Set(["b"]));
});

test("幂等:同 notificationId 只 ping 一次;新通知 UUID = 新 ping", () => {
  const a = { notificationId: "u-1", number: "YPJ-9", kind: "status_changed", oldValue: "To Do", newValue: "QA", read: false };
  const first = pingsFromNotifications([a], []);
  assert.equal(first.length, 1);
  assert.equal(first[0].id, "notif:u-1");
  // 未消解再轮询 → 不重复
  assert.equal(pingsFromNotifications([a], first).length, 0);
  // 消解后同 id 也不复活(同一事件不重复叫)
  assert.equal(pingsFromNotifications([a], [...first, { id: first[0].id, resolved: true }]).length, 0);
  // 新事件(新 UUID)→ 新 ping
  const b = { ...a, notificationId: "u-2" };
  assert.equal(pingsFromNotifications([b], first).length, 1);
});

test("已读通知不产 ping", () => {
  const pings = pingsFromNotifications([{ number: "YPJ-9", kind: "assigned", read: true }], []);
  assert.equal(pings.length, 0);
});

test("summary 含票号/kind/状态变化", () => {
  const [p] = pingsFromNotifications(
    [{ notificationId: "u-s1", number: "YPJ-9", kind: "status_changed", oldValue: "To Do", newValue: "QA", read: false }],
    [],
  );
  assert.equal(p.summary, "YPJ-9 status_changed To Do→QA");
});

test("pending:多行合并去重,消解的不算 pending", () => {
  const rows = parseMailbox(
    '{"id":"a","summary":"x"}\n{"id":"a","summary":"x again"}\n{"id":"b"}\n{"id":"b","resolved":true}',
  );
  const pending = pendingPings(rows);
  assert.equal(pending.length, 1);
  assert.equal(pending[0].id, "a");
});

test("shouldWake:无 pending / 节流内 / 退避内 / 死信 → false", () => {
  const now = 1_000_000_000;
  assert.equal(shouldWake({ pendingCount: 0 }, now), false);
  assert.equal(shouldWake({ pendingCount: 1, lastWakeAt: now - 60_000 }, now), false); // 节流 5min 内
  assert.equal(shouldWake({ pendingCount: 1, lastWakeAt: now - 6 * 60_000 }, now), true);
  assert.equal(shouldWake({ pendingCount: 1, backoffUntilAt: now + 1 }, now), false);
  assert.equal(shouldWake({ pendingCount: 1, dead: true }, now), false);
});

test("summary 归一化:多行压单行、截 200", () => {
  const [p] = pingsFromNotifications(
    [{ notificationId: "u-s2", number: "YPJ-9", kind: "commented", oldValue: null, newValue: "[QA Runner] 验证通过\n- 分支:x\n- 摘要:y", read: false }],
    [],
  );
  assert.ok(!p.summary.includes("\n"));
  assert.ok(p.summary.length <= 200);
});

test("基线:存量未读全标记 resolved 且去重;之后新通知照常产 ping", () => {
  const unread = [
    { notificationId: "u-1", number: "YPJ-9", kind: "assigned", read: false },
    { notificationId: "u-1", number: "YPJ-9", kind: "assigned", read: false },
    { notificationId: "u-3", number: "YPJ-1", kind: "commented", read: false },
  ];
  const base = baselineRows(unread);
  assert.equal(base.length, 2);
  assert.ok(base.every((r) => r.resolved));
  // 新通知不在基线内 → 产 ping
  const fresh = pingsFromNotifications([{ notificationId: "u-9", number: "YPJ-2", kind: "assigned", read: false }], base);
  assert.equal(fresh.length, 1);
  // 基线内 id 不再产 ping
  assert.equal(pingsFromNotifications(unread, base).length, 0);
});

test("唤醒语:恒定禁区在,摘要行注入", () => {
  const text = wakeText("YPJ-9 status_changed");
  assert.match(text, /【唤醒】/);
  assert.match(text, /YPJ-9 status_changed/);
  assert.match(text, /禁区/);
  assert.match(text, /扫三张表/);
});
