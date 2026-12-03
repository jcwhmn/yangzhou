import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { SubitemsBlock } from "./SubitemsBlock";
import { makeItem } from "./testUtils";

/** spec 0223 SU1–SU6:子条目行 + 添加门 + YPJ-218 策略弹窗出口。 */
type Props = Parameters<typeof SubitemsBlock>[0];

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
});
