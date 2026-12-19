import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import FilterChips from "./FilterChips";

// YPJ-598:成员 chip 用真头像(MemberAvatar)替换 emoji 占位 —— 与 BoardCard 卡面同源同色
vi.mock("@/lib/texts", () => ({
  t: {
    filter: { all: "全部", unassigned: "未指派" },
    board: { pullItem: "拉入" },
    assign: { avatarTitle: (n: string) => n, none: "未指派" },
  },
}));

vi.mock("@/components/BlockedChip", () => ({ BLOCKED_LABEL: "阻塞" }));

describe(FilterChips, () => {
  it("每个成员渲染一个真头像(member-avatar),label 只留名字,不再用 👈 emoji 占位", () => {
    render(
      <FilterChips
        filter={[]}
        onFilterChange={vi.fn()}
        memberOptions={["张三", "李四"]}
        onOpenPull={vi.fn()}
      />,
    );

    expect(screen.getAllByTestId("member-avatar")).toHaveLength(2);
    expect(screen.getByText("张三")).toBeTruthy();
    expect(screen.getByText("李四")).toBeTruthy();
    // emoji 占位退场
    expect(screen.queryByText(/👤/)).toBeNull();
  });
});
