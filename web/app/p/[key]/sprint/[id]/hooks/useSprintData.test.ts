import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api, ApiError } from "@/lib/api";
import { getProjectMeta } from "@/lib/projectMeta";
import type { GroupDto } from "@/lib/sprints";

import type { GroupPage, Item, Status } from "../types";
import { useSprintData } from "./useSprintData";

// 保留真实 ApiError(404 判定靠 instanceof),只换 api 实现
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  api: vi.fn(),
}));
vi.mock("@/lib/projectMeta", () => ({ getProjectMeta: vi.fn() }));

const apiMock = vi.mocked(api);
const getProjectMetaMock = vi.mocked(getProjectMeta);

const sprint = (overrides: Partial<GroupDto> = {}): GroupDto =>
  ({
    groupId: "G",
    name: "S-1",
    status: "active",
    startDate: null,
    endDate: null,
    parentGroupId: null,
    typeKey: "sprint",
    ...overrides,
  }) as GroupDto;

const status = (name: string): Status => ({
  statusId: `s-${name}`,
  name,
  statusType: "ACTIVE",
  position: 0,
});

const items = [{ itemId: "I1" }] as unknown as Item[];

/** YPJ-582 S2(spec 0348):组页首屏 = 1 条 page(+ meta 的 statuses)。 */
function page(over: Partial<GroupPage> = {}): GroupPage {
  return {
    group: sprint(),
    typeName: "Sprint",
    typeLevel: 1,
    groups: [sprint(), sprint({ groupId: "G2", name: "T" })],
    items,
    workflow: [{ name: "planned", statusType: "PLANNED", transitions: [] }],
    timeline: [
      { objectId: "t1", kind: "status", createdAt: "2026-12-09T10:00:00Z" },
    ],
    burndown: {
      ideal: [{ date: "2026-12-01", remaining: 3 }],
      actual: [{ date: "2026-12-01", remaining: 3 }],
    },
    parentTypeName: null,
    parentCandidates: [],
    ...over,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  getProjectMetaMock.mockResolvedValue({
    project: { statuses: [status("To Do")] },
  } as never);
  apiMock.mockImplementation(async () => page());
});

describe("useSprintData", () => {
  it("一次 page 落位(sprint/items/statuses/groups/l1Key/typeName/wf/timeline/burndown)", async () => {
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());

    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/groups/G/page");
    // 首屏只有 1 条 page + meta(不再各自拉 items/group-types/workflow/timeline/burndown)
    expect(apiMock.mock.calls).toHaveLength(1);
    expect(result.current.items).toEqual(items);
    expect(result.current.statuses.map((s) => s.name)).toEqual(["To Do"]);
    expect(result.current.groups.map((g) => g.sprintId)).toEqual(["G", "G2"]); // 线型 groupId → Sprint 语义映射(582 返工回归点)
    expect(result.current.l1Key).toBe("sprint");
    expect(result.current.typeName).toBe("Sprint");
    expect(result.current.wf).toHaveLength(1);
    expect(result.current.timeline).toHaveLength(1);
    expect(result.current.burndown?.actual).toHaveLength(1);
  });

  it("无 level-1 类型 → l1Key=null;类型名缺失 → typeName=null", async () => {
    apiMock.mockImplementation(async () =>
      page({ typeName: null, typeLevel: 2 }),
    );
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    expect(result.current.l1Key).toBeNull();
    expect(result.current.typeName).toBeNull();
  });

  it("组无起止日期 → burndown=null(不再自己打 /metrics/burndown 拿 400)", async () => {
    apiMock.mockImplementation(async () => page({ burndown: null }));
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    expect(result.current.burndown).toBeNull();
    expect(
      apiMock.mock.calls.filter(([u]) => String(u).includes("burndown")),
    ).toHaveLength(0);
  });

  it("workflow 缺失 → wf=[]", async () => {
    apiMock.mockImplementation(async () => page({ workflow: [] }));
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    expect(result.current.wf).toEqual([]);
  });

  it("404 → gone=true;其它错误 → error 文案", async () => {
    apiMock.mockRejectedValueOnce(new ApiError(404, "不存在"));
    const first = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(first.result.current.gone).toBe(true));
    expect(first.result.current.error).toBe("");

    apiMock.mockRejectedValueOnce(new Error("炸了"));
    const second = renderHook(() => useSprintData("P", "G2"));
    await waitFor(() => expect(second.result.current.error).toBe("炸了"));
    expect(second.result.current.gone).toBe(false);
  });

  it("错误非 Error 用兜底文案", async () => {
    apiMock.mockRejectedValueOnce("x");
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.error).toBe("加载失败"));
  });

  it("旧响应晚到不覆盖新状态:动作 bump ver 后,慢首响的 sprint 被守卫丢弃(A77)", async () => {
    let slow!: (p: GroupPage) => void;
    apiMock.mockImplementationOnce(
      () =>
        new Promise<GroupPage>((res) => {
          slow = res;
        }),
    );
    const { result } = renderHook(() => useSprintData("P", "G"));
    // 动作后 page 重载(bump ver)
    await result.current.load();
    slow(page({ group: sprint({ name: "旧响应" }) }));
    await waitFor(() => expect(result.current.sprint?.name).toBe("S-1"));
  });

  it("parentSel 随组页一次回:上层类型名 + 候选按 active→planned→completed 排序", async () => {
    apiMock.mockImplementation(async () =>
      page({
        parentTypeName: "Epic",
        parentCandidates: [
          sprint({
            groupId: "E1",
            name: "E-1",
            status: "planned",
            typeKey: "epic",
          }),
          sprint({
            groupId: "E2",
            name: "E-2",
            status: "active",
            typeKey: "epic",
          }),
          sprint({
            groupId: "E3",
            name: "E-3",
            status: "weird",
            typeKey: "epic",
          }),
        ],
      }),
    );
    const ok = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(ok.result.current.parentSel?.name).toBe("Epic"));
    // 未知状态排末
    expect(ok.result.current.parentSel?.options).toEqual([
      { sprintId: "E2", name: "E-2" },
      { sprintId: "E1", name: "E-1" },
      { sprintId: "E3", name: "E-3" },
    ]);
  });

  it("无上层类型 → parentSel 为 null(不渲染选择器)", async () => {
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    expect(result.current.parentSel).toBeNull();
  });

  it("动作后重载不再自拉组类型/组列表(候选随 page 一次回,YPJ-585+589)", async () => {
    let n = 0;
    apiMock.mockImplementation(async () =>
      page({ group: sprint({ name: `S${++n}` }) }),
    );
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint?.name).toBe("S1"));
    await result.current.load(); // 关 sprint 的门禁预检
    await waitFor(() => expect(result.current.sprint?.name).toBe("S2"));
    await result.current.load(); // 处置提交后的重载
    await waitFor(() => expect(result.current.sprint?.name).toBe("S3"));
    // 修复前:每次 setSprint 新对象都重跑 effect → 每次两组请求(YPJ-585);
    // 589 起候选随 page 字段回,这两条请求整体退场
    const urls = apiMock.mock.calls.map(([u]) => String(u));
    expect(urls.filter((u) => /\/group-types$|\/groups$/.test(u))).toEqual([]);
  });

  it("setError 写入后,下一次重载成功即清空(spec 0319/YPJ-551)", async () => {
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    result.current.setError("脏错误");
    await waitFor(() => expect(result.current.error).toBe("脏错误"));
    await result.current.load();
    await waitFor(() => expect(result.current.error).toBe(""));
  });
});
