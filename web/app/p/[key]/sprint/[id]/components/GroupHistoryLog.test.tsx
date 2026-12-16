import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { GroupHistoryLog } from "./GroupHistoryLog";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));

// spec 0270(YPJ-387):组时间线 actor/组级事件/前端分页。工厂缺省集中一处,被测字段显式传
type Row = {
  objectId: string;
  kind: string;
  createdAt: string;
  from?: string | null;
  to?: string | null;
  source?: string | null;
  itemTitle?: string | null;
  itemNumber?: number | null;
  action?: string | null;
  reason?: string | null;
  actor?: string | null;
};

function makeRow(over: Partial<Row> = {}): Row {
  return {
    objectId: "r1",
    kind: "status",
    createdAt: "2026-12-09T10:00:00Z",
    ...over,
  };
}

function renderLog(rows: Row[], ver = 1) {
  vi.mocked(api).mockResolvedValue(rows);
  return render(<GroupHistoryLog projectKey="YPJ" groupId="g1" ver={ver} />);
}

afterEach(() => {
  vi.mocked(api).mockReset();
});

describe("GroupHistoryLog", () => {
  it("shows the actor name and falls back to 系统", async () => {
    renderLog([
      makeRow({
        objectId: "a",
        source: "action",
        from: "planned",
        to: "active",
        actor: "张三",
      }),
      makeRow({ objectId: "b", source: "created", to: "planned" }),
    ]);
    await waitFor(() => expect(screen.getByText(/张三/)).toBeTruthy());
    expect(screen.getByText(/系统/)).toBeTruthy();
  });

  it("renders group activity rows with old to new text", async () => {
    renderLog([
      makeRow({
        objectId: "g1",
        kind: "group",
        action: "renamed",
        from: "S1",
        to: "S2",
        actor: "张三",
      }),
      makeRow({
        objectId: "g2",
        kind: "group",
        action: "closure",
        from: "3",
        to: "S3",
        actor: "张三",
      }),
    ]);
    await waitFor(() =>
      expect(screen.getByText(/组改名 · S1 → S2/)).toBeTruthy(),
    );
    expect(screen.getByText(/收尾 · 移出 3 条 → S3/)).toBeTruthy();
  });

  it("labels join reasons including created", async () => {
    renderLog([
      makeRow({
        objectId: "m1",
        kind: "member",
        action: "join",
        itemTitle: "条目",
        itemNumber: 7,
        reason: "created",
        actor: "张三",
      }),
    ]);
    await waitFor(() => expect(screen.getByText(/新建直挂/)).toBeTruthy());
    expect(screen.getByText(/YPJ-7 条目/)).toBeTruthy();
  });

  it("pages 50 rows first and loads more on click", async () => {
    const rows = Array.from({ length: 55 }, (_, i) =>
      makeRow({ objectId: `x${i}`, source: "created", to: `row-${i}` }),
    );
    renderLog(rows);
    await waitFor(() => expect(screen.getByText(/加载更多\(5\)/)).toBeTruthy());
    expect(screen.getAllByText(/row-\d+/)).toHaveLength(50);
    fireEvent.click(screen.getByText(/加载更多\(5\)/));
    expect(screen.getAllByText(/row-\d+/)).toHaveLength(55);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("resets paging when ver changes", async () => {
    const rows = Array.from({ length: 55 }, (_, i) =>
      makeRow({ objectId: `x${i}`, source: "created", to: `row-${i}` }),
    );
    const view = renderLog(rows);
    await waitFor(() => expect(screen.getByText(/加载更多\(5\)/)).toBeTruthy());
    fireEvent.click(screen.getByText(/加载更多\(5\)/));
    expect(screen.getAllByText(/row-\d+/)).toHaveLength(55);
    view.rerender(<GroupHistoryLog projectKey="YPJ" groupId="g1" ver={2} />);
    await waitFor(() =>
      expect(screen.getAllByText(/row-\d+/)).toHaveLength(50),
    );
  });
  it("renders theme/capacity change rows(spec 0315)", async () => {
    renderLog([
      makeRow({
        objectId: "t1",
        kind: "group",
        action: "theme_changed",
        from: "旧主题",
        to: "新主题",
      }),
      makeRow({
        objectId: "c1",
        kind: "group",
        action: "capacity_changed",
        from: "40.0hour",
        to: "120.0hour",
      }),
    ]);
    await waitFor(() =>
      expect(screen.getByText(/主题 · 旧主题 → 新主题/)).toBeTruthy(),
    );
    expect(screen.getByText(/容量 · 40.0hour → 120.0hour/)).toBeTruthy();
  });

  it("renders item lifecycle rows(spec 0314)", async () => {
    renderLog([
      makeRow({
        objectId: "i1",
        kind: "item",
        action: "started",
        itemTitle: "票A",
        itemNumber: 12,
        createdAt: "2026-12-09T10:00:00Z",
      }),
      makeRow({
        objectId: "i2",
        kind: "item",
        action: "completed",
        itemTitle: "票B",
        itemNumber: 13,
        createdAt: "2026-12-09T11:00:00Z",
      }),
    ]);
    await waitFor(() =>
      expect(screen.getByText(/YPJ-12 票A · 开始工作/)).toBeTruthy(),
    );
    expect(screen.getByText(/YPJ-13 票B · 完成工作/)).toBeTruthy();
  });
});
