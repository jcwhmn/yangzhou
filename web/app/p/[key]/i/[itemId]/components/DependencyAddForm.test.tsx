import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { DependencyAddForm } from "./DependencyAddForm";

/** spec 0280 DA1–DA8:编号直达 / 模糊过滤 / 未命中与非法提示 / 自身过滤。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

const items = [
  { itemId: "i1", number: "YPJ-7", title: "自己" },
  { itemId: "i2", number: "YPJ-2", title: "前置" },
  { itemId: "i3", number: "YPJ-20", title: "前置项" },
];

function setup() {
  const onAdd = vi.fn();
  render(<DependencyAddForm projectKey="YPJ" selfId="i1" onAdd={onAdd} />);
  return { onAdd };
}

const box = () => screen.getByRole("combobox");
// 先 focus:MUI 未聚焦时会用 value 重置 inputValue(jsdom 不自动抢焦点)
const type = (v: string) => {
  fireEvent.focus(box());
  fireEvent.change(box(), { target: { value: v } });
};
const enter = () => fireEvent.keyDown(box(), { key: "Enter" });
// 等 items 落地(命中判定与自身提示都依赖列表)
async function loaded() {
  type("YPJ");
  await waitFor(() =>
    expect(screen.getByRole("option", { name: "YPJ-20 前置项" })).toBeTruthy(),
  );
}

describe("DependencyAddForm", () => {
  it("DA1:拉取一次、自身不在下拉、编号+标题模糊过滤", async () => {
    apiMock.mockResolvedValue(items);
    setup();
    expect(apiMock).toHaveBeenCalledWith("/api/projects/YPJ/items");
    type("YPJ");
    await waitFor(() =>
      expect(screen.getByRole("option", { name: "YPJ-2 前置" })).toBeTruthy(),
    );
    expect(screen.getByRole("option", { name: "YPJ-20 前置项" })).toBeTruthy();
    expect(screen.queryByRole("option", { name: "YPJ-7 自己" })).toBeNull();
  });

  it("DA2:编号直达——即时命中显示标题,回车直接添加", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    type("2");
    await waitFor(() =>
      expect(screen.getByText("将添加:YPJ-2 前置")).toBeTruthy(),
    );
    enter();
    expect(onAdd).toHaveBeenCalledExactlyOnceWith("i2");
  });

  it("DA3:全码编号直达(YPJ-20)", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    type("ypj-20");
    await waitFor(() =>
      expect(screen.getByText("将添加:YPJ-20 前置项")).toBeTruthy(),
    );
    enter();
    expect(onAdd).toHaveBeenCalledExactlyOnceWith("i3");
  });

  it("DA4:模糊选中后「添加」可用", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    const add = screen.getByRole("button", { name: "确认添加依赖" });
    expect(add.hasAttribute("disabled")).toBe(true);
    type("前置项");
    const opt = await waitFor(() =>
      screen.getByRole("option", { name: "YPJ-20 前置项" }),
    );
    fireEvent.click(opt);
    await waitFor(() => expect(add.hasAttribute("disabled")).toBe(false));
    fireEvent.click(add);
    expect(onAdd).toHaveBeenCalledExactlyOnceWith("i3");
  });

  it("DA5:未命中 → 提示,不发请求", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    type("99");
    enter();
    await waitFor(() => expect(screen.getByText("未找到 YPJ-99")).toBeTruthy());
    expect(onAdd).not.toHaveBeenCalled();
  });

  it("DA6:指向自身 → 提示,不发请求", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    await loaded();
    type("7");
    enter();
    await waitFor(() => expect(screen.getByText("不能依赖自身")).toBeTruthy());
    expect(onAdd).not.toHaveBeenCalled();
  });

  it("DA7:非法编号 → 提示,不发请求", async () => {
    apiMock.mockResolvedValue(items);
    const { onAdd } = setup();
    type("abc-");
    enter();
    await waitFor(() => expect(screen.getByText("编号格式不对")).toBeTruthy());
    expect(onAdd).not.toHaveBeenCalled();
  });

  it("DA8:items 拉取失败 → 不抛、不误导命中", async () => {
    apiMock.mockRejectedValue(new Error("boom"));
    setup();
    type("2");
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(screen.queryByText(/将添加/)).toBeNull();
    expect(box()).toBeTruthy();
  });
});
