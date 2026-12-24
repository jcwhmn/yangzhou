import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import GanttViewBar from "./GanttViewBar";

/** YPJ-228(spec 0416)U1/U2:视图下拉渲染 + 应用回调(viewId 或 null)。Dropdown 角色链:combobox→listbox→option。 */

const VIEWS = [
  { viewId: "v1", name: "视图甲" },
  { viewId: "v2", name: "视图乙" },
];

function setup(over: Partial<Parameters<typeof GanttViewBar>[0]> = {}) {
  const props: Parameters<typeof GanttViewBar>[0] = {
    views: VIEWS,
    selectedView: null,
    onViewChange: vi.fn(),
    onSave: vi.fn(),
    onSaveAs: vi.fn(),
    onDelete: vi.fn(),
    ...over,
  };
  render(<GanttViewBar {...props} />);
  return props;
}

describe("GanttViewBar", () => {
  it("U1:默认视图 + 视图列表渲染;未选中时无删除按钮", () => {
    setup();
    expect(screen.getByRole("combobox", { name: "视图" })).toBeDefined();
    expect(
      (screen.getByRole("combobox", { name: "视图" }) as HTMLInputElement)
        .value,
    ).toBe("默认视图"); // Dropdown 收起态 input value = 选中项文案
    expect(screen.queryByTestId("gantt-view-delete")).toBeNull();
  });

  it("U1b:选中视图时删除按钮出现;三按钮回调上行", () => {
    const props = setup({ selectedView: "v1" });
    expect(screen.getByTestId("gantt-view-delete")).toBeDefined();
    fireEvent.click(screen.getByTestId("gantt-view-save"));
    fireEvent.click(screen.getByTestId("gantt-view-save-as"));
    fireEvent.click(screen.getByTestId("gantt-view-delete"));
    expect(props.onSave).toHaveBeenCalledTimes(1);
    expect(props.onSaveAs).toHaveBeenCalledTimes(1);
    expect(props.onDelete).toHaveBeenCalledTimes(1);
  });

  it("U2:选视图 → onViewChange(viewId);回默认视图 → onViewChange(null)", () => {
    const props = setup();
    // 本仓 Dropdown(skill):fireEvent.click(input) 开
    fireEvent.click(screen.getByRole("combobox", { name: "视图" }));
    const listbox = screen.getByRole("listbox");
    fireEvent.click(within(listbox).getByRole("option", { name: "视图乙" }));
    expect(props.onViewChange).toHaveBeenCalledWith("v2");
    fireEvent.click(screen.getByRole("combobox", { name: "视图" }));
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", {
        name: "默认视图",
      }),
    );
    expect(props.onViewChange).toHaveBeenCalledWith(null);
  });
});
