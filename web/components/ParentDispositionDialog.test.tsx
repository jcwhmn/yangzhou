import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import ParentDispositionDialog, {
  type ParentDispositionRow,
} from "./ParentDispositionDialog";

const rows: ParentDispositionRow[] = [
  { number: "YPJ-2", title: "二", status: "In Progress", subtreeCount: 0 },
  { number: "YPJ-3", title: "三", status: "In Progress", subtreeCount: 2 },
];

function renderDialog(
  over: {
    rows?: ParentDispositionRow[];
    doneKept?: number;
    error?: string;
    onCancel?: () => void;
    onConfirm?: () => void;
  } = {},
) {
  const onCancel = over.onCancel ?? vi.fn();
  const onConfirm = over.onConfirm ?? vi.fn();
  const utils = render(
    <ParentDispositionDialog
      open
      parentNumber="YPJ-1"
      rows={over.rows ?? rows}
      doneKept={over.doneKept}
      error={over.error}
      onCancel={onCancel}
      onConfirm={onConfirm}
    />,
  );
  return { ...utils, onCancel, onConfirm };
}

describe("ParentDispositionDialog", () => {
  it("标题带父编号,逐行列出将升顶层的子条目与随行数", () => {
    renderDialog({ doneKept: 1 });
    expect(screen.getByText("完成 YPJ-1")).toBeTruthy();
    expect(screen.getByText("YPJ-2")).toBeTruthy();
    expect(screen.getByText("及 2 个子条目随行")).toBeTruthy();
    expect(screen.getByText(/已完成子条目\(1 项\)留在本条目下/)).toBeTruthy();
  });

  it("无随行子条目/无 Done 子条目时不显示对应文案", () => {
    renderDialog({ rows: [rows[0]] });
    expect(screen.queryByText(/随行$/)).toBeNull();
    expect(screen.queryByText(/已完成子条目/)).toBeNull();
  });

  it("确认/取消各自回调", () => {
    const { onConfirm, onCancel } = renderDialog();
    fireEvent.click(screen.getByTestId("parent-disposition-confirm"));
    expect(onConfirm).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByText("取消"));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it("失败时原地显示错误", () => {
    renderDialog({ error: "父 item 下有未完成子条目" });
    expect(screen.getByText("父 item 下有未完成子条目")).toBeTruthy();
  });
});
