import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { Splitter, TitleCell, TitleColumn } from "./TitleColumn";
import { TITLE_W_DEFAULT } from "../types";
import { DAY_ROW, WEEK_ROW, row } from "./testUtils";

/** spec 0223 TC1–TC6:标题列占位/折叠/已完成组/分割条(不出像素断言)。 */
const hasKid = () => false;

function setupColumn(over: Partial<Parameters<typeof TitleColumn>[0]> = {}) {
  const props: Parameters<typeof TitleColumn>[0] = {
    titleW: 280,
    headerRows: [WEEK_ROW, DAY_ROW],
    bandHeight: 0,
    mainRows: [row(), row({ itemId: "i2", number: "YPJ-8", title: "第二票" })],
    completedRows: [],
    showCompleted: false,
    onToggleCompleted: vi.fn(),
    collapsed: new Set<string>(),
    toggle: vi.fn(),
    hasKid,
    tintOf: () => null,
    projectKey: "YPJ",
    ...over,
  };
  const r = render(<TitleColumn {...props} />);
  let current = props;
  return {
    props,
    container: r.container,
    rerender: (n: Partial<typeof props>) => {
      current = { ...current, ...n };
      r.rerender(<TitleColumn {...current} />);
    },
  };
}

describe("TitleColumn", () => {
  it("TC1:面板与主行渲染", () => {
    setupColumn();
    expect(screen.getByTestId("gantt-titlepane")).toBeTruthy();
    expect(screen.getByText("YPJ-7")).toBeTruthy();
    expect(screen.getByText("YPJ-8")).toBeTruthy();
  });

  it("TC1b:旗标带占位——bandHeight 0 不渲染,>0 出占位(YPJ-406)", () => {
    const { rerender } = setupColumn();
    expect(screen.queryByTestId("gantt-title-band-spacer")).toBeNull();
    rerender({ bandHeight: 40 });
    expect(screen.getByTestId("gantt-title-band-spacer")).toBeTruthy();
  });

  it("TC2:有子 → 折叠按钮方向与回调", () => {
    const toggle = vi.fn();
    const hasKidTrue = () => true;
    const { rerender } = render(
      <TitleColumn
        titleW={280}
        headerRows={[DAY_ROW]}
        bandHeight={0}
        mainRows={[row()]}
        completedRows={[]}
        showCompleted={false}
        onToggleCompleted={vi.fn()}
        collapsed={new Set(["i1"])}
        toggle={toggle}
        hasKid={hasKidTrue}
        tintOf={() => null}
        projectKey="YPJ"
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "▶" }));
    expect(toggle).toHaveBeenCalledWith("i1");

    rerender(
      <TitleColumn
        titleW={280}
        headerRows={[DAY_ROW]}
        bandHeight={0}
        mainRows={[row()]}
        completedRows={[]}
        showCompleted={false}
        onToggleCompleted={vi.fn()}
        collapsed={new Set()}
        toggle={toggle}
        hasKid={hasKidTrue}
        tintOf={() => null}
        projectKey="YPJ"
      />,
    );
    expect(screen.getByRole("button", { name: "▼" })).toBeTruthy();
  });

  it("TC3:无子 → 无折叠按钮,标题链接带甘特来源", () => {
    render(
      <TitleCell
        r={row()}
        projectKey="YPJ"
        hasKid={hasKid}
        toggle={vi.fn()}
        collapsed={new Set()}
        tintOf={() => null}
      />,
    );
    expect(screen.queryByRole("button", { name: "▼" })).toBeNull();
    expect(screen.getByText("示例票").closest("a")?.getAttribute("href")).toBe(
      "/p/YPJ/i/YPJ-7?from=gantt",
    );
  });

  it("TC4:预估与阻塞 chip", () => {
    const { rerender } = render(
      <TitleCell
        r={row()}
        projectKey="YPJ"
        hasKid={hasKid}
        toggle={vi.fn()}
        collapsed={new Set()}
        tintOf={() => null}
      />,
    );
    expect(screen.queryByTestId("gantt-est-YPJ-7")).toBeNull();

    rerender(
      <TitleCell
        r={row({ estimateValue: 3, estimateUnit: "day", blocked: true })}
        projectKey="YPJ"
        hasKid={hasKid}
        toggle={vi.fn()}
        collapsed={new Set()}
        tintOf={() => null}
      />,
    );
    expect(screen.getByTestId("gantt-est-YPJ-7").textContent).toBe("3d");
    expect(screen.getByTestId("gantt-blocked-YPJ-7")).toBeTruthy();
  });

  it("TC5:已完成组——无行不出、有行可展开", () => {
    const { rerender } = setupColumn();
    expect(screen.queryByTestId("gantt-completed-group")).toBeNull();

    const onToggleCompleted = vi.fn();
    rerender({
      completedRows: [
        row({ itemId: "c1", number: "YPJ-1", title: "已完成票" }),
      ],
      showCompleted: false,
      onToggleCompleted,
    });
    expect(screen.getByRole("button", { name: "▶ 已完成(1)" })).toBeTruthy();
    fireEvent.click(screen.getByTestId("gantt-completed-group"));
    expect(onToggleCompleted).toHaveBeenCalledTimes(1);

    rerender({ showCompleted: true });
    expect(screen.getByText("▼ 已完成(1)")).toBeTruthy();
    expect(screen.getByText("已完成票")).toBeTruthy();
  });

  it("TC7(YPJ-213):分组模式渲染成员组头(姓名+行数)与未指派组;树形模式不渲染组头", () => {
    const bob = row({ itemId: "b1", number: "YPJ-11", assigneeName: "Bob" });
    const u = row({ itemId: "u1", number: "YPJ-12", assigneeName: null });
    const tree = setupColumn({ mainRows: [bob, u] });
    expect(
      tree.container.querySelector('[data-testid^="gantt-group-header-"]'),
    ).toBeNull();
    tree.rerender({
      lanes: [
        { assignee: "Bob", rows: [bob] },
        { assignee: null, rows: [u] },
      ],
    });
    expect(screen.getByTestId("gantt-group-header-Bob").textContent).toContain(
      "Bob (1)",
    );
    expect(
      screen.getByTestId("gantt-group-header-unassigned").textContent,
    ).toContain("未指派 (1)");
    expect(screen.getByText("YPJ-11")).toBeTruthy();
    expect(screen.getByText("YPJ-12")).toBeTruthy();
  });

  it("TC6:Splitter——双击重置、方向键 ±16、可分隔", () => {
    const persistTitleW = vi.fn();
    render(
      <Splitter
        titleW={220}
        splitting={false}
        onSplitMouseDown={vi.fn()}
        persistTitleW={persistTitleW}
      />,
    );
    const sep = screen.getByTestId("gantt-splitter");
    expect(sep.getAttribute("role")).toBe("separator");
    fireEvent.doubleClick(sep);
    expect(persistTitleW).toHaveBeenCalledWith(TITLE_W_DEFAULT);
    fireEvent.keyDown(sep, { key: "ArrowLeft" });
    expect(persistTitleW).toHaveBeenCalledWith(204);
    fireEvent.keyDown(sep, { key: "ArrowRight" });
    expect(persistTitleW).toHaveBeenCalledWith(236);
  });
});
