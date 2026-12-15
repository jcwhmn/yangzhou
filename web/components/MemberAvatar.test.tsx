import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import { MemberAvatar } from "./MemberAvatar";
import { memberColor, memberInitials } from "@/lib/memberAvatar";

/** spec 0305(YPJ-519):头像 = 首字母 + name 派生色;未指派空心占位。 */
describe("MemberAvatar", () => {
  it("MA7:有负责人 → 显示首字母", () => {
    render(<MemberAvatar name="老二" />);
    expect(screen.getByTestId("member-avatar").textContent).toBe(
      memberInitials("老二"),
    );
  });

  it("MA8:未指派 → 空内容(占位头像)", () => {
    render(<MemberAvatar name={null} />);
    expect(screen.getByTestId("member-avatar").textContent).toBe("");
  });

  it("MA9:传入 onClick 才可点(改派入口)", () => {
    const clicks: number[] = [];
    render(<MemberAvatar name="老二" onClick={() => clicks.push(1)} />);
    screen.getByTestId("member-avatar").click();
    expect(clicks.length).toBe(1);
  });

  it("MA10:底色 = name 派生色", () => {
    render(<MemberAvatar name="QA·Chen" />);
    const hex = memberColor("QA·Chen");
    const rgb = `rgb(${[1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)).join(", ")})`;
    expect(
      getComputedStyle(screen.getByTestId("member-avatar")).backgroundColor,
    ).toBe(rgb);
  });
});
