import { describe, expect, it } from "vitest";
import { dayKey, type CalendarRow } from "./monthGrid";
import {
  buildHourCols,
  buildWeekColumns,
  buildWeekRows,
  normalizeWeekStartDay,
  placeWeekBars,
  type CalendarProj,
  type WeekRow,
} from "./weekGrid";

const proj = (over: Partial<CalendarProj> = {}): CalendarProj => ({
  weekStartDay: 1,
  workMode: "work",
  workdayStart: "09:00",
  workdayEnd: "18:00",
  workdayBreakStart: null,
  workdayBreakEnd: null,
  ...over,
});

const row = (over: Partial<CalendarRow> = {}): CalendarRow => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-7",
  title: "示例",
  startDate: "2026-12-08T10:00", // 2026-12-08 = 周二
  dueDate: "2026-12-08T12:00",
  statusName: "Todo",
  statusType: null,
  assigneeName: null,
  anchorDate: null,
  actualStart: null,
  actualEnd: null,
  overdue: false,
  ...over,
});

/** 行模型断言助手:压缩行 kind 序列 + hour 行覆盖的整点 */
const kinds = (rows: WeekRow[]) => rows.map((r) => r.kind);
const hours = (rows: WeekRow[]) =>
  rows.filter((r) => r.kind === "hour").map((r) => r.hour);

describe("normalizeWeekStartDay", () => {
  it("1–7 原样,非法回周一(契约 CHECK 已挡,防御)", () => {
    expect(normalizeWeekStartDay(3)).toBe(3);
    expect(normalizeWeekStartDay(0)).toBe(1);
    expect(normalizeWeekStartDay(9)).toBe(1);
    expect(normalizeWeekStartDay(null)).toBe(1);
    expect(normalizeWeekStartDay(undefined)).toBe(1);
  });
});

describe("buildWeekColumns", () => {
  it("周一起始:周二锚 → 一~日", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 1); // 12-08 周二
    expect(cols.map((c) => c.getDay())).toEqual([1, 2, 3, 4, 5, 6, 0]);
    expect(dayKey(cols[0])).toBe("2026-12-07");
    expect(dayKey(cols[6])).toBe("2026-12-13");
  });
  it("U8 周起始日=周二:列序二~一", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 8), 2);
    expect(cols.map((c) => c.getDay())).toEqual([2, 3, 4, 5, 6, 0, 1]);
    expect(dayKey(cols[0])).toBe("2026-12-08");
    expect(dayKey(cols[6])).toBe("2026-12-14");
  });
  it("跨月跨年周列连续(12-29 周二起始 → 01-04)", () => {
    const cols = buildWeekColumns(new Date(2026, 11, 30), 2); // 周三锚
    expect(dayKey(cols[0])).toBe("2026-12-29");
    expect(dayKey(cols[6])).toBe("2027-01-04");
  });
});

describe("buildWeekRows", () => {
  it("非 work 工作制 → 整 24 行无压缩(SRS §5.4.3)", () => {
    const rows = buildWeekRows(proj({ workMode: "clock" }));
    expect(rows).toHaveLength(24);
    expect(kinds(rows).every((k) => k === "hour")).toBe(true);
  });

  it("U1 09:00–18:00 无午休 → 11 行(窗前 + 9 整点 + 窗后)", () => {
    const rows = buildWeekRows(proj());
    expect(rows).toHaveLength(11);
    expect(kinds(rows)).toEqual([
      "outside-start",
      ...Array(9).fill("hour"),
      "outside-end",
    ]);
    expect(hours(rows)).toEqual([9, 10, 11, 12, 13, 14, 15, 16, 17]);
  });

  it("U2 午休 12:00–13:00 顶替 12 点行,仍 11 行", () => {
    const rows = buildWeekRows(
      proj({ workdayBreakStart: "12:00", workdayBreakEnd: "13:00" }),
    );
    expect(rows).toHaveLength(11);
    expect(hours(rows)).toEqual([9, 10, 11, 13, 14, 15, 16, 17]);
    const br = rows.find((r) => r.kind === "break");
    expect(br).toMatchObject({ fromMin: 720, toMin: 780 });
    // 时间序:break 行位于 11 点与 13 点行之间
    const idx = rows.findIndex((r) => r.kind === "break");
    expect(rows[idx - 1]).toMatchObject({ kind: "hour", hour: 11 });
    expect(rows[idx + 1]).toMatchObject({ kind: "hour", hour: 13 });
  });

  it("午休非整点对齐(12:00–12:30):12 点行保留,break 行按时间序插入(spec 0299 §1 断言)", () => {
    const rows = buildWeekRows(
      proj({ workdayBreakStart: "12:00", workdayBreakEnd: "12:30" }),
    );
    expect(hours(rows)).toEqual([9, 10, 11, 12, 13, 14, 15, 16, 17]);
    const idx = rows.findIndex((r) => r.kind === "break");
    expect(rows[idx - 1]).toMatchObject({ kind: "hour", hour: 11 });
    expect(rows[idx + 1]).toMatchObject({ kind: "hour", hour: 12 });
  });

  it("午休跨两小时(12:00–14:00):单条 break 行,12/13 点行都顶替", () => {
    const rows = buildWeekRows(
      proj({ workdayBreakStart: "12:00", workdayBreakEnd: "14:00" }),
    );
    expect(rows.filter((r) => r.kind === "break")).toHaveLength(1);
    expect(hours(rows)).toEqual([9, 10, 11, 14, 15, 16, 17]);
  });

  it("00:00–24:00 工作制 → 整 24 行无压缩", () => {
    const rows = buildWeekRows(
      proj({ workdayStart: "00:00", workdayEnd: "24:00" }),
    );
    expect(rows).toHaveLength(24);
    expect(kinds(rows).every((k) => k === "hour")).toBe(true);
  });

  it("破窗防御(18:00–09:00)→ 整 24 行不炸(spec 0299 §1)", () => {
    expect(
      buildWeekRows(proj({ workdayStart: "18:00", workdayEnd: "09:00" })),
    ).toHaveLength(24);
  });
});

describe("placeWeekBars", () => {
  const wsd1 = (anchor: Date) => buildWeekColumns(anchor, 1);
  const place = (rows: CalendarRow[], columns: Date[], weekRows?: WeekRow[]) =>
    placeWeekBars(rows, weekRows ?? buildWeekRows(proj()), columns);

  it("U3 10:00–12:00 占 10、11 两行(恰整点 due 不占 12 点行)", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs = place([row()], cols).get("2026-12-08") ?? [];
    expect(segs).toHaveLength(1);
    expect(segs[0]).toMatchObject({ rowFrom: 2, rowTo: 4, lane: 0, lanes: 1 }); // 窗前=0,10 点=2
  });

  it("U4 10:30–11:15 占 10、11 两行", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs =
      place(
        [row({ startDate: "2026-12-08T10:30", dueDate: "2026-12-08T11:15" })],
        cols,
      ).get("2026-12-08") ?? [];
    expect(segs[0]).toMatchObject({ rowFrom: 2, rowTo: 4 });
  });

  it("U5 重叠条并排分列(簇等宽),簇序最早 start 同值按 number", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs =
      place(
        [
          row({
            itemId: "b",
            number: "YPJ-9",
            startDate: "2026-12-08T11:00",
            dueDate: "2026-12-08T13:00",
          }),
          row({
            itemId: "a",
            number: "YPJ-7",
            startDate: "2026-12-08T10:00",
            dueDate: "2026-12-08T12:00",
          }),
        ],
        cols,
      ).get("2026-12-08") ?? [];
    expect(segs).toHaveLength(2);
    expect(segs[0]).toMatchObject({ row: { itemId: "a" }, lane: 0, lanes: 2 });
    expect(segs[1]).toMatchObject({ row: { itemId: "b" }, lane: 1, lanes: 2 });
  });

  it("不相邻条各占整宽(不成簇)", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs =
      place(
        [
          row({
            itemId: "a",
            startDate: "2026-12-08T10:00",
            dueDate: "2026-12-08T11:00",
          }),
          row({
            itemId: "b",
            number: "YPJ-9",
            startDate: "2026-12-08T13:00",
            dueDate: "2026-12-08T14:00",
          }),
        ],
        cols,
      ).get("2026-12-08") ?? [];
    expect(segs.map((s) => s.lanes)).toEqual([1, 1]);
  });

  it("U6 跨日条拆段:周二 10:00 – 周三 11:00 两列各有段", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const placed = place(
      [row({ startDate: "2026-12-08T10:00", dueDate: "2026-12-09T11:00" })],
      cols,
    );
    expect(placed.get("2026-12-08") ?? []).toMatchObject([
      { rowFrom: 2, rowTo: 11 },
    ]); // 到 24:00 = 窗后行底
    expect(placed.get("2026-12-09") ?? []).toMatchObject([
      { rowFrom: 0, rowTo: 3 },
    ]); // 0 点段起自窗前行;11:00 恰整点右缘在线上,止于 10 点行底
  });

  it("U7 跨窗条 08:00–10:00:窗前压缩行起,到 10 点行止", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs =
      place(
        [row({ startDate: "2026-12-08T08:00", dueDate: "2026-12-08T10:00" })],
        cols,
      ).get("2026-12-08") ?? [];
    expect(segs[0]).toMatchObject({ rowFrom: 0, rowTo: 2 }); // 止于 10:00 线(9 点行底)
  });

  it("U12 start-only 单行短条;due-only / 无日期不渲染(SRS §5.1)", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const placed = place(
      [
        row({ itemId: "s", startDate: "2026-12-08T14:00", dueDate: null }),
        row({ itemId: "d", startDate: null, dueDate: "2026-12-08T14:00" }),
      ],
      cols,
    );
    expect(placed.get("2026-12-08") ?? []).toMatchObject([
      { row: { itemId: "s" }, rowFrom: 6, rowTo: 7 },
    ]);
  });

  it("due=24:00(次日 0 点):当日段到末行底,次日不占", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const placed = place(
      [row({ startDate: "2026-12-08T10:00", dueDate: "2026-12-09T00:00" })],
      cols,
    );
    expect(placed.get("2026-12-08") ?? []).toMatchObject([{ rowTo: 11 }]);
    expect(placed.get("2026-12-09") ?? []).toHaveLength(0);
  });

  it("24h 项目行下标 = 整点(0–23 无压缩)", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const full = buildWeekRows(
      proj({ workdayStart: "00:00", workdayEnd: "24:00" }),
    );
    const segs = place([row()], cols, full).get("2026-12-08") ?? [];
    expect(segs[0]).toMatchObject({ rowFrom: 10, rowTo: 12 }); // 10 点行下标 = 10
  });

  it("due<start 坏数据按单格处理,不画反向条(与月视图同口径)", () => {
    const cols = wsd1(new Date(2026, 11, 8));
    const segs =
      place(
        [row({ startDate: "2026-12-08T14:00", dueDate: "2026-12-08T10:00" })],
        cols,
      ).get("2026-12-08") ?? [];
    expect(segs).toHaveLength(1);
    expect(segs[0].rowTo).toBe(segs[0].rowFrom + 1);
  });
});

// ─── YPJ-526(spec 0309):buildHourCols 转置时间轴列模型 ───
describe("buildHourCols", () => {
  const work918 = buildWeekRows(proj()); // 09:00–18:00 无 break:9 小时行 + 窗前/窗后压缩
  it("段序列 = 行模型同构;压缩段 kind=compressed", () => {
    const p = buildHourCols(work918, 1000);
    expect(p.segs.map((s) => s.kind)).toEqual([
      "compressed",
      ...Array(9).fill("hour"),
      "compressed",
    ]);
    expect(p.segs[1]).toMatchObject({
      kind: "hour",
      fromMin: 540,
      toMin: 600,
      hour: 9,
    });
  });
  it("宽度充足 → 1h 步长;窄 → 2h 档(梯子升序取最细可读档);总宽守恒", () => {
    const wide = buildHourCols(work918, 5000);
    expect(wide.stepHours).toBe(1);
    expect(wide.ticks.length).toBe(9); // 09:00–17:00
    const mid = buildHourCols(work918, 400); // 9h 列均摊 ≈39px/h <44 → 2h 档
    expect(mid.stepHours).toBe(2);
    const narrow = buildHourCols(work918, 120); // ≈0.13px/min → 6h 档
    expect(narrow.stepHours).toBe(6);
    // 总宽守恒:最稀档下 timeW 仍 ≤ availPx(QA 实锤:0.5 下限曾致窄窗右缘截断)
    expect(narrow.timeW).toBeLessThanOrEqual(120);
  });
  it("minToX/xToMin 双向:压缩列定宽 24,小时段线性;越界钳位", () => {
    const p = buildHourCols(work918, 1128); // (1128-48)/540 = 2px/min
    expect(p.minToX(0)).toBe(0);
    expect(p.minToX(540)).toBe(24); // 窗前列 24px
    expect(p.minToX(600)).toBe(24 + 60 * 2); // +1h
    expect(p.minToX(1440)).toBe(p.timeW); // 窗后钳到末
    expect(p.xToMin(24)).toBe(540);
    expect(p.xToMin(24 + 120)).toBe(600);
    expect(p.xToMin(24 + 60)).toBe(570);
    expect(p.xToMin(-5)).toBe(540 - 540 * 2 < 0 ? 0 : p.xToMin(0)); // 左越界 → 0(压缩段起点)
    expect(p.xToMin(99999)).toBe(1440);
  });
  it("压缩列 xToMin → 段起点(break 列)", () => {
    const withBreak = buildWeekRows(
      proj({ workdayBreakStart: "12:00", workdayBreakEnd: "13:00" }),
    );
    const p = buildHourCols(withBreak, 1000);
    const breakSeg = p.segs.find(
      (s) => s.kind === "compressed" && s.fromMin === 720,
    )!;
    expect(p.xToMin(p.minToX(720) + 5)).toBe(720);
    expect(breakSeg.hour).toBeNull();
  });
  it("极窄:pxPerMin 0.5 下限不产生负宽", () => {
    const p = buildHourCols(work918, 10);
    expect(p.timeW).toBeGreaterThanOrEqual(48);
    // 44/1440 下限:24h 档恒可读(44px),任意窗宽不截断
    expect(p.stepHours).toBe(24);
    // 下限保证:时间区总宽 ≤ 压缩列 + 一个 44px 刻度(退化窗宽除外)
    expect(p.timeW).toBeLessThanOrEqual(48 + 44);
  });
});
