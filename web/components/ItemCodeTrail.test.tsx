import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

// next/link 不把 prefetch 渲染到 DOM,只能替身记录:YPJ-579 断言的「不预取」靠它守(改回可点的链接就红)
vi.mock("next/link", () => ({
  default: ({
    prefetch,
    ...rest
  }: {
    prefetch?: boolean;
    [k: string]: unknown;
  }) => <a data-prefetch={String(prefetch)} {...rest} />,
}));

import { ItemCodeTrail } from "./ItemCodeTrail";
import { t } from "@/lib/texts";

/** spec 0306(YPJ-520):编号「子 ← 父」——子在前大字、父在后小字,父号可点。 */
describe("ItemCodeTrail", () => {
  it("CT1:有父 → 子编号在前,父编号在后且带箭头", () => {
    render(
      <ItemCodeTrail
        number="YPJ-101"
        parentNumber="YPJ-100"
        selfHref="/p/YPJ/i/YPJ-101"
        parentHref="/p/YPJ/i/YPJ-100"
      />,
    );
    const child = screen.getByText("YPJ-101");
    const parent = screen.getByText(`${t.item.parentArrow} YPJ-100`);
    // 子编号在父编号之前(DOM 顺序)
    expect(
      child.compareDocumentPosition(parent) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it("CT2:子编号与父编号各自成链(selfHref/parentHref)", () => {
    render(
      <ItemCodeTrail
        number="YPJ-101"
        parentNumber="YPJ-100"
        selfHref="/p/YPJ/i/YPJ-101?from=table"
        parentHref="/p/YPJ/i/YPJ-100"
      />,
    );
    expect(screen.getByText("YPJ-101").closest("a")?.getAttribute("href")).toBe(
      "/p/YPJ/i/YPJ-101?from=table",
    );
    expect(
      screen
        .getByText(`${t.item.parentArrow} YPJ-100`)
        .closest("a")
        ?.getAttribute("href"),
    ).toBe("/p/YPJ/i/YPJ-100");
  });

  it("CT3:无父 → 只有子编号,不渲染箭头段", () => {
    render(<ItemCodeTrail number="YPJ-101" parentNumber={null} />);
    expect(screen.getByText("YPJ-101")).toBeTruthy();
    expect(screen.queryByText(new RegExp(t.item.parentArrow))).toBeNull();
  });

  it("CT4:点父链接不冒泡(卡片/行跳转不被劫持)", () => {
    const onOuter = vi.fn();
    render(
      <div onClick={onOuter}>
        <ItemCodeTrail
          number="YPJ-101"
          parentNumber="YPJ-100"
          parentHref="/p/YPJ/i/YPJ-100"
        />
      </div>,
    );
    screen.getByText(`${t.item.parentArrow} YPJ-100`).click();
    expect(onOuter).not.toHaveBeenCalled();
  });

  it("CT5:子/父编号链接都不做进视口预取(YPJ-579:表格/backlog 每行一条 → _rsc 风暴)", () => {
    render(
      <ItemCodeTrail
        number="YPJ-101"
        parentNumber="YPJ-100"
        selfHref="/p/YPJ/i/YPJ-101?from=table"
        parentHref="/p/YPJ/i/YPJ-100"
      />,
    );
    const anchors = Array.from(document.querySelectorAll("a"));
    expect(anchors).toHaveLength(2);
    for (const a of anchors)
      expect(a.getAttribute("data-prefetch")).toBe("false");
  });
});
