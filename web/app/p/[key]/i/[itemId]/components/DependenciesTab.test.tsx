import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { DependenciesTab } from "./DependenciesTab";
import type { Checklist, Dep } from "../types";

/** spec 0223 DP1–DP6:检查清单 + 依赖行 + 内嵌加依赖表单开关。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

const checklist: Checklist = {
  entries: [
    { checklistItemId: "c1", text: "写测试", done: true },
    { checklistItemId: "c2", text: "跑测试", done: false },
    { checklistItemId: "c3", text: "提交", done: false },
  ],
  doneCount: 1,
  totalCount: 3,
};

const dep = (over: Partial<Dep> = {}): Dep => ({
  dependencyItemId: "d1",
  itemId: "i2",
  number: "YPJ-2",
  title: "前置票",
  statusName: "Doing",
  final: false,
  ...over,
});

type Props = Parameters<typeof DependenciesTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    itemId: "i1",
    deps: [],
    depBlocked: false,
    checklist: null,
    newCheckText: "",
    onCheckTextChange: vi.fn(),
    onAddCheck: vi.fn(),
    onToggleCheck: vi.fn(),
    onRemoveCheck: vi.fn(),
    onAddDep: vi.fn(),
    onRemoveDep: vi.fn(),
    ...over,
  };
  const r = render(<DependenciesTab {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<DependenciesTab {...props} {...n} />),
  };
}

describe("DependenciesTab", () => {
  it("DP1:计数 chip + 勾选取反", () => {
    const { props } = setup({ checklist });
    expect(screen.getByText("1/3")).toBeTruthy();
    expect(screen.getByText("写测试")).toBeTruthy();
    const boxes = screen.getAllByRole("checkbox") as HTMLInputElement[];
    expect(boxes[0].checked).toBe(true);
    fireEvent.click(boxes[1]);
    expect(props.onToggleCheck).toHaveBeenCalledWith("c2", true);
    fireEvent.click(boxes[0]);
    expect(props.onToggleCheck).toHaveBeenCalledWith("c1", false);
  });

  it("DP2:删除检查项 / 添加门", () => {
    const { props, rerender } = setup({ checklist });
    fireEvent.click(screen.getAllByRole("button", { name: "删除" })[1]);
    expect(props.onRemoveCheck).toHaveBeenCalledWith("c2");

    const addBtn = screen.getByRole("button", { name: "添加" });
    expect(addBtn.hasAttribute("disabled")).toBe(true);
    rerender({ newCheckText: "验收" });
    fireEvent.click(screen.getByRole("button", { name: "添加" }));
    expect(props.onAddCheck).toHaveBeenCalledTimes(1);
    fireEvent.change(screen.getByPlaceholderText("加一条检查项…"), {
      target: { value: "x" },
    });
    expect(props.onCheckTextChange).toHaveBeenCalledWith("x");
  });

  it("DP3:无依赖 + 阻塞 chip + 加依赖表单开合", () => {
    apiMock.mockResolvedValue([]);
    setup({ depBlocked: true });
    expect(screen.getByText("(无依赖)")).toBeTruthy();
    expect(screen.getByText("⛔ 被阻塞")).toBeTruthy();
    const toggle = screen.getByRole("button", { name: "加依赖" });
    fireEvent.click(toggle);
    expect(screen.getByLabelText("被依赖 item")).toBeTruthy();
    fireEvent.click(toggle);
    expect(screen.queryByLabelText("被依赖 item")).toBeNull();
  });

  it("DP4:依赖行——final 与非 final、移除回调", () => {
    const { props } = setup({
      deps: [
        dep({ final: true, statusName: "Done" }),
        dep({ dependencyItemId: "d2", number: "YPJ-3", title: "另一票" }),
      ],
    });
    expect(screen.getByText("YPJ-2")).toBeTruthy();
    expect(screen.getByText("前置票")).toBeTruthy();
    expect(screen.getByText("Done")).toBeTruthy();
    expect(screen.getAllByText("阻塞中")).toHaveLength(1);
    fireEvent.click(screen.getAllByRole("button", { name: "移除" })[1]);
    expect(props.onRemoveDep).toHaveBeenCalledWith("d2");
  });

  it("DP5:totalCount=0 不出计数 chip", () => {
    setup({ checklist: { entries: [], doneCount: 0, totalCount: 0 } });
    expect(screen.queryByText("0/0")).toBeNull();
  });

  it("DP6:checklist=null 无行无计数,其余段正常", () => {
    setup({ checklist: null });
    expect(screen.queryAllByRole("checkbox")).toHaveLength(0);
    expect(screen.getByText("(无依赖)")).toBeTruthy();
    expect(screen.queryByText(/\d+\/\d+/)).toBeNull();
  });
});
