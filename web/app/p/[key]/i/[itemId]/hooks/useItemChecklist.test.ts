import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { Checklist } from "../types";
import { useItemChecklist } from "./useItemChecklist";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const list = (
  entries: { id: string; text: string; done: boolean }[],
): Checklist => ({
  entries: entries.map((e) => ({
    checklistItemId: e.id,
    text: e.text,
    done: e.done,
  })),
  doneCount: entries.filter((e) => e.done).length,
  totalCount: entries.length,
});

// 该 hook 不暴露 reloadChecklist,也不在挂载时自拉(现状;首屏缺失已记台账 A76),
// 因此清单只能经动作后的重拉进入状态——用例按此实况断言。
const setup = (itemId = "I1") => {
  const setError = vi.fn();
  const hook = renderHook(() => useItemChecklist(itemId, setError));
  return { ...hook, setError };
};

const getCalls = (url: string) =>
  apiMock.mock.calls.filter(([u]) => u === url).length;

beforeEach(() => {
  apiMock.mockReset();
  apiMock.mockResolvedValue(list([]));
});

describe("useItemChecklist", () => {
  it("itemId 为空:挂载不拉清单(交互动作仍按实况拼空 id,页面保证非空)", async () => {
    setup("");
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("addCheckEntry:空白不请求", async () => {
    const { result, setError } = setup();
    await result.current.addCheckEntry();
    expect(apiMock).not.toHaveBeenCalled();
    expect(setError).not.toHaveBeenCalled();
  });

  it("addCheckEntry:成功 POST trim 后 text、清输入、重拉落清单", async () => {
    const { result } = setup();
    apiMock.mockImplementation(async (url, init) => {
      if (init?.method === "POST") return undefined;
      return list([{ id: "k2", text: "x", done: false }]);
    });
    result.current.setNewCheckText("  x  ");
    await waitFor(() => expect(result.current.newCheckText).toBe("  x  "));
    await result.current.addCheckEntry();

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/checklist", {
      method: "POST",
      body: JSON.stringify({ text: "x" }),
    });
    await waitFor(() => expect(result.current.newCheckText).toBe(""));
    expect(result.current.checklist?.totalCount).toBe(1);
  });

  it("addCheckEntry 失败:setError 文案、输入保留", async () => {
    const { result, setError } = setup();
    apiMock.mockRejectedValueOnce(new Error("失败了"));
    result.current.setNewCheckText("y");
    await waitFor(() => expect(result.current.newCheckText).toBe("y"));
    await result.current.addCheckEntry();

    expect(setError).toHaveBeenCalledWith("失败了");
    expect(result.current.newCheckText).toBe("y");
    expect(getCalls("/api/items/I1/checklist")).toBe(1); // 只有失败的 POST,未重拉
  });

  it("addCheckEntry 失败(非 Error)用兜底文案", async () => {
    const { result, setError } = setup();
    apiMock.mockRejectedValueOnce("x");
    result.current.setNewCheckText("z");
    await waitFor(() => expect(result.current.newCheckText).toBe("z"));
    await result.current.addCheckEntry();
    expect(setError).toHaveBeenCalledWith("添加失败");
  });

  it("toggleCheckEntry:PATCH done 后重拉(请求失败仍重拉)", async () => {
    const { result } = setup();
    await result.current.toggleCheckEntry("k1", true);

    expect(apiMock).toHaveBeenCalledWith("/api/checklist/k1", {
      method: "PATCH",
      body: JSON.stringify({ done: true }),
    });
    expect(getCalls("/api/items/I1/checklist")).toBe(1);

    // PATCH 失败被吞,重拉照旧
    apiMock.mockRejectedValueOnce(new Error("ignored"));
    await result.current.toggleCheckEntry("k1", false);
    expect(getCalls("/api/items/I1/checklist")).toBe(2);
  });

  it("removeCheckEntry:DELETE 后重拉", async () => {
    const { result } = setup();
    await result.current.removeCheckEntry("k1");

    expect(apiMock).toHaveBeenCalledWith("/api/checklist/k1", {
      method: "DELETE",
    });
    expect(getCalls("/api/items/I1/checklist")).toBe(1);
  });
});
