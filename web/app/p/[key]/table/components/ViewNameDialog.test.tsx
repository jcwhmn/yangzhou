import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import ViewNameDialog from "./ViewNameDialog";

/** spec 0221 V1–V7:命名 Dialog 的受控行为(重名/空名/保存中禁用、提交与取消回调)。 */
function setup(over: Partial<Parameters<typeof ViewNameDialog>[0]> = {}) {
  const props = {
    open: true,
    mode: "save" as const,
    viewName: "视图 A",
    onNameChange: vi.fn(),
    nameConflict: false,
    saving: false,
    error: "",
    onClose: vi.fn(),
    onSave: vi.fn(),
    ...over,
  };
  const { rerender } = render(<ViewNameDialog {...props} />);
  const dialog = () => screen.getByRole("dialog");
  const input = () =>
    within(dialog()).getByLabelText(t.view.viewName) as HTMLInputElement;
  const saveBtn = () =>
    within(dialog()).getByRole("button", {
      name: t.view.save,
    }) as HTMLButtonElement;
  return { props, rerender, dialog, input, saveBtn };
}

describe("ViewNameDialog", () => {
  it("V1:标题随 mode 切(保存 / 另存为)", () => {
    const { dialog, rerender, props } = setup();
    expect(
      within(dialog()).getByRole("heading", { name: t.view.save }),
    ).toBeTruthy();
    rerender(<ViewNameDialog {...props} mode="saveAs" />);
    expect(
      within(dialog()).getByRole("heading", { name: t.view.saveAs }),
    ).toBeTruthy();
  });

  it("V2:键入外发 onNameChange", () => {
    const { props, input } = setup();
    fireEvent.change(input(), { target: { value: "新名字" } });
    expect(props.onNameChange).toHaveBeenCalledWith("新名字");
  });

  it("V3:空名/纯空白禁用保存;有名启用并回调 onSave", () => {
    const { props, rerender, saveBtn } = setup({ viewName: "" });
    expect(saveBtn().disabled).toBe(true);
    rerender(<ViewNameDialog {...props} viewName="   " />);
    expect(saveBtn().disabled).toBe(true);
    rerender(<ViewNameDialog {...props} viewName="有名字" />);
    expect(saveBtn().disabled).toBe(false);
    fireEvent.click(saveBtn());
    expect(props.onSave).toHaveBeenCalledTimes(1);
  });

  it("V4:重名 → helperText 提示 + 保存禁用", () => {
    const { saveBtn, dialog } = setup({ nameConflict: true });
    expect(within(dialog()).getByText(t.view.nameConflict)).toBeTruthy();
    expect(saveBtn().disabled).toBe(true);
  });

  it("V5:error 仅在 open 时渲染", () => {
    const { props, rerender } = setup({ error: "保存失败:网络" });
    expect(screen.getByText("保存失败:网络")).toBeTruthy();
    rerender(<ViewNameDialog {...props} open={false} />);
    expect(screen.queryByText("保存失败:网络")).toBeNull();
  });

  it("V6:saving 时保存禁用且不触发 onSave", () => {
    const { props, saveBtn } = setup({ saving: true });
    expect(saveBtn().disabled).toBe(true);
    fireEvent.click(saveBtn());
    expect(props.onSave).not.toHaveBeenCalled();
  });

  it("V7:取消调用 onClose", () => {
    const { props, dialog } = setup();
    fireEvent.click(
      within(dialog()).getByRole("button", { name: t.assign.cancel }),
    );
    expect(props.onClose).toHaveBeenCalledTimes(1);
  });
});
