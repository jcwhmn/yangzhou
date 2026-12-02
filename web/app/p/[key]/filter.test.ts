import { describe, expect, it } from "vitest";

import { applyFilter, parseFilter } from "./filter";

type Row = { assignee: string | null; blocked: boolean };
const rows: Row[] = [
  { assignee: "小王", blocked: false },
  { assignee: "小李", blocked: true },
  { assignee: null, blocked: false },
  { assignee: null, blocked: true },
];

describe("parseFilter(旧单值 → 新 JSON 数组兼容)", () => {
  it("null / 空串 → 全部", () => {
    expect(parseFilter(null)).toEqual([]);
    expect(parseFilter("")).toEqual([]);
  });

  it("旧哨兵 all → 全部", () => {
    expect(parseFilter("all")).toEqual([]);
  });

  it("旧单值 unassigned / blocked → 单元素", () => {
    expect(parseFilter("unassigned")).toEqual(["unassigned"]);
    expect(parseFilter("blocked")).toEqual(["blocked"]);
  });

  it("裸成员名 → 单元素", () => {
    expect(parseFilter("小王")).toEqual(["小王"]);
  });

  it("JSON 数组 → 原数组;空数组 → 空", () => {
    expect(parseFilter('["小王","小李"]')).toEqual(["小王", "小李"]);
    expect(parseFilter("[]")).toEqual([]);
  });

  it("不以 [ 开头的 JSON 按裸名处理(现状)", () => {
    expect(parseFilter('{"a":1}')).toEqual(['{"a":1}']);
  });

  it("坏 JSON → 空,不抛错", () => {
    expect(parseFilter("[")).toEqual([]);
    expect(parseFilter("[unquoted]")).toEqual([]);
  });
});

describe("applyFilter(看板 assignee 谓词,YPJ-277)", () => {
  it("空集 = 全部,返回原引用(不复制)", () => {
    expect(applyFilter(rows, [])).toBe(rows);
  });

  it("unassigned → 只留无负责人", () => {
    expect(applyFilter(rows, ["unassigned"])).toEqual([
      { assignee: null, blocked: false },
      { assignee: null, blocked: true },
    ]);
  });

  it("blocked → 只留阻塞", () => {
    expect(applyFilter(rows, ["blocked"])).toEqual([
      { assignee: "小李", blocked: true },
      { assignee: null, blocked: true },
    ]);
  });

  it("成员名 → 交集,排除无负责人行", () => {
    expect(applyFilter(rows, ["小王"])).toEqual([
      { assignee: "小王", blocked: false },
    ]);
  });

  it("多成员名按 OR", () => {
    expect(applyFilter(rows, ["小王", "小李"])).toHaveLength(2);
  });

  it("成员名无匹配 → 空", () => {
    expect(applyFilter(rows, ["查无此人"])).toEqual([]);
  });

  it("special 与成员名同给 → unassigned 优先(代码序兜底)", () => {
    expect(applyFilter(rows, ["unassigned", "小王"])).toHaveLength(2);
  });

  it("两个 special 同给 → unassigned 优先", () => {
    expect(applyFilter(rows, ["blocked", "unassigned"])).toHaveLength(2);
  });

  it("不改入参", () => {
    const before = rows.map((r) => r.assignee);
    applyFilter(rows, ["unassigned"]);
    expect(rows.map((r) => r.assignee)).toEqual(before);
  });
});
