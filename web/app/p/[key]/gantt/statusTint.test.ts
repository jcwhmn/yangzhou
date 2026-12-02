import { describe, expect, it } from "vitest";

import { activeTierMap, statusTint, TINT } from "./statusTint";

describe("activeTierMap", () => {
  it("按 position 升序映射 0..n-1(乱序输入)", () => {
    const m = activeTierMap([
      { name: "联调", position: 30 },
      { name: "开发", position: 10 },
      { name: "评审", position: 20 },
    ]);
    expect([...m.entries()]).toEqual([
      ["开发", 0],
      ["评审", 1],
      ["联调", 2],
    ]);
  });

  it("空数组 → 空 Map", () => {
    expect(activeTierMap([]).size).toBe(0);
  });

  it("不改入参顺序", () => {
    const input = [
      { name: "b", position: 2 },
      { name: "a", position: 1 },
    ];
    activeTierMap(input);
    expect(input.map((s) => s.name)).toEqual(["b", "a"]);
  });
});

describe("statusTint(SRS §3.2)", () => {
  it("START 固定灰蓝", () => {
    expect(statusTint("START", null, 0)).toBe("#EEF2F6");
  });

  it("FINAL 固定淡绿", () => {
    expect(statusTint("FINAL", null, 0)).toBe("#E7F5EC");
  });

  it("单 ACTIVE 状态只有档 0", () => {
    expect(statusTint("ACTIVE", 0, 1)).toBe(TINT.ACTIVE[0]);
  });

  it("n=2:档位 0/2", () => {
    expect(statusTint("ACTIVE", 0, 2)).toBe(TINT.ACTIVE[0]);
    expect(statusTint("ACTIVE", 1, 2)).toBe(TINT.ACTIVE[2]);
  });

  it("n=3:档位 0/1/3", () => {
    expect([0, 1, 2].map((t) => statusTint("ACTIVE", t, 3))).toEqual([
      TINT.ACTIVE[0],
      TINT.ACTIVE[1],
      TINT.ACTIVE[3],
    ]);
  });

  it("n=5:一档一色 0..4", () => {
    expect([0, 1, 2, 3, 4].map((t) => statusTint("ACTIVE", t, 5))).toEqual(
      TINT.ACTIVE,
    );
  });

  it("n>5:尾部同色封顶在档 4", () => {
    expect(statusTint("ACTIVE", 7, 8)).toBe(TINT.ACTIVE[4]);
    expect(statusTint("ACTIVE", 9, 10)).toBe(TINT.ACTIVE[4]);
    expect(statusTint("ACTIVE", 5, 8)).toBe(TINT.ACTIVE[3]);
  });

  it("ACTIVE 但 tier 为 null → 透明", () => {
    expect(statusTint("ACTIVE", null, 3)).toBeNull();
  });

  it("ACTIVE 但 activeCount 为 0 → 透明", () => {
    expect(statusTint("ACTIVE", 0, 0)).toBeNull();
  });

  it("未知 statusType → 透明", () => {
    expect(statusTint("UNKNOWN", 0, 3)).toBeNull();
    expect(statusTint("active", 0, 3)).toBeNull();
  });

  it("statusType 为 null(父行/非 item 行)→ 透明", () => {
    expect(statusTint(null, 0, 3)).toBeNull();
  });
});
