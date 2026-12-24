import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { HoverCard } from "./HoverCard";
import { LegendPopover } from "./LegendPopover";
import { TimelineHeader } from "./TimelineHeader";
import { UnscheduledGroup } from "./UnscheduledGroup";
import { DAY_ROW, WEEK_ROW, row } from "./testUtils";

/** spec 0223 HL1–HL8:hover 卡文案段、图例开合、未排期组、刻度头。 */
describe("HoverCard", () => {
  it("HL1:空日期 → 计划占位,无实际/清单/锚点行", () => {
    render(<HoverCard r={row({ startDate: null, dueDate: null })} wd={null} />);
    expect(screen.getByText(/计划:\? → \?/)).toBeTruthy();
    expect(screen.queryByText(/实际:/)).toBeNull();
    expect(screen.queryByText(/清单:/)).toBeNull();
    expect(screen.queryByText(/锚点:/)).toBeNull();
  });

  it("HL2:终态实际段含结束与工时,不出「上次完成」", () => {
    render(
      <HoverCard
        r={row({
          statusType: "FINAL",
          actualStart: "2026-12-01T09:00",
          actualEnd: "2026-12-01T18:00",
          assigneeName: "甲",
        })}
        wd={null}
      />,
    );
    expect(
      screen.getByText(/实际:2026-12-01 09:00 → 2026-12-01 18:00 · 工时 9h/),
    ).toBeTruthy();
    expect(screen.getByText(/Doing · 甲/)).toBeTruthy();
    expect(screen.queryByText(/上次完成/)).toBeNull();
  });

  it("HL3:返工行已消亡(0377/YPJ-635):非 FINAL 行不出「上次完成」,清单/锚点照常", () => {
    render(
      <HoverCard
        r={row({
          statusType: "ACTIVE",
          actualStart: "2026-12-01T09:00",
          actualEnd: null,
          checklistDone: 2,
          checklistTotal: 5,
          anchorDate: "2026-12-02T09:00",
        })}
        wd={null}
      />,
    );
    expect(screen.queryByText(/上次完成/)).toBeNull();
    expect(screen.getByText(/实际:2026-12-01 09:00 → 进行中/)).toBeTruthy();
    expect(screen.getByText("清单:2/5")).toBeTruthy();
    expect(screen.getByText("锚点:2026-12-02 09:00(依赖落位)")).toBeTruthy();
  });

  it("HL9:前导轮逐段列明 + 工时合计(0262/YPJ-377)", () => {
    render(
      <HoverCard
        r={row({
          actualStart: "2026-11-30T09:00",
          prevSegments: [
            { startedAt: "2026-11-01T09:00", endedAt: "2026-11-03T18:00" },
            { startedAt: "2026-11-10T09:00", endedAt: "2026-11-12T18:00" },
          ],
          totalMinutes: 2400,
        })}
        wd={null}
      />,
    );
    expect(
      screen.getByText(/上一轮:2026-11-01 09:00 → 2026-11-03 18:00/),
    ).toBeTruthy();
    expect(
      screen.getByText(/上一轮:2026-11-10 09:00 → 2026-11-12 18:00/),
    ).toBeTruthy();
    expect(screen.getByText(/工时合计:40h/)).toBeTruthy();
  });
});

describe("LegendPopover", () => {
  it("HL4:初始不渲染浮层", () => {
    render(<LegendPopover />);
    expect(screen.getByRole("button", { name: "图例" })).toBeTruthy();
    expect(screen.queryByTestId("gantt-legend-popover")).toBeNull();
  });

  it("HL5:点开 → 行底色/条色/今日线文案", () => {
    render(<LegendPopover />);
    fireEvent.click(screen.getByRole("button", { name: "图例" }));
    expect(screen.getByTestId("gantt-legend-popover")).toBeTruthy();
    expect(screen.getByText("行底色(状态扫读)")).toBeTruthy();
    expect(screen.getByText("条色(计划/实际细读)")).toBeTruthy();
    expect(screen.getByText("父汇总条(灰蓝)")).toBeTruthy();
    expect(screen.getByText("蓝竖线 = 今天")).toBeTruthy();
  });
});

describe("UnscheduledGroup", () => {
  it("HL6:空列表不渲染", () => {
    const { container } = render(
      <UnscheduledGroup
        unscheduled={[]}
        showUnscheduled={false}
        onToggle={vi.fn()}
        projectKey="YPJ"
      />,
    );
    expect(container.firstChild).toBeNull();
  });

  it("HL7:收起/展开文案与行链接,切换回调", () => {
    const onToggle = vi.fn();
    const items = [
      row({ itemId: "u1", number: "YPJ-9", title: "未排 A" }),
      row({ itemId: "u2", number: "YPJ-10", title: "未排 B" }),
    ];
    const { rerender } = render(
      <UnscheduledGroup
        unscheduled={items}
        showUnscheduled={false}
        onToggle={onToggle}
        projectKey="YPJ"
      />,
    );
    expect(screen.getByText("▶ 未排期(2)")).toBeTruthy();
    expect(screen.queryByText("未排 A")).toBeNull();
    fireEvent.click(screen.getByText("▶ 未排期(2)"));
    expect(onToggle).toHaveBeenCalledTimes(1);

    rerender(
      <UnscheduledGroup
        unscheduled={items}
        showUnscheduled
        onToggle={onToggle}
        projectKey="YPJ"
      />,
    );
    expect(screen.getByText("▼ 未排期(2)")).toBeTruthy();
    expect(screen.getByText("未排 A")).toBeTruthy();
    expect(screen.getByText("未排 B").closest("a")?.getAttribute("href")).toBe(
      "/p/YPJ/i/YPJ-10?from=gantt",
    );
  });
});

describe("TimelineHeader", () => {
  it("HL8:每粒度一行,tick 文案", () => {
    render(<TimelineHeader headerRows={[WEEK_ROW, DAY_ROW]} />);
    expect(screen.getByTestId("gantt-row-week")).toBeTruthy();
    expect(screen.getByTestId("gantt-row-day")).toBeTruthy();
    expect(screen.getByText("W48")).toBeTruthy();
    expect(screen.getByText("12-01")).toBeTruthy();
  });

  it("HL9 交替底纹:只渲染偶段灰带,空 label tick 不出文案(spec 0418)", () => {
    const row = {
      gran: "day" as const,
      ticks: [
        { x: 10, label: "12-02", key: "d1" },
        { x: 20, label: "", key: "d2" },
      ],
    };
    const { container } = render(<TimelineHeader headerRows={[row]} />);
    // 边界 0/10/20 → 3 段,灰段 = b0[0,10] 与 b2[20,末]
    expect(screen.getAllByTestId("gantt-band-day")).toHaveLength(2);
    expect(container.textContent).toBe("12-02");
  });
});
