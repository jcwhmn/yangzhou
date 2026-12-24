import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ActualBar } from "./ActualBar";
import { BaselineBar } from "./BaselineBar";
import { GridLines } from "./GridLines";
import { OffsetBadge } from "./OffsetBadge";
import { PlanBar } from "./PlanBar";
import { ProgressOverlay } from "./ProgressOverlay";
import { SummaryBar } from "./SummaryBar";
import { TodayLine } from "./TodayLine";
import { DAY_ROW, WEEK_ROW, row } from "./testUtils";

/** spec 0223 GB1–GB12:计划/实际/汇总条的 testid 分支与条件渲染(不出像素断言)。 */
const planBase = {
  r: row(),
  visible: true,
  isFinal: false,
  left: 10,
  width: 100,
  planIsBar: true,
  dueOnly: false,
  caseNo: 2,
  fillW: 0,
};

describe("GanttBars", () => {
  it("GB1:计划条无进度覆盖", () => {
    const { container } = render(<PlanBar {...planBase} />);
    expect(
      container.querySelector('[data-testid="gantt-bar-YPJ-7"]'),
    ).toBeTruthy();
    expect(
      container.querySelector('[data-testid="gantt-fill-YPJ-7"]'),
    ).toBeNull();
  });

  it("GB2:fillW>0 出进度覆盖", () => {
    const { container } = render(<PlanBar {...planBase} fillW={40} />);
    expect(
      container.querySelector('[data-testid="gantt-fill-YPJ-7"]'),
    ).toBeTruthy();
  });

  it("GB3:dueOnly 菱形分支无圆点 testid", () => {
    const { container } = render(
      <PlanBar {...planBase} planIsBar={false} dueOnly />,
    );
    expect(
      container.querySelector('[data-testid="gantt-bar-YPJ-7"]'),
    ).toBeTruthy();
    expect(
      container.querySelector('[data-testid^="gantt-plandot-"]'),
    ).toBeNull();
    expect(
      container.querySelector('[data-testid^="gantt-anchor-"]'),
    ).toBeNull();
    expect(
      container.querySelector('[data-testid^="gantt-grouppoint-"]'),
    ).toBeNull();
  });

  it("GB4:有锚无开始 → anchor 圆点", () => {
    const { container } = render(
      <PlanBar
        {...planBase}
        planIsBar={false}
        r={row({
          anchorDate: "2026-12-02T09:00",
          startDate: null,
          statusType: "ACTIVE",
        })}
      />,
    );
    expect(
      container.querySelector('[data-testid="gantt-anchor-YPJ-7"]'),
    ).toBeTruthy();
  });

  it("GB5:case1 → grouppoint;终态带 data-final", () => {
    const { container } = render(
      <PlanBar
        {...planBase}
        planIsBar={false}
        caseNo={1}
        isFinal
        r={row({ statusType: "FINAL" })}
      />,
    );
    expect(
      container.querySelector('[data-testid="gantt-grouppoint-YPJ-7"]'),
    ).toBeTruthy();
    expect(
      container
        .querySelector('[data-testid="gantt-bar-YPJ-7"]')
        ?.getAttribute("data-final"),
    ).toBe("");
  });

  it("GB6:实际条——actPct 决定是否有覆盖层", () => {
    const base = {
      visible: true,
      left: 10,
      width: 100,
      color: "orange",
      isFinal: false,
      completeDot: false,
      completeLeft: 0,
      number: "YPJ-7",
    };
    const { container, rerender } = render(<ActualBar {...base} actPct={50} />);
    const bar = container.querySelector('[data-testid="gantt-actual-YPJ-7"]')!;
    expect(bar.querySelectorAll("div")).toHaveLength(2); // 条 + 覆盖
    rerender(<ActualBar {...base} actPct={null} />);
    expect(bar.querySelectorAll("div")).toHaveLength(1);
  });

  it("GB7:完成点仅在 completeDot;visible=false 不出实际条", () => {
    const base = {
      visible: true,
      left: 10,
      width: 100,
      color: "green",
      actPct: null,
      isFinal: true,
      completeDot: true,
      completeLeft: 50,
      number: "YPJ-7",
    };
    const { container, rerender } = render(<ActualBar {...base} />);
    expect(
      container.querySelector('[data-testid="gantt-complete-YPJ-7"]'),
    ).toBeTruthy();
    rerender(<ActualBar {...base} visible={false} />);
    expect(
      container.querySelector('[data-testid="gantt-actual-YPJ-7"]'),
    ).toBeNull();
  });

  it("GB8:无汇总 → 无汇总条、无折叠徽标", () => {
    const { container } = render(
      <SummaryBar
        summary={null}
        summaryLeft={0}
        summaryWidth={100}
        collapsed
        descendants={0}
        number="YPJ-7"
      />,
    );
    expect(container.querySelector("[data-summary]")).toBeNull();
    expect(
      container.querySelector('[data-testid="gantt-collapsed-YPJ-7"]'),
    ).toBeNull();
  });

  it("GB9:汇总条存在;折叠时出聚合徽标", () => {
    const { container } = render(
      <SummaryBar
        summary={["a", "b"]}
        summaryLeft={0}
        summaryWidth={100}
        collapsed
        descendants={2}
        number="YPJ-7"
      />,
    );
    expect(container.querySelector("[data-summary]")).toBeTruthy();
    expect(
      container.querySelector('[data-testid="gantt-collapsed-YPJ-7"]')
        ?.textContent,
    ).toBe("+2 子任务");
  });

  it("GB10:进度覆盖 testid 跟随票号", () => {
    render(<ProgressOverlay fillW={30} width={100} number="YPJ-7" />);
    expect(screen.getByTestId("gantt-fill-YPJ-7")).toBeTruthy();
  });

  it("GB11:偏移徽标仅 badge 非空", () => {
    const { container, rerender } = render(
      <OffsetBadge badge={null} left={0} number="YPJ-7" />,
    );
    expect(
      container.querySelector('[data-testid="gantt-offset-YPJ-7"]'),
    ).toBeNull();
    rerender(
      <OffsetBadge
        badge={{ label: "+2d", color: "red" }}
        left={0}
        number="YPJ-7"
      />,
    );
    expect(
      container.querySelector('[data-testid="gantt-offset-YPJ-7"]')
        ?.textContent,
    ).toBe("+2d");
  });

  it("GB13(YPJ-210):基线条 testid 随票号", () => {
    const { container } = render(
      <BaselineBar number="YPJ-7" left={10} width={0} />,
    );
    expect(
      container.querySelector('[data-testid="gantt-baseline-YPJ-7"]'),
    ).toBeTruthy();
  });

  it("GB12:今日线仅在轴内;网格线需要 day/hour 行", () => {
    const { container, rerender } = render(
      <TodayLine todayX={-1} timelineW={100} />,
    );
    expect(container.firstChild).toBeNull();
    rerender(<TodayLine todayX={50} timelineW={100} />);
    expect(container.firstChild).not.toBeNull();

    const grid = render(<GridLines headerRows={[WEEK_ROW]} />);
    expect(grid.container.firstChild).toBeNull();
    const grid2 = render(<GridLines headerRows={[WEEK_ROW, DAY_ROW]} />);
    expect(grid2.container.querySelectorAll("div")).toHaveLength(2);
  });

  it("GB13:critical → 红描边 + 「关键」标记;非关键不出(YPJ-211/spec 0415)", () => {
    const { container, rerender } = render(<PlanBar {...planBase} critical />);
    expect(
      container.querySelector('[data-testid="gantt-critical-YPJ-7"]')
        ?.textContent,
    ).toBe("关键");
    rerender(<PlanBar {...planBase} />);
    expect(
      container.querySelector('[data-testid="gantt-critical-YPJ-7"]'),
    ).toBeNull();
  });

  it("GB14:critical 但 invisible → 不出标记(隐藏行不亮)", () => {
    const { container } = render(
      <PlanBar {...planBase} visible={false} critical />,
    );
    expect(
      container.querySelector('[data-testid="gantt-critical-YPJ-7"]'),
    ).toBeNull();
  });
});
