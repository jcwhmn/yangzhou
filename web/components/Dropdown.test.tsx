import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { Dropdown, type DropdownOption } from "./Dropdown";

/** spec 0221 S1–S9:统一选择控件(combobox/listbox/option 角色链、开合、清除、禁用)。
 *  弹层打开后触发位被 MUI Modal 置 aria-hidden:RTL 角色查询会跳过它,故先取元素引用再断言属性。 */
const OPTIONS: DropdownOption[] = [
  { value: "a", label: "甲" },
  { value: "b", label: "乙", chip: { label: "新", color: "primary" } },
  { value: "c", label: "丙", disabled: true },
];

function setup(over: Partial<Parameters<typeof Dropdown>[0]> = {}) {
  const props = {
    label: "状态",
    value: "a",
    onChange: vi.fn(),
    options: OPTIONS,
    ...over,
  };
  const { unmount } = render(<Dropdown {...props} />);
  const combobox = () => screen.getByRole("combobox") as HTMLInputElement;
  return { props, unmount, combobox };
}

describe("Dropdown", () => {
  it("S1:命中选项时显示其 label,combobox 角色就位", () => {
    const { combobox } = setup();
    expect(combobox().value).toBe("甲");
  });

  it("S2:无匹配值显示空串(不渲染裸 value)", () => {
    const { combobox } = setup({ value: "zzz" });
    expect(combobox().value).toBe("");
  });

  it("S3:点触发器 → listbox 选项齐全,当前项带勾", async () => {
    const { combobox } = setup();
    const cb = combobox();
    fireEvent.click(cb);
    const listbox = await screen.findByRole("listbox");
    expect(listbox.getAttribute("aria-label")).toBe("状态");
    const options = within(listbox).getAllByRole("option");
    expect(options).toHaveLength(OPTIONS.length);
    expect(options[0].textContent).toContain("甲");
    expect(options[0].querySelector('[data-testid="CheckIcon"]')).toBeTruthy();
    expect(options[1].querySelector('[data-testid="CheckIcon"]')).toBeNull();
    // 打开态 aria-expanded 落到原生 input 上
    expect(cb.getAttribute("aria-expanded")).toBe("true");
  });

  it("S4:Enter / Space / ArrowDown 打开并拦截默认;其它键不拦", () => {
    for (const key of ["Enter", " ", "ArrowDown"]) {
      const { unmount, combobox } = setup();
      expect(fireEvent.keyDown(combobox(), { key })).toBe(false);
      expect(screen.getByRole("listbox")).toBeTruthy();
      unmount();
    }
    const { combobox } = setup();
    expect(fireEvent.keyDown(combobox(), { key: "a" })).toBe(true);
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("S5:点选项外发 onChange(value)", async () => {
    const { props, combobox } = setup();
    fireEvent.click(combobox());
    const listbox = await screen.findByRole("listbox");
    fireEvent.click(within(listbox).getByRole("option", { name: /乙/ }));
    expect(props.onChange).toHaveBeenCalledWith("b");
  });

  it("S6:disabled 时点击与键盘都不打开", () => {
    const { combobox } = setup({ disabled: true });
    fireEvent.click(combobox());
    fireEvent.keyDown(combobox(), { key: "ArrowDown" });
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("S7:可清除且有值时,点清除外发空串且不打开弹层", () => {
    const { props } = setup({ clearable: true });
    const clear = screen.getByRole("button", { name: "清除 状态" });
    fireEvent.mouseDown(clear);
    fireEvent.click(clear);
    expect(props.onChange).toHaveBeenCalledWith("");
    expect(screen.queryByRole("listbox")).toBeNull();
  });

  it("S8:可清除但值为空时不渲染清除按钮", () => {
    setup({ clearable: true, value: "" });
    expect(screen.queryByRole("button", { name: /清除/ })).toBeNull();
  });

  it("S9:选项 disabled 以 aria-disabled 表达(点击由 CSS 拦截,组件层无守卫)", async () => {
    const { combobox } = setup();
    fireEvent.click(combobox());
    const listbox = await screen.findByRole("listbox");
    const disabled = within(listbox).getByRole("option", { name: /丙/ });
    expect(disabled.getAttribute("aria-disabled")).toBe("true");
    expect(disabled.className).toContain("Mui-disabled");
    // 注:disabled 选项的 onClick 无组件层守卫,靠 MUI 的 pointer-events 拦截真实点击;
    // 程序化派发仍会走到 onChange(现状,spec 0221 §② 已记),本票不改生产代码。
  });
});
