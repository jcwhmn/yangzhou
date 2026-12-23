import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DescriptionDiff } from "./DescriptionDiff";
import { makeActivity } from "../testUtils";

/** spec 0402(YPJ-634)DD1–DD5 + spec 0410(YPJ-653)DD6–DD7:
 *  折叠不泄全文 / 展开 ±N 行 diff / 恢复带 oldValue / 取消不调 / 失败红字 /
 *  **恢复入口只在展开后出现、文案「回到这次修改之前」** */
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("DescriptionDiff", () => {
  const entry = makeActivity({
    kind: "description_changed",
    oldValue: "旧段落\n共同行",
    newValue: "新段落\n共同行",
  });

  it("DD6(YPJ-653):折叠态不出现恢复按钮;展开后才出现", () => {
    render(<DescriptionDiff entry={entry} onRestore={async () => {}} />);
    expect(screen.queryByRole("button")).toBeNull();
    fireEvent.click(screen.getByText(/描述已修改/));
    expect(
      screen.getByRole("button", { name: "回到这次修改之前" }),
    ).toBeTruthy();
    fireEvent.click(screen.getByText(/描述已修改/));
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("DD1:折叠时不出现 old/new 全文,只显示 ±N 行", () => {
    render(<DescriptionDiff entry={entry} onRestore={async () => {}} />);
    expect(screen.getByText(/描述已修改\(\+1 −1 行\)/)).toBeTruthy();
    expect(screen.queryByText("旧段落")).toBeNull();
    expect(screen.queryByText("新段落")).toBeNull();
    expect(screen.queryByTestId("description-diff")).toBeNull();
  });

  it("DD2:展开出现 diff 行(删红/增绿文本 + 未变行),再点收起", () => {
    render(<DescriptionDiff entry={entry} onRestore={async () => {}} />);
    fireEvent.click(screen.getByText(/描述已修改/));
    const box = screen.getByTestId("description-diff");
    expect(box.textContent).toContain("旧段落");
    expect(box.textContent).toContain("新段落");
    expect(box.textContent).toContain("共同行");
    fireEvent.click(screen.getByText(/描述已修改/));
    expect(screen.queryByTestId("description-diff")).toBeNull();
  });

  it("DD3:点「回到这次修改之前」→ confirm 后 onRestore 收到 oldValue;取消不调", async () => {
    const onRestore = vi.fn().mockResolvedValue(undefined);
    vi.stubGlobal("confirm", vi.fn().mockReturnValue(true));
    const { rerender } = render(
      <DescriptionDiff entry={entry} onRestore={onRestore} />,
    );
    fireEvent.click(screen.getByText(/描述已修改/));
    fireEvent.click(screen.getByText("回到这次修改之前"));
    await waitFor(() =>
      expect(onRestore).toHaveBeenCalledWith("旧段落\n共同行"),
    );

    // rerender 不重置 open 状态:展开态仍在,直接点取消路径
    vi.mocked(globalThis.confirm).mockReturnValue(false);
    rerender(<DescriptionDiff entry={entry} onRestore={onRestore} />);
    fireEvent.click(screen.getByText("回到这次修改之前"));
    expect(onRestore).toHaveBeenCalledTimes(1);
  });

  it("DD4:恢复失败原地红字,不抛出", async () => {
    const onRestore = vi.fn().mockRejectedValue(new Error("net"));
    vi.stubGlobal("confirm", vi.fn().mockReturnValue(true));
    render(<DescriptionDiff entry={entry} onRestore={onRestore} />);
    fireEvent.click(screen.getByText(/描述已修改/));
    fireEvent.click(screen.getByText("回到这次修改之前"));
    await waitFor(() =>
      expect(screen.getByText("恢复失败,请重试")).toBeTruthy(),
    );
  });

  it("DD5:oldValue 为空仍可恢复(= 清空描述),展开显示空版本提示", () => {
    const onRestore = vi.fn().mockResolvedValue(undefined);
    vi.stubGlobal("confirm", vi.fn().mockReturnValue(true));
    render(
      <DescriptionDiff
        entry={makeActivity({
          kind: "description_changed",
          oldValue: null,
          newValue: "第一版",
        })}
        onRestore={onRestore}
      />,
    );
    expect(screen.getByText(/\+1 −0 行/)).toBeTruthy();
    fireEvent.click(screen.getByText(/描述已修改/));
    expect(screen.getByText("(此版本之前为空)")).toBeTruthy();
    fireEvent.click(screen.getByText("回到这次修改之前"));
    expect(onRestore).toHaveBeenCalledWith("");
  });
});
