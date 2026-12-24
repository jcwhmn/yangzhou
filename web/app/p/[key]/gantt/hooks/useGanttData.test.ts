import { act, renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import { ganttRow } from "../fixtures";
import { useGanttData } from "./useGanttData";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const PROJECT = "/api/projects/YPJ";
const GANTT = PROJECT + "/gantt";
const EMPTY: string[] = [];
const IDS_A: string[] = ["a", "b"];
const IDS_1: string[] = ["r1"];

const projectPayload = (extra: Record<string, unknown> = {}) => ({
  workdayStart: "09:00",
  workdayEnd: "18:00",
  workMode: "work",
  estimateScales: [],
  defaultEstimateValue: null,
  defaultEstimateUnit: null,
  defaultStartOffsetMinutes: null,
  statuses: [],
  ...extra,
});

const called = (url: string) => apiMock.mock.calls.filter(([u]) => u === url);

/** 按 URL 分发 mock;未列出的端点返回空数组。 */
function route(load: {
  gantt?: () => Promise<{ rows: unknown[] }>;
  project?: () => Promise<Record<string, unknown>>;
  groups?: () => Promise<unknown[]>;
  milestones?: () => Promise<unknown[]>;
  releases?: () => Promise<unknown[]>;
}) {
  apiMock.mockImplementation(((url: string) => {
    if (url.startsWith(GANTT))
      return load.gantt?.() ?? Promise.resolve({ rows: [] });
    if (url === PROJECT)
      return load.project?.() ?? Promise.resolve(projectPayload());
    if (url === PROJECT + "/groups")
      return load.groups?.() ?? Promise.resolve([]);
    if (url === PROJECT + "/milestones")
      return load.milestones?.() ?? Promise.resolve([]);
    if (url === PROJECT + "/releases")
      return load.releases?.() ?? Promise.resolve([]);
    throw new Error("unexpected url " + url);
  }) as never);
}

const mount = (scope = "board", scopeIds: string[] = EMPTY) =>
  renderHook(() => useGanttData("YPJ", scope, scopeIds));

beforeEach(() => {
  apiMock.mockReset();
  route({});
});

describe("useGanttData:请求与查询串", () => {
  it("board + 无 ids → 甘特 URL 无查询串", async () => {
    const { result } = mount();
    expect(result.current.rows).toBeNull();
    await waitFor(() => expect(result.current.rows).toEqual([]));
    expect(called(GANTT)).toHaveLength(1);
    expect(called(PROJECT)).toHaveLength(1);
  });

  it("group 空多选 → rows=[] 且不发甘特请求(早退)", async () => {
    const { result } = mount("group", EMPTY);
    await waitFor(() => expect(result.current.rows).toEqual([]));
    expect(apiMock.mock.calls.some(([u]) => u.startsWith(GANTT))).toBe(false);
  });

  it("milestone 非单选 → 同样早退;release 单选 → 正常发", async () => {
    const a = mount("milestone", IDS_A);
    await waitFor(() => expect(a.result.current.rows).toEqual([]));
    expect(apiMock.mock.calls.some(([u]) => u.startsWith(GANTT))).toBe(false);

    apiMock.mockReset();
    route({});
    const b = mount("release", IDS_1);
    await waitFor(() => expect(b.result.current.rows).toEqual([]));
    expect(called(`${GANTT}?scope=release&scopeIds=r1`)).toHaveLength(1);
  });

  it("group 多选 → scope + scopeIds(逗号按 URLSearchParams 编码)", async () => {
    mount("group", IDS_A);
    await waitFor(() =>
      expect(called(`${GANTT}?scope=group&scopeIds=a%2Cb`)).toHaveLength(1),
    );
  });

  it("board + ids → 只有 scopeIds,无 scope 参数", async () => {
    mount("board", IDS_A);
    await waitFor(() =>
      expect(called(`${GANTT}?scopeIds=a%2Cb`)).toHaveLength(1),
    );
  });

  it("YPJ-227 扩展范围无 ids → 直发 scope 请求(assigned/open/blocked 不早退)", async () => {
    for (const scope of ["assigned", "open", "blocked"]) {
      apiMock.mockReset();
      route({});
      mount(scope, EMPTY);
      await waitFor(() =>
        expect(called(`${GANTT}?scope=${scope}`)).toHaveLength(1),
      );
    }
  });
});

describe("useGanttData:落位", () => {
  it("YPJ-211:criticalPathItemIds 透传;缺字段 → 空数组兜底", async () => {
    route({
      gantt: () =>
        Promise.resolve({
          rows: [ganttRow({ itemId: "a" })],
          criticalPathItemIds: ["a"],
        }),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.criticalPath).toEqual(["a"]));
    route({ gantt: () => Promise.resolve({ rows: [] }) });
    await act(async () => {
      await result.current.reload();
    });
    expect(result.current.criticalPath).toEqual([]);
  });

  it("五连拉落位:rows / pullDefault / wd / tiers", async () => {
    route({
      gantt: () => Promise.resolve({ rows: [ganttRow({ itemId: "a" })] }),
      project: () =>
        Promise.resolve(
          projectPayload({
            defaultEstimateValue: "2",
            defaultEstimateUnit: "week",
            defaultStartOffsetMinutes: 60,
            statuses: [
              { name: "进行中", statusType: "ACTIVE", position: 0 },
              { name: "待办", statusType: "START", position: 1 },
              { name: "评审", statusType: "ACTIVE", position: 2 },
            ],
          }),
        ),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.rows).toHaveLength(1));
    expect(result.current.rows?.[0].itemId).toBe("a");
    expect(result.current.pullDefault).toEqual({
      estV: 2,
      estU: "week",
      offMin: 60,
    });
    expect(result.current.wd).toEqual([540, 1080, true]);
    expect(result.current.tiers).toEqual({
      map: new Map([
        ["进行中", 0],
        ["评审", 1],
      ]),
      count: 2,
    });
    // YPJ-266(spec 0409):未携带该字段 → 默认展开(false)
    expect(result.current.collapseCompleted).toBe(false);
  });

  it("YPJ-266:项目设置 ganttCollapseCompleted 透传;未到达前为 null", async () => {
    route({
      gantt: () => Promise.resolve({ rows: [] }),
      project: () =>
        Promise.resolve(projectPayload({ ganttCollapseCompleted: true })),
    });
    const { result } = mount();
    expect(result.current.collapseCompleted).toBeNull(); // 首侦未到达
    await waitFor(() => expect(result.current.collapseCompleted).toBe(true));
  });

  it("wd 第三位:workMode 非 work → false", async () => {
    route({
      project: () => Promise.resolve(projectPayload({ workMode: "weekend" })),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.wd).not.toBeNull());
    expect(result.current.wd).toEqual([540, 1080, false]);
  });

  it("pullDefault 二级:项目默认 null → 刻度 m 档;偏移 null → 0", async () => {
    route({
      project: () =>
        Promise.resolve(
          projectPayload({
            estimateScales: [{ key: "m", value: 4, unit: "day" }],
          }),
        ),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.pullDefault).not.toBeNull());
    expect(result.current.pullDefault).toEqual({
      estV: 4,
      estU: "day",
      offMin: 0,
    });
  });

  it("pullDefault 三级:无项目默认且无 m 档 → 5 / day", async () => {
    route({});
    const { result } = mount();
    await waitFor(() => expect(result.current.pullDefault).not.toBeNull());
    expect(result.current.pullDefault).toEqual({
      estV: 5,
      estU: "day",
      offMin: 0,
    });
  });

  it("tiers:无 ACTIVE 状态 → count 0、map 空", async () => {
    route({
      project: () =>
        Promise.resolve(
          projectPayload({
            statuses: [{ name: "完成", statusType: "FINAL", position: 0 }],
          }),
        ),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.wd).not.toBeNull());
    expect(result.current.tiers.count).toBe(0);
    expect(result.current.tiers.map.size).toBe(0);
  });

  it("项目响应缺 estimateScales/statuses 字段 → 视为空(`?? []` 兜底)", async () => {
    route({
      project: () =>
        Promise.resolve({
          workdayStart: "09:00",
          workdayEnd: "18:00",
          workMode: "work",
        }),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.pullDefault).not.toBeNull());
    expect(result.current.pullDefault).toEqual({
      estV: 5,
      estU: "day",
      offMin: 0,
    });
    expect(result.current.tiers.count).toBe(0);
  });

  it("甘特请求失败 → 静默兜底 rows=[]", async () => {
    route({ gantt: () => Promise.reject(new Error("boom")) });
    const { result } = mount();
    await waitFor(() => expect(result.current.rows).toEqual([]));
  });
});

describe("useGanttData:序号守卫与重拉", () => {
  it("旧请求晚到 → 丢弃,不覆盖新范围结果", async () => {
    const pending: ((v: { rows: unknown[] }) => void)[] = [];
    route({
      gantt: () =>
        new Promise<{ rows: unknown[] }>((res) => {
          pending.push(res);
        }) as never,
    });
    const { result, rerender } = renderHook(
      ({ scope }: { scope: string }) => useGanttData("YPJ", scope, IDS_1),
      { initialProps: { scope: "group" } },
    );
    await waitFor(() => expect(pending).toHaveLength(1));
    rerender({ scope: "milestone" });
    await waitFor(() => expect(pending).toHaveLength(2));

    pending[1]({ rows: [ganttRow({ itemId: "new" })] });
    await waitFor(() => expect(result.current.rows?.[0].itemId).toBe("new"));

    pending[0]({ rows: [ganttRow({ itemId: "old" })] });
    await act(async () => {
      await Promise.resolve();
    });
    expect(result.current.rows?.[0].itemId).toBe("new");
  });

  it("scope 变化 → 甘特重拉;二级选项不重拉(只依赖 key)", async () => {
    const { rerender } = renderHook(
      ({ scope }: { scope: string }) => useGanttData("YPJ", scope, IDS_1),
      { initialProps: { scope: "group" } },
    );
    await waitFor(() => expect(called(PROJECT + "/groups")).toHaveLength(1));
    rerender({ scope: "milestone" });
    await waitFor(() =>
      expect(
        apiMock.mock.calls.filter(([u]) => u.startsWith(GANTT)),
      ).toHaveLength(2),
    );
    expect(called(PROJECT + "/groups")).toHaveLength(1);
    expect(called(PROJECT + "/milestones")).toHaveLength(1);
    expect(called(PROJECT + "/releases")).toHaveLength(1);
  });
});

describe("useGanttData:二级选项", () => {
  it("三请求各落位", async () => {
    route({
      groups: () => Promise.resolve([{ groupId: "g1", name: "S1" }]),
      milestones: () =>
        Promise.resolve([
          {
            milestoneId: "m1",
            name: "M1",
            status: "planned",
            targetDate: null,
            overdue: false,
            gateDone: null,
            gateTotal: null,
            daysToTarget: null,
          },
        ]),
      releases: () =>
        Promise.resolve([
          {
            releaseId: "r1",
            name: "R1",
            version: "1.0",
            stage: null,
            status: "planned",
            targetDate: null,
            releasedDate: null,
            overdue: false,
          },
        ]),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.groupOpts).toHaveLength(1));
    await waitFor(() => expect(result.current.msOpts).toHaveLength(1));
    await waitFor(() => expect(result.current.relOpts).toHaveLength(1));
  });

  it("单路失败静默:groups 失败不牵连 ms/rel", async () => {
    route({
      groups: () => Promise.reject(new Error("boom")),
      milestones: () =>
        Promise.resolve([
          {
            milestoneId: "m1",
            name: "M1",
            status: "planned",
            targetDate: null,
            overdue: false,
            gateDone: null,
            gateTotal: null,
            daysToTarget: null,
          },
        ]),
      releases: () =>
        Promise.resolve([
          {
            releaseId: "r1",
            name: "R1",
            version: "1.0",
            stage: null,
            status: "planned",
            targetDate: null,
            releasedDate: null,
            overdue: false,
          },
        ]),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.msOpts).toHaveLength(1));
    expect(result.current.groupOpts).toEqual([]);
    await waitFor(() => expect(result.current.relOpts).toHaveLength(1));
  });

  it("两路同时失败 → 各自静默,不互相牵连", async () => {
    route({
      groups: () => Promise.resolve([{ groupId: "g1", name: "S1" }]),
      milestones: () => Promise.reject(new Error("boom")),
      releases: () => Promise.reject(new Error("boom")),
    });
    const { result } = mount();
    await waitFor(() => expect(result.current.groupOpts).toHaveLength(1));
    expect(result.current.msOpts).toEqual([]);
    expect(result.current.relOpts).toEqual([]);
  });
});

describe("useGanttData:groupStartOf(父链上溯)", () => {
  const rowsOf = () => [
    ganttRow({ itemId: "a", parentItemId: "b" }),
    ganttRow({ itemId: "b", parentItemId: "c" }),
    ganttRow({
      itemId: "c",
      parentItemId: null,
      startDate: "2026-01-05T00:00",
    }),
    ganttRow({
      itemId: "p",
      parentItemId: null,
      startDate: "2026-01-02T00:00",
    }),
    ganttRow({ itemId: "child", parentItemId: "p" }),
    ganttRow({ itemId: "orphan", parentItemId: "missing" }),
  ];

  it("父有 startDate → 取父值;父无 → 上溯祖父;全链无 → null", async () => {
    route({ gantt: () => Promise.resolve({ rows: rowsOf() }) });
    const { result } = mount();
    await waitFor(() => expect(result.current.rows).toHaveLength(6));
    const rows = result.current.rows ?? [];
    const byId = (id: string) => rows.find((r) => r.itemId === id)!;
    expect(result.current.groupStartOf(byId("child"))).toBe("2026-01-02T00:00");
    expect(result.current.groupStartOf(byId("a"))).toBe("2026-01-05T00:00");
    expect(result.current.groupStartOf(byId("c"))).toBeNull();
  });

  it("链断(父不在 rows)→ null;无 parentItemId → null", async () => {
    route({ gantt: () => Promise.resolve({ rows: rowsOf() }) });
    const { result } = mount();
    await waitFor(() => expect(result.current.rows).toHaveLength(6));
    const rows = result.current.rows ?? [];
    const byId = (id: string) => rows.find((r) => r.itemId === id)!;
    expect(result.current.groupStartOf(byId("orphan"))).toBeNull();
    expect(result.current.groupStartOf(byId("p"))).toBeNull();
  });
});

// YPJ-323(spec 0406 §4):借锚**时刻**改用页面加载 now;存在性仍由父锚判定
describe("useGanttData:borrowAnchorOf(YPJ-323 缺省锚 now)", () => {
  const rowsOf = () => [
    ganttRow({ itemId: "child", parentItemId: "p" }),
    ganttRow({ itemId: "orphan", parentItemId: "missing" }),
    ganttRow({
      itemId: "p",
      parentItemId: null,
      startDate: "2026-01-02T00:00",
    }),
  ];

  it("有父锚 → 返回页面加载时刻(≠ 父 startDate);无父锚 → null", async () => {
    route({ gantt: () => Promise.resolve({ rows: rowsOf() }) });
    const { result } = mount();
    await waitFor(() => expect(result.current.rows).toHaveLength(3));
    const rows = result.current.rows ?? [];
    const byId = (id: string) => rows.find((r) => r.itemId === id)!;
    const anchor = result.current.borrowAnchorOf(byId("child"));
    expect(anchor).not.toBeNull();
    expect(anchor).not.toBe("2026-01-02T00:00");
    // 与父 startDate 相差一个月以上(now 是真实时间,2026-01 是夹具)
    expect(new Date(anchor!).getTime()).toBeGreaterThan(
      new Date("2026-02-01T00:00").getTime(),
    );
    expect(result.current.borrowAnchorOf(byId("orphan"))).toBeNull();
    expect(result.current.borrowAnchorOf(byId("p"))).toBeNull();
  });

  it("now 在同一页面会话内稳定(滚动/重渲染不跳锚)", async () => {
    route({ gantt: () => Promise.resolve({ rows: rowsOf() }) });
    const { result, rerender } = mount();
    await waitFor(() => expect(result.current.rows).toHaveLength(3));
    const first = result.current.borrowAnchorOf(result.current.rows![0]);
    rerender();
    expect(result.current.borrowAnchorOf(result.current.rows![0])).toBe(first);
  });
});
