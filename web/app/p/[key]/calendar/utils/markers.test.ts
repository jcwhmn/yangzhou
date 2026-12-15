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
      href: "n",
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
});
