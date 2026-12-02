import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import { useItemRelease, type ReleaseLite } from "./useItemRelease";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const release = (id: string, status: string): ReleaseLite => ({
  releaseId: id,
  name: `R-${id}`,
  status,
});

const setup = (key = "P", itemId = "I1") => {
  const setError = vi.fn();
  const hook = renderHook(() => useItemRelease(key, itemId, setError));
  return { ...hook, setError };
};

beforeEach(() => {
  apiMock.mockReset();
  apiMock.mockImplementation(async (url) => {
    if (url.includes("release-membership")) return { releaseId: null };
    return [] as ReleaseLite[];
  });
});

describe("useItemRelease", () => {
  it("itemId 为空:不读挂接,但版本列表照拉", async () => {
    setup("P", "");
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith("/api/projects/P/releases"),
    );
    expect(
      apiMock.mock.calls.some(([u]) => u.includes("release-membership")),
    ).toBe(false);
  });

  it("读取挂接与 planned 版本列表", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.includes("release-membership")) return { releaseId: "R2" };
      return [
        release("R1", "planned"),
        release("R2", "planned"),
        release("R3", "released"),
      ];
    });
    const { result } = setup();
    await waitFor(() => expect(result.current.releaseId).toBe("R2"));
    expect(result.current.releases.map((r) => r.releaseId)).toEqual([
      "R1",
      "R2",
    ]);
  });

  it("itemId 为空不读挂接;两处失败都静默落空", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.includes("release-membership")) throw new Error("boom");
      return "not-array";
    });
    const { result } = setup("P2", "");
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith("/api/projects/P2/releases"),
    );
    expect(
      apiMock.mock.calls.some(([u]) => u.includes("release-membership")),
    ).toBe(false);
    expect(result.current.releaseId).toBeNull();
    expect(result.current.releases).toEqual([]);
  });

  it("setReleaseMembership:成功更新挂接;失败 setError 且保留旧值", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(result.current.releases).toEqual([]));

    apiMock.mockResolvedValueOnce({ releaseId: "R9" });
    await result.current.setReleaseMembership("R9");
    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/release-membership", {
      method: "PUT",
      body: JSON.stringify({ releaseId: "R9" }),
    });
    await waitFor(() => expect(result.current.releaseId).toBe("R9"));

    apiMock.mockRejectedValueOnce(new Error("挂不上"));
    await result.current.setReleaseMembership(null);
    await waitFor(() => expect(setError).toHaveBeenCalledWith("挂不上"));
    expect(result.current.releaseId).toBe("R9");
  });

  it("挂接读取失败 → releaseId 落 null", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.includes("release-membership")) throw new Error("boom");
      return [] as ReleaseLite[];
    });
    const { result } = setup();
    await waitFor(() => expect(result.current.releases).toEqual([]));
    expect(result.current.releaseId).toBeNull();
  });

  it("setReleaseMembership 失败(非 Error)用兜底文案", async () => {
    const { result, setError } = setup();
    apiMock.mockRejectedValueOnce("x");
    await result.current.setReleaseMembership("R1");
    expect(setError).toHaveBeenCalledWith("挂接失败");
  });
});
