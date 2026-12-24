import { describe, expect, it } from "vitest";

import { ganttRow as row } from "../fixtures";
import {
  dueFromJs,
  estimateHoursOf,
  hmToMin,
  offsetBadge,
  planSpanOf,
} from "./timeCalculations";

// spec 0215 §②:时刻一律本地 1 月构造(无 DST 切换),断言只比本地墙钟串,CI(UTC)与本地同值
const at = (y: number, m: number, d: number, h = 0, mi = 0) =>
  new Date(y, m - 1, d, h, mi).getTime();
const wall = (ms: number) => {
  const d = new Date(ms);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
};

const W = 540; // 09:00
const E = 1080; // 18:00
const due = (startT: number, hours: number, skip = false, ws = W, we = E) =>
  wall(dueFromJs(startT, hours, ws, we, skip));

describe("hmToMin", () => {
  it.each([
    ["09:00", 540],
    ["00:00", 0],
    ["23:59", 1439],
    ["9:05", 545],
    ["0:00", 0],
  ])("%s → %i 分钟", (s, min) => {
    expect(hmToMin(s)).toBe(min);
  });
});

describe("dueFromJs:日窗内推进", () => {
  it("hours 为 0 原样返回", () => {
    const startT = at(2026, 1, 5, 10);
    expect(dueFromJs(startT, 0, W, E)).toBe(startT);
  });

  it("hours 为负(数据异常)原样返回", () => {
    const startT = at(2026, 1, 5, 10);
    expect(dueFromJs(startT, -3, W, E)).toBe(startT);
  });

  it.each([
    ["窗内正常推进", at(2026, 1, 5, 10), 2, "2026-01-05 12:00"],
    ["起点早于 ws,从 ws 起算", at(2026, 1, 5, 8), 2, "2026-01-05 11:00"],
    ["起点恰为 ws", at(2026, 1, 5, 9), 4, "2026-01-05 13:00"],
    ["恰好用完当日剩余,落在 we", at(2026, 1, 5, 16), 2, "2026-01-05 18:00"],
    ["全天工时长(9h)从 ws 到 we", at(2026, 1, 5, 8), 9, "2026-01-05 18:00"],
    ["起点恰为 we 顺延次日", at(2026, 1, 5, 18), 1, "2026-01-06 10:00"],
    ["起点晚于 we 顺延次日", at(2026, 1, 5, 19), 1, "2026-01-06 10:00"],
    ["跨日累加", at(2026, 1, 5, 16), 4, "2026-01-06 11:00"],
    ["跨三日", at(2026, 1, 5, 17), 20, "2026-01-08 10:00"],
    ["跨月", at(2026, 1, 31, 17), 2, "2026-02-01 10:00"],
    ["跨年", at(2026, 12, 31, 17), 3, "2027-01-01 11:00"],
    ["非整点小时按四舍五入到分钟", at(2026, 1, 5, 10), 1.4, "2026-01-05 11:24"],
    ["半小时", at(2026, 1, 5, 10), 0.5, "2026-01-05 10:30"],
  ])("%s", (_, startT, hours, expected) => {
    expect(due(startT, hours)).toBe(expected);
  });
});

describe("dueFromJs:跳过周末(spec 0163 口径)", () => {
  // 2026-01-03 为周六、01-04 周日、01-02 周五
  it("周六起算落到周一", () => {
    expect(due(at(2026, 1, 3, 10), 1, true)).toBe("2026-01-05 10:00");
  });

  it("周日起算落到周一", () => {
    expect(due(at(2026, 1, 4, 10), 1, true)).toBe("2026-01-05 10:00");
  });

  it("周五跨周末落到周一", () => {
    expect(due(at(2026, 1, 2, 17), 2, true)).toBe("2026-01-05 10:00");
  });

  it("关掉跳周末时周六照算", () => {
    expect(due(at(2026, 1, 3, 10), 1, false)).toBe("2026-01-03 11:00");
  });

  it("周六恰跨月仍跳到周一", () => {
    expect(due(at(2026, 1, 31, 10), 1, true)).toBe("2026-02-02 10:00");
  });
});

describe("dueFromJs:自定义窗", () => {
  it("8h 窗(08:00-17:00)", () => {
    expect(due(at(2026, 1, 5, 15), 5, false, 480, 1020)).toBe(
      "2026-01-06 11:00",
    );
  });

  it("全天窗(0-1440)等价自然日推进", () => {
    expect(due(at(2026, 1, 5, 22), 3, false, 0, 1440)).toBe("2026-01-06 01:00");
  });

  it("全天窗 + 跳周末:周五 23:00 起 2h 落到周一 01:00", () => {
    expect(due(at(2026, 1, 2, 23), 2, true, 0, 1440)).toBe("2026-01-05 01:00");
  });
});

describe("estimateHoursOf", () => {
  it.each([
    ["v 为 null → null", null, "hour", null],
    ["v 为 null 且 unit=day → null", null, "day", null],
    ["hour 原值", 3, "hour", 3],
    ["unit 为 null 按 hour", 3, null, 3],
    ["未知 unit 按 hour 兜底", 5, "month", 5],
    ["day → ×窗长(9h)", 2, "day", 18],
    ["week → ×7×窗长(9h)", 1, "week", 63],
    ["week 小数", 0.5, "week", 31.5],
    ["day 为 0", 0, "day", 0],
  ])("%s", (_, v, unit, expected) => {
    expect(estimateHoursOf(v, unit, 540, 1080)).toBe(expected);
  });

  it("8h 窗的 day 折算", () => {
    expect(estimateHoursOf(3, "day", 480, 960)).toBe(24);
  });
});

describe("offsetBadge(SRS §11.1)", () => {
  it.each([
    ["非 FINAL(ACTIVE)", { statusType: "ACTIVE" }, null],
    ["非 FINAL(START)", { statusType: "START" }, null],
    ["statusType 为 null", { statusType: null }, null],
    [
      "FINAL 缺 dueDate",
      { statusType: "FINAL", actualEnd: "2026-01-05T18:00" },
      null,
    ],
    [
      "FINAL 缺 actualEnd",
      { statusType: "FINAL", dueDate: "2026-01-05T18:00" },
      null,
    ],
  ])("%s → 不标", (_, p, expected) => {
    expect(offsetBadge(row(p))).toBeNull();
  });

  it.each([
    [
      "完全准时",
      "2026-01-05T18:00",
      "2026-01-05T18:00",
      "On time",
      "text.secondary",
    ],
    [
      "延迟 30 分钟",
      "2026-01-05T18:00",
      "2026-01-05T18:30",
      "On time",
      "text.secondary",
    ],
    [
      "提前 59 分钟",
      "2026-01-05T18:00",
      "2026-01-05T17:01",
      "On time",
      "text.secondary",
    ],
    [
      "延迟整 1h(边界)",
      "2026-01-05T18:00",
      "2026-01-05T19:00",
      "+1h",
      "error.main",
    ],
    [
      "提前整 1h(边界)",
      "2026-01-05T18:00",
      "2026-01-05T17:00",
      "-1h",
      "success.main",
    ],
    ["延迟 3h", "2026-01-05T09:00", "2026-01-05T12:00", "+3h", "error.main"],
    [
      "提前 3.5h 半进",
      "2026-01-05T12:00",
      "2026-01-05T08:30",
      "-4h",
      "success.main",
    ],
    [
      "延迟 23.5h 半进",
      "2026-01-05T12:00",
      "2026-01-06T11:30",
      "+24h",
      "error.main",
    ],
    [
      "提前 23.9h",
      "2026-01-06T00:00",
      "2026-01-05T00:06",
      "-24h",
      "success.main",
    ],
    [
      "延迟整 24h 转日历日",
      "2026-01-05T10:00",
      "2026-01-06T10:00",
      "+1d",
      "error.main",
    ],
    [
      "提前整 24h 转日历日",
      "2026-01-05T10:00",
      "2026-01-04T10:00",
      "-1d",
      "success.main",
    ],
    [
      "延迟 4 天余 10h 取日历日",
      "2026-01-05T09:00",
      "2026-01-09T19:00",
      "+4d",
      "error.main",
    ],
    [
      "提前 4 天",
      "2026-01-09T09:00",
      "2026-01-05T09:00",
      "-4d",
      "success.main",
    ],
    [
      "跨月延迟 3 天",
      "2026-01-31T10:00",
      "2026-02-03T10:00",
      "+3d",
      "error.main",
    ],
    [
      "date-only due 与当日 18:00 完成",
      "2026-01-05",
      "2026-01-05T18:00",
      "+18h",
      "error.main",
    ],
    ["date-only 双方差一天", "2026-01-05", "2026-01-06", "+1d", "error.main"],
    [
      "date-only due 提前完成",
      "2026-01-05",
      "2026-01-04T22:00",
      "-2h",
      "success.main",
    ],
    [
      "同日 23:00 due 次日 00:30 完成",
      "2026-01-05T23:00",
      "2026-01-06T00:30",
      "+2h",
      "error.main",
    ],
  ])("%s → %s/%s", (_, dueDate, actualEnd, label, color) => {
    expect(
      offsetBadge(row({ statusType: "FINAL", dueDate, actualEnd })),
    ).toEqual({
      label,
      color,
    });
  });
});

// YPJ-213(spec 0414 T3):计划条几何唯一口径(渲染与超载共用)
describe("planSpanOf(spec 0414 T3)", () => {
  const noBorrow = () => null;
  const ctx = (over: Record<string, unknown> = {}) => ({
    wd: null,
    pullDefault: null,
    borrowAnchorOf: noBorrow,
    ...over,
  });
  const at = (y: number, m: number, d: number, h = 0) =>
    new Date(y, m - 1, d, h).getTime();

  it("start+date-only due → 条,end 含当天末尾", () => {
    expect(
      planSpanOf(
        row({ startDate: "2026-01-01", dueDate: "2026-01-05" }),
        ctx(),
      ),
    ).toEqual({
      startT: at(2026, 1, 1),
      endT: at(2026, 1, 6),
      isBar: true,
      dueOnly: false,
    });
  });

  it("due-only(无锚有 due)→ 点,isBar=false", () => {
    const span = planSpanOf(row({ dueDate: "2026-01-05" }), ctx());
    expect(span).toEqual({
      startT: at(2026, 1, 5),
      endT: at(2026, 1, 5),
      isBar: false,
      dueOnly: true,
    });
  });

  it("Estimate 铺算:end = dueFromJs(与渲染同口径)", () => {
    const span = planSpanOf(
      row({
        startDate: "2026-01-05T10:00",
        estimateValue: 2,
        estimateUnit: "hour",
      }),
      ctx({ wd: [540, 1080, false] }),
    );
    expect(span).toEqual({
      startT: at(2026, 1, 5, 10),
      endT: at(2026, 1, 5, 12),
      isBar: true,
      dueOnly: false,
    });
  });

  it("无锚无估 → null(渲染只画行不画条)", () => {
    expect(planSpanOf(row({}), ctx())).toBeNull();
  });

  it("借锚 + 缺省预估偏移生效", () => {
    const span = planSpanOf(
      row({}),
      ctx({
        borrowAnchorOf: () => "2026-01-05T09:00",
        pullDefault: { estV: 1, estU: "hour", offMin: 60 },
      }),
    );
    expect(span).toEqual({
      startT: at(2026, 1, 5, 10),
      endT: at(2026, 1, 5, 11),
      isBar: true,
      dueOnly: false,
    });
  });

  it("仅锚无长度 → 点(isBar=false)", () => {
    const span = planSpanOf(
      row({ anchorDate: "2026-01-05T09:00" }),
      ctx({ borrowAnchorOf: noBorrow }),
    );
    expect(span?.isBar).toBe(false);
    expect(span?.startT).toBe(at(2026, 1, 5, 9));
  });
});
