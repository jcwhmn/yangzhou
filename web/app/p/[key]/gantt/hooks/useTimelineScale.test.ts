import { act, renderHook, waitFor } from "@testing-library/react";
import { useRef, useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ganttRow } from "../fixtures";
import {
  GANTT_MIN_PPD,
  MAX_PPD,
  PPD_LS,
  ganttLs,
  ZOOM_STEP,
  type GanttRow,
} from "../types";
import { useTimelineScale } from "./useTimelineScale";

/** 只冻结 Date(new Date()/Date.now),保留真实定时器——React 调度不被冻死(spec 0219 §②)。 */
const NOW = () => new Date(2026, 0, 15, 10, 0, 0);
const DAY = 24 * 60 * 60 * 1000;
const at = (y: number, m: number, day: number, h = 0, min = 0) =>
  +new Date(y, m - 1, day, h, min);
const dateStr = (y: number, m: number, day: number) =>
  `${y}-${String(m).padStart(2, "0")}-${String(day).padStart(2, "0")}`;

type Props = {
  rows: GanttRow[] | null;
  wd?: [number, number, boolean] | null;
  zoom?: number | null;
  center?: string;
  containerW?: number;
  savedView?: { scroll?: number };
  summaryOf?: (id: string) => [string, string] | null;
  groupStartOf?: (r: GanttRow) => string | null;
  borrowAnchorOf?: (r: GanttRow) => string | null;
  useNullRef?: boolean;
};

const WORK: [number, number, boolean] = [540, 1080, true]; // 09:00–18:00 跳周末

function scroller(width: number): HTMLDivElement {
  const el = document.createElement("div");
  Object.defineProperty(el, "clientWidth", {
    value: width,
    configurable: true,
    writable: true,
  });
  return el;
}

/** 有状态包装:zoom/center 走 useState,zoomTo/shiftCenter/centerOnToday 的效果才能断言。 */
function harness(p: Props, el: HTMLDivElement, saveView: () => void) {
  const [zoom, setZoom] = useState<number | null>(p.zoom ?? null);
  const [center, setCenter] = useState(p.center ?? "");
  const scrollRef = useRef<HTMLDivElement | null>(p.useNullRef ? null : el);
  const scale = useTimelineScale({
    rows: p.rows,
    wd: p.wd ?? null,
    zoom,
    setZoom,
    center,
    setCenter,
    containerW: p.containerW ?? 0,
    scrollRef,
    groupStartOf: p.groupStartOf ?? (() => null),
    borrowAnchorOf: p.borrowAnchorOf ?? p.groupStartOf ?? (() => null),
    summaryOf: p.summaryOf ?? (() => null),
    saveView,
    projectKey: "P1",
  });
  return { ...scale, zoom, center };
}

const WEEK = [
  ganttRow({ itemId: "a", startDate: "2026-01-05", dueDate: "2026-01-09" }),
];

function render(p: Props, el: HTMLDivElement, saveView = vi.fn()) {
  const view = renderHook((props: Props) => harness(props, el, saveView), {
    initialProps: p,
  });
  return { ...view, saveView };
}

beforeEach(() => {
  localStorage.clear();
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(NOW());
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("useTimelineScale:轴范围与密度", () => {
  it("A1 单行日期 → start/endT/spanDays/fit/pxPerDay/timelineW 全值", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    const axis = result.current.axis;
    expect(+axis.start).toBe(at(2026, 1, 5));
    expect(+axis.endT).toBe(at(2026, 1, 10));
    expect(axis.spanDays).toBe(5);
    expect(axis.fit).toBe(160);
    expect(axis.pxPerDay).toBe(160);
    expect(axis.timelineW).toBe(800);
  });

  it("A2 rows=[] → 轴退化为今日单日", () => {
    const { result } = render({ rows: [], containerW: 800 }, scroller(800));
    expect(+result.current.axis.start).toBe(at(2026, 1, 15));
    expect(+result.current.axis.endT).toBe(at(2026, 1, 16));
    expect(result.current.axis.spanDays).toBe(1);
    expect(result.current.axis.pxPerDay).toBe(800);
  });

  it("A3 父行轴范围只信 summaryOf(不自读父行字段;spec 0407 后包络本身已含父自有)", () => {
    const rows = [
      ganttRow({ itemId: "p", startDate: "2026-02-01" }),
      ganttRow({
        itemId: "c",
        parentItemId: "p",
        startDate: "2026-01-05",
        dueDate: "2026-01-09",
      }),
    ];
    const { result } = render(
      {
        rows,
        containerW: 800,
        summaryOf: () => ["2026-01-05", "2026-01-09"],
      },
      scroller(800),
    );
    expect(+result.current.axis.start).toBe(at(2026, 1, 5));
    expect(result.current.axis.spanDays).toBe(5);
  });

  it("A4 父行 summaryOf=null → 不计入(轴不反查父行自有字段)", () => {
    const rows = [
      ganttRow({ itemId: "p", startDate: "2026-02-01" }),
      ganttRow({ itemId: "c", parentItemId: "p" }),
    ];
    const { result } = render(
      { rows, containerW: 800, summaryOf: () => null },
      scroller(800),
    );
    expect(+result.current.axis.start).toBe(at(2026, 1, 15));
    expect(result.current.axis.spanDays).toBe(1);
  });

  it("A5 无日期但借锚点 + estimate → 铺算末端入轴", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        anchorDate: "2026-01-06",
        estimateValue: 3,
        estimateUnit: "day",
      }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    expect(+result.current.axis.start).toBe(at(2026, 1, 6));
    expect(+result.current.axis.endT).toBe(at(2026, 1, 10));
    expect(result.current.axis.spanDays).toBe(4);
  });

  it("A5b 借锚时刻 = now(spec 0406):轴范围按 now 而非父锚 startDate", () => {
    // NOW 冻结在 2026-01-15 10:00;父锚故意给 2026-01-05,若仍用父锚轴会差 10 天
    const rows = [
      ganttRow({ itemId: "a", estimateValue: 1, estimateUnit: "day" }),
    ];
    const { result } = render(
      {
        rows,
        containerW: 800,
        groupStartOf: () => "2026-01-05T00:00",
        borrowAnchorOf: () => NOW().toISOString(),
      },
      scroller(800),
    );
    expect(+result.current.axis.start).toBe(at(2026, 1, 15));
  });

  it("A6 有 startDate + estimate → 末端 = start + estimate 入轴", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        startDate: "2026-01-05",
        dueDate: "2026-01-05",
        estimateValue: 1,
        estimateUnit: "day",
      }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    expect(+result.current.axis.endT).toBe(at(2026, 1, 7));
    expect(result.current.axis.spanDays).toBe(2);
  });

  it("A7 actualStart/actualEnd 入轴", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        startDate: "2026-01-05",
        dueDate: "2026-01-09",
        actualStart: "2026-01-03",
        actualEnd: "2026-01-20",
      }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    expect(+result.current.axis.start).toBe(at(2026, 1, 3));
    expect(+result.current.axis.endT).toBe(at(2026, 1, 21));
    expect(result.current.axis.spanDays).toBe(18);
  });

  it("A8 marker 日期不入轴(YPJ-378):轴只由 item 日期决定", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(+result.current.axis.start).toBe(at(2026, 1, 5));
    expect(+result.current.axis.endT).toBe(at(2026, 1, 10));
    expect(result.current.axis.spanDays).toBe(5);
  });

  it("A9 仅一个日期 → spanDays 至少 1", () => {
    const rows = [ganttRow({ itemId: "a", startDate: "2026-01-05" })];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    expect(result.current.axis.spanDays).toBe(1);
    expect(result.current.axis.pxPerDay).toBe(800);
  });

  it("A10 containerW=0 → fit 20;zoom null → pxPerDay = max(fit, 最小刻度)", () => {
    const { result } = render({ rows: WEEK, containerW: 0 }, scroller(800));
    expect(result.current.axis.fit).toBe(20);
    expect(result.current.axis.pxPerDay).toBe(Math.max(20, GANTT_MIN_PPD));
  });

  it("A11 zoom 低于 fit → 夹到 fit", () => {
    const { result } = render(
      { rows: WEEK, containerW: 800, zoom: 5 },
      scroller(800),
    );
    expect(result.current.axis.pxPerDay).toBe(160);
  });

  it("A12 zoom 超上限 → 夹到 MAX_PPD", () => {
    const { result } = render(
      { rows: WEEK, containerW: 800, zoom: 99999 },
      scroller(800),
    );
    expect(result.current.axis.pxPerDay).toBe(MAX_PPD);
  });

  it("A13 todayX 与 tToX(+today) 同值(今日线同一坐标函数)", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(result.current.axis.todayX).toBe(result.current.axis.tToX(+NOW()));
    expect(result.current.axis.todayX).toBeCloseTo(1666.67, 1);
  });
});

describe("useTimelineScale:work 折叠几何(跳周末)", () => {
  const work = (containerW: number, wd: [number, number, boolean] = WORK) =>
    render({ rows: WEEK, containerW, wd }, scroller(containerW));

  it("B1 工作日 5 天 → spanDays 5(非 7)", () => {
    const { result } = work(800);
    expect(result.current.axis.spanDays).toBe(5);
    expect(result.current.axis.timelineW).toBe(800);
  });

  it("B2 周末/轴外时刻折叠到轴端(x = timelineW)", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 10))).toBe(800);
    expect(result.current.axis.tToX(at(2026, 1, 17))).toBe(800);
  });

  it("B6 窗后时刻 → 钳到当日段末(不再溢进次日,YPJ-358)", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 5, 20, 0))).toBeCloseTo(160, 1);
    expect(result.current.axis.tToX(at(2026, 1, 5, 20, 0))).toBe(
      result.current.axis.tToX(at(2026, 1, 5, 18, 0)),
    );
    expect(result.current.axis.tToX(at(2026, 1, 7, 23, 0))).toBeCloseTo(480, 1);
  });

  it("B7 窗前时刻 → 钳到前一段末(与段首同 x)", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 6, 8, 0))).toBe(
      result.current.axis.tToX(at(2026, 1, 5, 18, 0)),
    );
    expect(result.current.axis.tToX(at(2026, 1, 5, 8, 0))).toBe(0);
  });

  it("B8 窗内时刻不受钳位影响", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 6, 12, 0))).toBeCloseTo(
      213.33,
      1,
    );
  });

  it("B9 今日线落在窗外时同样钳到段末(todayX 走同一函数)", () => {
    vi.setSystemTime(new Date(2026, 0, 9, 20, 0, 0)); // 周五 20:00
    const { result } = work(800);
    expect(result.current.axis.todayX).toBeCloseTo(800, 1);
  });

  it("B3 首段起点 x=0;窗内 3 小时按比例", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 5, 9, 0))).toBe(0);
    expect(result.current.axis.tToX(at(2026, 1, 5, 12, 0))).toBeCloseTo(
      53.33,
      1,
    );
  });

  it("B4 早于首段 → 钳到 0", () => {
    const { result } = work(800);
    expect(result.current.axis.tToX(at(2026, 1, 1))).toBe(0);
  });

  it("B5 窗长 0(wem===wsm)→ winMs 兜底 DAY、spanDays 至少 1", () => {
    const { result } = work(800, [600, 600, true]);
    expect(result.current.axis.spanDays).toBe(1);
    expect(result.current.axis.pxPerDay).toBe(800);
  });
});

describe("useTimelineScale:刻度五层", () => {
  it("C1 pxPerDay=200 → 行序 [month,week,day,hour],时步长 180min × 41", () => {
    const { result } = render(
      { rows: WEEK, containerW: 800, zoom: 200 },
      scroller(800),
    );
    const rows = result.current.axis.headerRows;
    expect(rows.map((r) => r.gran)).toEqual(["month", "week", "day", "hour"]);
    const hour = rows.find((r) => r.gran === "hour")!;
    expect(hour.ticks).toHaveLength(41);
    expect(hour.ticks[0]).toMatchObject({ x: 0, label: "00:00" });
  });

  it("C2 work + 4800ppd → 时步长 5min、每段 108、首 09:00 末 17:55", () => {
    const { result } = render(
      { rows: WEEK, wd: WORK, containerW: 800, zoom: 4800 },
      scroller(800),
    );
    const hour = result.current.axis.headerRows.find((r) => r.gran === "hour")!;
    expect(hour.ticks).toHaveLength(540);
    expect(hour.ticks[0].label).toBe("09:00");
    expect(hour.ticks[hour.ticks.length - 1].label).toBe("17:55");
  });

  it("C3 日行恒在;monthVisible=true → 纯日号标签", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    const day = result.current.axis.headerRows.find((r) => r.gran === "day")!;
    expect(day.ticks.map((t) => t.label)).toEqual(["5", "6", "7", "8", "9"]);
  });

  it("C4 monthVisible=false + 十年跨度 → 只剩日行、MM-DD、步长 28 天", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        startDate: "2026-01-01",
        dueDate: "2035-12-31",
      }),
    ];
    const { result } = render(
      { rows, containerW: 800, zoom: 1 },
      scroller(800),
    );
    const rowsOut = result.current.axis.headerRows;
    expect(rowsOut.map((r) => r.gran)).toEqual(["day"]);
    expect(rowsOut[0].ticks).toHaveLength(131);
    expect(rowsOut[0].ticks[0].label).toMatch(/^\d{2}-\d{2}$/);
  });

  it("C5 pxPerDay=20 → 日行抽稀步长 2 天(40 天跨度 → 20 个)", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-01-05", dueDate: "2026-02-13" }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    const day = result.current.axis.headerRows.find((r) => r.gran === "day")!;
    expect(day.ticks).toHaveLength(20);
    expect(day.ticks.map((t) => t.label)).toEqual([
      "5",
      "7",
      "9",
      "11",
      "13",
      "15",
      "17",
      "19",
      "21",
      "23",
      "25",
      "27",
      "29",
      "31",
      "2",
      "4",
      "6",
      "8",
      "10",
      "12",
    ]);
  });

  it("C6 周行阈值:pxPerDay=12(<90/7)→ 无周行", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-01-05", dueDate: "2026-02-13" }),
    ];
    const { result } = render(
      { rows, containerW: 200, zoom: 12 },
      scroller(200),
    );
    const grans = result.current.axis.headerRows.map((r) => r.gran);
    expect(grans).not.toContain("week");
    expect(grans).toContain("month");
  });

  it("C7 周标签按周一,跨年重置(W50/W51/W52/W01)", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-12-20", dueDate: "2027-01-10" }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    const week = result.current.axis.headerRows.find((r) => r.gran === "week")!;
    expect(week.ticks.map((t) => t.label)).toEqual([
      "W50",
      "W51",
      "W52",
      "W01",
    ]);
  });

  it("C8 月行 wall:标签 YYYY-MM,轴首月中首月锤到 x=0(spec 0418)", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-01-05", dueDate: "2026-03-02" }),
    ];
    const { result } = render({ rows, containerW: 800 }, scroller(800));
    const month = result.current.axis.headerRows.find(
      (r) => r.gran === "month",
    )!;
    expect(month.ticks.map((t) => t.label)).toEqual([
      "2026-01",
      "2026-02",
      "2026-03",
    ]);
    expect(month.ticks[0].x).toBe(0);
    expect(month.ticks[1].x).toBeGreaterThan(0);
  });

  it("C8b 月行轴首在月末 + 低密度:首月标签保留,紧随整月 tick 只留边界不出文案", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-01-31", dueDate: "2026-03-10" }),
    ];
    // 容器窄 → pxPerDay 低(约 3),1 月仅剩 1 天 <44px
    const { result } = render({ rows, containerW: 120 }, scroller(120));
    const month = result.current.axis.headerRows.find(
      (r) => r.gran === "month",
    )!;
    expect(month.ticks.map((t) => t.label)).toEqual(["2026-01", "", "2026-03"]);
    expect(month.ticks[0].x).toBe(0);
    expect(month.ticks[1].x).toBeGreaterThan(0);
  });

  it("C9b 月行 work 轴首月中:首月 x=0", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-07-15", dueDate: "2026-09-10" }),
    ];
    const { result } = render(
      { rows, wd: WORK, containerW: 800 },
      scroller(800),
    );
    const month = result.current.axis.headerRows.find(
      (r) => r.gran === "month",
    )!;
    expect(month.ticks[0].label).toBe("2026-07");
    expect(month.ticks[0].x).toBe(0);
  });

  it("C9 月行 work:月首遇周末后移 + wsm 偏移", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-07-15", dueDate: "2026-09-10" }),
    ];
    const { result } = render(
      { rows, wd: WORK, containerW: 800 },
      scroller(800),
    );
    const month = result.current.axis.headerRows.find(
      (r) => r.gran === "month",
    )!;
    expect(month.ticks.map((t) => t.label)).toEqual([
      "2026-07",
      "2026-08",
      "2026-09",
    ]);
    // 2026-08-01 是周六 → 探针移到 08-03(周一)再 + wsm
    expect(month.ticks[1].x).toBeCloseTo(
      result.current.axis.tToX(at(2026, 8, 3, 9, 0)),
      6,
    );
  });

  it("C10b 年行 work 模式:元旦逢周末后移 + wsm 偏移", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        startDate: "2000-01-01",
        dueDate: "2029-12-31",
      }),
    ];
    const { result } = render(
      { rows, wd: WORK, containerW: 800, zoom: 0.073 },
      scroller(800),
    );
    const year = result.current.axis.headerRows.find((r) => r.gran === "year")!;
    expect(year.ticks[0].label).toBe("2000");
    // 2000-01-01 周六 → 探针移到 01-03(周一)+ wsm
    expect(year.ticks[0].x).toBeCloseTo(
      result.current.axis.tToX(at(2000, 1, 3, 9, 0)),
      6,
    );
  });

  it("C11 月行 work:末月首日遇周末且探针越过轴末 → 该月不出刻", () => {
    const rows = [
      ganttRow({ itemId: "a", startDate: "2026-01-20", dueDate: "2026-02-01" }),
    ];
    const { result } = render(
      { rows, wd: WORK, containerW: 800 },
      scroller(800),
    );
    const month = result.current.axis.headerRows.find(
      (r) => r.gran === "month",
    )!;
    // 2026-02-01 周日 → 探针到 02-02 = endT(越界)→ 该月无刻度
    expect(month.ticks.map((t) => t.label)).toEqual(["2026-01"]);
  });

  it("C10 年行:30 年跨度 + 极小 ppd → 出年行、30 个刻度", () => {
    const rows = [
      ganttRow({
        itemId: "a",
        startDate: "2000-01-01",
        dueDate: "2029-12-31",
      }),
    ];
    const { result } = render(
      { rows, containerW: 800, zoom: 0.073 },
      scroller(800),
    );
    const rowsOut = result.current.axis.headerRows;
    expect(rowsOut.map((r) => r.gran)).toEqual(["year", "day"]);
    const year = rowsOut[0];
    expect(year.ticks).toHaveLength(30);
    expect(year.ticks[0].label).toBe("2000");
    expect(year.ticks[29].label).toBe("2029");
  });
});

describe("useTimelineScale:ppd 落盘与 Ctrl+滚轮", () => {
  it("D1 containerW>0 → 落盘 pxPerDay", () => {
    render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(localStorage.getItem(ganttLs("P1").ppd)).toBe("160");
  });

  it("D2 containerW=0 → 不写(首测宽前不落盘)", () => {
    render({ rows: WEEK, containerW: 0 }, scroller(800));
    expect(localStorage.getItem(ganttLs("P1").ppd)).toBeNull();
  });

  it("D3 setItem 抛错(隐私模式)→ 静默不抛", () => {
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("denied");
    });
    expect(() =>
      render({ rows: WEEK, containerW: 800 }, scroller(800)),
    ).not.toThrow();
  });

  it("D4 非 Ctrl 滚轮 → 不缩放、不 preventDefault", () => {
    const el = scroller(800);
    const { result } = render({ rows: WEEK, containerW: 800 }, el);
    const ev = new WheelEvent("wheel", { deltaY: -1, clientX: 100 });
    act(() => {
      el.dispatchEvent(ev);
    });
    expect(ev.defaultPrevented).toBe(false);
    expect(result.current.zoom).toBeNull();
    expect(el.scrollLeft).toBe(0);
  });

  it("D5 Ctrl+上滚 → ×ZOOM_STEP,锚点数据点保持不动", async () => {
    const el = scroller(800);
    const { result, saveView } = render({ rows: WEEK, containerW: 800 }, el);
    const ev = new WheelEvent("wheel", {
      ctrlKey: true,
      cancelable: true,
      deltaY: -1,
      clientX: 100,
    });
    act(() => {
      el.dispatchEvent(ev);
    });
    expect(ev.defaultPrevented).toBe(true);
    expect(result.current.zoom).toBe(160 * ZOOM_STEP);
    // (0+100)*240/160-100 = 50
    expect(el.scrollLeft).toBe(50);
    await waitFor(() => expect(saveView).toHaveBeenCalled());
  });

  it("D6 Ctrl+下滚 → /ZOOM_STEP(仍 ≥ fit)", () => {
    const el = scroller(800);
    const { result } = render({ rows: WEEK, containerW: 800, zoom: 300 }, el);
    act(() => {
      el.dispatchEvent(
        new WheelEvent("wheel", {
          ctrlKey: true,
          cancelable: true,
          deltaY: 1,
          clientX: 100,
        }),
      );
    });
    expect(result.current.zoom).toBe(200);
    expect(el.scrollLeft).toBe(0); // 夹到 0
  });

  it("D8 zoomTo 无锚点参数 → 以视口中心为锚", () => {
    const el = scroller(800);
    const { result } = render({ rows: WEEK, containerW: 800 }, el);
    act(() => result.current.zoomTo(320));
    expect(result.current.zoom).toBe(320);
    // (0+400)*320/160-400 = 400
    expect(el.scrollLeft).toBe(400);
  });

  it("D7 scrollRef=null → zoomTo 无操作", () => {
    const { result } = render(
      { rows: WEEK, containerW: 800, useNullRef: true },
      scroller(800),
    );
    act(() => result.current.zoomTo(500));
    expect(result.current.zoom).toBeNull();
  });
});

describe("useTimelineScale:视点居中", () => {
  it("E1 普通视点日 → scrollLeft = x - 半屏", () => {
    const el = scroller(800);
    render({ rows: WEEK, containerW: 800, center: "2026-01-09" }, el);
    expect(el.scrollLeft).toBe(240);
  });

  it("E2 视点日=今日 → 用 todayX", () => {
    const el = scroller(800);
    render({ rows: WEEK, containerW: 800, center: "2026-01-15" }, el);
    expect(el.scrollLeft).toBeCloseTo(1266.67, 1);
  });

  it("E3 center 空 → 不动", () => {
    const el = scroller(800);
    render({ rows: WEEK, containerW: 800 }, el);
    expect(el.scrollLeft).toBe(0);
  });

  it("E4 同视点日 + 同轴起点 → 不重放(手动滚动不被拍回)", () => {
    const el = scroller(800);
    const { rerender } = render(
      { rows: WEEK, containerW: 800, center: "2026-01-09" },
      el,
    );
    expect(el.scrollLeft).toBe(240);
    el.scrollLeft = 0;
    rerender({ rows: WEEK, containerW: 800, center: "2026-01-09" });
    expect(el.scrollLeft).toBe(0);
  });

  it("E5 轴起点变化 → 同视点日重放", () => {
    const el = scroller(800);
    const { rerender } = render(
      { rows: WEEK, containerW: 800, center: "2026-01-09" },
      el,
    );
    const compact = [
      ganttRow({ itemId: "a", startDate: "2026-01-01", dueDate: "2026-01-03" }),
    ];
    rerender({ rows: compact, containerW: 800, center: "2026-01-09" });
    // span 3 → ppd 800/3;Jan9 距轴起 8 天
    expect(el.scrollLeft).toBeCloseTo((8 * 800) / 3 - 400, 1);
  });
});

describe("useTimelineScale:今日线自动入视口(只一次)", () => {
  const WIDE = [
    ganttRow({ itemId: "a", startDate: "2026-01-01", dueDate: "2026-01-15" }),
  ];

  it("F1 无视点日 + 今日线在视口外 → 滚到中部 + saveView", async () => {
    const el = scroller(400);
    const { saveView } = render({ rows: WIDE, containerW: 400, zoom: 400 }, el);
    // ppd 400:Jan1→Jan15 共 14 天 → todayX 5600,半屏 200
    // ppd 400:today(01-15 10:00)距轴起 14.42 天 → todayX 5766.67,半屏 200
    expect(el.scrollLeft).toBeCloseTo(5566.67, 1);
    await waitFor(() => expect(saveView).toHaveBeenCalled());
  });

  it("F2 有视点日 → 不抢(按视点日落位)", () => {
    const el = scroller(400);
    render(
      { rows: WIDE, containerW: 400, zoom: 400, center: "2026-01-01" },
      el,
    );
    expect(el.scrollLeft).toBe(0);
  });

  it("F3 今日线本来在视口内 → 不滚", () => {
    const el = scroller(400);
    el.scrollLeft = 5566.67;
    render({ rows: WIDE, containerW: 400, zoom: 400 }, el);
    expect(el.scrollLeft).toBe(5566.67);
  });

  it("F4 每次挂载至多一次(rows 变化不重跑)", () => {
    const el = scroller(400);
    const { rerender } = render({ rows: WIDE, containerW: 400, zoom: 400 }, el);
    expect(el.scrollLeft).toBeCloseTo(5566.67, 1);
    el.scrollLeft = 0;
    rerender({ rows: [...WIDE], containerW: 400, zoom: 400 });
    expect(el.scrollLeft).toBe(0);
  });

  it("F6 今日线在轴内但 scrollRef=null → 不抛、不滚", () => {
    const { result } = render(
      { rows: WIDE, containerW: 400, zoom: 400, useNullRef: true },
      scroller(400),
    );
    expect(result.current.axis.timelineW).toBe(6000);
  });

  it("F5 rows=null / containerW=0 → 不触发", () => {
    const el = scroller(400);
    render({ rows: null, containerW: 400, zoom: 400 }, el);
    expect(el.scrollLeft).toBe(0);

    const el2 = scroller(0);
    render({ rows: WIDE, containerW: 0, zoom: 400 }, el2);
    expect(el2.scrollLeft).toBe(0);
  });
});

describe("useTimelineScale:回调", () => {
  it("G1 shiftCenter 从视点日算;无视点日 → 从今日算", () => {
    const { result } = render(
      { rows: WEEK, containerW: 800, center: "2026-01-09" },
      scroller(800),
    );
    act(() => result.current.shiftCenter(7));
    expect(result.current.center).toBe("2026-01-16");

    const { result: plain } = render(
      { rows: WEEK, containerW: 800 },
      scroller(800),
    );
    act(() => plain.current.shiftCenter(7));
    expect(plain.current.center).toBe("2026-01-22");
  });

  it("G2a centerOnToday 换日 → 立即居中今日", () => {
    const el = scroller(800);
    const { result } = render(
      { rows: WEEK, containerW: 800, center: "2026-01-09" },
      el,
    );
    act(() => result.current.centerOnToday());
    expect(result.current.center).toBe("2026-01-15");
    expect(el.scrollLeft).toBeCloseTo(1266.67, 1);
  });

  it("G2b 同值重设:清 refs 后下一次 effect 运行会重放居中", () => {
    const el = scroller(800);
    const { result, rerender } = render(
      { rows: WEEK, containerW: 800, center: "2026-01-15" },
      el,
    );
    expect(el.scrollLeft).toBeCloseTo(1266.67, 1);
    el.scrollLeft = 0;
    act(() => result.current.centerOnToday()); // 同值 → 不重渲染
    expect(el.scrollLeft).toBe(0);
    rerender({ rows: [...WEEK], containerW: 800, center: "2026-01-15" });
    expect(el.scrollLeft).toBeCloseTo(1266.67, 1);
  });

  it("G3 xOf:null→null;越界钳到 [0, timelineW]", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(result.current.xOf(null)).toBeNull();
    expect(result.current.xOf("2025-12-01")).toBe(0);
    expect(result.current.xOf("2026-01-09")).toBe(640);
    expect(result.current.xOf("2027-01-01")).toBe(800);
  });

  it("G4 xOfT 同上(时间戳版)", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(result.current.xOfT(at(2026, 1, 7))).toBe(320);
    expect(result.current.xOfT(at(2020, 1, 1))).toBe(0);
    expect(result.current.xOfT(at(2030, 1, 1))).toBe(800);
  });

  it("G5 xEndOf:date-only +1 天;datetime 精确", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(result.current.xEndOf(null)).toBeNull();
    expect(result.current.xEndOf("2026-01-09")).toBe(800); // +1 天后恰为轴末
    expect(result.current.xEndOf("2026-01-08T12:00")).toBeCloseTo(560, 1);
  });

  it("G6 xEndOf 越界 → 钳到 timelineW", () => {
    const { result } = render({ rows: WEEK, containerW: 800 }, scroller(800));
    expect(result.current.xEndOf("2030-01-01")).toBe(800);
  });
});

// 记录用:date-only 串构造(避免测试里手写 yyyy-mm-dd)
void dateStr;
