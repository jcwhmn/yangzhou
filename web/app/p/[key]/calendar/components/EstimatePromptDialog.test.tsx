// YPJ-518(spec 0302 §1.1 / SRS §6.4 Q-D):无预估拖入弹窗。取消 = 零 PATCH;est 空 → 确认钮禁用。
import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { EstimatePromptDialog } from "./EstimatePromptDialog";
import type { EstimateScale } from "@/lib/estimate";

const SCALES: EstimateScale[] = [
  { key: "s", value: 0.5, unit: "hour", label: "小(0.5h)" },
  { key: "m", value: 1, unit: "hour", label: "中(1h)" },
];

function setup(over: Partial<Parameters<typeof EstimatePromptDialog>[0]> = {}) {
  const onConfirm = vi.fn();
  const onCancel = vi.fn();
  const utils = render(
    <EstimatePromptDialog
      open
      scales={SCALES}
      required
      itemLabel="YPJ-9 没有预估的条"
      onCancel={onCancel}
      onConfirm={onConfirm}
      {...over}
    />,
  );
  return { onConfirm, onCancel, ...utils };
}

const confirmBtn = () =>
  screen.getByTestId("calendar-estimate-confirm") as HTMLButtonElement;

/** MUI Select:选项在菜单打开后才进 DOM */
function pickScale(label: string | RegExp) {
  fireEvent.mouseDown(screen.getByRole("combobox", { name: "预估" }));
  fireEvent.click(
    within(screen.getByRole("listbox")).getByRole("option", { name: label }),
  );
}

describe("EstimatePromptDialog (YPJ-518)", () => {
  it("E1 初始 est 为空 → 确认钮禁用,不产生载荷", () => {
    const { onConfirm } = setup();
    expect(confirmBtn().disabled).toBe(true);
    fireEvent.click(confirmBtn());
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("E2 选档后确认 → 交回 (value, unit)", () => {
    const { onConfirm } = setup();
    pickScale(/中\(1h\)/);
    expect(confirmBtn().disabled).toBe(false);
    fireEvent.click(confirmBtn());
    expect(onConfirm).toHaveBeenCalledWith("1", "hour");
  });

  it("E3 取消 = 只上报 onCancel(拒绝不落位由 page 保证零 PATCH)", () => {
    const { onCancel, onConfirm } = setup();
    fireEvent.click(screen.getByTestId("calendar-estimate-cancel"));
    expect(onCancel).toHaveBeenCalled();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("E4 关闭后重开:上次填的值不残留(仍禁用确认)", () => {
    const { onConfirm, rerender } = setup();
    pickScale(/中\(1h\)/);
    expect(confirmBtn().disabled).toBe(false);
    rerender(
      <EstimatePromptDialog
        open={false}
        scales={SCALES}
        required
        itemLabel="YPJ-9 没有预估的条"
        onCancel={vi.fn()}
        onConfirm={onConfirm}
      />,
    );
    rerender(
      <EstimatePromptDialog
        open
        scales={SCALES}
        required
        itemLabel="YPJ-9 没有预估的条"
        onCancel={vi.fn()}
        onConfirm={onConfirm}
      />,
    );
    expect(confirmBtn().disabled).toBe(true);
  });
});
