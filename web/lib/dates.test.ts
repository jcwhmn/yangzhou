import { describe, expect, it } from "vitest";

import { fmtDate, fmtDateTime, parseLocal } from "./dates";

describe("fmtDate", () => {
  it("只保留 yyyy-MM-dd", () => {
    expect(fmtDate("2026-12-02T09:30:00")).toBe("2026-12-02");
    expect(fmtDate("2026-12-02")).toBe("2026-12-02");
  });

  it("空值返回空串", () => {
    expect(fmtDate(null)).toBe("");
    expect(fmtDate(undefined)).toBe("");
  });
});

describe("parseLocal", () => {
  it("date-only 补本地零点,不走 UTC", () => {
    const d = parseLocal("2026-12-02");
    expect(d.getFullYear()).toBe(2026);
    expect(d.getMonth()).toBe(11);
    expect(d.getDate()).toBe(2);
    expect(d.getHours()).toBe(0);
  });

  it("datetime 原样解析(本地墙钟)", () => {
    const d = parseLocal("2026-12-02T09:05:30");
    expect(d.getHours()).toBe(9);
    expect(d.getMinutes()).toBe(5);
    expect(d.getSeconds()).toBe(30);
  });

  it("非法输入得到 Invalid Date", () => {
    expect(Number.isNaN(+parseLocal("not-a-date"))).toBe(true);
  });
});

describe("fmtDateTime", () => {
  it("date-only 回退 00:00", () => {
    expect(fmtDateTime("2026-12-02")).toBe("2026-12-02 00:00");
  });

  it("裁剪秒并保留时分", () => {
    expect(fmtDateTime("2026-12-02T09:05:30")).toBe("2026-12-02 09:05");
  });

  it("月/日/时/分补零", () => {
    expect(fmtDateTime("2026-01-02T03:04")).toBe("2026-01-02 03:04");
  });

  it("非法输入原样返回", () => {
    expect(fmtDateTime("not-a-date")).toBe("not-a-date");
  });
});
