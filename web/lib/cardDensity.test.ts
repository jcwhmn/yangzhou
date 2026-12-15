import { describe, expect, it } from "vitest";

import {
  abbrevGroupName,
  cardDateLabel,
  glyphCount,
  overdueDays,
  shortNumber,
} from "./cardDensity";

/** spec 0307(YPJ-521):卡面密度纯函数。 */
describe("shortNumber", () => {
  it("CD1:同项目号剥前缀", () => {
    expect(shortNumber("YPJ-521", "YPJ")).toBe("521");
    expect(shortNumber("CHE-7", "CHE")).toBe("7");
  });

  it("CD2:前缀不符/无前缀原样(跨项目号不猜)", () => {
    expect(shortNumber("CHE-7", "YPJ")).toBe("CHE-7");
    expect(shortNumber("521", "YPJ")).toBe("521");
    expect(shortNumber("YPJX-1", "YPJ")).toBe("YPJX-1");
  });
});

describe("overdueDays", () => {
  const now = new Date(2026, 11, 20); // 2026-12-20 本地日

  it("CD3:过期 3 天 → 3", () => {
    expect(overdueDays("2026-12-17", now)).toBe(3);
    expect(overdueDays("2026-12-17T23:00", now)).toBe(3);
  });

  it("CD4:当天/未来/无日期/坏值 → null(不出超期段)", () => {
    expect(overdueDays("2026-12-20", now)).toBeNull();
    expect(overdueDays("2026-12-25", now)).toBeNull();
    expect(overdueDays(null, now)).toBeNull();
    expect(overdueDays("bad-date", now)).toBeNull();
  });
});

describe("glyphCount", () => {
  it("CD5:>0 给数字,零/负给空串", () => {
    expect(glyphCount(3)).toBe("3");
    expect(glyphCount(0)).toBe("");
    expect(glyphCount(-1)).toBe("");
  });
});

describe("abbrevGroupName", () => {
  it("CD6:首个 token 含数字 → 用它(本项目 V 系列命名)", () => {
    expect(abbrevGroupName("V39 插队缓冲区")).toBe("V39");
    expect(abbrevGroupName("V15-V17")).toBe("V15-V17");
    expect(abbrevGroupName("V37 Calendar视图")).toBe("V37");
  });

  it("CD7:首 token 无数字 → 原样(避免 Sprint 1/Sprint 2 撞名)", () => {
    expect(abbrevGroupName("Sprint 2-1")).toBe("Sprint 2-1");
    expect(abbrevGroupName("甘特图2")).toBe("甘特图2");
  });

  it("CD8:空/空白 → 空串", () => {
    expect(abbrevGroupName(null)).toBe("");
    expect(abbrevGroupName("   ")).toBe("");
  });
});

describe("cardDateLabel", () => {
  const now = new Date(2026, 11, 20);

  it("CD9:同年 → MM/DD,跨年 → YY/MM/DD", () => {
    expect(cardDateLabel("2026-12-26", now)).toBe("12/26");
    expect(cardDateLabel("2025-12-26", now)).toBe("25/12/26");
    expect(cardDateLabel("2026-01-05T14:00", now)).toBe("01/05");
  });

  it("CD10:无/坏值 → 空串", () => {
    expect(cardDateLabel(null, now)).toBe("");
    expect(cardDateLabel("bad", now)).toBe("");
  });
});
