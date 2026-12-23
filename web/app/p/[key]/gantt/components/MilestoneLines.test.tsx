import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { MilestoneLines, flagBandHeight } from "./MilestoneLines";
import { ms, rel, xOf } from "./testUtils";
import type { MilestoneMarker, ReleaseMarker } from "../types";

/** spec 0223 ML1–ML7:marker 构造规则、分层上限;spec 0370(YPJ-378):范围外不渲染。 */
const DEC: [number, number] = [+new Date(2026, 11, 1), +new Date(2027, 0, 1)];

function setup(
  markers: MilestoneMarker[],
  releases: ReleaseMarker[] = [],
  range: [number, number] = DEC,
) {
  return render(
    <MilestoneLines
      ms={markers}
      rel={releases}
      xOf={xOf}
      projectKey="YPJ"
      range={range}
    />,
  );
}

describe("MilestoneLines", () => {
  it("ML1:全空 → 不渲染", () => {
    const { container } = setup([], []);
    expect(container.firstChild).toBeNull();
  });

  it("ML2:planned 出旗+线含 gate,cancelled 与无目标日跳过", () => {
    const { container } = setup([
      ms({ milestoneId: "m1" }),
      ms({ milestoneId: "m2", status: "cancelled" }),
      ms({ milestoneId: "m3", targetDate: null }),
    ]);
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-flag-"]'),
    ).toHaveLength(1);
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-line-"]'),
    ).toHaveLength(1);
    expect(
      container.querySelector('[data-testid="gantt-ms-flag-m1"]')?.textContent,
    ).toContain("1/2");
  });

  it("ML3:in_progress 出旗标(虚线由样式表达,不断言)", () => {
    const { container } = setup([
      ms({ milestoneId: "m1", status: "in_progress" }),
    ]);
    expect(
      container.querySelector('[data-testid="gantt-ms-flag-m1"]'),
    ).toBeTruthy();
    expect(
      container.querySelector('[data-testid="gantt-ms-line-m1"]'),
    ).toBeTruthy();
  });

  it("ML4:released 用 releasedDate;无 releasedDate 跳过", () => {
    const { container } = setup(
      [],
      [
        rel({
          releaseId: "r1",
          status: "released",
          releasedDate: "2026-12-06",
          targetDate: "2026-12-01",
        }),
        rel({ releaseId: "r2", status: "released", releasedDate: null }),
      ],
    );
    expect(
      container.querySelector('[data-testid="gantt-rel-line-r1"]'),
    ).toBeTruthy();
    expect(
      container.querySelector('[data-testid="gantt-rel-flag-r1"]')?.textContent,
    ).toContain("v1");
    expect(
      container.querySelector('[data-testid="gantt-rel-line-r2"]'),
    ).toBeNull();
  });

  it("ML5:planned release(超期/不超期)都出线", () => {
    const { container } = setup(
      [],
      [
        rel({ releaseId: "r1", overdue: true }),
        rel({ releaseId: "r2", overdue: false, targetDate: "2026-12-08" }),
      ],
    );
    expect(
      container.querySelectorAll('[data-testid^="gantt-rel-line-"]'),
    ).toHaveLength(2);
  });

  it("ML6:同 x 两 marker → 两层旗标都在", () => {
    const { container } = setup(
      [ms({ milestoneId: "m1", targetDate: "2026-12-03" })],
      [rel({ releaseId: "r1", targetDate: "2026-12-03" })],
    );
    expect(
      container.querySelectorAll(
        '[data-testid^="gantt-ms-flag-"], [data-testid^="gantt-rel-flag-"]',
      ),
    ).toHaveLength(2);
  });

  it("ML7:同 x 四 marker → 旗标上限 3,第 4 个只出线", () => {
    const { container } = setup([
      ms({ milestoneId: "m1", name: "M1" }),
      ms({ milestoneId: "m2", name: "M2" }),
      ms({ milestoneId: "m3", name: "M3" }),
      ms({ milestoneId: "m4", name: "M4" }),
    ]);
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-flag-"]'),
    ).toHaveLength(3);
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-line-"]'),
    ).toHaveLength(4);
  });

  it("ML8 轴内 marker 照常出线+旗", () => {
    const { container } = setup([
      ms({ milestoneId: "m1", targetDate: "2026-12-03" }),
    ]);
    expect(
      container.querySelector('[data-testid="gantt-ms-line-m1"]'),
    ).toBeTruthy();
    expect(
      container.querySelector('[data-testid="gantt-ms-flag-m1"]'),
    ).toBeTruthy();
  });

  it("ML9 轴外 marker 整条不渲染(早于轴 / 晚于轴)", () => {
    const { container } = setup(
      [
        ms({ milestoneId: "early", targetDate: "2026-10-18" }),
        ms({ milestoneId: "late", targetDate: "2027-02-01" }),
        ms({ milestoneId: "in", targetDate: "2026-12-03" }),
      ],
      [],
    );
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-flag-"]'),
    ).toHaveLength(1);
    expect(
      container.querySelectorAll('[data-testid^="gantt-ms-line-"]'),
    ).toHaveLength(1);
    expect(
      container.querySelector('[data-testid="gantt-ms-line-early"]'),
    ).toBeNull();
    expect(
      container.querySelector('[data-testid="gantt-ms-line-late"]'),
    ).toBeNull();
  });

  it("ML10 released release 用 releasedDate 判轴内", () => {
    const { container } = setup(
      [],
      [
        rel({
          releaseId: "r1",
          status: "released",
          targetDate: "2026-10-01",
          releasedDate: "2026-12-06",
        }),
      ],
    );
    expect(
      container.querySelector('[data-testid="gantt-rel-line-r1"]'),
    ).toBeTruthy();
  });

  it("ML11:flagBandHeight —— 0/1/2/3 层;无 marker 0;轴外不占带(YPJ-406+0370)", () => {
    expect(flagBandHeight([], [], xOf, DEC)).toBe(0);
    expect(flagBandHeight([ms({ milestoneId: "m1" })], [], xOf, DEC)).toBe(20);
    expect(
      flagBandHeight(
        [ms({ milestoneId: "m1", targetDate: "2026-12-03" })],
        [rel({ releaseId: "r1", targetDate: "2026-12-03" })],
        xOf,
        DEC,
      ),
    ).toBe(40);
    expect(
      flagBandHeight(
        ["m1", "m2", "m3", "m4"].map((id) => ms({ milestoneId: id })),
        [],
        xOf,
        DEC,
      ),
    ).toBe(60); // 上限 3 层,第 4 个只出线仍不超高
    expect(
      flagBandHeight(
        [ms({ milestoneId: "m1", targetDate: "2026-10-18" })], // 轴外(YPJ-378)
        [],
        xOf,
        DEC,
      ),
    ).toBe(0);
  });
});
