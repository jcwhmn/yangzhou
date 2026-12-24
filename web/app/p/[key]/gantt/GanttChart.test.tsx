import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { GanttChart } from "./GanttChart";
import { row, xOf } from "./components/testUtils";
import type { AssigneeLane } from "./utils/assigneeGrouping";
import type { GanttRow, HeaderRow } from "./types";

/** YPJ-213(spec 0414 T5):分组模式组头行占高(推进光标)与超载红带渲染(不出像素断言)。 */
const ganttRowOf = (over: Partial<GanttRow>) =>
  row({
    startDate: "2026-01-01",
    dueDate: "2026-01-05",
    ...over,
  });

function setupChart(lanes: AssigneeLane[] | null, mainRows: GanttRow[]) {
  return render(
    <GanttChart
      axis={{
        timelineW: 700,
        headerRows: [] as HeaderRow[],
        todayX: 100,
        start: new Date(2026, 0, 1),
        endT: new Date(2026, 0, 31).getTime(),
        pxPerDay: 10,
      }}
      mainRows={mainRows}
      completedRows={[]}
      scheduled={mainRows}
      showCompleted={false}
      showBaseline={true}
      onToggleCompleted={() => {}}
      collapsed={new Set<string>()}
      hasKid={() => false}
      tintOf={() => null}
      summaryOf={() => null}
      descendantsOf={() => 0}
      groupStartOf={() => null}
      borrowAnchorOf={() => null}
      dependencies={[]}
      xOf={(d) => xOf(d)}
      xOfT={(t) => xOf(new Date(t).toISOString().slice(0, 10)) ?? 0}
      xEndOf={() => null}
      wd={null}
      pullDefault={null}
      scrollRef={{ current: null }}
      projectKey="YPJ"
      ms={[]}
      rel={[]}
      onDragCommit={async () => {}}
      onDragError={() => {}}
      lanes={lanes}
    />,
  );
}

describe("GanttChart 分组模式(YPJ-213 spec 0414 T5)", () => {
  it("组头空行渲染;树形模式(lanes=null)不渲染组头", () => {
    const r1 = ganttRowOf({
      itemId: "r1",
      number: "YPJ-11",
      assigneeName: "Bob",
    });
    const tree = setupChart(null, [r1]);
    expect(
      tree.container.querySelector('[data-testid^="gantt-group-row-"]'),
    ).toBeNull();
    tree.unmount();

    const lanes: AssigneeLane[] = [{ assignee: "Bob", rows: [r1] }];
    const grouped = setupChart(lanes, [r1]);
    expect(
      grouped.container.querySelector('[data-testid="gantt-group-row-Bob"]'),
    ).not.toBeNull();
    expect(
      grouped.container.querySelector('[data-testid="gantt-bar-YPJ-11"]'),
    ).not.toBeNull();
  });

  it("有重叠时段 → 渲染红带;无重叠(lane 无 overloads)→ 不渲染", () => {
    const r1 = ganttRowOf({
      itemId: "r1",
      number: "YPJ-11",
      assigneeName: "Bob",
    });
    const r2 = ganttRowOf({
      itemId: "r2",
      number: "YPJ-12",
      assigneeName: "Bob",
    });
    const withBand = setupChart(
      [{ assignee: "Bob", rows: [r1, r2], overloads: [[100, 300]] }],
      [r1, r2],
    );
    const band = withBand.container.querySelector(
      '[data-testid="gantt-overload-band"]',
    ) as HTMLElement | null;
    expect(band).not.toBeNull();
    withBand.unmount();

    const noBand = setupChart(
      [{ assignee: "Bob", rows: [r1, r2], overloads: [] }],
      [r1, r2],
    );
    expect(
      noBand.container.querySelector('[data-testid="gantt-overload-band"]'),
    ).toBeNull();
  });
});
