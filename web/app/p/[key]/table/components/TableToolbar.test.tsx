import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import TableToolbar from "./TableToolbar";

/** spec 0223 TB1–TB5:视图切换、保存态、删除入口。 */
type Props = Parameters<typeof TableToolbar>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    selectedView: null,
    views: [
      { viewId: "v1", name: "我的", filters: {}, columns: {} },
      { viewId: "v2", name: "风险", filters: {}, columns: {} },
    ],
    selectedName: "",
    dirty: false,
    loaded: true,
    onViewChange: vi.fn(),
    onSave: vi.fn(),
    onSaveAs: vi.fn(),
    onDelete: vi.fn(),
    ...over,
  };
  const r = render(<TableToolbar {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<TableToolbar {...props} {...n} />),
  };
}

describe("TableToolbar", () => {
  it("TB1:标题带项目 key", () => {
    setup();
    expect(screen.getByText("YPJ · 表格")).toBeTruthy();
  });

  it("TB2:视图下拉——默认视图 + 已存视图,切换回调", () => {
    const { props } = setup();
    fireEvent.click(screen.getByRole("combobox", { name: t.view.name }));
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    expect(options.map((o) => o.textContent?.replace(/\s/g, ""))).toEqual([
      t.view.defaultView.replace(/\s/g, ""),
      "我的",
      "风险",
    ]);
    fireEvent.click(options[2]);
    expect(props.onViewChange).toHaveBeenCalledWith("v2");
  });

  it("TB3:dirty 标记 + 未加载禁用保存/另存", () => {
    const { rerender } = setup({ dirty: true });
    const save = screen.getByRole("button", { name: /保存/ });
    expect(save.textContent).toContain("·");

    rerender({ loaded: false });
    expect(
      screen.getByRole("button", { name: /保存/ }).hasAttribute("disabled"),
    ).toBe(true);
    expect(
      screen
        .getByRole("button", { name: t.view.saveAs })
        .hasAttribute("disabled"),
    ).toBe(true);
  });

  it("TB4:删除视图仅在选中时出现", () => {
    const { props, rerender } = setup();
    expect(screen.queryByRole("button", { name: t.view.delete })).toBeNull();
    rerender({ selectedView: "v1" });
    fireEvent.click(screen.getByRole("button", { name: t.view.delete }));
    expect(props.onDelete).toHaveBeenCalledTimes(1);
  });

  it("TB5:保存与另存为回调", () => {
    const { props } = setup();
    fireEvent.click(screen.getByRole("button", { name: t.view.save }));
    expect(props.onSave).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole("button", { name: t.view.saveAs }));
    expect(props.onSaveAs).toHaveBeenCalledTimes(1);
  });
});
