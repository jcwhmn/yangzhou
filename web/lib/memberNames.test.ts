import { describe, expect, it } from "vitest";
import { disambiguateNames } from "./memberNames";

// YPJ-599:整名唯一原样,完全重名加序号
describe(disambiguateNames, () => {
  it("无重名——全部原样(唯一的成员不缩短)", () => {
    expect(disambiguateNames(["老大", "老二", "人工"])).toEqual([
      "老大",
      "老二",
      "人工",
    ]);
  });

  it("同首字不算重名——老大/老二各自原样", () => {
    expect(disambiguateNames(["老大", "老二"])).toEqual(["老大", "老二"]);
  });

  it("完全重名——按出现序加 1/2", () => {
    expect(disambiguateNames(["张三", "张三", "李四"])).toEqual([
      "张三1",
      "张三2",
      "李四",
    ]);
  });

  it("三个完全重名——序号连续", () => {
    expect(disambiguateNames(["A", "A", "A"])).toEqual(["A1", "A2", "A3"]);
  });

  it("空列表——空", () => {
    expect(disambiguateNames([])).toEqual([]);
  });
});
