import { describe, expect, it } from "vitest";
import { ganttRow as row } from "../fixtures";
import { groupRowsByAssignee } from "./assigneeGrouping";

describe("groupRowsByAssignee(YPJ-213 spec 0414 T1)", () => {
  it("按负责人分组:命名 localeCompare 升序、组内保持输入序、未指派置尾", () => {
    const b1 = row({ itemId: "b1", number: "YPJ-1", assigneeName: "Bob" });
    const a1 = row({ itemId: "a1", number: "YPJ-2", assigneeName: "Alice" });
    const u1 = row({ itemId: "u1", number: "YPJ-3", assigneeName: null });
    const b2 = row({ itemId: "b2", number: "YPJ-4", assigneeName: "Bob" });
    const u2 = row({ itemId: "u2", number: "YPJ-5", assigneeName: "" });

    const lanes = groupRowsByAssignee([b1, a1, u1, b2, u2]);

    expect(lanes.map((l) => l.assignee)).toEqual(["Alice", "Bob", null]);
    expect(lanes[0].rows.map((r) => r.itemId)).toEqual(["a1"]);
    expect(lanes[1].rows.map((r) => r.itemId)).toEqual(["b1", "b2"]);
    expect(lanes[2].rows.map((r) => r.itemId)).toEqual(["u1", "u2"]);
  });

  it("全部无负责人 → 仅未指派组", () => {
    const lanes = groupRowsByAssignee([
      row({ itemId: "u1", assigneeName: null }),
      row({ itemId: "u2", assigneeName: "" }),
    ]);
    expect(lanes).toEqual([
      {
        assignee: null,
        rows: [
          row({ itemId: "u1", assigneeName: null }),
          row({ itemId: "u2", assigneeName: "" }),
        ],
      },
    ]);
  });

  it("空输入 → 空组列表(不产出空组)", () => {
    expect(groupRowsByAssignee([])).toEqual([]);
  });

  it("无未指派行时不产出未指派组", () => {
    const lanes = groupRowsByAssignee([
      row({ itemId: "a1", assigneeName: "Alice" }),
    ]);
    expect(lanes.map((l) => l.assignee)).toEqual(["Alice"]);
  });
});
