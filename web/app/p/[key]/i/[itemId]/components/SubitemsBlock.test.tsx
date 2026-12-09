import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { parseNumberInput } from "@/lib/subitemNumber";
import { SubitemsBlock } from "./SubitemsBlock";
import { makeItem } from "./testUtils";

/** spec 0223 SU1–SU6 + YPJ-384(spec 0260)SU7+:子条目行 + 添加门 + 策略弹窗 + 编号三控件。 */
type Props = Parameters<typeof SubitemsBlock>[0];

const textsStub = {
  subNumberHint: (n: string) => `已匹配 ${n}(清空编号可改标题)`,
  subAlreadyChild: "已在当前条目下",
  subMoveTitle: "移动子条目",
  subMoveConfirm: (from: string) => `将从 ${from} 下移到本条目下`,
  subMove: "移动",
  subParentGroupFinal: "父条目所在的组已完成,不能加子条目",
  subNumberInvalid: "格式:项目KEY-编号",
  subNumberAncestor: "不能把祖先条目挂为子条目",
  subNumberPriority: "编号优先:命中即关联;清空编号后按标题新建",
  subClearNumber: "清空编号",
  subClearTitle: "清空标题",
  subDetach: "移出",
  subDetachTitle: "移出子条目",
  subDetachConfirm: (number: string) => `${number} 将升为顶层条目`,
};

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    subitems: [],
    newSubTitle: "",
    onSubTitleChange: vi.fn(),
    onAdd: vi.fn(),
    policyOpen: false,
    onPolicyClose: vi.fn(),
    onPolicyIgnore: vi.fn(),
    onPolicyMigrate: vi.fn(),
    texts: textsStub,
    numberPrefix: "YPJ",
    newSubNumber: "",
    onSubNumberChange: vi.fn(),
    onClearNumber: vi.fn(),
    numberInput: { state: "empty" },
    numberHitTitle: null,
    numberHitSelf: false,
    numberHitAncestor: false,
    numberHint: null,
    parentGroupFinal: false,
    moveFromNumber: null,
    onMoveConfirm: vi.fn(),
    onMoveClose: vi.fn(),
    detachNumber: null,
    onDetach: vi.fn(),
    onDetachConfirm: vi.fn(),
    onDetachClose: vi.fn(),
    ...over,
  };
  const r = render(<SubitemsBlock {...props} />);
  return {
    props,
    container: r.container,
    rerender: (n: Partial<Props>) =>
      r.rerender(<SubitemsBlock {...props} {...n} />),
  };
}

describe("SubitemsBlock", () => {
  it("SU1:无子条目空态", () => {
    setup();
    expect(screen.getByText("子条目")).toBeTruthy();
    expect(screen.getByText("(无子条目)")).toBeTruthy();
  });

  it("SU2:子条目行——number/标题链接/状态 chip", () => {
    const { container } = setup({
      subitems: [
        makeItem({
          itemId: "i2",
          number: "YPJ-8",
          title: "子项",
          status: "Doing",
          overdue: true,
        }),
      ],
    });
    expect(screen.getByText("YPJ-8")).toBeTruthy();
    expect(screen.getByText("Doing")).toBeTruthy();
    const link = screen.getByText("子项").closest("a");
    expect(link?.getAttribute("href")).toBe("/p/YPJ/i/YPJ-8");
    expect(container.querySelectorAll(".MuiChip-root")).toHaveLength(2);
  });

  it("SU11:子条目行尾移出按钮——回调带该行 item(YPJ-407)", () => {
    const onDetach = vi.fn();
    const child = makeItem({ itemId: "i2", number: "YPJ-8", title: "子项" });
    setup({ subitems: [child], onDetach });
    fireEvent.click(screen.getByRole("button", { name: "移出:YPJ-8" }));
    expect(onDetach).toHaveBeenCalledWith(child);
  });

  it("SU12:移出确认框——文案/确认/取消接线(YPJ-407)", () => {
    const onDetachConfirm = vi.fn();
    const onDetachClose = vi.fn();
    setup({ detachNumber: "YPJ-8", onDetachConfirm, onDetachClose });
    expect(screen.getByText("移出子条目")).toBeTruthy();
    expect(screen.getByText("YPJ-8 将升为顶层条目")).toBeTruthy();
    fireEvent.click(screen.getByTestId("sub-detach-confirm"));
    expect(onDetachConfirm).toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "取消" }));
    expect(onDetachClose).toHaveBeenCalled();
  });

  it("SU3:添加门与回调透传", () => {
    const { props, rerender } = setup();
    const add = screen.getByRole("button", { name: "添加" });
    expect(add.hasAttribute("disabled")).toBe(true);
    rerender({ newSubTitle: "新子项" });
    fireEvent.click(screen.getByRole("button", { name: "添加" }));
    expect(props.onAdd).toHaveBeenCalledTimes(1);
    fireEvent.change(screen.getByPlaceholderText("加一个子条目…"), {
      target: { value: "x" },
    });
    expect(props.onSubTitleChange).toHaveBeenCalledWith("x");
  });

  it("SU4:策略弹窗——关闭时不渲染,打开时有标题与三出口", () => {
    const { rerender } = setup();
    expect(screen.queryByText("父 item 已有自己的时间线")).toBeNull();
    rerender({ policyOpen: true });
    expect(screen.getByText("父 item 已有自己的时间线")).toBeTruthy();
    expect(screen.getByRole("button", { name: "忽略原时间线" })).toBeTruthy();
    expect(screen.getByRole("button", { name: /迁移为新子项/ })).toBeTruthy();
    expect(screen.getByRole("button", { name: "取消" })).toBeTruthy();
  });

  it("SU5:忽略 / 迁移出口回调", () => {
    const { props } = setup({ policyOpen: true });
    fireEvent.click(screen.getByTestId("sub-policy-ignore"));
    expect(props.onPolicyIgnore).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByTestId("sub-policy-migrate"));
    expect(props.onPolicyMigrate).toHaveBeenCalledTimes(1);
  });

  it("SU6:取消出口回调", () => {
    const { props } = setup({ policyOpen: true });
    fireEvent.click(screen.getByRole("button", { name: "取消" }));
    expect(props.onPolicyClose).toHaveBeenCalledTimes(1);
  });

  // ---------- YPJ-384(spec 0260)SU7+ ----------

  it("SU7:三控件——编号框 placeholder=前缀-,输入回调", () => {
    const { props } = setup();
    fireEvent.change(screen.getByTestId("sub-number").querySelector("input")!, {
      target: { value: "7" },
    });
    expect(props.onSubNumberChange).toHaveBeenCalledWith("7");
  });

  it("SU8:编号命中——标题回填只读 + hint,编号非法 helperText,父组终态 caption", () => {
    const { rerender } = setup({
      numberInput: parseNumberInput("7", "YPJ"),
      numberHitTitle: "甲",
    });
    expect(screen.getByDisplayValue("甲")).toBeTruthy();
    expect(screen.getByText(/已匹配 YPJ-7/)).toBeTruthy();

    rerender({ numberInput: parseNumberInput("ROL116-a", "YPJ") });
    expect(screen.getByText("格式:项目KEY-编号")).toBeTruthy();

    rerender({
      numberInput: { state: "empty" },
      parentGroupFinal: true,
    });
    expect(screen.getByText("父条目所在的组已完成,不能加子条目")).toBeTruthy();
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);
  });

  it("SU9:命中自身——添加禁用;清空编号回调", () => {
    const { props, rerender } = setup({
      numberInput: parseNumberInput("7", "YPJ"),
      numberHitTitle: "甲",
      numberHitSelf: true,
    });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: "清空" }));
    expect(props.onClearNumber).toHaveBeenCalledTimes(1);

    // hint 消失(回 titleHint 分支)
    rerender({ numberHitSelf: false });
    expect(screen.queryByText(/已匹配/)).toBeTruthy();
  });

  it("SU12:编号非空即锁标题(拍板 C)——只读 + 编号优先 caption;清空后解锁", () => {
    const { rerender } = setup({ newSubTitle: "草稿标题" });
    const titleInput = screen
      .getByPlaceholderText("加一个子条目…")
      .closest("input")!;
    expect(titleInput.hasAttribute("readOnly")).toBe(false);

    rerender({ numberInput: parseNumberInput("9", "YPJ") });
    expect(
      screen
        .getByPlaceholderText("加一个子条目…")
        .closest("input")!
        .hasAttribute("readOnly"),
    ).toBe(true);
    expect(screen.getByText(/编号优先/)).toBeTruthy();

    rerender({ numberInput: { state: "empty" } });
    expect(
      screen
        .getByPlaceholderText("加一个子条目…")
        .closest("input")!
        .hasAttribute("readOnly"),
    ).toBe(false);
    expect(screen.queryByText(/编号优先/)).toBeNull();
  });

  it("SU10:未命中 inline 红字;编号非法禁用且两侧空禁用", () => {
    const { rerender } = setup({
      numberHint: "未找到该编号的 item:YPJ-9",
    });
    expect(screen.getByText("未找到该编号的 item:YPJ-9")).toBeTruthy();

    rerender({ numberInput: parseNumberInput("ROL116-", "YPJ") });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);

    rerender({ numberInput: { state: "empty" } });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);
  });

  it("SU13:编号/标题清除叉按钮——非空才出现,回调清栏", () => {
    const { props, rerender } = setup({
      newSubNumber: "7",
      numberInput: parseNumberInput("7", "YPJ"),
      newSubTitle: "草稿",
    });
    // 编号非空 → 编号叉可点;标题被编号锁住 → 无标题叉
    fireEvent.click(screen.getByRole("button", { name: "清空编号" }));
    expect(props.onClearNumber).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("button", { name: "清空标题" })).toBeNull();

    // 清空编号后标题解锁 → 标题叉出现并回调
    rerender({ newSubNumber: "", numberInput: { state: "empty" } });
    expect(screen.queryByRole("button", { name: "清空编号" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "清空标题" }));
    expect(props.onSubTitleChange).toHaveBeenCalledWith("");
  });

  it("SU16:父组终态只挡新建路径——编号命中仍可关联(G4),编号空才显终态 caption", () => {
    const { rerender } = setup({
      parentGroupFinal: true,
      numberInput: parseNumberInput("3", "YPJ"),
      numberHitTitle: "甲",
    });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(false);
    expect(screen.queryByText(/父条目所在的组已完成/)).toBeNull();

    rerender({ numberInput: { state: "empty" } });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);
    expect(screen.getByText(/父条目所在的组已完成/)).toBeTruthy();
  });

  it("SU15:命中祖先——添加禁用 + 红字 caption(严格禁止,第三轮拍板)", () => {
    const { rerender } = setup({
      numberInput: parseNumberInput("1", "YPJ"),
      numberHitTitle: "祖先票",
      numberHitAncestor: true,
    });
    expect(
      screen.getByRole("button", { name: "添加" }).hasAttribute("disabled"),
    ).toBe(true);
    expect(screen.getByText("不能把祖先条目挂为子条目")).toBeTruthy();

    rerender({ numberHitAncestor: false });
    expect(screen.queryByText(/不能把祖先/)).toBeNull();
  });

  it("SU14:点击未命中的红字错误不被「编号优先」caption 吞掉", () => {
    setup({
      newSubNumber: "9",
      numberInput: parseNumberInput("9", "YPJ"),
      numberHint: "未找到该编号的 item:YPJ-9",
    });
    expect(screen.getByText("未找到该编号的 item:YPJ-9")).toBeTruthy();
    expect(screen.queryByText(/编号优先/)).toBeNull();
  });

  it("SU11:换父确认弹窗——打开/取消/移动", () => {
    const { props } = setup({ moveFromNumber: "YPJ-3" });
    expect(screen.getByText("移动子条目")).toBeTruthy();
    expect(screen.getByText(/将从 YPJ-3 下移/)).toBeTruthy();

    fireEvent.click(screen.getByTestId("sub-parent-move-confirm"));
    expect(props.onMoveConfirm).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole("button", { name: "取消" }));
    expect(props.onMoveClose).toHaveBeenCalledTimes(1);
  });
});
