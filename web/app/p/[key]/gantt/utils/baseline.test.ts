import { describe, expect, it } from "vitest";
import { ganttRow } from "../fixtures";
import { baselineGeometry } from "./baseline";

/** YPJ-210(spec 0412):基线几何分支(开关/叶行/空端/date-only 补日/最小宽)。 */
const xOfT = (t: number) => t;
const DAY_MS = 24 * 60 * 60 * 1000;

describe("baselineGeometry", () => {
  const r = ganttRow({
    baselineStartDate: "2026-12-01",
    baselineDueDate: "2026-12-02",
  });

  it("GBL1:开关关/父行/端为空 → null", () => {
    expect(baselineGeometry(r, false, true, xOfT)).toBeNull();
    expect(baselineGeometry(r, true, false, xOfT)).toBeNull();
    expect(
      baselineGeometry({ ...r, baselineStartDate: null }, true, true, xOfT),
    ).toBeNull();
    expect(
      baselineGeometry({ ...r, baselineDueDate: null }, true, true, xOfT),
    ).toBeNull();
  });

  it("GBL2:date-only due 补满当日;datetime 原样", () => {
    const g = baselineGeometry(r, true, true, xOfT)!;
    expect(g.width).toBe(2 * DAY_MS);
    const dt = baselineGeometry(
      {
        ...r,
        baselineStartDate: "2026-12-01T09:00",
        baselineDueDate: "2026-12-01T18:00",
      },
      true,
      true,
      xOfT,
    )!;
    expect(dt.width).toBe(9 * 60 * 60 * 1000);
  });

  it("GBL3:零跨度保底 3px", () => {
    const g = baselineGeometry(
      {
        ...r,
        baselineStartDate: "2026-12-01T09:00",
        baselineDueDate: "2026-12-01T09:00",
      },
      true,
      true,
      () => 0,
    )!;
    expect(g.width).toBe(3);
  });
});
