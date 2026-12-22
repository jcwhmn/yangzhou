/** YPJ-649(spec 0396):伞票标记 — 文案与 tooltip/aria。 */
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import ContainerTag from "./ContainerTag";
import { t } from "@/lib/texts";

describe("ContainerTag", () => {
  it("渲染「伞票」文案,aria-label 为容器说明", () => {
    render(<ContainerTag testId="tag" />);
    const el = screen.getByTestId("tag");
    expect(el.textContent).toBe(t.board.containerChip);
    expect(el.getAttribute("aria-label")).toBe(t.board.containerHint);
  });
});
