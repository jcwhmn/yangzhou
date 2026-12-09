import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { LabelsSection } from "./LabelsSection";

/** spec 0223 LB1–LB6:标签段编辑态生命周期(pending 并入、失败保留、取消)。 */
type Props = Parameters<typeof LabelsSection>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    labels: ["A", "B"],
    vocab: ["A", "B", "C"],
    onSave: vi.fn(async () => {}),
    ...over,
  };
  const r = render(<LabelsSection {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<LabelsSection {...props} {...n} />),
  };
}

describe("LabelsSection", () => {
  it("LB1:只读态——chips / 空态破折号 / 编辑入口", () => {
    const { rerender } = setup();
    expect(screen.getByText("A")).toBeTruthy();
    expect(screen.getByText("B")).toBeTruthy();
    rerender({ labels: [] });
    expect(screen.getByText("—")).toBeTruthy();
    expect(
      screen.getByRole("button", { name: t.sidebar.labelsEdit }),
    ).toBeTruthy();
  });

  it("LB2:进入编辑态——输入框、保存/取消、词表候选", () => {
    setup();
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    expect(input).toBeTruthy();
    expect(
      screen.getByRole("button", { name: t.sidebar.labelsSave }),
    ).toBeTruthy();
    expect(
      screen.getByRole("button", { name: t.sidebar.labelsCancel }),
    ).toBeTruthy();
    // 词表外的名字不出候选
    fireEvent.focus(input);
    expect(screen.queryByRole("option", { name: "C" })).toBeTruthy();
  });

  it("LB3:选词表项 → 保存回调值顺序", async () => {
    const { props } = setup();
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.focus(input);
    fireEvent.click(screen.getByRole("option", { name: "C" })); // 追加(点已选项=取消)
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    await waitFor(() =>
      expect(props.onSave).toHaveBeenCalledWith(["A", "B", "C"]),
    );
    expect(
      screen.queryByRole("combobox", { name: t.sidebar.labels }),
    ).toBeNull(); // 成功后回只读
  });

  it("LB4:pending 文本并入结果(trim/去空)", async () => {
    const { props } = setup({ labels: ["A"] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "  新标签  " } });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    await waitFor(() =>
      expect(props.onSave).toHaveBeenCalledWith(["A", "新标签"]),
    );
  });

  it("LB5:保存失败 → 原始错误,仍在编辑态", async () => {
    const onSave = vi.fn(async () => {
      throw new Error("词表写失败");
    });
    setup({ onSave });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    await waitFor(() =>
      expect(screen.getByRole("alert").textContent).toBe("词表写失败"),
    );
    expect(
      screen.getByRole("button", { name: t.sidebar.labelsSave }),
    ).toBeTruthy();
  });

  it("LB6:取消不保存;saving 期间两按钮禁用", () => {
    const { props, rerender } = setup();
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.labelsCancel }),
    );
    expect(props.onSave).not.toHaveBeenCalled();
    expect(
      screen.queryByRole("combobox", { name: t.sidebar.labels }),
    ).toBeNull();

    const hanging = vi.fn(() => new Promise<void>(() => {}));
    rerender({ onSave: hanging });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    expect(
      screen
        .getByRole("button", { name: t.sidebar.labelsSave })
        .hasAttribute("disabled"),
    ).toBe(true);
    expect(
      screen
        .getByRole("button", { name: t.sidebar.labelsCancel })
        .hasAttribute("disabled"),
    ).toBe(true);
  });
});

import { splitLabels, sortVocabByUsage } from "./LabelsSection";

/** YPJ-322(spec 0269):逗号拆分 a / 显式新建 c / 在用排序 b。 */
describe("YPJ-322 LabelsSection 治理", () => {
  it("LG0:splitLabels 纯函数——中英文逗号拆分 + trim + 去空", () => {
    expect(splitLabels("a,b，c ")).toEqual(["a", "b", "c"]);
    expect(splitLabels(",,")).toEqual([]);
  });

  it("LG1:输入 a,b 点保存 → 拆成两标签", async () => {
    const { props } = setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "a,b" } });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    await waitFor(() => expect(props.onSave).toHaveBeenCalledWith(["a", "b"]));
  });

  it("LG2:回车遇逗号 → 全段拆进 draft,输入框清空", () => {
    setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "x,y" } });
    fireEvent.keyDown(input, { key: "Enter" });
    expect(screen.getByText("x")).toBeTruthy(); // 拆分后的 chip
    expect(screen.getByText("y")).toBeTruthy();
    expect((input as HTMLInputElement).value).toBe("");
  });

  it("LG3:回车遇词表外名字 → 拦下不进 draft", () => {
    setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "zz" } });
    fireEvent.keyDown(input, { key: "Enter" });
    expect(screen.queryByText("zz")).toBeNull();
  });

  it("LG4:词表外输入只出现「+ 新建」一项;点它才进 draft", () => {
    setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "zz" } });
    fireEvent.focus(input);
    expect(
      screen.getByRole("option", { name: t.sidebar.labelsCreate("zz") }),
    ).toBeTruthy();
    fireEvent.click(
      screen.getByRole("option", { name: t.sidebar.labelsCreate("zz") }),
    );
    expect(screen.getByText("zz")).toBeTruthy();
  });

  it("LG5:「+新建」后再保存 → onSave 含该名", async () => {
    const { props } = setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "zz" } });
    fireEvent.focus(input);
    fireEvent.click(
      screen.getByRole("option", { name: t.sidebar.labelsCreate("zz") }),
    );
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsSave }));
    await waitFor(() => expect(props.onSave).toHaveBeenCalledWith(["zz"]));
  });

  it("LG6:词表已含该名 → 输入不再出现「+ 新建」项", () => {
    setup({ labels: [] });
    fireEvent.click(screen.getByRole("button", { name: t.sidebar.labelsEdit }));
    const input = screen.getByRole("combobox", { name: t.sidebar.labels });
    fireEvent.change(input, { target: { value: "C" } });
    fireEvent.focus(input);
    expect(screen.getByRole("option", { name: "C" })).toBeTruthy();
    expect(
      screen.queryByRole("option", { name: t.sidebar.labelsCreate("C") }),
    ).toBeNull(); // 词表已有 → 不出「+ 新建」
  });
});

describe("sortVocabByUsage", () => {
  it("在用降序优先,无计数字典序靠后", () => {
    expect(sortVocabByUsage(["b", "a", "c", "d"], { b: 1, c: 3 })).toEqual([
      "c",
      "b",
      "a",
      "d",
    ]);
  });
});
