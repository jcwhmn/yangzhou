import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import useCalendarData from "./useCalendarData";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const GANTT = "/api/projects/YPJ/gantt";

const ganttRow = (over: Record<string, unknown> = {}) => ({
  itemId: "i1",
  parentItemId: null,
  number: "YPJ-1",
  title: "示例",
  startDate: "2026-12-01T09:00",
  dueDate: "2026-12-02T18:00",
  statusName: "To Do",
  statusType: "START",
  overdue: false,
  blocked: false,
  estimateValue: null,
  estimateUnit: null,
  depth: 0,
  actualStart: null,
  actualEnd: null,
  anchorDate: null,
  assigneeName: null,
  checklistDone: null,
  checklistTotal: null,
  totalMinutes: 0,
  ...over,
});

afterEach(() => apiMock.mockReset());

describe("useCalendarData", () => {
  it("H1 只留叶 item(有子条目的父项剔除,SRS §3.6)", async () => {
    apiMock.mockResolvedValue({
      rows: [
        ganttRow({ itemId: "p", number: "YPJ-1", parentItemId: null }),
        ganttRow({ itemId: "c", number: "YPJ-2", parentItemId: "p" }),
        ganttRow({ itemId: "solo", number: "YPJ-3" }),
      ],
    });
    const { result } = renderHook(() => useCalendarData("YPJ"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.rows?.map((r) => r.itemId)).toEqual(["c", "solo"]);
    expect(apiMock).toHaveBeenCalledWith(GANTT);
  });

  it("H2 空 rows → 空态而非错误", async () => {
    apiMock.mockResolvedValue({ rows: [] });
    const { result } = renderHook(() => useCalendarData("YPJ"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.rows).toEqual([]);
    expect(result.current.error).toBeNull();
  });

  it("H3 失败 → error 非空、rows=null;reload 成功恢复", async () => {
    // 挂载期 effect 可能触发多次(StrictMode)→ 用开关而不是 Once 语义
    let fail = true;
    apiMock.mockImplementation(async () => {
      if (fail) throw new Error("boom");
      return { rows: [ganttRow()] };
    });
    const { result } = renderHook(() => useCalendarData("YPJ"));
    await waitFor(() => expect(result.current.error).toBe("load"));
    expect(result.current.rows).toBeNull();
    expect(result.current.loading).toBe(false);

    fail = false;
    await act(async () => {
      await result.current.reload();
    });
    await waitFor(() => expect(result.current.error).toBeNull());
    expect(result.current.rows).toHaveLength(1);
  });
});
