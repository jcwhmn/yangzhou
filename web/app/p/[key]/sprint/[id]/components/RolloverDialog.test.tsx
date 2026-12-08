import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { RolloverDialog, type RolloverInfo } from "./RolloverDialog";

// 0237(YPJ-116)+0264(YPJ-397):预览确认弹窗——方式默认收尾并迁移,去向默认移入新组;并行方式不发 carryOver
function makeInfo(over: Partial<RolloverInfo> = {}): RolloverInfo {
  return { names: ["Sprint 1"], unfinished: 3, finished: 2, ...over };
}

function renderDialog(
  info: RolloverInfo | null,
  over: {
    busy?: boolean;
    onConfirm?: (mode: string, carryOver: string) => void;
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

  it("默认方式 = 收尾并迁移,确认上行 rollover + to-new", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("rollover", "to-new");
  });

  it("选择回池后确认上行 to-backlog", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText("回池 Backlog"));
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("rollover", "to-backlog");
  });

  it("选择留守后确认上行 keep", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText(/留在旧Sprint/));
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("rollover", "keep");
  });

  it("选并行开启:隐藏去向与收尾说明,确认回调 parallel", () => {
    const { onConfirm } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText(/并行开启/));
    expect(screen.queryByLabelText("回池 Backlog")).toBeNull();
    expect(screen.queryByText(/旧 Sprint 将收尾为「已完成」/)).toBeNull();
    expect(
      screen.getByText(/旧Sprint保持进行中,未完成 item 留在旧组/),
    ).toBeTruthy();
    fireEvent.click(screen.getByText("并行开始"));
    expect(onConfirm).toHaveBeenCalledWith("parallel", "to-new");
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

  it("重新打开重置默认方式/去向", () => {
    const { onConfirm, rerender } = renderDialog(makeInfo());
    fireEvent.click(screen.getByLabelText(/并行开启/));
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
    expect(screen.getByLabelText(/留在旧Sprint/)).toBeTruthy();
    fireEvent.click(screen.getByText("开始并收尾"));
    expect(onConfirm).toHaveBeenCalledWith("rollover", "to-new");
  });
});
