import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api, ApiError } from "@/lib/api";
import { getSprint, listGroups, listParentCandidates } from "@/lib/sprints";
import { getProjectMeta } from "@/lib/projectMeta";

import type { Item, Sprint, Status, TypeWorkflow } from "../types";
import { useSprintData } from "./useSprintData";

// 保留真实 ApiError(404 判定靠 instanceof),只换 api 实现
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  api: vi.fn(),
}));
vi.mock("@/lib/sprints", () => ({
  getSprint: vi.fn(),
  listGroups: vi.fn(),
  listParentCandidates: vi.fn(),
}));
// YPJ-582 S1(spec 0348):statuses 改由 meta 提供(原 /api/projects/{key} 那条不再发)
vi.mock("@/lib/projectMeta", () => ({ getProjectMeta: vi.fn() }));
const apiMock = vi.mocked(api);
const getSprintMock = vi.mocked(getSprint);
const listGroupsMock = vi.mocked(listGroups);
const listParentCandidatesMock = vi.mocked(listParentCandidates);
const getProjectMetaMock = vi.mocked(getProjectMeta);

const sprint = (overrides: Partial<Sprint> = {}): Sprint =>
  ({
    sprintId: "G",
    name: "S-1",
    status: "active",
    startDate: null,
    endDate: null,
    parentGroupId: null,
    typeKey: "sprint",
    ...overrides,
  }) as Sprint;

const status = (name: string): Status => ({
  statusId: `s-${name}`,
  name,
  statusType: "ACTIVE",
  position: 0,
});

const items = [{ itemId: "I1" }] as unknown as Item[];
const groups = [sprint({ sprintId: "G2" })];

const types = [
  { typeKey: "epic", name: "Epic", level: 2 },
  { typeKey: "sprint", name: "Sprint", level: 1 },
];

beforeEach(() => {
  vi.clearAllMocks();
  getSprintMock.mockResolvedValue(sprint());
  listGroupsMock.mockResolvedValue(groups);
  listParentCandidatesMock.mockResolvedValue(null);
  getProjectMetaMock.mockResolvedValue({
    project: { statuses: [status("To Do")] },
  } as never);
  apiMock.mockImplementation(async (url) => {
    if (url.endsWith("/items")) return items;
    if (url.endsWith("/group-types")) return types;
    if (url.includes("/group-types/") && url.endsWith("/workflow"))
      return [
        { name: "planned", statusType: "PLANNED", transitions: [] },
      ] as TypeWorkflow[];
    return { statuses: [status("To Do")] };
  });
});

describe("useSprintData", () => {
  it("五连拉落位(sprint/items/statuses/groups/l1Key/typeName)", async () => {
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());

    expect(getSprintMock).toHaveBeenCalledWith("P", "G");
    expect(result.current.items).toEqual(items);
    expect(result.current.statuses.map((s) => s.name)).toEqual(["To Do"]);
    expect(result.current.groups.map((g) => g.sprintId)).toEqual(["G2"]);
    expect(result.current.l1Key).toBe("sprint");
    expect(result.current.typeName).toBe("Sprint");

    await waitFor(() => expect(result.current.wf).toHaveLength(1));
    expect(apiMock).toHaveBeenCalledWith(
      "/api/projects/P/group-types/sprint/workflow",
    );
  });

  it("无 level-1 类型 → l1Key=null;类型名缺失 → typeName=null", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/items")) return items;
      if (url.endsWith("/group-types")) return [];
      return { statuses: [] };
    });
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    expect(result.current.l1Key).toBeNull();
    expect(result.current.typeName).toBeNull();
  });

  it("workflow 拉取失败 → wf=[]", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/items")) return items;
      if (url.endsWith("/group-types")) return types;
      if (url.endsWith("/workflow")) throw new Error("no wf");
      return { statuses: [] };
    });
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith(
        "/api/projects/P/group-types/sprint/workflow",
      ),
    );
    expect(result.current.wf).toEqual([]);
  });

  it("404 → gone=true;其它错误 → error 文案", async () => {
    getSprintMock.mockRejectedValueOnce(new ApiError(404, "不存在"));
    const first = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(first.result.current.gone).toBe(true));
    expect(first.result.current.error).toBe("");

    getSprintMock.mockRejectedValueOnce(new Error("炸了"));
    const second = renderHook(() => useSprintData("P", "G2"));
    await waitFor(() => expect(second.result.current.error).toBe("炸了"));
    expect(second.result.current.gone).toBe(false);
  });

  it("错误非 Error 用兜底文案", async () => {
    getSprintMock.mockRejectedValueOnce("x");
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.error).toBe("加载失败"));
  });

  it("旧响应晚到不覆盖新状态:动作 bump ver 后,慢首响的 sprint 被守卫丢弃(A77)", async () => {
    let slow!: (s: Sprint) => void;
    getSprintMock.mockImplementationOnce(
      () =>
        new Promise<Sprint>((res) => {
          slow = res;
        }),
    );
    const { result } = renderHook(() => useSprintData("P", "G"));

    // 模拟动作后本地状态(page 层 setSprint + ver bump,spec 0110 竞态实锤场景)
    const local = sprint({ name: "本地新状态" });
    result.current.setSprint(local);
    result.current.sprintVer.current += 1;

    slow(sprint({ name: "慢首响旧值" }));
    await waitFor(() => expect(result.current.items).not.toBeNull()); // 其余字段照常落位
    expect(result.current.sprint).toBe(local);
  });

  it("parentSel:成功落候选、失败落 null", async () => {
    listParentCandidatesMock.mockResolvedValue({
      name: "Epic",
      options: [{ sprintId: "E1", isParent: true } as never],
    });
    const { result } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.parentSel?.name).toBe("Epic"));

    listParentCandidatesMock.mockRejectedValueOnce(new Error("nope"));
    const second = renderHook(() => useSprintData("P", "G2"));
    await waitFor(() => expect(second.result.current.sprint).not.toBeNull());
    await waitFor(() => expect(second.result.current.parentSel).toBeNull());
  });
  it("setError 写入后,下一次重载成功即清空(spec 0319/YPJ-551)", async () => {
    const { result, rerender } = renderHook(() => useSprintData("P", "G"));
    await waitFor(() => expect(result.current.sprint).not.toBeNull());

    // 模拟动作失败留下的报错
    result.current.setError("数据约束冲突");
    rerender();
    await waitFor(() => expect(result.current.error).toBe("数据约束冲突"));

    // 重进/重载页面(projectKey/groupId 变化触发 effect)→ 成功拉取后清空
    rerender();
    const reloaded = renderHook(() => useSprintData("P", "G2"));
    await waitFor(() => expect(reloaded.result.current.sprint).not.toBeNull());
    expect(reloaded.result.current.error).toBe("");
  });
});
