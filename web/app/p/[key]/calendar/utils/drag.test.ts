// YPJ-516(spec 0302 §2.6):拖拽纯函数。落点三口径、平移双日期/start-only、坏值。
import { describe, expect, it } from "vitest";
import { buildMovePatch, dropDateTime, localStamp } from "./drag";

describe("localStamp", () => {
  it("本地串 YYYY-MM-DDTHH:mm(分钟精度,不 toISOString)", () => {
    expect(localStamp(new Date(2026, 11, 17, 9, 30))).toBe("2026-12-17T09:30");
  });
});

describe("dropDateTime", () => {
  it("月格 = 当天 workdayStart", () => {
    expect(dropDateTime("2026-12-17", null, "09:00").getTime()).toBe(
      new Date(2026, 11, 17, 9, 0).getTime(),
    );
  });
  it("wall 项目 workdayStart 00:00 = 整 0 点行", () => {
    expect(dropDateTime("2026-12-17", null, "00:00").getTime()).toBe(
      new Date(2026, 11, 17, 0, 0).getTime(),
    );
  });
  it("小时格 = 所点整点 HH:00(workdayStart 不参与)", () => {
    expect(dropDateTime("2026-12-17", 14, "09:00").getTime()).toBe(
      new Date(2026, 11, 17, 14, 0).getTime(),
    );
  });
});

describe("buildMovePatch", () => {
  it("双日期:start/due 同移保持时长,两值都发", () => {
    const patch = buildMovePatch(
      { startDate: "2026-12-10T09:00", dueDate: "2026-12-12T18:00" },
      new Date(2026, 11, 17, 9, 0), // Δ = +7 天
    );
    expect(patch).toEqual({
      startDate: "2026-12-17T09:00",
      dueDate: "2026-12-19T18:00",
    });
  });
  it("周视图小时 Δ:due 同加 4 小时(SRS §6.5 due′=start′+原时长)", () => {
    const patch = buildMovePatch(
      { startDate: "2026-12-15T11:00", dueDate: "2026-12-18T00:00" },
      new Date(2026, 11, 15, 15, 0),
    );
    expect(patch).toEqual({
      startDate: "2026-12-15T15:00",
      dueDate: "2026-12-18T04:00",
    });
  });
  it("start-only:只发 startDate,不带 due(0302 §1.3 ②)", () => {
    expect(
      buildMovePatch(
        { startDate: "2026-12-10T09:00", dueDate: null },
        new Date(2026, 11, 17, 9, 0),
      ),
    ).toEqual({ startDate: "2026-12-17T09:00" });
  });
  it("start 缺失/坏值 → null(不产生载荷)", () => {
    expect(
      buildMovePatch({ startDate: null, dueDate: null }, new Date()),
    ).toBeNull();
    expect(
      buildMovePatch({ startDate: "bad", dueDate: null }, new Date()),
    ).toBeNull();
  });
  it("due 坏值 → 只发 start(不因 due 坏挡平移)", () => {
    expect(
      buildMovePatch(
        { startDate: "2026-12-10T09:00", dueDate: "bad" },
        new Date(2026, 11, 10, 9, 0),
      ),
    ).toEqual({ startDate: "2026-12-10T09:00" });
  });
});
