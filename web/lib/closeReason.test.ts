import { describe, expect, it } from "vitest";

import { CLOSE_REASONS, shouldAsk } from "./closeReason";

describe("CLOSE_REASONS", () => {
  it("与后端 CHECK 白名单逐字一致", () => {
    expect(CLOSE_REASONS).toEqual([
      "done",
      "wontfix",
      "expired",
      "duplicate",
      "superseded",
    ]);
  });
});

describe("shouldAsk", () => {
  const statuses = [
    { requireCloseReason: true, name: "In Review" },
    { requireCloseReason: false, name: "Done" },
  ];

  it("源状态要求理由且目标是终态 → 弹窗", () => {
    expect(shouldAsk(statuses, "In Review", { statusType: "FINAL" })).toBe(
      true,
    );
  });

  it("源状态不要求理由 → 不弹", () => {
    expect(shouldAsk(statuses, "Done", { statusType: "FINAL" })).toBe(false);
  });

  it("目标非终态 → 不弹(大小写敏感)", () => {
    expect(shouldAsk(statuses, "In Review", { statusType: "final" })).toBe(
      false,
    );
    expect(shouldAsk(statuses, "In Review", { statusType: "ACTIVE" })).toBe(
      false,
    );
  });

  it("源状态缺失 → 不弹", () => {
    expect(shouldAsk(statuses, "Unknown", { statusType: "FINAL" })).toBe(false);
  });

  it("空状态集 → 不弹", () => {
    expect(shouldAsk([], "In Review", { statusType: "FINAL" })).toBe(false);
  });
});
