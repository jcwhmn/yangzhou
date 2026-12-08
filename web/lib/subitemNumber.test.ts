import { describe, expect, it } from "vitest";

import { matchNumber, numberPrefix, parseNumberInput } from "./subitemNumber";

describe("numberPrefix", () => {
  it("大写化项目 key", () => {
    expect(numberPrefix("rol116")).toBe("ROL116");
    expect(numberPrefix("ROL")).toBe("ROL");
  });
});

describe("parseNumberInput", () => {
  it("纯数字 → 补本项目前缀", () => {
    expect(parseNumberInput("1", "ROL116")).toEqual({
      state: "ok",
      number: "ROL116-1",
    });
  });

  it("小写带前缀 → 大写;trim", () => {
    expect(parseNumberInput(" rol116-1 ", "ROL116")).toEqual({
      state: "ok",
      number: "ROL116-1",
    });
  });

  it("空 → empty", () => {
    expect(parseNumberInput("", "P")).toEqual({ state: "empty" });
    expect(parseNumberInput("   ", "P")).toEqual({ state: "empty" });
  });

  it("带 - 但格式不符 → invalid", () => {
    expect(parseNumberInput("ROL116-", "ROL116").state).toBe("invalid");
    expect(parseNumberInput("ROL116-a", "ROL116").state).toBe("invalid");
    expect(parseNumberInput("ROL-1-2", "ROL116").state).toBe("invalid");
  });

  it("字母无 - → invalid", () => {
    expect(parseNumberInput("abc", "P").state).toBe("invalid");
  });

  it("他项目前缀合法(命中与否交 match)", () => {
    expect(parseNumberInput("ABC-12", "ROL116")).toEqual({
      state: "ok",
      number: "ABC-12",
    });
  });
});

describe("matchNumber", () => {
  const items = [
    { number: "ROL116-7", title: "甲" },
    { number: "ABC-1", title: "乙" },
  ];

  it("大小写不敏感命中", () => {
    expect(matchNumber(items, "rol116-7")?.title).toBe("甲");
    expect(matchNumber(items, "abc-1")?.title).toBe("乙");
  });

  it("未命中 → null", () => {
    expect(matchNumber(items, "ROL116-9")).toBeNull();
  });
});
