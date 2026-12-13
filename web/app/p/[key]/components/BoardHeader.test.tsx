import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

// portal 槽 mock:直接渲染进 body(screen 查询可达)
vi.mock("@/components/ProjectToolbar", () => ({
  useProjectToolbarSlot: () => ({ slotRef: { current: document.body } }),
}));

import { t } from "@/lib/texts";
import BoardHeader from "./BoardHeader";

const base = {
  projectKey: "YPJ",
  loading: false,
  estRequired: false,
  estScales: [
    { key: "h", label: "小时", value: 1, unit: "hour" },
    { key: "m", label: "天", value: 8, unit: "hour" },
  ],
  newTitle: "新票",
  onTitleChange: vi.fn(),
  estValue: "2",
  estUnit: "hour",
  onEstChange: vi.fn(),
  container: false,
  onContainerChange: vi.fn(),
  reporter: "",
  reporterOptions: [
    { value: "m-me", label: "me" },
    { value: "m-li", label: "小李" },
  ],
  onReporterChange: vi.fn(),
  onAddItem: vi.fn((e: React.FormEvent) => e.preventDefault()),
  onRefresh: vi.fn(),
};

type Props = Parameters<typeof BoardHeader>[0];

function setup(over: Partial<Props> = {}) {
  return render(<BoardHeader {...base} {...over} />);
}

/** YPJ-421(spec 0276)BH1–BH2:required 项目「父票」勾选豁免预估必填。 */
describe("BoardHeader", () => {
  it("BH1:非 required 项目不出父票勾选,可提交", () => {
    setup({ estRequired: false });
    expect(screen.queryByRole("checkbox")).toBeNull();
    expect(
      (
        screen.getByRole("button", {
          name: t.board.addItem,
        }) as HTMLButtonElement
      ).disabled,
    ).toBe(false);
  });

  it("BH3:报告人下拉在表单内,选中回传 memberId(spec 0290)", () => {
    setup();
    const combo = screen.getByRole("combobox", { name: t.reporter.label });
    fireEvent.click(combo);
    fireEvent.click(screen.getByRole("option", { name: "小李" }));
    expect(base.onReporterChange).toHaveBeenCalledWith("m-li");
  });

  it("BH2:required 项目空预估禁提交,勾「父票」放行", () => {
    const r = setup({ estRequired: true, estValue: "", estUnit: "" });
    const btn = screen.getByRole("button", { name: t.board.addItem });
    expect((btn as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole("checkbox"));
    expect(base.onContainerChange).toHaveBeenCalledWith(true);
    // 受控重渲染后放行
    r.rerender(
      <BoardHeader {...base} estRequired container estValue="" estUnit="" />,
    );
    expect(
      (
        screen.getByRole("button", {
          name: t.board.addItem,
        }) as HTMLButtonElement
      ).disabled,
    ).toBe(false);
  });
});
