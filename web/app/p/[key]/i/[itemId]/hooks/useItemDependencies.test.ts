import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { Dep } from "../types";
import { useItemDependencies } from "./useItemDependencies";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const dep = (id: string): Dep => ({
  dependencyItemId: id,
  itemId: "I1",
  number: `#${id}`,
  title: `T-${id}`,
  statusName: "To Do",
  final: false,
});

const payload = (ids: string[], blocked = false) => ({
  dependencies: ids.map(dep),
  blocked,
});

const setup = () => {
  const setError = vi.fn();
  const hook = renderHook(() => useItemDependencies("I1", setError));
  return { ...hook, setError };
};

const getCalls = (url: string) =>
  apiMock.mock.calls.filter(([u]) => u === url).length;

beforeEach(() => {
  apiMock.mockReset();
  apiMock.mockResolvedValue(payload([]));
});

describe("useItemDependencies", () => {
  it("首拉落 deps/blocked;itemId 为空不发请求", async () => {
    apiMock.mockResolvedValueOnce(payload(["D1"], true));
    const hook = renderHook(
      ({ itemId }) => useItemDependencies(itemId, vi.fn()),
      {
        initialProps: { itemId: "I1" },
      },
    );
    await waitFor(() => expect(hook.result.current.deps).toHaveLength(1));
    expect(hook.result.current.depBlocked).toBe(true);

    apiMock.mockClear();
    hook.rerender({ itemId: "" });
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("首拉失败静默(deps 保持 null)", async () => {
    apiMock.mockRejectedValueOnce(new Error("boom"));
    const { result } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(result.current.deps).toBeNull();
  });

  it("addDependency:空 id 不请求", async () => {
    const { result } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));
    await result.current.addDependency("");
    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("addDependency:成功 POST、关弹窗、重拉", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));

    apiMock.mockImplementation(async (url, init) => {
      if (init?.method === "POST") return undefined;
      return payload(["D9"]);
    });
    result.current.setDepAddOpen(true);
    await waitFor(() => expect(result.current.depAddOpen).toBe(true));
    await result.current.addDependency("D9");

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/dependencies", {
      method: "POST",
      body: JSON.stringify({ dependsOnItemId: "D9" }),
    });
    await waitFor(() => expect(result.current.depAddOpen).toBe(false));
    expect(result.current.deps?.map((d) => d.dependencyItemId)).toEqual(["D9"]);
    expect(setError).toHaveBeenCalledWith(""); // 动作前先清错误
  });

  it("addDependency 失败:setError、弹窗保留、不重拉", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));

    result.current.setDepAddOpen(true);
    await waitFor(() => expect(result.current.depAddOpen).toBe(true));
    apiMock.mockRejectedValueOnce(new Error("添不上"));
    await result.current.addDependency("D9");

    expect(setError).toHaveBeenCalledWith("添不上");
    expect(result.current.depAddOpen).toBe(true);
    // POST 与首拉共享同一 URL:只数 GET 次数,失败时不应重拉
    expect(
      apiMock.mock.calls.filter(
        ([u, init]) => u === "/api/items/I1/dependencies" && !init,
      ).length,
    ).toBe(1);
  });

  it("addDependency 失败(非 Error)用兜底文案", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));
    apiMock.mockRejectedValueOnce("x");
    await result.current.addDependency("D9");
    expect(setError).toHaveBeenCalledWith("添加失败");
  });

  it("removeDep:DELETE(失败吞)并重拉", async () => {
    const { result } = setup();
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(1));

    apiMock.mockImplementation(async (url) => {
      if (url.startsWith("/api/dependencies/")) throw new Error("ignored");
      return payload([]);
    });
    await result.current.removeDep("row1");

    expect(apiMock).toHaveBeenCalledWith("/api/dependencies/row1", {
      method: "DELETE",
    });
    expect(getCalls("/api/items/I1/dependencies")).toBe(2);
  });
});
