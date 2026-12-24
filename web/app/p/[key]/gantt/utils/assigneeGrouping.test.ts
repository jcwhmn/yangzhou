import { describe, expect, it } from "vitest";
import { ganttRow as row } from "../fixtures";
import {
  groupRowsByAssignee,
  laneOverloads,
  overloadIntervals,
} from "./assigneeGrouping";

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

// YPJ-213 spec 0414 T2:毫秒时间戳 = 本地日号×1e8 的确定性假轴(只比大小,不涉真日期)
const T = (day: number) => day * 100_000_000;

describe("overloadIntervals(YPJ-213 spec 0414 T2)", () => {
  it("两区间重叠 → 交集", () => {
    expect(
      overloadIntervals([
        [T(1), T(5)],
        [T(3), T(7)],
      ]),
    ).toEqual([[T(3), T(5)]]);
  });

  it("端点相接不算重叠 → 空", () => {
    expect(
      overloadIntervals([
        [T(1), T(5)],
        [T(5), T(9)],
      ]),
    ).toEqual([]);
  });

  it("三区间叠靠/包含 → 合并为连续段", () => {
    // 覆盖数:[1,3)=1,[3,7)≥2,7 后仅 [5,9]=1 → 最大连续段 = [3,7]
    expect(
      overloadIntervals([
        [T(1), T(5)],
        [T(3), T(7)],
        [T(5), T(9)],
      ]),
    ).toEqual([[T(3), T(7)]]);
  });

  it("多条不相邻 → 多段;结果按起点升序", () => {
    expect(
      overloadIntervals([
        [T(10), T(14)],
        [T(1), T(5)],
        [T(3), T(7)],
        [T(12), T(16)],
      ]),
    ).toEqual([
      [T(3), T(5)],
      [T(12), T(14)],
    ]);
  });

  it("零/负长度区间忽略;空输入 → []", () => {
    expect(
      overloadIntervals([
        [T(5), T(5)],
        [T(9), T(3)],
      ]),
    ).toEqual([]);
    expect(overloadIntervals([])).toEqual([]);
  });

  it("单区间无重叠 → []", () => {
    expect(overloadIntervals([[T(1), T(5)]])).toEqual([]);
  });

  it("laneOverloads:仅叶行计划条计入;ctx 透传 planSpanOf", () => {
    const kid = row({
      itemId: "p1",
      startDate: "2026-01-01",
      dueDate: "2026-01-09",
    });
    const a = row({
      itemId: "a1",
      startDate: "2026-01-01",
      dueDate: "2026-01-05",
    });
    const b = row({
      itemId: "b1",
      startDate: "2026-01-03",
      dueDate: "2026-01-07",
    });
    const ctx = { wd: null, pullDefault: null, borrowAnchorOf: () => null };
    const intervals = laneOverloads([kid, a, b], (r) => r.itemId === "p1", ctx);
    // date-only due 含当天末尾:Jan1→Jan6 与 Jan3→Jan8 的交集 = Jan3→Jan6
    expect(intervals).toEqual([
      [new Date(2026, 0, 3).getTime(), new Date(2026, 0, 6).getTime()],
    ]);
  });
});
