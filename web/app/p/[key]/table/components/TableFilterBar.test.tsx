import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import TableFilterBar from "./TableFilterBar";
import { COLUMN_DEFS, DEFAULT_COL_ORDER, EMPTY_FILTERS } from "../shared";

/** spec 0223 FB1–FB5:搜索/筛选下拉/标签条件/列配置门/dirty。 */
type Props = Parameters<typeof TableFilterBar>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    query: "",
    onQueryChange: vi.fn(),
    filters: EMPTY_FILTERS,
    onFilterChange: vi.fn(),
    statuses: [
      { statusId: "s1", name: "To Do", position: 1 },
      { statusId: "s2", name: "Doing", position: 2 },
    ],
    assignees: ["甲", "乙"],
    labelOptions: [],
    onLabelsChange: vi.fn(),
    columns: COLUMN_DEFS,
    colOrder: DEFAULT_COL_ORDER,
    cols: {},
    dirty: false,
    loaded: true,
    onToggleCol: vi.fn(),
    onMoveCol: vi.fn(),
    onResetCols: vi.fn(),
    ...over,
  };
  const r = render(<TableFilterBar {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<TableFilterBar {...props} {...n} />),
  };
}

const combo = (name: string) => screen.getByRole("combobox", { name });

describe("TableFilterBar", () => {
  it("FB1:搜索输入透传", () => {
    const { props } = setup();
    fireEvent.change(screen.getByPlaceholderText(t.view.searchPlaceholder), {
      target: { value: "abc" },
    });
    expect(props.onQueryChange).toHaveBeenCalledWith("abc");
  });

  it("FB2:状态下拉选项与回调", () => {
    const { props } = setup();
    fireEvent.click(combo(t.view.filterStatus));
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    expect(options.map((o) => o.textContent?.replace(/\s/g, ""))).toEqual([
      "ToDo",
      "Doing",
    ]);
    fireEvent.click(options[1]);
    expect(props.onFilterChange).toHaveBeenCalledWith({ status: "Doing" });
  });

  it("FB3:负责人含未指派项、优先级四档", () => {
    const { props } = setup();
    fireEvent.click(combo(t.view.filterAssignee));
    expect(
      screen.getByRole("option", { name: t.view.unassigned }),
    ).toBeTruthy();
    fireEvent.click(screen.getByRole("option", { name: "乙" }));
    expect(props.onFilterChange).toHaveBeenCalledWith({ assignee: "乙" });

    fireEvent.click(combo(t.view.filterPriority));
    expect(
      within(screen.getByRole("listbox"))
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["P0", "P1", "P2", "P3"]);
    fireEvent.click(screen.getByRole("option", { name: "P1" }));
    expect(props.onFilterChange).toHaveBeenCalledWith({ priority: "P1" });
  });

  it("FB4:标签控件仅在有选项时出现,多选回调", () => {
    const { props, rerender } = setup();
    expect(
      screen.queryByRole("combobox", { name: t.view.filterLabels }),
    ).toBeNull();

    rerender({ labelOptions: ["A", "B"] });
    const input = screen.getByRole("combobox", { name: t.view.filterLabels });
    fireEvent.mouseDown(input); // 与 labels 段不同,筛选标签无 openOnFocus → 需点开
    fireEvent.click(screen.getByRole("option", { name: "A" }));
    expect(props.onLabelsChange).toHaveBeenCalledWith(["A"]);
  });

  it("FB5:dirty 文案;列配置 disabled 跟随 loaded", () => {
    const { rerender } = setup({ dirty: true, loaded: false });
    expect(screen.getByText(t.view.dirty)).toBeTruthy();
    const chip = screen
      .getByText(/列配置/)
      .closest(".MuiChip-root") as HTMLElement;
    expect(chip.getAttribute("aria-disabled")).toBe("true");

    rerender({ loaded: true });
    expect(chip.getAttribute("aria-disabled")).toBeNull();
    fireEvent.click(screen.getByText(/列配置/));
    expect(screen.getByText(t.view.resetCols)).toBeTruthy();
  });
});
