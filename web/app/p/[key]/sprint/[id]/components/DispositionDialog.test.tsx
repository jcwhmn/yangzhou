import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { DispositionDialog } from "./DispositionDialog";
import { type Disp } from "../types";

// spec 0232(YPJ-362):处置行编号展示。工厂缺省集中一处,被测字段显式传
function makeDisp(over: Partial<Disp> = {}): Disp {
  return {
    rows: [],
    actives: [
      {
        sprintId: "s2",
        name: "Sprint 2",
        status: "active",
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
      },
    ],
    planned: [],
    typeName: "Sprint",
    pick: "s2",
    newName: "Sprint 3",
    ...over,
  };
}

function row(itemId: string, number: string, title: string) {
  return { itemId, number, title, toBacklog: false };
}

function renderDialog(disp: Disp, onToggleRow = vi.fn()) {
  render(
    <DispositionDialog
      disp={disp}
      sprintName="Sprint 1"
      busy={false}
      onClose={vi.fn()}
      onPick={vi.fn()}
      onNewName={vi.fn()}
      onToggleRow={onToggleRow}
      onBacklogAll={vi.fn()}
      onConfirm={vi.fn()}
    />,
  );
  return { onToggleRow };
}

describe("DispositionDialog 行编号", () => {
  it("行内编号在标题之前", () => {
    renderDialog(makeDisp({ rows: [row("i1", "YPJ-341", "修标签")] }));
    const title = screen.getByText("修标签");
    const rowEl = title.parentElement!;
    const text = rowEl.textContent!;
    expect(text.indexOf("YPJ-341")).toBe(0);
    expect(text.indexOf("YPJ-341")).toBeLessThan(text.indexOf("修标签"));
  });

  it("标题重复时各行按编号区分", () => {
    renderDialog(
      makeDisp({
        rows: [row("i1", "YPJ-341", "同名"), row("i2", "DEMO1107-10", "同名")],
      }),
    );
    const [first, second] = screen
      .getAllByText("同名")
      .map((el) => el.parentElement!.textContent!);
    expect(first.indexOf("YPJ-341")).toBe(0);
    expect(second.indexOf("DEMO1107-10")).toBe(0);
  });

  it("回 Backlog 按钮按行下发下标,且编号保留", () => {
    const { onToggleRow } = renderDialog(
      makeDisp({
        rows: [row("i1", "YPJ-341", "甲"), row("i2", "YPJ-342", "乙")],
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: "回 Backlog 乙" }));
    expect(onToggleRow).toHaveBeenCalledWith(1);
    expect(screen.getByText("YPJ-342")).toBeTruthy();
  });
});
