import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { DependencyAddForm } from "./DependencyAddForm";

/** spec 0223 DA1–DA3:项目 items 拉取、自身过滤、选中后回调。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

const items = [
  { itemId: "i1", number: "YPJ-7", title: "自己" },
  { itemId: "i2", number: "YPJ-2", title: "前置" },
];

describe("DependencyAddForm", () => {
  it("DA1:拉取一次、过滤自身、选项文案", async () => {
    apiMock.mockResolvedValue(items);
    render(<DependencyAddForm projectKey="YPJ" selfId="i1" onAdd={vi.fn()} />);
    await waitFor(() =>
      expect(screen.getByRole("option", { name: "YPJ-2 前置" })).toBeTruthy(),
    );
    expect(apiMock).toHaveBeenCalledWith("/api/projects/YPJ/items");
    expect(screen.queryByRole("option", { name: "YPJ-7 自己" })).toBeNull();
  });

  it("DA2:未选禁用、选中 → onAdd(itemId)", async () => {
    apiMock.mockResolvedValue(items);
    const onAdd = vi.fn();
    render(<DependencyAddForm projectKey="YPJ" selfId="i1" onAdd={onAdd} />);
    await waitFor(() =>
      expect(screen.getByRole("option", { name: "YPJ-2 前置" })).toBeTruthy(),
    );
    const add = screen.getByRole("button", { name: "确认添加依赖" });
    expect(add.hasAttribute("disabled")).toBe(true);
    fireEvent.change(screen.getByLabelText("被依赖 item"), {
      target: { value: "i2" },
    });
    fireEvent.click(add);
    expect(onAdd).toHaveBeenCalledWith("i2");
  });

  it("DA3:请求失败 → 空选项不抛", async () => {
    apiMock.mockRejectedValue(new Error("boom"));
    render(<DependencyAddForm projectKey="YPJ" selfId="i1" onAdd={vi.fn()} />);
    await waitFor(() => expect(screen.getAllByRole("option")).toHaveLength(1)); // 只剩占位
    expect(screen.getByText("选择被依赖 item…")).toBeTruthy();
  });
});
