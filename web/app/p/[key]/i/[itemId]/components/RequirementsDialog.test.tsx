import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { RequirementsDialog } from "./RequirementsDialog";
import type { Attribute } from "../types";

/** spec 0223 RQ1–RQ5:需求弹窗行增删、presence vs ≥n、保存过滤。 */
const ATTRS: Attribute[] = [
  { attributeId: "a1", name: "Kotlin", kind: "custom", leveled: true },
  { attributeId: "a2", name: "评审", kind: "custom", leveled: true },
];

function setup(over: Partial<Parameters<typeof RequirementsDialog>[0]> = {}) {
  const props = {
    open: true,
    onClose: vi.fn(),
    onSave: vi.fn(),
    attributes: ATTRS,
    ...over,
  };
  return { props, ...render(<RequirementsDialog {...props} />) };
}

const attrSelect = () =>
  screen.getByRole("combobox", { name: t.item.attribute });
const levelSelect = () => screen.getByRole("combobox", { name: t.item.none });
const pick = (combo: HTMLElement, name: string) => {
  fireEvent.click(combo);
  fireEvent.click(
    within(screen.getByRole("listbox")).getByRole("option", { name }),
  );
};

describe("RequirementsDialog", () => {
  it("RQ1:初始一行、属性全量、等级含不分级与 ≥1..4", () => {
    setup();
    expect(screen.getByText(t.item.requirements)).toBeTruthy();
    fireEvent.click(attrSelect());
    const attrOptions = within(screen.getByRole("listbox")).getAllByRole(
      "option",
    );
    expect(attrOptions.map((o) => o.textContent)).toEqual(["Kotlin", "评审"]);
    fireEvent.click(attrOptions[0]);

    fireEvent.click(levelSelect());
    const levelOptions = within(screen.getByRole("listbox")).getAllByRole(
      "option",
    );
    expect(levelOptions.map((o) => o.textContent)).toEqual([
      t.item.none,
      "≥1",
      "≥2",
      "≥3",
      "≥4",
    ]);
  });

  it("RQ1b:label kind 属性不进需求下拉(YPJ-282 回归:abcd/test1 是标签不是能力)", () => {
    setup({
      attributes: [
        ...ATTRS,
        { attributeId: "a3", name: "abcd", kind: "label", leveled: false },
        { attributeId: "a4", name: "test1", kind: "label", leveled: false },
      ],
    });
    fireEvent.click(attrSelect());
    const attrOptions = within(screen.getByRole("listbox")).getAllByRole(
      "option",
    );
    expect(attrOptions.map((o) => o.textContent)).toEqual(["Kotlin", "评审"]);
  });

  it("RQ2:加一条需求 / 删行", () => {
    setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.item.addRequirement }),
    );
    expect(
      screen.getAllByRole("combobox", { name: t.item.attribute }),
    ).toHaveLength(2);
    fireEvent.click(screen.getAllByLabelText("delete")[0]);
    expect(
      screen.getAllByRole("combobox", { name: t.item.attribute }),
    ).toHaveLength(1);
  });

  it("RQ3:选属性 + ≥2 → 保存体", () => {
    const { props } = setup();
    pick(attrSelect(), "Kotlin");
    pick(levelSelect(), "≥2");
    fireEvent.click(screen.getByRole("button", { name: t.item.save }));
    expect(props.onSave).toHaveBeenCalledWith([
      { attribute: "Kotlin", minLevel: 2 },
    ]);
  });

  it("RQ4:切回「不分级」→ minLevel null", () => {
    const { props } = setup();
    pick(attrSelect(), "评审");
    pick(levelSelect(), "≥3");
    pick(levelSelect(), t.item.none);
    fireEvent.click(screen.getByRole("button", { name: t.item.save }));
    expect(props.onSave).toHaveBeenCalledWith([
      { attribute: "评审", minLevel: null },
    ]);
  });

  it("RQ5:未选属性的空行被过滤;取消回调", () => {
    const { props } = setup();
    pick(attrSelect(), "Kotlin");
    fireEvent.click(
      screen.getByRole("button", { name: t.item.addRequirement }),
    );
    fireEvent.click(screen.getByRole("button", { name: t.item.save }));
    expect(props.onSave).toHaveBeenCalledWith([
      { attribute: "Kotlin", minLevel: null },
    ]);

    fireEvent.click(screen.getByRole("button", { name: t.assignDialog.close }));
    expect(props.onClose).toHaveBeenCalledTimes(1);
  });
});
