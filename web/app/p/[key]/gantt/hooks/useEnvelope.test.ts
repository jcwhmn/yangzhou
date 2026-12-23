import { afterEach, describe, expect, it, vi } from "vitest";

import { ganttRow as row } from "../fixtures";
import type { GanttRow } from "../types";
import { useEnvelope } from "./useEnvelope";

// spec 0215 §②:断言只比本地墙钟串(跨时区同值);1 月构造,避开 DST
const WD: [number, number, boolean] = [540, 1080, false];

const wall = (iso: string) => {
  const d = new Date(iso);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
};

type Opts = {
  wd?: [number, number, boolean] | null;
  groupStartOf?: (r: GanttRow) => string | null;
  borrowAnchorOf?: (r: GanttRow) => string | null;
  collapsed?: Set<string>;
};

const env = (rows: GanttRow[] | null, o: Opts = {}) =>
  useEnvelope({
    rows,
    wd: o.wd === undefined ? WD : o.wd,
    groupStartOf: o.groupStartOf ?? (() => null),
    ...(o.borrowAnchorOf ? { borrowAnchorOf: o.borrowAnchorOf } : {}),
    collapsed: o.collapsed ?? new Set(),
  });

/** YPJ-323(spec 0406):借锚时刻取 now,不再是父锚 startDate */
describe("summaryOf:借锚时刻 = now(YPJ-323)", () => {
  it("有父锚时包络用 borrowAnchorOf 的时刻,而非 groupStartOf", () => {
    const s = span([leaf({})], "P", {
      groupStartOf: () => "2026-01-08T09:00",
      borrowAnchorOf: () => "2026-03-02T10:30",
    });
    expect(s).toEqual(["2026-03-02 10:30", "2026-03-02 10:30"]);
  });

  it("borrowAnchorOf 返回 null(全链无父锚)→ 不进包络", () => {
    expect(
      span([leaf({})], "P", {
        groupStartOf: () => null,
        borrowAnchorOf: () => null,
      }),
    ).toBeNull();
  });

  it("显式 start 仍优先于借锚时刻", () => {
    expect(
      span([leaf({ startDate: "2026-01-05T10:00" })], "P", {
        borrowAnchorOf: () => "2026-03-02T10:30",
      }),
    ).toEqual(["2026-01-05 10:00", "2026-01-05 10:00"]);
  });
});

const span = (rows: GanttRow[] | null, id: string, o?: Opts) => {
  const s = env(rows, o).summaryOf(id);
  return s && [wall(s[0]), wall(s[1])];
};

const leaf = (p: Partial<GanttRow>) =>
  row({ itemId: "L", parentItemId: "P", ...p });
const ids = (rs: GanttRow[]) => rs.map((r) => r.itemId);

describe("summaryOf:空输入", () => {
  it("rows 为 null → null", () => {
    expect(env(null).summaryOf("P")).toBeNull();
  });

  it("空数组 → null", () => {
    expect(env([]).summaryOf("P")).toBeNull();
  });

  it("无任何可渲染元素的叶 → null", () => {
    expect(span([leaf({})], "P")).toBeNull();
  });

  it("无子行 → null", () => {
    expect(
      span([leaf({ itemId: "L1", startDate: "2026-01-05" })], "NOPE"),
    ).toBeNull();
  });
});

describe("summaryOf:计划层元素(SRS §7.2)", () => {
  it("仅 start → 零宽计划点", () => {
    expect(span([leaf({ startDate: "2026-01-05T10:00" })], "P")).toEqual([
      "2026-01-05 10:00",
      "2026-01-05 10:00",
    ]);
  });

  it("start + date-only due → due 含当天(+1 天零点)", () => {
    expect(
      span(
        [leaf({ startDate: "2026-01-05T10:00", dueDate: "2026-01-06" })],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-07 00:00"]);
  });

  it("start + datetime due → due 本身", () => {
    expect(
      span(
        [leaf({ startDate: "2026-01-05T10:00", dueDate: "2026-01-06T15:30" })],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-06 15:30"]);
  });

  it("due 早于 start → 退化为零宽点(仍取 max)", () => {
    expect(
      span(
        [leaf({ startDate: "2026-01-05T10:00", dueDate: "2026-01-02" })],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-05 10:00"]);
  });

  it("start + Estimate(hour)→ 当日推进", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            estimateValue: 2,
            estimateUnit: "hour",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-05 12:00"]);
  });

  it("start + Estimate(day)→ 按窗口折算并跨日", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            estimateValue: 2,
            estimateUnit: "day",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-07 10:00"]);
  });

  it("start + Estimate(week)→ 7 天窗长", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            estimateValue: 0.5,
            estimateUnit: "week",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-08 14:30"]);
  });

  it("due 优先,Estimate 只在无 due 时兜底(SRS §7.2)", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            dueDate: "2026-01-05",
            estimateValue: 2,
            estimateUnit: "day",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-06 00:00"]);
  });

  it("due 晚于 Estimate 终值时仍以 due 为计划条末端", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            dueDate: "2026-01-08",
            estimateValue: 2,
            estimateUnit: "hour",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-09 00:00"]);
  });

  it("仅 anchorDate → 零宽锚点", () => {
    expect(span([leaf({ anchorDate: "2026-01-06T09:00" })], "P")).toEqual([
      "2026-01-06 09:00",
      "2026-01-06 09:00",
    ]);
  });

  it("仅 groupStartOf(借组开始锚)→ 零宽点", () => {
    expect(
      span([leaf({})], "P", { groupStartOf: () => "2026-01-08T09:00" }),
    ).toEqual(["2026-01-08 09:00", "2026-01-08 09:00"]);
  });

  it("start 优先于 anchorDate 与 groupStartOf", () => {
    expect(
      span(
        [leaf({ startDate: "2026-01-05T10:00", anchorDate: "2026-01-09" })],
        "P",
        {
          groupStartOf: () => "2026-01-12",
        },
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-05 10:00"]);
  });

  it("无 start 时 anchorDate 优先于 groupStartOf", () => {
    expect(
      span([leaf({ anchorDate: "2026-01-06T09:00" })], "P", {
        groupStartOf: () => "2026-01-12",
      }),
    ).toEqual(["2026-01-06 09:00", "2026-01-06 09:00"]);
  });

  it("anchorDate + date-only due → 计划条", () => {
    expect(
      span([leaf({ anchorDate: "2026-01-06", dueDate: "2026-01-07" })], "P"),
    ).toEqual(["2026-01-06 00:00", "2026-01-08 00:00"]);
  });

  it("仅 dueDate(历史菱形,零宽,不加一天)", () => {
    expect(span([leaf({ dueDate: "2026-01-06" })], "P")).toEqual([
      "2026-01-06 00:00",
      "2026-01-06 00:00",
    ]);
  });

  it("wd 为 null → 全天窗(0-1440)", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T22:00",
            estimateValue: 3,
            estimateUnit: "hour",
          }),
        ],
        "P",
        {
          wd: null,
        },
      ),
    ).toEqual(["2026-01-05 22:00", "2026-01-06 01:00"]);
  });

  it("wd[2]=true → Estimate 跳周末", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-02T17:00",
            estimateValue: 2,
            estimateUnit: "hour",
          }),
        ],
        "P",
        { wd: [540, 1080, true] },
      ),
    ).toEqual(["2026-01-02 17:00", "2026-01-05 10:00"]);
  });
});

describe("summaryOf:实际层元素(SRS §7.2)", () => {
  afterEach(() => vi.useRealTimers());

  it("仅 actualStart → 延伸到今天", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date(2026, 0, 6, 9, 0));
    expect(span([leaf({ actualStart: "2026-01-05T10:00" })], "P")).toEqual([
      "2026-01-05 10:00",
      "2026-01-06 09:00",
    ]);
  });

  it("actualStart + actualEnd → 实际条", () => {
    expect(
      span(
        [
          leaf({
            actualStart: "2026-01-05T10:00",
            actualEnd: "2026-01-05T16:30",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-05 16:30"]);
  });

  it("仅 actualEnd → 零宽完成点(直建 FINAL,SRS §6.4)", () => {
    expect(span([leaf({ actualEnd: "2026-01-05T16:30" })], "P")).toEqual([
      "2026-01-05 16:30",
      "2026-01-05 16:30",
    ]);
  });

  it("计划层与实际层同叶取并集", () => {
    expect(
      span(
        [
          leaf({
            startDate: "2026-01-05T10:00",
            dueDate: "2026-01-05",
            actualStart: "2026-01-06T09:00",
            actualEnd: "2026-01-07T12:00",
          }),
        ],
        "P",
      ),
    ).toEqual(["2026-01-05 10:00", "2026-01-07 12:00"]);
  });
});

describe("summaryOf:父子聚合", () => {
  it("两叶并集 = 最早起点/最晚终点", () => {
    const rows = [
      leaf({
        itemId: "L1",
        startDate: "2026-01-05T10:00",
        dueDate: "2026-01-06T10:00",
      }),
      leaf({
        itemId: "L2",
        startDate: "2026-01-08T10:00",
        dueDate: "2026-01-09T10:00",
      }),
    ];
    expect(span(rows, "P")).toEqual(["2026-01-05 10:00", "2026-01-09 10:00"]);
  });

  it("包络覆盖叶之间的空档(并集语义,非时长累加)", () => {
    const rows = [
      leaf({ itemId: "L1", startDate: "2026-01-05" }),
      leaf({ itemId: "L2", startDate: "2026-01-30" }),
    ];
    expect(span(rows, "P")).toEqual(["2026-01-05 00:00", "2026-01-30 00:00"]);
  });

  // YPJ-422(spec 0407,反向修订 §4.3):父行自有元素并入包络,不再作废
  it("父自身日期并入包络(spec 0407)", () => {
    const rows = [
      row({
        itemId: "P",
        parentItemId: "G",
        startDate: "2020-01-01",
        dueDate: "2020-12-31",
      }),
      leaf({ itemId: "L1", startDate: "2026-01-05T10:00" }),
      leaf({ itemId: "L2", startDate: "2026-01-06T10:00" }),
    ];
    // 包络左端 = 父自有 start(2020-01-01),右端 = 父自有 due 端(2020-12-31+1 天外的子叶更晚?→ 取最大 = 2026-01-06)
    expect(span(rows, "P")).toEqual(["2020-01-01 00:00", "2026-01-06 10:00"]);
  });

  it("多级(祖→父→孙)逐级并入(spec 0407):祖父包络含中间父自有", () => {
    const rows = [
      row({ itemId: "G", parentItemId: null, startDate: "2019-01-01" }),
      row({ itemId: "P", parentItemId: "G", startDate: "2020-01-01" }),
      row({ itemId: "L1", parentItemId: "P", startDate: "2026-01-05T10:00" }),
      row({ itemId: "L2", parentItemId: "P", startDate: "2026-01-07T10:00" }),
    ];
    // G 含自身 2019-01-01 + 中间父 2020-01-01 + 孙叶;P 含自身 2020-01-01 + 孙叶
    expect(span(rows, "G")).toEqual(["2019-01-01 00:00", "2026-01-07 10:00"]);
    expect(span(rows, "P")).toEqual(["2020-01-01 00:00", "2026-01-07 10:00"]);
    // 孙叶自身不受影响
    expect(span(rows, "L1")).toEqual(["2026-01-05 10:00", "2026-01-05 10:00"]);
  });

  it("有子兄弟的自有元素也计入(spec 0407)", () => {
    const rows = [
      row({ itemId: "A", parentItemId: "P", startDate: "2019-05-05" }),
      row({ itemId: "A1", parentItemId: "A", startDate: "2026-01-05T10:00" }),
      leaf({ itemId: "B", startDate: "2026-01-09T10:00" }),
    ];
    // A 是 P 的子且有子 → 新规则下 A 自有 2019-05-05 也并入 P 包络
    expect(span(rows, "P")).toEqual(["2019-05-05 00:00", "2026-01-09 10:00"]);
    // A 自身包络 = 自有 2019-05-05 ∪ A1 2026-01-05
    expect(span(rows, "A")).toEqual(["2019-05-05 00:00", "2026-01-05 10:00"]);
  });

  it("返回 ISO 串", () => {
    const s = env([leaf({ startDate: "2026-01-05T10:00" })]).summaryOf("P")!;
    expect(s[0]).toMatch(/^\d{4}-\d{2}-\d{2}T.*Z$/);
    expect(s[1]).toMatch(/Z$/);
  });
});

describe("descendantsOf(YPJ-222 折叠徽标计数)", () => {
  const rows = [
    row({ itemId: "G", parentItemId: null }),
    row({ itemId: "P", parentItemId: "G" }),
    row({ itemId: "L1", parentItemId: "P" }),
    row({ itemId: "L2", parentItemId: "P" }),
    row({ itemId: "L3", parentItemId: "G" }),
  ];

  it("叶 → 0", () => {
    expect(env(rows).descendantsOf("L1")).toBe(0);
  });

  it("直接子女", () => {
    expect(env(rows).descendantsOf("P")).toBe(2);
  });

  it("任意深度全计(孙也计且不重复)", () => {
    expect(env(rows).descendantsOf("G")).toBe(4);
  });

  it("rows 为 null → 0", () => {
    expect(env(null).descendantsOf("G")).toBe(0);
  });

  it("不存在的 id → 0", () => {
    expect(env(rows).descendantsOf("NOPE")).toBe(0);
  });
});

describe("visible:折叠语义", () => {
  const rows = [
    row({ itemId: "G", parentItemId: null, startDate: "2026-01-05" }),
    row({ itemId: "P", parentItemId: "G", startDate: "2026-01-05" }),
    row({ itemId: "L1", parentItemId: "P", startDate: "2026-01-05" }),
    row({ itemId: "L2", parentItemId: "P", startDate: "2026-01-06" }),
    row({ itemId: "L3", parentItemId: "G", startDate: "2026-01-07" }),
  ];

  it("无折叠 → 全量且保持顺序", () => {
    expect(ids(env(rows).visible)).toEqual(["G", "P", "L1", "L2", "L3"]);
  });

  it("折叠中间父 → 其子隐藏、父与祖父保留", () => {
    expect(ids(env(rows, { collapsed: new Set(["P"]) }).visible)).toEqual([
      "G",
      "P",
      "L3",
    ]);
  });

  it("折叠根 → 只剩根", () => {
    expect(ids(env(rows, { collapsed: new Set(["G"]) }).visible)).toEqual([
      "G",
    ]);
  });

  it("折叠叶(无后代)→ 无影响", () => {
    expect(ids(env(rows, { collapsed: new Set(["L1"]) }).visible)).toEqual([
      "G",
      "P",
      "L1",
      "L2",
      "L3",
    ]);
  });

  it("折叠集合含不存在 id → 无影响", () => {
    expect(env(rows, { collapsed: new Set(["NOPE"]) }).visible).toHaveLength(5);
  });

  it("多父同时折叠 → 各自后代隐藏", () => {
    expect(ids(env(rows, { collapsed: new Set(["G", "P"]) }).visible)).toEqual([
      "G",
    ]);
  });

  it("rows 为 null → 空", () => {
    expect(env(null).visible).toHaveLength(0);
  });
});

describe("hasKid / 已排期分组(SRS §5.4)", () => {
  const rows = [
    row({ itemId: "empty" }),
    row({ itemId: "groupOnly" }),
    row({ itemId: "anchor", anchorDate: "2026-01-05" }),
    row({ itemId: "actualStart", actualStart: "2026-01-05T10:00" }),
    row({ itemId: "dueOnly", dueDate: "2026-01-05" }),
    row({ itemId: "parent" }),
    row({ itemId: "kid", parentItemId: "parent" }),
  ];
  const e = env(rows, {
    groupStartOf: (r) => (r.itemId === "groupOnly" ? "2026-01-06" : null),
  });

  it("hasKid:叶 false / 有子 true", () => {
    expect(e.hasKid(rows[1])).toBe(false);
    expect(e.hasKid(rows[5])).toBe(true);
  });

  it("unscheduled = 全链无任何可渲染元素", () => {
    expect(ids(e.unscheduled)).toEqual(["empty", "kid"]);
  });

  it("scheduled = 有日期/锚/actualStart/组锚/有子", () => {
    expect(ids(e.scheduled)).toEqual([
      "groupOnly",
      "anchor",
      "actualStart",
      "dueOnly",
      "parent",
    ]);
  });

  it("仅 actualEnd 的完成点不入未排期(评审 P0-2:完成点须在主面板渲染)", () => {
    const only = env([row({ itemId: "x", actualEnd: "2026-01-05T10:00" })]);
    expect(only.unscheduled).toHaveLength(0);
  });

  it("仅 actualEnd 的完成点入 scheduled(YPJ-355/A78:两谓词互补)", () => {
    const only = env([row({ itemId: "x", actualEnd: "2026-01-05T10:00" })]);
    expect(ids(only.scheduled)).toEqual(["x"]);
    // 两分组互补:visible = scheduled ∪ unscheduled
    expect([...ids(only.scheduled), ...ids(only.unscheduled)]).toEqual(
      ids(only.visible),
    );
  });

  it("scheduled + unscheduled 都在 visible 内且不重叠", () => {
    const all = [...ids(e.scheduled), ...ids(e.unscheduled)];
    expect(new Set(all).size).toBe(all.length);
    for (const id of all) expect(ids(e.visible)).toContain(id);
  });

  it("折叠隐藏的后代不进任一分组", () => {
    const e2 = env(rows, {
      collapsed: new Set(["parent"]),
      groupStartOf: (r) => (r.itemId === "groupOnly" ? "2026-01-06" : null),
    });
    expect(ids(e2.unscheduled)).toEqual(["empty"]);
  });
});

describe("completedRows / mainRows(SRS §10.6)", () => {
  const withDate = (
    itemId: string,
    parentItemId: string | null,
    statusType: string | null,
  ) => row({ itemId, parentItemId, statusType, startDate: "2026-01-05" });

  it("叶 FINAL → 已完成;叶 ACTIVE → 主面板", () => {
    const e = env([
      withDate("f", null, "FINAL"),
      withDate("a", null, "ACTIVE"),
    ]);
    expect(ids(e.completedRows)).toEqual(["f"]);
    expect(ids(e.mainRows)).toEqual(["a"]);
  });

  it("父 FINAL 且子全 FINAL → 整子树摘入已完成", () => {
    const e = env([
      withDate("P", null, "FINAL"),
      withDate("L1", "P", "FINAL"),
      withDate("L2", "P", "FINAL"),
    ]);
    expect(ids(e.completedRows)).toEqual(["P", "L1", "L2"]);
    expect(e.mainRows).toHaveLength(0);
  });

  it("父 FINAL 但有一子未完 → 父留主面板(防孤儿断树)", () => {
    const e = env([
      withDate("P", null, "FINAL"),
      withDate("L1", "P", "FINAL"),
      withDate("L2", "P", "ACTIVE"),
    ]);
    expect(ids(e.completedRows)).toEqual(["L1"]);
    expect(ids(e.mainRows)).toEqual(["P", "L2"]);
  });

  it("父 ACTIVE 子全 FINAL → 父主面板", () => {
    const e = env([
      withDate("P", null, "ACTIVE"),
      withDate("L1", "P", "FINAL"),
    ]);
    expect(ids(e.mainRows)).toEqual(["P"]);
    expect(ids(e.completedRows)).toEqual(["L1"]);
  });

  it("两级全 FINAL → 全部已完成", () => {
    const e = env([
      withDate("G", null, "FINAL"),
      withDate("P", "G", "FINAL"),
      withDate("L", "P", "FINAL"),
    ]);
    expect(ids(e.completedRows)).toEqual(["G", "P", "L"]);
    expect(e.mainRows).toHaveLength(0);
  });

  it("无日期 FINAL 行不在 scheduled,故也进不了已完成组", () => {
    const e = env([row({ itemId: "x", statusType: "FINAL" })]);
    expect(e.scheduled).toHaveLength(0);
    expect(e.completedRows).toHaveLength(0);
    expect(e.mainRows).toHaveLength(0);
  });

  it("start 类型行与 active 行同归主面板", () => {
    const e = env([withDate("s", null, "START"), withDate("x", null, null)]);
    expect(ids(e.mainRows)).toEqual(["s", "x"]);
  });
});
