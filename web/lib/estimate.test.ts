import { describe, expect, it } from "vitest";

import {
  estimateHours,
  estimateText,
  resolveDefaultEstimate,
  type EstimateScale,
} from "./estimate";

const mScale: EstimateScale = { key: "m", label: "M", value: 3, unit: "day" };

describe("estimateText", () => {
  it("拼接数值与中文单位", () => {
    expect(estimateText(5, "day")).toBe("5天");
    expect(estimateText(2.5, "hour")).toBe("2.5小时");
    expect(estimateText(1, "week")).toBe("1周");
  });

  it("0 不被当成空值", () => {
    expect(estimateText(0, "day")).toBe("0天");
  });

  it("未知单位原样回落", () => {
    expect(estimateText(4, "month")).toBe("4month");
  });

  it("缺值或单位返回空串", () => {
    expect(estimateText(null, "day")).toBe("");
    expect(estimateText(5, null)).toBe("");
    expect(estimateText(undefined, undefined)).toBe("");
  });
});

describe("resolveDefaultEstimate", () => {
  it("显式缺省值优先于刻度", () => {
    expect(resolveDefaultEstimate([mScale], 5, "hour")).toEqual({
      value: 5,
      unit: "hour",
    });
    expect(resolveDefaultEstimate([mScale], "2", null)).toEqual({
      value: 2,
      unit: "day",
    });
  });

  it("无显式值时取 m 档", () => {
    expect(resolveDefaultEstimate([mScale])).toEqual({
      value: 3,
      unit: "day",
    });
  });

  it("无 m 档回退 5 day", () => {
    expect(resolveDefaultEstimate([])).toEqual({ value: 5, unit: "day" });
  });

  it("缺省值 0 不被落下", () => {
    expect(resolveDefaultEstimate([mScale], 0).value).toBe(0);
  });
});

describe("estimateHours", () => {
  it("按 1day=8h、1week=40h 折算", () => {
    expect(estimateHours(5, "hour")).toBe(5);
    expect(estimateHours(1, "day")).toBe(8);
    expect(estimateHours(2, "week")).toBe(80);
  });

  it("0 是有效数值", () => {
    expect(estimateHours(0, "day")).toBe(0);
  });

  it("缺值或单位返回 null", () => {
    expect(estimateHours(null, "day")).toBeNull();
    expect(estimateHours(3, null)).toBeNull();
  });

  it("未知单位走兜底 40(当前口径:非 hour/day 即 week 倍率)", () => {
    expect(estimateHours(1, "month")).toBe(40);
  });
});
