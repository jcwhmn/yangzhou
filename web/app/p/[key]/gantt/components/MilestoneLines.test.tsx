import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { MilestoneLines, markerDatesOf } from "./MilestoneLines";
import { ms, rel, xOf } from "./testUtils";
import type { MilestoneMarker, ReleaseMarker } from "../types";

/** spec 0223 ML1–ML8:marker 构造规则、分层上限、轴日期集。 */
function setup(markers: MilestoneMarker[], releases: ReleaseMarker[] = []) {
  return render(
    <MilestoneLines ms={markers} rel={releases} xOf={xOf} projectKey="YPJ" />,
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

  it("ML8:markerDatesOf —— cancelled/空日期不入,released 用 releasedDate", () => {
    expect(
      markerDatesOf(
        [
          ms({ targetDate: "2026-12-03" }),
          ms({ status: "cancelled", targetDate: "2026-12-03" }),
          ms({ targetDate: null }),
        ],
        [
          rel({
            status: "released",
            releasedDate: "2026-12-06",
            targetDate: "2026-12-01",
          }),
          rel({ status: "planned", targetDate: null }),
        ],
      ),
    ).toEqual(["2026-12-03", "2026-12-06"]);
  });
});
