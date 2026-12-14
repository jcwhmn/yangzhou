import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { Item, SprintLite, Status } from "../types";
import useBoardData from "./useBoardData";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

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

beforeEach(() => {
  apiMock.mockReset();
  window.localStorage.clear();
  apiMock.mockImplementation(async (url) => {
    if (url.endsWith("/board")) return boardPayload;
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
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/board")) return { items: [] };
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

  it("30s 自动刷新(假定时器)", async () => {
    vi.useFakeTimers();
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/board")) return { items: [] };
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

    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000);
    });
    expect(getCalls("/api/projects/P")).toBe(before + 1);
  });
});
