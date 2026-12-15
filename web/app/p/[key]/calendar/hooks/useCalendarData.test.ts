import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import useCalendarData, { type ScopeSel } from "./useCalendarData";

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

/** 按 URL 路由的 mock:范围/hook 并行请求(spec 0298 §2.1)都走这一个入口 */
const routeApi = (
  over: {
    gantt?: Record<string, unknown>[];
    ganttGroup?: Record<string, unknown>[];
    statuses?: { name: string; statusType: string; position: number }[];
    fail?: boolean;
    failGroup?: boolean;
  } = {},
) => {
  apiMock.mockImplementation(async (url: string) => {
    if (url === GANTT) {
      if (over.fail) throw new Error("boom");
      return { rows: over.gantt ?? [] };
    }
    if (url.includes("scope=group")) {
      if (over.failGroup || over.fail) throw new Error("boom");
      return { rows: over.ganttGroup ?? [] };
    }
    if (url.includes("/groups")) return [];
    if (url.includes("/members")) return [];
    return {
      statuses: over.statuses ?? [
        { name: "To Do", statusType: "START", position: 0 },
      ],
    };
  });
};

const BOARD: ScopeSel = { board: true, sprintIds: [] };

afterEach(() => apiMock.mockReset());

describe("useCalendarData", () => {
  it("H1 只留叶 item(有子条目的父项剔除,SRS §3.6)", async () => {
    routeApi({
      gantt: [
        ganttRow({ itemId: "p", number: "YPJ-1", parentItemId: null }),
        ganttRow({ itemId: "c", number: "YPJ-2", parentItemId: "p" }),
        ganttRow({ itemId: "solo", number: "YPJ-3" }),
      ],
    });
    const { result } = renderHook(() => useCalendarData("YPJ", BOARD));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.rows?.map((r) => r.itemId)).toEqual(["c", "solo"]);
    expect(apiMock).toHaveBeenCalledWith(GANTT);
  });

  it("H2 scope.board-only:仅 1 次 gantt 请求(R1/R2)", async () => {
    routeApi({ gantt: [ganttRow()] });
    const { result } = renderHook(() => useCalendarData("YPJ", BOARD));
    await waitFor(() => expect(result.current.loading).toBe(false));
    const ganttCalls = apiMock.mock.calls.filter(([u]) =>
      String(u).includes("/gantt"),
    );
    expect(ganttCalls).toHaveLength(1);
    expect(result.current.rows).toHaveLength(1);
  });

  it("H3 board+sprint:2 次请求,前端去重并集(R4)", async () => {
    routeApi({
      gantt: [ganttRow({ itemId: "a", number: "YPJ-1" })],
      ganttGroup: [
        ganttRow({ itemId: "a", number: "YPJ-1" }),
        ganttRow({ itemId: "b", number: "YPJ-2" }),
      ],
    });
    const { result } = renderHook(() =>
      useCalendarData("YPJ", { board: true, sprintIds: ["g1"] }),
    );
    await waitFor(() => expect(result.current.loading).toBe(false));
    const urls = apiMock.mock.calls.map(([u]) => String(u));
    expect(urls.filter((u) => u.includes("/gantt"))).toHaveLength(2);
    expect(urls.some((u) => u.includes("scope=group&scopeIds=g1"))).toBe(true);
    expect(result.current.rows?.map((r) => r.itemId)).toEqual(["a", "b"]);
  });

  it("H4 sprint-only:1 次 group 请求,scopeIds 逗号拼接(R3/R5)", async () => {
    routeApi({ ganttGroup: [ganttRow()] });
    const { result } = renderHook(() =>
      useCalendarData("YPJ", { board: false, sprintIds: ["g1", "g2"] }),
    );
    await waitFor(() => expect(result.current.loading).toBe(false));
    const urls = apiMock.mock.calls.map(([u]) => String(u));
    expect(urls.filter((u) => u.includes("/gantt"))).toEqual([
      `${GANTT}?scope=group&scopeIds=g1,g2`,
    ]);
    expect(result.current.rows).toHaveLength(1);
  });

  it("H5 任一 gantt 请求失败 → error 态 rows=null;reload 恢复", async () => {
    let fail = true;
    apiMock.mockImplementation(async (url: string) => {
      if (url.includes("/gantt")) {
        if (fail) throw new Error("boom");
        return { rows: [ganttRow()] };
      }
      if (url.includes("/groups")) return [];
      if (url.includes("/members")) return [];
      return { statuses: [] };
    });
    const { result } = renderHook(() =>
      useCalendarData("YPJ", { board: true, sprintIds: ["g1"] }),
    );
    await waitFor(() => expect(result.current.error).toBe("load"));
    expect(result.current.rows).toBeNull();

    fail = false;
    await act(async () => {
      await result.current.reload();
    });
    await waitFor(() => expect(result.current.error).toBeNull());
    expect(result.current.rows).toHaveLength(1);
  });

  it("H6 statuses → tiers(ACTIVE 档序)与状态选项齐备", async () => {
    routeApi({
      statuses: [
        { name: "To Do", statusType: "START", position: 0 },
        { name: "进行中", statusType: "ACTIVE", position: 1 },
        { name: "复核", statusType: "ACTIVE", position: 2 },
        { name: "Done", statusType: "FINAL", position: 3 },
      ],
    });
    const { result } = renderHook(() => useCalendarData("YPJ", BOARD));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.statuses).toHaveLength(4);
    expect(result.current.tiers.count).toBe(2);
    expect(result.current.tiers.map.get("进行中")).toBe(0);
    expect(result.current.tiers.map.get("复核")).toBe(1);
  });

  it("H7 sprint 选项与负责人选项齐备(选项类失败留空不阻塞)", async () => {
    apiMock.mockImplementation(async (url: string) => {
      if (url.includes("/gantt")) return { rows: [ganttRow()] };
      if (url.includes("/groups")) return [{ groupId: "g1", name: "V37" }];
      if (url.includes("/members"))
        return [{ memberId: "m1", displayName: "老大" }];
      return { statuses: [] };
    });
    const { result } = renderHook(() => useCalendarData("YPJ", BOARD));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.sprintOpts).toEqual([{ groupId: "g1", name: "V37" }]);
    expect(result.current.assigneeOpts).toEqual([
      { memberId: "m1", displayName: "老大" },
    ]);
  });

  it("H8 全无日期叶行 → unscheduled(SRS §3.9);父链借锚行排除", async () => {
    routeApi({
      gantt: [
        ganttRow({
          itemId: "u1",
          number: "YPJ-5",
          startDate: null,
          dueDate: null,
        }),
        ganttRow({
          itemId: "u2",
          number: "YPJ-6",
          startDate: null,
          dueDate: null,
          parentItemId: "par",
        }),
        ganttRow({
          itemId: "par",
          number: "YPJ-9",
          parentItemId: null,
          startDate: "2026-12-01T09:00",
          dueDate: null,
        }),
      ],
    });
    const { result } = renderHook(() => useCalendarData("YPJ", BOARD));
    await waitFor(() => expect(result.current.loading).toBe(false));
    // u2 借父行锚(祖先 startDate)→ 不入抽屉;仅 u1
    expect(result.current.unscheduled.map((r) => r.itemId)).toEqual(["u1"]);
  });
});
