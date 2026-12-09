import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { DateInput } from "./DateInput";

/** spec 0221 A–H:分段日期输入的录入/校验/回滚/月历行为。
 *  键盘/焦点一律走 focusin/focusout(React 的 onFocus/onBlur 挂在这两个 native 事件上);
 *  digit 键入走 keyDown,paste/beforeinput 走原生事件,与组件真实处理器同路径。
 *  注:空值控件聚焦会预填今天,预填发生在 focus 内、与紧随的跳段 focus 有同步竞态——
 *  需要改草稿的用例一律给非空初值(预填逻辑只在 value="" 且草稿为空时触发)。 */
const pad2 = (n: number) => String(n).padStart(2, "0");
const today = () => {
  const n = new Date();
  return {
    mm: pad2(n.getMonth() + 1),
    dd: pad2(n.getDate()),
    yyyy: String(n.getFullYear()),
  };
};

function setup(
  over: Partial<Parameters<typeof DateInput>[0]> = {},
  extra: { outsideKey?: () => void } = {},
) {
  const onChange = vi.fn();
  const props = {
    label: "开始日期",
    value: "2024-03-05",
    onChange,
    ...over,
  };
  const r = render(
    <div onKeyDown={extra.outsideKey}>
      <DateInput {...props} />
      <button type="button">组外</button>
    </div>,
  );
  const rerender = (next: Partial<typeof props>) =>
    r.rerender(
      <div onKeyDown={extra.outsideKey}>
        <DateInput {...props} {...next} />
        <button type="button">组外</button>
      </div>,
    );
  return {
    onChange,
    rerender,
    unmount: r.unmount,
    group: () => screen.getByRole("group"),
    mm: () => screen.getByLabelText(t.date.month) as HTMLInputElement,
    dd: () => screen.getByLabelText(t.date.day) as HTMLInputElement,
    yyyy: () => screen.getByLabelText(t.date.year) as HTMLInputElement,
    outside: () => screen.getByRole("button", { name: "组外" }),
  };
}

const focusAt = (el: HTMLInputElement, pos: number) => {
  el.focus(); // 真聚焦:focusin 事件 + document.activeElement,RTL 的 fireEvent.focusIn 不置焦点
  el.setSelectionRange(pos, pos);
};

describe("DateInput · 渲染与 ARIA(A)", () => {
  it("A1:group 名取自 label,data-value 是已提交 ISO", () => {
    const { group } = setup();
    expect(group().getAttribute("aria-label")).toBe("开始日期");
    expect(group().getAttribute("data-value")).toBe("2024-03-05");
  });

  it("A2:三段 aria-label 与初值", () => {
    const { mm, dd, yyyy } = setup();
    expect(mm().value).toBe("03");
    expect(dd().value).toBe("05");
    expect(yyyy().value).toBe("2024");
    expect(mm().getAttribute("aria-label")).toBe(t.date.month);
    expect(yyyy().getAttribute("aria-label")).toBe(t.date.year);
  });

  it("A3:无 label 时用 ariaLabel 命名;有 label 时渲染浮动 label", () => {
    const { group, rerender } = setup({ label: undefined, ariaLabel: "截止" });
    expect(group().getAttribute("aria-label")).toBe("截止");
    rerender({ label: "开始日期", ariaLabel: undefined });
    expect(screen.getByText("开始日期")).toBeTruthy();
  });

  it("A4:disabled → aria-disabled + data-testid", () => {
    const { group } = setup({ disabled: true });
    expect(group().getAttribute("aria-disabled")).toBe("true");
    expect(screen.getByTestId("date-disabled")).toBeTruthy();
  });
});

describe("DateInput · 空值语义(B)", () => {
  it("B1:空值聚焦预填今天,不外发", () => {
    const { mm, dd, yyyy, onChange } = setup({ value: "" });
    const t0 = today();
    mm().focus();
    expect(mm().value).toBe(t0.mm);
    expect(dd().value).toBe(t0.dd);
    expect(yyyy().value).toBe(t0.yyyy);
    expect(onChange).not.toHaveBeenCalled();
  });

  it("B2:空进空出——未真实录入就失焦,回空且不外发", () => {
    const { mm, dd, yyyy, onChange } = setup({ value: "" });
    mm().focus();
    fireEvent.focusOut(yyyy(), { relatedTarget: null });
    expect(onChange).not.toHaveBeenCalled();
    expect(mm().value).toBe("");
    expect(dd().value).toBe("");
    expect(yyyy().value).toBe("");
  });

  it("B3:有值时聚焦不预填", () => {
    const { mm } = setup();
    mm().focus();
    expect(mm().value).toBe("03");
  });

  it("B4:空值但真实录入后失焦 → 外发完整 ISO", () => {
    const { mm, dd, yyyy, onChange } = setup({ value: "" });
    mm().focus(); // 先预填今天,草稿非空后改值不再触发预填
    fireEvent.change(mm(), { target: { value: "03" } });
    fireEvent.change(dd(), { target: { value: "05" } });
    fireEvent.change(yyyy(), { target: { value: "2024" } });
    fireEvent.focusOut(yyyy(), { relatedTarget: null });
    expect(onChange).toHaveBeenCalledWith("2024-03-05");
  });
});

describe("DateInput · 逐位键入(C)", () => {
  it("C1:月段 1 后键 0 成段 10 跳日段", () => {
    const { mm, dd } = setup();
    fireEvent.change(mm(), { target: { value: "1" } });
    expect(mm().value).toBe("1");
    mm().setSelectionRange(1, 1);
    fireEvent.keyDown(mm(), { key: "0" });
    expect(mm().value).toBe("10");
    expect(document.activeElement).toBe(dd());
  });

  it("C2:月段十位 2 智能成段 02 并跳段", () => {
    const { mm, dd } = setup();
    focusAt(mm(), 0);
    fireEvent.keyDown(mm(), { key: "2" });
    expect(mm().value).toBe("02");
    expect(document.activeElement).toBe(dd());
  });

  it("C3:日段十位 4 智能成段 04 并跳年段", () => {
    const { dd, yyyy } = setup();
    focusAt(dd(), 0);
    fireEvent.keyDown(dd(), { key: "4" });
    expect(dd().value).toBe("04");
    expect(document.activeElement).toBe(yyyy());
  });

  it("C4:月段个位成段 13>12 → 拒写 + aria-invalid,焦点不动", () => {
    const { mm } = setup();
    fireEvent.change(mm(), { target: { value: "1" } });
    focusAt(mm(), 1);
    fireEvent.keyDown(mm(), { key: "3" });
    expect(mm().value).toBe("1");
    expect(mm().getAttribute("aria-invalid")).toBe("true");
    expect(document.activeElement).toBe(mm());
  });

  it("C5:日段成段 00 → 拒写 + aria-invalid", () => {
    const { dd } = setup();
    fireEvent.change(dd(), { target: { value: "0" } });
    dd().setSelectionRange(1, 1);
    fireEvent.keyDown(dd(), { key: "0" });
    expect(dd().value).toBe("0");
    expect(dd().getAttribute("aria-invalid")).toBe("true");
  });

  it("C6:年段已满 4 位再键 → 覆写末位", () => {
    const { yyyy } = setup();
    focusAt(yyyy(), 3);
    fireEvent.keyDown(yyyy(), { key: "9" });
    expect(yyyy().value).toBe("2029");
  });
});

describe("DateInput · 焦点导航(D)", () => {
  it("D1:Tab 逐段前进;年段 Tab 跳出组", () => {
    const { mm, dd, yyyy, outside } = setup();
    focusAt(mm(), 0);
    expect(fireEvent.keyDown(mm(), { key: "Tab" })).toBe(false);
    expect(document.activeElement).toBe(dd());
    expect(dd().selectionStart).toBe(0);
    focusAt(dd(), 0);
    fireEvent.keyDown(dd(), { key: "Tab" });
    expect(document.activeElement).toBe(yyyy());
    focusAt(yyyy(), 0);
    expect(fireEvent.keyDown(yyyy(), { key: "Tab" })).toBe(false);
    expect(document.activeElement).toBe(outside());
  });

  it("D2:Shift+Tab 不拦截(交浏览器)", () => {
    const { mm } = setup();
    focusAt(mm(), 0);
    expect(fireEvent.keyDown(mm(), { key: "Tab", shiftKey: true })).toBe(true);
  });

  it("D3:ArrowRight 段内右移,末位跳下段;ArrowLeft 跨段回退", () => {
    const { dd, yyyy } = setup();
    focusAt(dd(), 0);
    fireEvent.keyDown(dd(), { key: "ArrowRight" });
    expect(dd().selectionStart).toBe(1);
    dd().setSelectionRange(2, 2);
    fireEvent.keyDown(dd(), { key: "ArrowRight" });
    expect(document.activeElement).toBe(yyyy());
    focusAt(yyyy(), 0);
    fireEvent.keyDown(yyyy(), { key: "ArrowLeft" });
    expect(document.activeElement).toBe(dd());
    expect(dd().selectionStart).toBe(1); // 上段末位
  });

  it("D4:段空时 Backspace 回上一段;段非空时不跳", () => {
    const { mm, dd } = setup();
    fireEvent.change(dd(), { target: { value: "" } });
    fireEvent.keyDown(dd(), { key: "Backspace" });
    expect(document.activeElement).toBe(mm());
    fireEvent.change(dd(), { target: { value: "05" } });
    focusAt(dd(), 1); // change 满段会跳年段,先拉回日段
    fireEvent.keyDown(dd(), { key: "Backspace" });
    expect(document.activeElement).toBe(dd());
  });
});

describe("DateInput · 粘贴与 insertText(E)", () => {
  it("E1:粘贴 ISO 填三段,不直接外发", () => {
    const { mm, dd, yyyy, onChange } = setup({ value: "" });
    fireEvent.paste(mm(), {
      clipboardData: { getData: () => "2024-03-05" },
    });
    expect(mm().value).toBe("03");
    expect(dd().value).toBe("05");
    expect(yyyy().value).toBe("2024");
    expect(onChange).not.toHaveBeenCalled();
  });

  it("E1b:空值 + 粘 ISO + Enter → 外发(YPJ-366/A79:粘贴置 dirty)", () => {
    const { mm, dd, yyyy, onChange } = setup({ value: "" });
    fireEvent.paste(mm(), {
      clipboardData: { getData: () => "2024-12-05" },
    });
    fireEvent.keyDown(dd(), { key: "Enter" });
    expect(onChange).toHaveBeenCalledWith("2024-12-05");
  });

  it("E2:粘贴 m/d/yyyy 补零入段", () => {
    const { mm, dd, yyyy } = setup({ value: "" });
    fireEvent.paste(mm(), {
      clipboardData: { getData: () => "3/5/2024" },
    });
    expect(mm().value).toBe("03");
    expect(dd().value).toBe("05");
    expect(yyyy().value).toBe("2024");
  });

  it("E3:非日期文本不拦截、不改草稿", () => {
    const { mm, dd } = setup();
    expect(
      fireEvent.paste(mm(), { clipboardData: { getData: () => "hello" } }),
    ).toBe(true);
    expect(mm().value).toBe("03");
    expect(dd().value).toBe("05");
  });
});

describe("DateInput · 提交与校验(F)", () => {
  it("F1:合法三段 Enter 外发一次", () => {
    const { dd, onChange } = setup();
    fireEvent.change(dd(), { target: { value: "06" } });
    fireEvent.keyDown(dd(), { key: "Enter" });
    expect(onChange).toHaveBeenCalledWith("2024-03-06");
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it("F2:失焦外发;焦点仍在组内不提交", () => {
    const { mm, dd, yyyy, onChange } = setup();
    fireEvent.change(yyyy(), { target: { value: "2025" } });
    fireEvent.focusOut(mm(), { relatedTarget: dd() });
    expect(onChange).not.toHaveBeenCalled();
    fireEvent.focusOut(yyyy(), { relatedTarget: null });
    expect(onChange).toHaveBeenCalledWith("2025-03-05");
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it("F3:月 13(粘贴可达)→ 不提交、aria-invalid 落月段、焦点回月段", () => {
    const { mm, onChange } = setup();
    fireEvent.paste(mm(), {
      clipboardData: { getData: () => "2024-13-05" },
    });
    expect(mm().value).toBe("13");
    fireEvent.keyDown(mm(), { key: "Enter" });
    expect(onChange).not.toHaveBeenCalled();
    expect(mm().getAttribute("aria-invalid")).toBe("true");
    expect(document.activeElement).toBe(mm());
  });

  it("F4:02/30 跨字段非法 → 不提交,焦点回日段", () => {
    const { mm, dd, yyyy, onChange } = setup();
    fireEvent.change(mm(), { target: { value: "02" } });
    fireEvent.change(dd(), { target: { value: "30" } });
    fireEvent.change(yyyy(), { target: { value: "2024" } });
    fireEvent.keyDown(dd(), { key: "Enter" });
    expect(onChange).not.toHaveBeenCalled();
    expect(dd().getAttribute("aria-invalid")).toBe("true");
    expect(document.activeElement).toBe(dd());
  });

  it("F5:年份短写补全(1 位/2 位 pivot/3 位补零)", () => {
    const cases: [string, string][] = [
      ["7", "2007"],
      ["27", "2027"],
      ["99", "1999"],
      ["027", "0027"],
    ];
    for (const [raw, full] of cases) {
      const { yyyy, onChange, unmount } = setup();
      fireEvent.change(yyyy(), { target: { value: raw } });
      fireEvent.keyDown(yyyy(), { key: "Enter" });
      expect(onChange).toHaveBeenCalledWith(`${full}-03-05`);
      expect(yyyy().value).toBe(full);
      unmount();
    }
  });
});

describe("DateInput · 回滚/外部同步/清除(G)", () => {
  it("G0:点击 group 空白处 → 聚焦第一个未满段", () => {
    const { group, mm } = setup({ value: "" });
    fireEvent.click(group());
    expect(document.activeElement).toBe(mm());
  });

  it("G1:Esc 回滚草稿且不外发;事件不冒泡(不关外层 Dialog)", () => {
    const outerKey = vi.fn();
    const { mm, onChange } = setup({}, { outsideKey: outerKey });
    fireEvent.change(mm(), { target: { value: "04" } });
    expect(mm().value).toBe("04");
    fireEvent.keyDown(mm(), { key: "Escape" });
    expect(mm().value).toBe("03");
    expect(onChange).not.toHaveBeenCalled();
    expect(outerKey).not.toHaveBeenCalled();
  });

  it("G2:未聚焦时 prop 变化同步草稿;聚焦后不覆盖", () => {
    const { mm, rerender } = setup();
    rerender({ value: "2024-07-08" });
    expect(mm().value).toBe("07");
    mm().focus();
    fireEvent.change(mm(), { target: { value: "09" } });
    rerender({ value: "2024-11-12" });
    expect(mm().value).toBe("09"); // 草稿不被外部覆盖
  });

  it("G3:点清除 → 外发空串、三段回今天、焦点回月段", () => {
    const { mm, dd, yyyy, onChange } = setup();
    fireEvent.click(screen.getByRole("button", { name: /清除/ }));
    expect(onChange).toHaveBeenCalledWith("");
    const t0 = today();
    expect(mm().value).toBe(t0.mm);
    expect(dd().value).toBe(t0.dd);
    expect(yyyy().value).toBe(t0.yyyy);
    expect(document.activeElement).toBe(mm());
  });
});

describe("DateInput · mini 月历(H)", () => {
  const openCal = () =>
    fireEvent.click(screen.getByRole("button", { name: /月历/ }));
  const cell = (iso: string) =>
    document.querySelector(`[data-iso="${iso}"]`) as HTMLElement;

  it("H1:打开月历,标题与选中格对应 value", () => {
    const { group } = setup();
    const g = group(); // 弹层打开后 group 被 MUI 置 aria-hidden,先取引用
    openCal();
    expect(screen.getByText("2024.03")).toBeTruthy();
    expect(cell("2024-03-05")).toBeTruthy();
    expect(g.getAttribute("data-value")).toBe("2024-03-05");
  });

  it("H2:点日格外发该 iso 并同步草稿", () => {
    const { mm, dd, onChange } = setup();
    openCal();
    fireEvent.click(cell("2024-03-10"));
    expect(onChange).toHaveBeenCalledWith("2024-03-10");
    expect(mm().value).toBe("03");
    expect(dd().value).toBe("10");
  });

  it("H3:切月/切年,跨年回退", () => {
    setup({ value: "2024-01-15" });
    openCal();
    expect(screen.getByText("2024.01")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: t.date.prevMonth }));
    expect(screen.getByText("2023.12")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: t.date.prevYear }));
    expect(screen.getByText("2022.12")).toBeTruthy();
  });

  it("H5:点「今天」回填今天并外发", () => {
    const { onChange } = setup();
    const t0 = today();
    openCal();
    fireEvent.click(screen.getByRole("button", { name: t.date.today }));
    expect(onChange).toHaveBeenCalledWith(`${t0.yyyy}-${t0.mm}-${t0.dd}`);
  });

  it("H4:日格方向键 ±1/±7,边界钳住", () => {
    setup();
    openCal();
    const start = cell("2024-03-10");
    start.focus();
    fireEvent.keyDown(start, { key: "ArrowRight" });
    expect(document.activeElement).toBe(cell("2024-03-11"));
    fireEvent.keyDown(document.activeElement as HTMLElement, {
      key: "ArrowDown",
    });
    expect(document.activeElement).toBe(cell("2024-03-18"));
    const first = cell("2024-03-01");
    first.focus();
    fireEvent.keyDown(first, { key: "ArrowLeft" });
    expect(document.activeElement).toBe(first);
  });
});
