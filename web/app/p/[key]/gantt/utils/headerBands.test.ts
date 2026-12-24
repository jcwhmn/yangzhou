import { describe, expect, it } from "vitest";
import type { Tick } from "../types";
import { headerBands } from "./headerBands";

const tick = (x: number, key = `t${x}`): Tick => ({ x, label: key, key });

describe("headerBands(spec 0418)", () => {
  it("无刻度 → 空", () => {
    expect(headerBands([])).toEqual([]);
  });

  it("仅 x=0 刻度 → 单段整行铺灰", () => {
    expect(headerBands([tick(0)])).toEqual([
      { key: "b0", left: 0, right: null, shaded: true },
    ]);
  });

  it("两个刻度 → [0,10] 灰 / [10,20] 透 / [20,末] 灰", () => {
    expect(headerBands([tick(10), tick(20)])).toEqual([
      { key: "b0", left: 0, right: 10, shaded: true },
      { key: "b1", left: 10, right: 20, shaded: false },
      { key: "b2", left: 20, right: null, shaded: true },
    ]);
  });

  it("负 x 钳 0、重复去重、乱序排序", () => {
    expect(headerBands([tick(20), tick(-5), tick(0), tick(20)])).toEqual([
      { key: "b0", left: 0, right: 20, shaded: true },
      { key: "b1", left: 20, right: null, shaded: false },
    ]);
  });

  it("三段以上严格交替(shaded = 偶数段)", () => {
    const bands = headerBands([tick(5), tick(10), tick(15)]);
    expect(bands.map((b) => b.shaded)).toEqual([true, false, true, false]);
  });
});
