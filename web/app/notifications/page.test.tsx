// spec 0422 §6.6(YPJ-658):通知中心「接受/拒绝」只在 nomination 仍 pending 时出现(状态取自 nomination 查询)。
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import NotificationsPage from "./page";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));

const ROW = {
  notificationId: "n1",
  itemId: "i1",
  number: "YPJ-1",
  projectKey: "P",
  title: "示例票",
  kind: "nomination",
  actor: "老大",
  oldValue: "qa",
  newValue: "nom-1",
  read: true,
  createdAt: "2026-12-26T10:00:00Z",
  action: null,
};

function mockApi(nominee: { nominationId: string; status: string }[]) {
  vi.mocked(api).mockImplementation((async (path: string) =>
    path.startsWith("/api/nominations?")
      ? nominee
      : [ROW]) as unknown as typeof api);
}

afterEach(() => {
  vi.mocked(api).mockReset();
});

describe("通知中心提名回执", () => {
  it("提名仍 pending → 显示接受/拒绝", async () => {
    mockApi([{ nominationId: "nom-1", status: "pending" }]);
    render(<NotificationsPage />);
    await waitFor(() =>
      expect(screen.getByTestId("nomination-accept")).toBeTruthy(),
    );
    expect(screen.getByTestId("nomination-decline")).toBeTruthy();
  });

  it("提名已回执(不在 pending)→ 按钮消失", async () => {
    mockApi([]);
    render(<NotificationsPage />);
    await waitFor(() => expect(screen.getByText("示例票")).toBeTruthy());
    expect(screen.queryByTestId("nomination-accept")).toBeNull();
    expect(screen.queryByTestId("nomination-decline")).toBeNull();
  });

  it("提名已过期 → 无按钮,卡片提示到票面重提", async () => {
    mockApi([{ nominationId: "nom-1", status: "expired" }]);
    render(<NotificationsPage />);
    await waitFor(() =>
      expect(screen.getByText("提名已过期,请到票面重新提名")).toBeTruthy(),
    );
    expect(screen.queryByTestId("nomination-accept")).toBeNull();
  });
});
