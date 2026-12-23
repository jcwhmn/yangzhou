import { describe, expect, it } from "vitest";
import { lineDiff, markdownKind } from "./diffLines";

// spec 0402(YPJ-634)用例矩阵:全等/纯增/纯删/混合/表格同 kind 对齐/空串
describe("markdownKind", () => {
  it("识别标题/列表/表格/引用/围栏/其他", () => {
    expect(markdownKind("# 标题")).toBe("h");
    expect(markdownKind("- 列表")).toBe("list");
    expect(markdownKind("1. 有序")).toBe("list");
    expect(markdownKind("| a | b |")).toBe("table");
    expect(markdownKind("> 引用")).toBe("quote");
    expect(markdownKind("```")).toBe("fence");
    expect(markdownKind("普通段落")).toBe("other");
  });
});

describe("lineDiff", () => {
  it("全等 → 全 same,±0", () => {
    const r = lineDiff("a\nb", "a\nb");
    expect(r.lines.every((l) => l.type === "same")).toBe(true);
    expect(r.added).toBe(0);
    expect(r.removed).toBe(0);
  });

  it("纯新增 → 全 add", () => {
    const r = lineDiff("", "x\ny");
    expect(r.added).toBe(2);
    expect(r.removed).toBe(0);
    expect(r.lines.every((l) => l.type === "add")).toBe(true);
  });

  it("纯删除 → 全 del(null 老值同空串)", () => {
    const r = lineDiff("x\ny", "");
    expect(r.added).toBe(0);
    expect(r.removed).toBe(2);
    expect(r.lines.every((l) => l.type === "del")).toBe(true);
  });

  it("混合:未变行 same,改动行 del+add 相邻", () => {
    const r = lineDiff("标题\n旧内容\n尾", "标题\n新内容\n尾");
    expect(r.lines.map((l) => l.type)).toEqual(["same", "del", "add", "same"]);
    expect(r.added).toBe(1);
    expect(r.removed).toBe(1);
  });

  it("表格行同 kind 对齐:表格改动不吞掉未变表格行", () => {
    const r = lineDiff(
      "| a | b |\n| 1 | 2 |\n| 3 | 4 |",
      "| a | b |\n| 9 | 9 |\n| 3 | 4 |",
    );
    expect(r.lines.map((l) => l.type)).toEqual(["same", "del", "add", "same"]);
  });

  it("同 kind 不同内容 → del/add 而非 same", () => {
    const r = lineDiff("- 旧项", "- 新项");
    expect(r.lines.map((l) => l.type)).toEqual(["del", "add"]);
    expect(r.lines.every((l) => l.text !== "- 旧项" || l.type === "del")).toBe(
      true,
    );
  });
});
