import { renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { CommentDto } from "../types";
import { useItemAttachments } from "./useItemAttachments";
import { useItemChecklist } from "./useItemChecklist";
import { useItemComments } from "./useItemComments";
import { useItemDependencies } from "./useItemDependencies";
import { useItemRelease } from "./useItemRelease";
import { useItemTime } from "./useItemTime";
import { PREFETCH_WAIT } from "./prefetch";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
const setError = vi.fn();

afterEach(() => apiMock.mockReset());

const noop = async () => {};

/** YPJ-580 S3(spec 0344):聚合首屏三段语义 —— 有 initial 就地种入不发请求 / PREFETCH_WAIT 等待不拉 / undefined 才自己拉 */
describe("聚合首屏 initial", () => {
  it("useItemComments:initial 种入且零请求", async () => {
    const comments = [{ commentId: "C1" } as unknown as CommentDto]; // 引用须稳定,否则每次渲染都触发种入 effect
    const { result } = renderHook(() => useItemComments("I1", comments));
    await waitFor(() => expect(result.current.comments).toHaveLength(1));
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("useItemComments:PREFETCH_WAIT 不拉、不种", async () => {
    const { result } = renderHook(() => useItemComments("I1", PREFETCH_WAIT));
    await Promise.resolve();
    expect(result.current.comments).toEqual([]);
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("useItemAttachments:initial 种入且零请求", async () => {
    const attachments = [
      {
        attachmentId: "A1",
        filename: "a.txt",
        contentType: "text/plain",
        sizeBytes: 1,
      },
    ];
    const { result } = renderHook(() => useItemAttachments("I1", attachments));
    await waitFor(() => expect(result.current.attachments).toHaveLength(1));
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("useItemTime:initial 种入且零请求", async () => {
    const time = {
      entries: [],
      totalMinutes: 42,
      humanMinutes: 42,
      branchSpanMinutes: 0,
    };
    const { result } = renderHook(() =>
      useItemTime("I1", setError, noop, time),
    );
    await waitFor(() => expect(result.current.timeLog?.totalMinutes).toBe(42));
    expect(apiMock).not.toHaveBeenCalledWith("/api/items/I1/time-entries");
  });

  it("useItemDependencies:initial 种入(含 blocked)且零请求", async () => {
    const deps = { dependencies: [], blocked: true };
    const { result } = renderHook(() =>
      useItemDependencies("I1", setError, deps),
    );
    await waitFor(() => expect(result.current.depBlocked).toBe(true));
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("useItemRelease:initial 种入(只保留 planned)且零请求", async () => {
    const release = {
      releaseId: "R1",
      releases: [
        { releaseId: "R1", name: "v1", status: "planned" },
        { releaseId: "R0", name: "v0", status: "released" },
      ],
    };
    const { result } = renderHook(() =>
      useItemRelease("P", "I1", setError, release),
    );
    await waitFor(() => expect(result.current.releaseId).toBe("R1"));
    expect(result.current.releases.map((r) => r.releaseId)).toEqual(["R1"]);
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("useItemChecklist:initial 种入且零请求", async () => {
    const checklist = { entries: [], doneCount: 0, totalCount: 0 };
    const { result } = renderHook(() =>
      useItemChecklist("I1", setError, true, checklist),
    );
    await waitFor(() => expect(result.current.checklist).not.toBeNull());
    expect(apiMock).not.toHaveBeenCalled();
  });
});
