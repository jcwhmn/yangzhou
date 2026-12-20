import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { api, apiEtag } from "@/lib/api";
import type { EtagResult } from "@/lib/api";

import type { Item, SprintLite, Status } from "../types";
import useBoardData from "./useBoardData";

vi.mock("@/lib/api", () => ({ api: vi.fn(), apiEtag: vi.fn() }));
const apiMock = vi.mocked(api);
const apiEtagMock = vi.mocked(apiEtag);

/** YPJ-593(spec 0362):看板走 apiEtag —— 200 形状夹具(304 用 { notModified: true })。 */
const etagOk = (data: unknown) => ({
  notModified: false as const,
  data,
  etag: 'W/"t"',
});

const status = (name: string): Status => ({
  statusId: `s-${name}`,
  name,
  icon: null,
  statusType: "ACTIVE",
  position: 0,
  requireCloseReason: false,
});

const boardItem = (id: string) => ({ itemId: id }) as unknown as Item;
const sprintLite = (id: string): SprintLite => ({
  sprintId: id,
  name: id,
  status: "active",
  parentGroupId: null,
});

const projectPayload = (extra: Record<string, unknown> = {}) => ({
  statuses: [status("To Do")],
  estimateScales: [{ key: "m", label: "M", value: 3, unit: "day" }],
  estimateRequired: true,
  ...extra,
});

// listSprints 走组端点:夹具用组 DTO 形状(groupId),映射后才是 sprintId
const groupDto = (id: string) => ({
  groupId: id,
  typeKey: "sprint",
  name: id,
  status: "active",
  startDate: null,
  endDate: null,
  parentGroupId: null,
  createdAt: null,
  startedAt: null,
  completedAt: null,
  firstItemStartedAt: null,
  lastItemCompletedAt: null,
});

const boardPayload = {
  // YPJ-498:board 真实响应是 GroupDto(groupId),不是 sprintId——夹具勿再虚构
  activeGroups: [groupDto("G1")],
  items: [boardItem("I1"), boardItem("I2")],
};

const getCalls = (url: string) =>
  apiMock.mock.calls.filter(([u]) => u === url).length;

// spec 0336(YPJ-571):可控 deferred——验证并行发出与过期响应丢弃
type Deferred<T = unknown> = {
  promise: Promise<T>;
  resolve: (v: T) => void;
  reject: (e: unknown) => void;
};
const deferred = <T = unknown>(): Deferred<T> => {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
};

beforeEach(() => {
  apiMock.mockReset();
  apiEtagMock.mockReset();
  window.localStorage.clear();
  apiEtagMock.mockImplementation(async () => etagOk(boardPayload));
  apiMock.mockImplementation(async (url) => {
    if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
    if (url.includes("last-project")) return undefined;
    return projectPayload();
  });
});

afterEach(() => {
  vi.useRealTimers();
});

describe("useBoardData", () => {
  it("三连拉落 statuses/items/sprints/estScales/estRequired", async () => {
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(2));
    expect(result.current.statuses.map((s) => s.name)).toEqual(["To Do"]);
    expect(result.current.activeSprints.map((s) => s.sprintId)).toEqual(["G1"]);
    // YPJ-498:映射缺了会得到 [undefined] → 双 active 选组后票落 Backlog
    expect(result.current.activeSprints.map((s) => typeof s.sprintId)).toEqual([
      "string",
    ]);
    expect(result.current.sprints.map((s) => s.sprintId)).toEqual(["G1"]);
    expect(result.current.estScales).toHaveLength(1);
    expect(result.current.estRequired).toBe(true);
    expect(result.current.loading).toBe(false);
  });

  it("estimateScales/estimateRequired 缺省回退 []/false", async () => {
    apiEtagMock.mockImplementation(async () => etagOk({ items: [] }));
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [];
      return { statuses: [] };
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.estScales).toEqual([]);
    expect(result.current.estRequired).toBe(false);
  });

  it("加载失败落 error 文案、loading 停", async () => {
    apiMock.mockRejectedValueOnce(new Error("挂了"));
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.error).toBe("挂了"));
    expect(result.current.loading).toBe(false);
  });

  it("加载失败(非 Error)用兜底文案", async () => {
    apiMock.mockRejectedValueOnce("x");
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.error).toBe("加载失败"));
  });

  it("last-project:本机无 token 不写", async () => {
    renderHook(() => useBoardData("P"));
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(apiMock.mock.calls.some(([u]) => u.includes("last-project"))).toBe(
      false,
    );
  });

  it("last-project:本机有 token 则 PUT 当前 key", async () => {
    window.localStorage.setItem("yz-token", "t");
    renderHook(() => useBoardData("P"));
    await waitFor(() =>
      expect(
        apiMock.mock.calls.some(
          ([u, init]) =>
            u === "/api/members/me/last-project" &&
            JSON.parse(String(init?.body)).key === "P",
        ),
      ).toBe(true),
    );
  });

  it("yz:project-changed 触发重拉", async () => {
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    const before = getCalls("/api/projects/P");

    await act(async () => {
      window.dispatchEvent(new Event("yz:project-changed"));
    });
    await waitFor(() => expect(getCalls("/api/projects/P")).toBe(before + 1));
  });

  it("30s 自动刷新(假定时器):非 deep tick 只打 /board,deep tick(每10轮)才重拉 project/sprints", async () => {
    vi.useFakeTimers();
    apiEtagMock.mockImplementation(async () => etagOk({ items: [] }));
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [];
      if (url.includes("last-project")) return undefined;
      return { statuses: [] };
    });
    renderHook(() => useBoardData("P"));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    const before = getCalls("/api/projects/P");
    expect(before).toBe(1);
    // spec 0366(YPJ-605):第 1-9 个轮询 tick 非 deep → 只打 /board,project 不重拉
    for (let i = 0; i < 9; i++) {
      await act(async () => {
        await vi.advanceTimersByTimeAsync(30_000);
      });
    }
    expect(getCalls("/api/projects/P")).toBe(before);
    // 第 10 个 tick(deep ≈5 分钟)才重拉一次 project
    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000);
    });
    expect(getCalls("/api/projects/P")).toBe(before + 1);
  });

  // spec 0366(YPJ-605):非 deep tick 304 → 全程零 setState(引用全不变)
  it("轮询非 deep tick 命中 304:project/sprints 不调用,引用全不变(真零 setState)", async () => {
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    const items = result.current.items;
    const statuses = result.current.statuses;
    const sprints = result.current.sprints;
    const projectCalls = getCalls("/api/projects/P");
    const sprintCalls = getCalls("/api/projects/P/groups?level=1");
    apiEtagMock.mockImplementation(async () => ({ notModified: true }));
    await act(async () => {
      await result.current.load(true);
    });
    expect(getCalls("/api/projects/P")).toBe(projectCalls);
    expect(getCalls("/api/projects/P/groups?level=1")).toBe(sprintCalls);
    expect(result.current.items).toBe(items);
    expect(result.current.statuses).toBe(statuses);
    expect(result.current.sprints).toBe(sprints);
  });

  // spec 0366(YPJ-605):deep tick 304 且 project/sprints 内容未变 → 沿用旧引用,不渲染
  it("轮询 deep tick 命中 304 且数据未变:project/sprints 各调一次但 setter 不触发", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload();
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    const items = result.current.items;
    const statuses = result.current.statuses;
    apiEtagMock.mockImplementation(async () => ({ notModified: true }));
    for (let i = 0; i < 9; i++) {
      await act(async () => {
        await result.current.load(true);
      });
    }
    expect(getCalls("/api/projects/P")).toBe(1); // 前 9 tick 非 deep
    await act(async () => {
      await result.current.load(true); // 第 10 tick = deep
    });
    expect(getCalls("/api/projects/P")).toBe(2);
    expect(getCalls("/api/projects/P/groups?level=1")).toBe(2);
    // 内容未变 → 引用沿用(setter 未触发)
    expect(result.current.statuses).toBe(statuses);
    expect(result.current.items).toBe(items);
  });

  // spec 0366(YPJ-605):deep tick 304 但 project 变了 → statuses 更新,items 引用不变
  it("轮询 deep tick 命中 304 但 project 变化:statuses 更新且 items 引用不变", async () => {
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.loading).toBe(false));
    const items = result.current.items;
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload({ statuses: [status("Done")] });
    });
    apiEtagMock.mockImplementation(async () => ({ notModified: true }));
    for (let i = 0; i < 9; i++) {
      await act(async () => {
        await result.current.load(true);
      });
    }
    await act(async () => {
      await result.current.load(true); // deep
    });
    expect(result.current.statuses.map((s) => s.name)).toEqual(["Done"]);
    expect(result.current.items).toBe(items);
  });

  // spec 0336(YPJ-571):project/board/sprints 三请求并行,不再串行等待
  it("三请求并行:任一 resolve 前 project/board/groups 均已发出", async () => {
    const pending = new Map<string, Deferred>();
    apiMock.mockImplementation((url) => {
      const d = deferred();
      pending.set(url, d);
      return d.promise;
    });
    let boardPending: Deferred<EtagResult<unknown>>;
    apiEtagMock.mockImplementation(() => {
      boardPending = deferred<EtagResult<unknown>>();
      return boardPending.promise;
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => {
      expect(pending.has("/api/projects/P")).toBe(true);
      expect(pending.has("/api/projects/P/groups?level=1")).toBe(true);
      expect(apiEtagMock).toHaveBeenCalled();
    });
    expect(pending.size).toBe(2);

    await act(async () => {
      pending.get("/api/projects/P")!.resolve(projectPayload());
      pending.get("/api/projects/P/groups?level=1")!.resolve([groupDto("G1")]);
      boardPending!.resolve(
        etagOk({ activeGroups: [], items: [boardItem("I1")] }),
      );
      await Promise.resolve();
    });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.items).toHaveLength(1);
  });

  // spec 0336(YPJ-571):seqRef 丢弃过期响应,旧 board 晚到不覆盖新数据
  it("过期响应丢弃:第 1 次 load 晚到不覆盖第 2 次结果", async () => {
    const boardCalls: Deferred<EtagResult<unknown>>[] = [];
    apiEtagMock.mockImplementation(() => {
      const d = deferred<EtagResult<unknown>>();
      boardCalls.push(d);
      return d.promise;
    });
    apiMock.mockImplementation((url) => {
      if (url.endsWith("/groups?level=1")) return Promise.resolve([]);
      return Promise.resolve(projectPayload());
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(boardCalls).toHaveLength(1));

    // 第 2 次 load(广播触发)立刻返回新数据
    apiEtagMock.mockImplementation(() =>
      Promise.resolve(etagOk({ activeGroups: [], items: [boardItem("NEW")] })),
    );
    apiMock.mockImplementation((url) => {
      if (url.endsWith("/groups?level=1")) return Promise.resolve([]);
      return Promise.resolve(projectPayload());
    });
    await act(async () => {
      window.dispatchEvent(new Event("yz:project-changed"));
    });
    await waitFor(() =>
      expect(result.current.items.map((i) => i.itemId)).toEqual(["NEW"]),
    );

    // 第 1 次的旧 board 迟到 → 必须丢弃
    await act(async () => {
      boardCalls[0].resolve(
        etagOk({ activeGroups: [], items: [boardItem("OLD")] }),
      );
      await Promise.resolve();
    });
    expect(result.current.items.map((i) => i.itemId)).toEqual(["NEW"]);
  });

  // spec 0336(YPJ-571):过期 load 失败静默丢弃,不覆盖现有 error/loading
  it("过期 load 失败不覆盖现有 error", async () => {
    const projCalls: Deferred[] = [];
    let second = false;
    apiEtagMock.mockImplementation(() =>
      Promise.resolve(etagOk({ activeGroups: [], items: [boardItem("NEW")] })),
    );
    apiMock.mockImplementation((url) => {
      if (url.endsWith("/groups?level=1")) return Promise.resolve([]);
      if (url === "/api/projects/P") {
        if (!second) {
          const d = deferred();
          projCalls.push(d);
          return d.promise;
        }
        return Promise.resolve(projectPayload());
      }
      return Promise.resolve(undefined);
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(projCalls).toHaveLength(1));

    second = true;
    await act(async () => {
      window.dispatchEvent(new Event("yz:project-changed"));
    });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.error).toBe("");

    await act(async () => {
      projCalls[0].reject(new Error("旧请求失败"));
      await Promise.resolve();
    });
    expect(result.current.error).toBe("");
    expect(result.current.loading).toBe(false);
  });

  // spec 0336(YPJ-571):标签页隐藏时 30s tick 跳过,恢复可见后下一 tick 正常发
  it("document.hidden=true 时 30s tick 不发请求,恢复可见后正常发", async () => {
    vi.useFakeTimers();
    let hidden = false;
    const orig = Object.getOwnPropertyDescriptor(document, "hidden");
    Object.defineProperty(document, "hidden", {
      configurable: true,
      get: () => hidden,
    });
    try {
      apiEtagMock.mockImplementation(async () => etagOk({ items: [] }));
      apiMock.mockImplementation(async (url) => {
        if (url.endsWith("/groups?level=1")) return [];
        if (url.includes("last-project")) return undefined;
        return { statuses: [] };
      });
      const boardCalls = () =>
        apiEtagMock.mock.calls.filter(([u]) => u === "/api/projects/P/board")
          .length;
      renderHook(() => useBoardData("P"));
      await act(async () => {
        await vi.advanceTimersByTimeAsync(0);
      });
      const before = boardCalls();
      expect(before).toBe(1);

      hidden = true;
      await act(async () => {
        await vi.advanceTimersByTimeAsync(30_000);
      });
      expect(boardCalls()).toBe(before);

      hidden = false;
      await act(async () => {
        await vi.advanceTimersByTimeAsync(30_000);
      });
      expect(boardCalls()).toBe(before + 1);
    } finally {
      if (orig) Object.defineProperty(document, "hidden", orig);
      else delete (document as { hidden?: boolean }).hidden;
    }
  });

  // spec 0340 §2.2/§2.1(YPJ-577):回前台即刻补刷一次,且轮询请求 retries:0
  it("隐藏后切回可见:visibilitychange 即刻补刷,轮询请求 retries=0", async () => {
    vi.useFakeTimers();
    let hidden = false;
    const orig = Object.getOwnPropertyDescriptor(document, "hidden");
    Object.defineProperty(document, "hidden", {
      configurable: true,
      get: () => hidden,
    });
    try {
      renderHook(() => useBoardData("P"));
      await act(async () => {
        await vi.advanceTimersByTimeAsync(0);
      });
      const boardCalls = () =>
        apiEtagMock.mock.calls.filter(([u]) => u === "/api/projects/P/board")
          .length;
      const before = boardCalls();

      hidden = true;
      await act(async () => {
        await vi.advanceTimersByTimeAsync(30_000);
      });
      expect(boardCalls()).toBe(before);

      hidden = false;
      await act(async () => {
        document.dispatchEvent(new Event("visibilitychange"));
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(boardCalls()).toBe(before + 1);
      // 轮询 tick 的请求带 retries:0(D9 不放大);spec 0366:opts 在 apiEtag 第 3 参
      const pollCall = apiEtagMock.mock.calls.filter(
        ([u]) => u === "/api/projects/P/board",
      )[before];
      expect(pollCall[2]).toEqual({ retries: 0 });
      // 挂载那次仍是缺省重试
      expect(
        apiEtagMock.mock.calls.filter(
          ([u]) => u === "/api/projects/P/board",
        )[0][2],
      ).toBeUndefined();
    } finally {
      if (orig) Object.defineProperty(document, "hidden", orig);
      else delete (document as { hidden?: boolean }).hidden;
    }
  });

  // spec 0336(YPJ-571):interval 依赖 [load],切 key 后 tick 打新 key(修 stale closure)
  it("切换 key 后 30s tick 打新 key,不再打旧 key", async () => {
    vi.useFakeTimers();
    apiEtagMock.mockImplementation(async () => etagOk({ items: [] }));
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [];
      if (url.includes("last-project")) return undefined;
      return { statuses: [] };
    });
    const { rerender } = renderHook(({ k }) => useBoardData(k), {
      initialProps: { k: "P" },
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    rerender({ k: "Q" });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    const pBefore = apiEtagMock.mock.calls.filter(
      ([u]) => u === "/api/projects/P/board",
    ).length;
    const qBefore = apiEtagMock.mock.calls.filter(
      ([u]) => u === "/api/projects/Q/board",
    ).length;
    expect(qBefore).toBe(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000);
    });
    // spec 0366:tick 打新 key 的 /board,不再打旧 key
    expect(
      apiEtagMock.mock.calls.filter(([u]) => u === "/api/projects/Q/board")
        .length,
    ).toBe(qBefore + 1);
    expect(
      apiEtagMock.mock.calls.filter(([u]) => u === "/api/projects/P/board")
        .length,
    ).toBe(pBefore);
  });

  // spec 0352(YPJ-589):轮询响应是全新反序列化对象;内容未变时沿用旧引用,BoardCard memo 才有意义
  it("轮询返回内容相同的板:items 引用不变", async () => {
    const rows = () =>
      [
        {
          itemId: "I1",
          title: "A",
          requirements: [{ attribute: "k", minLevel: null }],
        },
        { itemId: "I2", title: "B", requirements: [] },
      ].map((it) => ({ ...it, requirements: [...it.requirements] }));
    apiEtagMock.mockImplementation(async () =>
      etagOk({ activeGroups: [], items: rows() }),
    );
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload();
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(2));
    const before = result.current.items;

    await act(async () => {
      await result.current.load(true);
    });
    expect(result.current.items).toBe(before);
  });

  it("轮询内容变化:只换变化项,其余沿用旧引用", async () => {
    let title = "A";
    apiEtagMock.mockImplementation(async () =>
      etagOk({
        activeGroups: [],
        items: [
          { itemId: "I1", title },
          { itemId: "I2", title: "B" },
        ],
      }),
    );
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload();
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(2));
    const before = result.current.items;

    title = "A2";
    await act(async () => {
      await result.current.load(true);
    });
    expect(result.current.items[0]).not.toBe(before[0]);
    expect(result.current.items[0].title).toBe("A2");
    expect(result.current.items[1]).toBe(before[1]);
  });

  it("可选字段由缺省变出现:按变化处理(键数不同不复用)", async () => {
    let withLabels = false;
    apiEtagMock.mockImplementation(async () =>
      etagOk({
        activeGroups: [],
        items: [{ itemId: "I1", ...(withLabels ? { labels: [] } : {}) }],
      }),
    );
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload();
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(1));
    const before = result.current.items;

    withLabels = true;
    await act(async () => {
      await result.current.load(true);
    });
    expect(result.current.items[0]).not.toBe(before[0]);
  });

  it("顺序变化:数组是新引用,但对象沿用旧引用", async () => {
    let swap = false;
    apiEtagMock.mockImplementation(async () =>
      etagOk({
        activeGroups: [],
        items: swap
          ? [
              { itemId: "I2", title: "B" },
              { itemId: "I1", title: "A" },
            ]
          : [
              { itemId: "I1", title: "A" },
              { itemId: "I2", title: "B" },
            ],
      }),
    );
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/groups?level=1")) return [groupDto("G1")];
      if (url.includes("last-project")) return undefined;
      return projectPayload();
    });
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(2));
    const before = result.current.items;

    swap = true;
    await act(async () => {
      await result.current.load(true);
    });
    expect(result.current.items).not.toBe(before);
    expect(result.current.items[0]).toBe(before[1]);
    expect(result.current.items[1]).toBe(before[0]);
  });

  // spec 0362 + 0368(YPJ-606):无头 200 不回 ETag;轮询首 tick 用占位头引导,之后带上次 ETag,命中 304 整板沿用
  it("轮询:首 tick 占位头引导,之后带 ETag,命中 304 引用不变", async () => {
    let notModified = false;
    apiEtagMock.mockImplementation(async (_path, etag) =>
      notModified
        ? { notModified: true }
        : {
            notModified: false,
            data: boardPayload,
            etag: etag === null ? null : 'W/"t"',
          },
    );
    const { result } = renderHook(() => useBoardData("P"));
    await waitFor(() => expect(result.current.items).toHaveLength(2));
    const before = result.current.items;

    // 挂载无头(mock 无头不回 ETag,同新契约)
    expect(apiEtagMock.mock.calls[0][1]).toBeNull();
    // 首 tick etagRef 空 → 占位头引导
    await act(async () => {
      await result.current.load(true);
    });
    expect(apiEtagMock.mock.calls.at(-1)![1]).toBe('W/"init"');

    // 第二 tick 带引导拿到的 ETag,命中 304:引用不变、零 setState
    notModified = true;
    await act(async () => {
      await result.current.load(true);
    });
    expect(result.current.items).toBe(before);
    expect(apiEtagMock.mock.calls.at(-1)![1]).toBe('W/"t"');
  });
});
