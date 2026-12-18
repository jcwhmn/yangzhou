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

// YPJ-344(A76)修复后:挂载即拉一次(itemId 非空),暴露 reloadChecklist;
// 增/勾/删动作后的重拉不变——动作后计数均含挂载那 1 次。
const setup = (itemId = "I1", enabled = true) => {
  const setError = vi.fn();
  const hook = renderHook(
    ({ e }: { e: boolean }) => useItemChecklist(itemId, setError, e),
    { initialProps: { e: enabled } },
  );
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

  it("挂载即拉:非空 itemId 挂载后拉取一次,条目直接落状态", async () => {
    apiMock.mockResolvedValue(
      list([{ id: "k1", text: "已有条目", done: false }]),
    );
    const { result } = setup("I1");
    await waitFor(() => expect(result.current.checklist?.totalCount).toBe(1));
    expect(getCalls("/api/items/I1/checklist")).toBe(1);
  });

  it("addCheckEntry:空白不请求(仅挂载 GET,无 POST)", async () => {
    const { result, setError } = setup();
    await result.current.addCheckEntry();
    expect(apiMock).toHaveBeenCalledTimes(1); // 只有挂载拉取
    expect(apiMock).not.toHaveBeenCalledWith(
      "/api/items/I1/checklist",
      expect.objectContaining({ method: "POST" }),
    );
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
    expect(getCalls("/api/items/I1/checklist")).toBe(2); // 挂载 1 + 失败的 POST,未重拉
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
    expect(getCalls("/api/items/I1/checklist")).toBe(2); // 挂载 1 + 重拉

    // PATCH 失败被吞,重拉照旧
    apiMock.mockRejectedValueOnce(new Error("ignored"));
    await result.current.toggleCheckEntry("k1", false);
    expect(getCalls("/api/items/I1/checklist")).toBe(3);
  });

  it("removeCheckEntry:DELETE 后重拉", async () => {
    const { result } = setup();
    await result.current.removeCheckEntry("k1");

    expect(apiMock).toHaveBeenCalledWith("/api/checklist/k1", {
      method: "DELETE",
    });
    expect(getCalls("/api/items/I1/checklist")).toBe(2); // 挂载 1 + 重拉
  });
});

// YPJ-580(spec 0344 S1):页签没激活就不发请求——首屏少一条 GET
describe("useItemChecklist 懒取", () => {
  it("enabled=false:挂载不拉,首屏省一条", () => {
    setup("I1", false);
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("enabled 由 false 变 true(首次进入页签):补拉一次", async () => {
    const { rerender } = setup("I1", false);
    expect(apiMock).not.toHaveBeenCalled();
    rerender({ e: true });
    await waitFor(() => expect(getCalls("/api/items/I1/checklist")).toBe(1));
  });

  it("enabled=true 且 itemId 为空:仍不拉", () => {
    setup("", true);
    expect(apiMock).not.toHaveBeenCalled();
  });
});
