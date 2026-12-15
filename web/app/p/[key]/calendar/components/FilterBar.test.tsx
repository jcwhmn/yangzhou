import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { FilterBar } from "./FilterBar";
import type { ScopeSel } from "../hooks/useCalendarData";
import type { CalendarFilter } from "../utils/filters";

const scope: ScopeSel = { board: true, sprintIds: [] };
const filter: CalendarFilter = { assignees: [], statuses: [] };

const SPRINTS = [
  { groupId: "g1", name: "V37" },
  { groupId: "g2", name: "V39" },
];
const MEMBERS = [
  { memberId: "m1", displayName: "老大" },
  { memberId: "m2", displayName: "老二" },
];
const STATUSES = [
  { name: "To Do", statusType: "START" },
  { name: "Done", statusType: "FINAL" },
];

const renderBar = (over: Partial<Parameters<typeof FilterBar>[0]> = {}) =>
  render(
    <FilterBar
      scope={scope}
      filter={filter}
      sprintOpts={SPRINTS}
      assigneeOpts={MEMBERS}
      statuses={STATUSES}
      onScope={vi.fn()}
      onFilter={vi.fn()}
      {...over}
    />,
  );

/** spec 0298 §4:FilterBar 分支(多选下拉 + chips + Clear All) */
describe("FilterBar", () => {
  it("B1 勾 sprint1 → onScope 收到 sprintIds", () => {
    const onScope = vi.fn();
    renderBar({ onScope });
    // MUI Select:mouseDown 开菜单;点 option 选中(spec 0221 惯例)
    fireEvent.mouseDown(screen.getByTestId("calendar-scope"));
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", { name: "V37" }),
    );
    expect(onScope).toHaveBeenCalledWith({ board: true, sprintIds: ["g1"] });
  });

  it("B1b 勾负责人甲 → onFilter 收到 assignees", () => {
    const onFilter = vi.fn();
    renderBar({ onFilter });
    fireEvent.mouseDown(screen.getByTestId("calendar-assignee"));
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", { name: "老大" }),
    );
    expect(onFilter).toHaveBeenCalledWith({
      assignees: ["老大"],
      statuses: [],
    });
  });

  it("B2 取消「看板」勾选 → board=false(R3 语义)", () => {
    const onScope = vi.fn();
    renderBar({ onScope });
    fireEvent.mouseDown(screen.getByTestId("calendar-scope"));
    fireEvent.click(
      within(screen.getByRole("listbox")).getByTestId("calendar-scope-board"),
    );
    expect(onScope).toHaveBeenCalledWith({ board: false, sprintIds: [] });
  });

  it("B3 有启用条件时显示 chips + Clear All;点击清空回调两组空值", () => {
    const onScope = vi.fn();
    const onFilter = vi.fn();
    renderBar({
      scope: { board: true, sprintIds: ["g1"] },
      filter: { assignees: ["老大"], statuses: [] },
      onScope,
      onFilter,
    });
    const chips = screen.getAllByTestId("calendar-filter-chip");
    expect(chips.length).toBe(2); // 范围 + 负责人
    fireEvent.click(screen.getByTestId("calendar-clear-all"));
    expect(onScope).toHaveBeenCalledWith({ board: true, sprintIds: [] });
    expect(onFilter).toHaveBeenCalledWith({ assignees: [], statuses: [] });
  });

  it("B4 缺省无筛选 → 无 Clear All,提示缺省范围(看板)", () => {
    renderBar();
    expect(screen.queryByTestId("calendar-clear-all")).toBeNull();
    expect(screen.getByText("范围:看板")).toBeTruthy();
  });

  it("B5 状态筛选值回显 chips", () => {
    renderBar({ filter: { assignees: [], statuses: ["Done"] } });
    expect(screen.getByText("状态:Done")).toBeTruthy();
  });
});
