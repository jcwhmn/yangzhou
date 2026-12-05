import { describe, expect, it } from "vitest";

import { blockingChildren } from "./childDisposition";

const statuses = [
  { name: "To Do", statusType: "START" },
  { name: "In Progress", statusType: "ACTIVE" },
  { name: "Done", statusType: "FINAL" },
];

type Row = {
  itemId: string;
  parentItemId?: string | null;
  number: string;
  status: string;
};

function row(
  itemId: string,
  number: string,
  status: string,
  parentItemId?: string | null,
): Row {
  return { itemId, number, status, parentItemId };
}

describe("blockingChildren", () => {
  it("无子条目 → 空", () => {
    expect(
      blockingChildren([row("a", "YPJ-1", "To Do")], statuses, "a"),
    ).toEqual([]);
  });

  it("全终态子树不阻塞（Done 子留父下作历史）", () => {
    const items = [
      row("a", "YPJ-1", "To Do"),
      row("b", "YPJ-2", "Done", "a"),
      row("c", "YPJ-3", "Done", "b"),
    ];
    expect(blockingChildren(items, statuses, "a")).toEqual([]);
  });

  it("直接子未完成 → 阻塞，计数含自身", () => {
    const items = [
      row("a", "YPJ-1", "To Do"),
      row("b", "YPJ-2", "In Progress", "a"),
    ];
    const [hit] = blockingChildren(items, statuses, "a");
    expect(hit.item.itemId).toBe("b");
    expect(hit.openCount).toBe(1);
    expect(hit.subtreeCount).toBe(0);
  });

  it("孙辈开放 → 已完成的直接子也阻塞，随行计数含全部子条目", () => {
    const items = [
      row("a", "YPJ-1", "To Do"),
      row("b", "YPJ-2", "Done", "a"),
      row("c", "YPJ-3", "Done", "b"),
      row("d", "YPJ-4", "To Do", "b"),
    ];
    const [hit] = blockingChildren(items, statuses, "a");
    expect(hit.item.itemId).toBe("b");
    expect(hit.openCount).toBe(1);
    expect(hit.subtreeCount).toBe(2);
  });

  it("多层混合：只返回阻塞的直接子，按编号排序", () => {
    const items = [
      row("a", "YPJ-1", "To Do"),
      row("open", "YPJ-9", "To Do", "a"),
      row("done", "YPJ-2", "Done", "a"),
      row("grand", "YPJ-3", "To Do", "done"),
    ];
    expect(
      blockingChildren(items, statuses, "a").map((c) => c.item.itemId),
    ).toEqual(["done", "open"]);
  });
});
