import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { RolloverDialog, type RolloverInfo } from "./RolloverDialog";

// 0237(YPJ-116):预览确认弹窗——去向 radio 默认移入新组;确认上行 carryOver;计数未载禁用确认
function makeInfo(over: Partial<RolloverInfo> = {}): RolloverInfo {
  return { names: ["Sprint 1"], unfinished: 3, finished: 2, ...over };
}

function renderDialog(
  info: RolloverInfo | null,
  over: {
    busy?: boolean;
    onConfirm?: (c: string) => void;
    onClose?: () => void;
  } = {},
) {
  const onConfirm = over.onConfirm ?? vi.fn();
  const onClose = over.onClose ?? vi.fn();
  const view = render(
    <RolloverDialog
      info={info}
      typeName="Sprint"
      newSprintName="Sprint 2"
      busy={over.busy ?? false}
      onClose={onClose}
      onConfirm={onConfirm}
    />,
  );
  return { onConfirm, onClose, rerender: view.rerender };
}

describe("RolloverDialog", () => {
  it("预览旧组名与未完成计数,多旧组顿号连接", () => {
    renderDialog(makeInfo({ names: ["旧A", "旧B"] }));
    expect(screen.getByText(/检测到进行中的 Sprint:「旧A、旧B」/)).toBeTruthy();
    expect(
      screen.getByText(/未完成 item:3 个\(已完成 2 个留历史段\)/),
    ).toBeTruthy();
  });

  it("默认去向 = 移入新组,确认上行 to-new", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("to-new");
  });

  it("选择回池后确认上行 to-backlog", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText("回池 Backlog"));
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("to-backlog");
  });

  it("选择留守后确认上行 keep", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText(/留在旧Sprint/));
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("keep");
  });

  it("取消只关弹窗不确认", () => {
    const { onConfirm, onClose } = renderDialog(makeInfo());
    fireEvent.click(screen.getByText("取消"));
    expect(onClose).toHaveBeenCalled();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("计数未载时确认禁用", () => {
    renderDialog(makeInfo({ unfinished: null }));
    const btn = screen.getByText("开始并收尾").closest("button")!;
    expect((btn as HTMLButtonElement).disabled).toBe(true);
  });

  it("busy 时确认与取消禁用", () => {
    renderDialog(makeInfo(), { busy: true });
    expect(
      (screen.getByText("开始并收尾").closest("button")! as HTMLButtonElement)
        .disabled,
    ).toBe(true);
    expect(
      (screen.getByText("取消").closest("button")! as HTMLButtonElement)
        .disabled,
    ).toBe(true);
  });

  it("重新打开重置默认去向", () => {
    const { onConfirm, rerender } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText(/留在旧Sprint/));
    rerender(
      <RolloverDialog
        info={makeInfo({ names: ["Sprint 9"] })}
        typeName="Sprint"
        newSprintName="Sprint 2"
        busy={false}
        onClose={vi.fn()}
        onConfirm={onConfirm}
      />,
    );
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("to-new");
  });
});
