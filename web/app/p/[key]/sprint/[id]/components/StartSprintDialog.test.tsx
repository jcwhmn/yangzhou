import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StartSprintDialog } from "./StartSprintDialog";
import { type Sprint } from "../types";

// spec 0315(YPJ-464):开跑录入主题/容量;留空=不传
function makeSprint(over: Partial<Sprint> = {}): Sprint {
  return {
    sprintId: "s1",
    name: "V37 Calendar视图",
    status: "planned",
    startDate: null,
    endDate: null,
    parentGroupId: null,
    typeKey: "sprint",
    createdAt: null,
    startedAt: null,
    completedAt: null,
    firstItemStartedAt: null,
    lastItemCompletedAt: null,
    theme: null,
    capacityValue: null,
    capacityUnit: null,
    ...over,
  };
}

function renderDialog(
  sprint: Sprint = makeSprint(),
  onConfirm = vi.fn(),
  busy = false,
) {
  render(
    <StartSprintDialog
      open
      sprint={sprint}
      busy={busy}
      onClose={vi.fn()}
      onConfirm={onConfirm}
    />,
  );
  return onConfirm;
}

describe("StartSprintDialog(spec 0315)", () => {
  it("提交主题与容量", () => {
    const onConfirm = renderDialog();
    fireEvent.change(screen.getByLabelText("主题"), {
      target: { value: " 安全收口 " },
    });
    fireEvent.change(screen.getByLabelText("容量"), {
      target: { value: "120" },
    });
    fireEvent.click(screen.getByRole("button", { name: "开始" }));
    expect(onConfirm).toHaveBeenCalledWith({
      theme: "安全收口",
      capacityValue: 120,
      capacityUnit: "hour",
    });
  });

  it("留空只传 undefined 字段(不覆盖后端现值)", () => {
    const onConfirm = renderDialog();
    fireEvent.click(screen.getByRole("button", { name: "开始" }));
    expect(onConfirm).toHaveBeenCalledWith({
      theme: undefined,
      capacityValue: undefined,
      capacityUnit: undefined,
    });
  });

  it("预填现值,改单位后提交 day", () => {
    const onConfirm = renderDialog(
      makeSprint({ theme: "旧主题", capacityValue: 5, capacityUnit: "day" }),
    );
    expect((screen.getByLabelText("主题") as HTMLInputElement).value).toBe(
      "旧主题",
    );
    fireEvent.click(screen.getByRole("button", { name: "开始" }));
    expect(onConfirm).toHaveBeenCalledWith({
      theme: "旧主题",
      capacityValue: 5,
      capacityUnit: "day",
    });
  });

  it("容量非正数时禁用确认", () => {
    renderDialog();
    fireEvent.change(screen.getByLabelText("容量"), {
      target: { value: "0" },
    });
    expect(
      (screen.getByRole("button", { name: "开始" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
    expect(screen.getByText("容量须为正数")).toBeTruthy();
  });

  it("busy 时确认禁用", () => {
    renderDialog(makeSprint(), vi.fn(), true);
    expect(
      (screen.getByRole("button", { name: "开始" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
  });
});
