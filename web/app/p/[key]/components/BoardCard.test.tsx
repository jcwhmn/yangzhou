import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

// router/api mock:BoardCard 用 useRouter 跳详情页;AssignPopover(473)用 usePathname
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  usePathname: () => "/p/YPJ",
}));
vi.mock("@/lib/api", () => ({ api: vi.fn() }));

import BoardCard from "./BoardCard";
import type { Item } from "../types";

const base: Item = {
  itemId: "it-1",
  number: "YPJ-1",
  title: "被阻塞票",
  status: "To Do",
  assignee: null,
  assigneeColor: null,
  requirements: [],
  feasSignal: null,
  dueDate: null,
  overdue: false,
  dueSoon: false,
  estimateValue: null,
  boardOrder: null,
  estimateUnit: null,
  blocked: true,
  sprintName: null,
  closeReason: null,
  closeNote: null,
};

type Props = Parameters<typeof BoardCard>[0];

function setup(over: Partial<Props> = {}) {
  return render(
    <BoardCard
      it={base}
      projectKey="YPJ"
      removable={false}
      onRemoved={vi.fn()}
      onAssigneeChanged={vi.fn()}
      {...over}
    />,
  );
}

/** YPJ-472(spec 0290 §4.2):卡片标出等谁;无阻塞不渲染。 */
describe("BoardCard blockedBy", () => {
  it("BC1:blocked 且 blockedBy 非空 → 显示等前置编号", () => {
    setup({ it: { ...base, blockedBy: ["YPJ-2", "YPJ-3"] } });
    expect(screen.getByText("等 YPJ-2、YPJ-3")).toBeTruthy();
  });

  it("BC2:blocked 但 blockedBy 空/缺省 → 不渲染等待段(旧响应兼容)", () => {
    setup({ it: { ...base, blockedBy: [] } });
    expect(screen.queryByText(/^等 /)).toBeNull();
    setup({ it: { ...base, blockedBy: undefined } });
    expect(screen.queryByText(/^等 /)).toBeNull();
  });

  it("BC3:非 blocked 不渲染等待段", () => {
    setup({ it: { ...base, blocked: false, blockedBy: ["YPJ-2"] } });
    expect(screen.queryByText(/^等 /)).toBeNull();
  });
});
