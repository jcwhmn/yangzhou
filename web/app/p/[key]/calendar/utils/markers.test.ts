import { describe, expect, it } from "vitest";
import { buildDayMarkers, bandDaysOf } from "./markers";
import type { MilestoneMarker, ReleaseMarker } from "../../gantt/types";

const ms = (over: Partial<MilestoneMarker> = {}): MilestoneMarker => ({
  milestoneId: "m1",
  name: "M1",
  status: "planned",
  targetDate: "2026-12-16",
  overdue: false,
  gateDone: null,
  gateTotal: null,
  daysToTarget: 5,
  ...over,
});

const rel = (over: Partial<ReleaseMarker> = {}): ReleaseMarker => ({
  releaseId: "r1",
  name: "R1",
  version: "1.0",
  stage: null,
  status: "planned",
  targetDate: "2026-12-20",
  releasedDate: null,
  overdue: false,
  ...over,
});

/** YPJ-413(spec 0303 §2):标记归一分支(语义抄甘特 MilestoneLines,落点按日)。 */
describe("buildDayMarkers", () => {
  it("M1 milestone targetDate 虚线分组,tooltip 全信息", () => {
    const map = buildDayMarkers([ms()], []);
    const list = map.get("2026-12-16")!;
    expect(list).toHaveLength(1);
    expect(list[0]).toMatchObject({
      kind: "ms",
      dashed: true,
      href: "milestones", // YPJ-579 返工 3:里程碑旗标跳里程碑列表页(过去为 "n" 笔误 → 404)
      lineOnly: false,
    });
    expect(list[0].tooltipLines.some((l) => l.includes("目标日期"))).toBe(true);
  });

  it("M2 cancelled 不画;无 targetDate 不画", () => {
    expect(
      buildDayMarkers(
        [
          ms({ status: "cancelled" }),
          ms({ milestoneId: "m2", targetDate: null }),
        ],
        [],
      ).size,
    ).toBe(0);
  });

  it("M3 released 只画 releasedDate 实线;planned 画 targetDate 虚线(甘特 0158 r2 口径)", () => {
    const map = buildDayMarkers(
      [],
      [rel({ status: "released", releasedDate: "2026-12-18" })],
    );
    expect(map.has("2026-12-20")).toBe(false);
    const list = map.get("2026-12-18")!;
    expect(list[0].dashed).toBe(false);
    expect(list[0].href).toBe("releases");
    const planned = buildDayMarkers([], [rel()]).get("2026-12-20")!;
    expect(planned[0].dashed).toBe(true);
  });

  it("M4 同日 >3 → 全组 lineOnly", () => {
    const many = Array.from({ length: 4 }, (_, i) =>
      ms({ milestoneId: `m${i}`, name: `M${i}` }),
    );
    const list = buildDayMarkers(many, []).get("2026-12-16")!;
    expect(list).toHaveLength(4);
    expect(list.every((m) => m.lineOnly)).toBe(true);
  });

  it("M5 同日 ≤3 → 不 lineOnly;不同日各分组", () => {
    const three = Array.from({ length: 3 }, (_, i) =>
      ms({ milestoneId: `m${i}`, name: `M${i}` }),
    );
    expect(
      buildDayMarkers(three, [])
        .get("2026-12-16")!
        .every((m) => !m.lineOnly),
    ).toBe(true);
  });
});

// spec 0303 分支补齐(CI 门:app 下 utils 组 branches 需 ≥90):
// daysText 四路 / 关口就绪度 / version 有无 / 两处 continue。
it("M6 daysText 四路:已超期优先、days null 不显示、剩 N 天、已超 N 天", () => {
  const map = buildDayMarkers(
    [
      ms({ milestoneId: "a", overdue: true, daysToTarget: -3 }),
      ms({ milestoneId: "b", daysToTarget: null }),
      ms({ milestoneId: "c", daysToTarget: 0 }),
      ms({ milestoneId: "d", daysToTarget: -2 }),
    ],
    [],
  );
  const lines = (id: string) =>
    buildDayMarkers(
      [
        ms({
          milestoneId: id,
          overdue: id === "a",
          daysToTarget: id === "b" ? null : id === "c" ? 0 : -2,
        }),
      ],
      [],
    ).get("2026-12-16")![0]!.tooltipLines;
  expect(lines("a")).toContain("已超期");
  expect(lines("b").some((l) => l.includes("剩") || l.includes("已超"))).toBe(
    false,
  );
  expect(lines("c")).toContain("剩 0 天");
  expect(lines("d")).toContain("已超 2 天");
  expect(map.size).toBe(1);
});

it("M7 关口就绪度:两值齐才出该行", () => {
  const full = buildDayMarkers([ms({ gateDone: 2, gateTotal: 3 })], []).get(
    "2026-12-16",
  )![0]!;
  expect(full.tooltipLines).toContain("关口就绪度:2/3");
  const half = buildDayMarkers([ms({ gateDone: 2, gateTotal: null })], []).get(
    "2026-12-16",
  )![0]!;
  expect(half.tooltipLines.some((l) => l.includes("关口就绪度"))).toBe(false);
});

it("M8 released 无 releasedDate 不画;planned 无 targetDate 不画", () => {
  expect(
    buildDayMarkers([], [rel({ status: "released", releasedDate: null })]).size,
  ).toBe(0);
  expect(buildDayMarkers([], [rel({ targetDate: null })]).size).toBe(0);
});

it("M9 version 有无影响 tooltip 行(含 released/planned 两路)", () => {
  const released = buildDayMarkers(
    [],
    [
      rel({
        status: "released",
        releasedDate: "2026-12-18",
        version: null,
        targetDate: null,
      }),
    ],
  ).get("2026-12-18")![0]!;
  expect(released.tooltipLines.some((l) => l.startsWith("版本:"))).toBe(false);
  expect(released.tooltipLines.some((l) => l.includes("目标发布日"))).toBe(
    false,
  );
  const planned = buildDayMarkers([], [rel({ version: null })]).get(
    "2026-12-20",
  )![0]!;
  expect(planned.tooltipLines.some((l) => l.startsWith("版本:"))).toBe(false);
});

describe("bandDaysOf", () => {
  const sp = (id: string, s: string | null, e: string | null) => ({
    sprintId: id,
    startDate: s,
    endDate: e,
  });
  const from = new Date(2026, 11, 1);
  const to = new Date(2026, 11, 31);

  it("B1 选中 sprint 的 start–end 并入带;未选不并", () => {
    const days = bandDaysOf(
      [
        sp("a", "2026-12-10", "2026-12-12"),
        sp("b", "2026-12-20", "2026-12-21"),
      ],
      ["a"],
      from,
      to,
    );
    expect(days.has("2026-12-10")).toBe(true);
    expect(days.has("2026-12-12")).toBe(true);
    expect(days.has("2026-12-20")).toBe(false);
  });

  it("B2 无 start/end 的组不画;跨出范围只并入交集", () => {
    const days = bandDaysOf(
      [sp("a", null, "2026-12-12"), sp("b", "2026-11-25", "2026-12-02")],
      ["a", "b"],
      from,
      to,
    );
    expect(days.size).toBe(2); // 12-01..12-02
  });

  it("B3 日期坏值(parseDay 失败)跳过,不抛", () => {
    const days = bandDaysOf([sp("a", "bad", "2026-12-12")], ["a"], from, to);
    expect(days.size).toBe(0);
  });
});
