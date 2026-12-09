import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { AttrEditor } from "./AttrEditor";
import type { Attribute, AttrRow } from "../types";

/** spec 0223 AE1–AE4:属性行增删改、保存门、custom 过滤由父传。 */
const ATTRS: Attribute[] = [
  { attributeId: "a1", name: "Kotlin", kind: "custom", leveled: true },
  { attributeId: "a2", name: "React", kind: "custom", leveled: true },
];

function setup(over: Partial<Parameters<typeof AttrEditor>[0]> = {}) {
  const props = {
    customAttrs: ATTRS,
    initial: [] as AttrRow[],
    onSave: vi.fn(),
    ...over,
  };
  const r = render(<AttrEditor {...props} />);
  return {
    props,
    rerender: (n: Partial<typeof props>) =>
      r.rerender(<AttrEditor {...props} {...n} />),
  };
}

// TextField 的 aria-label 不落在 input 上,按「非只读 textbox」取行内值输入(下拉输入是 readonly)
const valueInputs = () =>
  screen
    .queryAllByRole("textbox")
    .filter((el) => !el.hasAttribute("readonly")) as HTMLInputElement[];

describe("AttrEditor", () => {
  it("AE1:空行态(零行时保存可用)+ 加一行后保存禁用", () => {
    setup();
    expect(screen.getByText(t.item.attrEmpty)).toBeTruthy();
    expect(
      screen
        .getByRole("button", { name: t.item.save })
        .hasAttribute("disabled"),
    ).toBe(false);
    fireEvent.click(screen.getByRole("button", { name: t.item.attrAdd }));
    expect(valueInputs()).toHaveLength(1);
    expect(
      screen
        .getByRole("button", { name: t.item.save })
        .hasAttribute("disabled"),
    ).toBe(true);
  });

  it("AE2:选属性 + 填值 → 保存体", () => {
    const { props } = setup({ initial: [{ attribute: "Kotlin", value: "" }] });
    expect(valueInputs()).toHaveLength(1);
    fireEvent.change(valueInputs()[0], { target: { value: "3" } });
    const save = screen.getByRole("button", { name: t.item.save });
    expect(save.hasAttribute("disabled")).toBe(false);
    fireEvent.click(save);
    expect(props.onSave).toHaveBeenCalledWith([
      { attribute: "Kotlin", value: "3" },
    ]);
  });

  it("AE3:一行不完整 → 保存仍禁用;删行后恢复", () => {
    // 注:rows 由 useState(initial) 固化,不随 initial prop 更新 → 必须首渲染就给两行
    setup({
      initial: [
        { attribute: "Kotlin", value: "3" },
        { attribute: "", value: "" },
      ],
    });
    expect(
      screen
        .getByRole("button", { name: t.item.save })
        .hasAttribute("disabled"),
    ).toBe(true);
    fireEvent.click(screen.getAllByLabelText("delete")[1]);
    expect(
      screen
        .getByRole("button", { name: t.item.save })
        .hasAttribute("disabled"),
    ).toBe(false);
  });

  it("AE4:属性下拉选项=父传 custom 列表", () => {
    setup({ initial: [{ attribute: "", value: "x" }] });
    fireEvent.click(
      screen.getByRole("combobox", { name: t.item.itemAttributes }),
    );
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    expect(options.map((o) => o.textContent)).toEqual(["Kotlin", "React"]);
  });

  it("AE5:initial prop 变化跟随重置(YPJ-365/0223 现状 2:换票不残留旧值)", () => {
    const { rerender } = setup({
      initial: [{ attribute: "Kotlin", value: "3" }],
    });
    expect(valueInputs()[0].value).toBe("3");
    rerender({ initial: [{ attribute: "React", value: "4" }] });
    expect(valueInputs()[0].value).toBe("4");
    expect(screen.queryByText("3")).toBeNull();
  });
});
