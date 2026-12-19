import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "./api";
import { evictProjectMeta, getProjectMeta } from "./projectMeta";
import type { GroupDto } from "./sprints";

vi.mock("./api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

function rawMeta(key = "NGX") {
  return {
    project: {
      statuses: [
        {
          statusId: "s1",
          name: "To Do",
          statusType: "TODO",
          position: 1,
          requireCloseReason: false,
        },
      ],
      estimateScales: [],
      estimateRequired: false,
      defaultEstimateValue: null,
      defaultEstimateUnit: null,
      defaultStartOffsetMinutes: null,
    },
    attributes: [
      { attributeId: "a1", name: "Kotlin", kind: "skill", leveled: true },
    ],
    sprints: [
      {
        groupId: "g1",
        typeKey: "sprint",
        name: "V40",
        status: "ACTIVE",
        startDate: "2026-12-01",
        endDate: "2026-12-20",
        parentGroupId: null,
        createdAt: null,
        startedAt: null,
        completedAt: null,
        firstItemStartedAt: null,
        lastItemCompletedAt: null,
      },
    ] satisfies GroupDto[],
    milestones: [{ milestoneId: "m1", name: "M1", status: "PLANNED" }],
    itemTypes: [{ typeKey: "task", name: "Task", builtin: true }],
    members: [{ memberId: "u1", displayName: "张三" }],
    labels: [{ name: "bug", count: 2 }],
    key,
  };
}

beforeEach(() => {
  apiMock.mockReset();
  evictProjectMeta("NGX");
  evictProjectMeta("ACME");
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-19T00:00:00Z"));
});

afterEach(() => {
  vi.useRealTimers();
});

describe("getProjectMeta", () => {
  it("should map sprints to Sprint shape in one request", async () => {
    apiMock.mockResolvedValue(rawMeta());

    const meta = await getProjectMeta("NGX");

    expect(apiMock).toHaveBeenCalledTimes(1);
    expect(apiMock).toHaveBeenCalledWith("/api/projects/NGX/meta");
    expect(meta.sprints).toEqual([
      expect.objectContaining({ sprintId: "g1", name: "V40" }),
    ]);
    expect(meta.itemTypes[0].typeKey).toBe("task");
  });

  it("should hit cache within ttl for the same project", async () => {
    apiMock.mockResolvedValue(rawMeta());

    await getProjectMeta("NGX");
    vi.advanceTimersByTime(4 * 60 * 1000);
    await getProjectMeta("NGX");

    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("should refetch after ttl expires", async () => {
    apiMock.mockResolvedValue(rawMeta());

    await getProjectMeta("NGX");
    vi.advanceTimersByTime(5 * 60 * 1000);
    await getProjectMeta("NGX");

    expect(apiMock).toHaveBeenCalledTimes(2);
  });

  it("should keep cache per project key", async () => {
    apiMock.mockResolvedValue(rawMeta());

    await getProjectMeta("NGX");
    await getProjectMeta("ACME");

    expect(apiMock).toHaveBeenCalledTimes(2);
    expect(apiMock).toHaveBeenLastCalledWith("/api/projects/ACME/meta");
  });

  it("should bypass cache when fresh is set", async () => {
    apiMock.mockResolvedValue(rawMeta());

    await getProjectMeta("NGX");
    await getProjectMeta("NGX", { fresh: true });

    expect(apiMock).toHaveBeenCalledTimes(2);
  });

  it("should refetch after evict", async () => {
    apiMock.mockResolvedValue(rawMeta());

    await getProjectMeta("NGX");
    evictProjectMeta("NGX");
    await getProjectMeta("NGX");

    expect(apiMock).toHaveBeenCalledTimes(2);
  });

  it("should not cache a failed request", async () => {
    apiMock.mockRejectedValueOnce(new Error("boom"));
    apiMock.mockResolvedValue(rawMeta());

    await expect(getProjectMeta("NGX")).rejects.toThrow("boom");
    await getProjectMeta("NGX");

    expect(apiMock).toHaveBeenCalledTimes(2);
  });

  it("should share one in-flight request among same-tick consumers", async () => {
    let resolve!: (v: unknown) => void;
    apiMock.mockReturnValueOnce(new Promise((res) => (resolve = res)));

    const a = getProjectMeta("NGX");
    const b = getProjectMeta("NGX");
    resolve(rawMeta());
    await Promise.all([a, b]);

    expect(apiMock).toHaveBeenCalledTimes(1);
  });
});
