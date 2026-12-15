// YPJ-507 走查实锤:值恰为档位时选「自定义」,custom 判定恒 false → 数值框永不出现;customMode 修复回归锁
import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EstimateField } from "./EstimateField";

const scales = [
  { key: "m", label: "中", value: 5, unit: "day" },
  { key: "s", label: "小", value: 2, unit: "hour" },
];

function openAndPick(label: string) {
  const combo = screen.getByRole("combobox", { name: "预估" });
  fireEvent.mouseDown(combo);
  const listbox = screen.getByRole("listbox");
  fireEvent.click(within(listbox).getByRole("option", { name: label }));
}

describe("EstimateField customMode", () => {
  it("U1 当前值恰为档位(m=5day)→ 选「自定义」→ 数值框出现(承接可编辑)", () => {
    render(
      <EstimateField
        scales={scales}
        required={false}
        value="5"
        unit="day"
        onChange={() => {}}
      />,
    );
    expect(screen.queryByRole("spinbutton", { name: "数值" })).toBeNull();
    openAndPick("自定义");
    const num = screen.getByRole("spinbutton", {
      name: "数值",
    }) as HTMLInputElement;
    expect(num).toBeTruthy();
    expect(num.value).toBe("5"); // 携带当前值进入编辑
  });

  it("U2 选档位 → 退出自定义态,数值框收起", () => {
    render(
      <EstimateField
        scales={scales}
        required={false}
        value="5"
        unit="day"
        onChange={() => {}}
      />,
    );
    openAndPick("自定义");
    expect(screen.getByRole("spinbutton", { name: "数值" })).toBeTruthy();
    openAndPick("中(5天)");
    expect(screen.queryByRole("spinbutton", { name: "数值" })).toBeNull();
  });

  it("U3 值不在档位(真自定义)→ 无需选择,数值框常显", () => {
    render(
      <EstimateField
        scales={scales}
        required={false}
        value="3"
        unit="hour"
        onChange={() => {}}
      />,
    );
    expect(screen.getByRole("spinbutton", { name: "数值" })).toBeTruthy();
  });
});
