import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { ColumnConfigPopover } from "./ColumnConfigPopover";

/** YPJ-365(spec 0223 现状 3):disabled chip 真禁用,点击不再开浮层。 */
const COLS = [
  { id: "title", label: "标题", locked: true },
  { id: "priority", label: "优先级" },
];

function setup(disabled: boolean) {
  const onToggle = vi.fn();
  render(
    <ColumnConfigPopover
      columns={COLS}
      visible={() => true}
      onToggle={onToggle}
      onMove={vi.fn()}
      onReset={vi.fn()}
      disabled={disabled}
    />,
  );
  return { onToggle };
}

describe("ColumnConfigPopover", () => {
  it("CC1:enabled 时点击开浮层,列可见", () => {
    setup(false);
    fireEvent.click(screen.getByText(`${t.view.colConfig} 2/2`));
    return waitFor(() => expect(screen.getByText("标题")).toBeTruthy());
  });

  it("CC2:disabled 时点击不开浮层(真禁用,不再 aria-disabled 假锁)", () => {
    setup(true);
    fireEvent.click(screen.getByText(`${t.view.colConfig} 2/2`));
    return waitFor(() => expect(screen.queryByText("优先级")).toBeNull());
  });
});
