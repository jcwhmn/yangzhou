import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { Item } from "../types";
import { useSubitems } from "./useSubitems";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

// 只关心父链字段,其余置空(类型对齐由生产代码保证)
const item = (id: string, parentItemId: string | null) =>
  ({ itemId: id, parentItemId }) as unknown as Item;

const setup = (opts?: {
  itemId?: string;
  title?: string;
  schedule?: { startDate: string; dueDate: string };
}) => {
  const setError = vi.fn();
  const clearSchedule = vi.fn();
  const reloadItem = vi.fn(async () => {});
  const hook = renderHook(() =>
    useSubitems(
      opts?.itemId ?? "I1",
      "P",
      opts?.title ?? "父",
      opts?.schedule ?? { startDate: "", dueDate: "" },
      clearSchedule,
      setError,
      reloadItem,
    ),
  );
  return { ...hook, setError, clearSchedule, reloadItem };
};

beforeEach(() => {
  apiMock.mockReset();
  apiMock.mockResolvedValue([]);
});

describe("useSubitems", () => {
  it("itemId 为空:loadSubitems 早退不发请求", async () => {
    const { result } = setup({ itemId: "" });
    await result.current.loadSubitems();
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("首拉按 parentItemId 过滤;失败静默", async () => {
    apiMock.mockResolvedValueOnce([
      item("S1", "I1"),
      item("S2", "OTHER"),
      item("S3", "I1"),
    ]);
    const { result } = setup();
    await waitFor(() => expect(result.current.subitems).toHaveLength(2));
    expect(result.current.subitems?.map((s) => s.itemId)).toEqual(["S1", "S3"]);

    apiMock.mockRejectedValueOnce(new Error("boom"));
    await result.current.loadSubitems();
    expect(result.current.subitems).toHaveLength(2); // 静默保旧值
  });

  it("timelineLocked = 有子", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    expect(result.current.timelineLocked).toBe(false);

    apiMock.mockResolvedValueOnce([item("S1", "I1")]);
    await result.current.loadSubitems();
    await waitFor(() => expect(result.current.timelineLocked).toBe(true));
  });

  it("addSubitem:空白不建;无子且有排期 → 弹策略;有子 → 直接建", async () => {
    const withSchedule = setup({
      schedule: { startDate: "2026-12-02", dueDate: "2026-12-03" },
    });
    await waitFor(() =>
      expect(withSchedule.result.current.subitems).toEqual([]),
    );
    apiMock.mockClear(); // 首拉已消耗一次

    await withSchedule.result.current.addSubitem();
    expect(apiMock).not.toHaveBeenCalled();

    withSchedule.result.current.setNewSubTitle("子A");
    await waitFor(() =>
      expect(withSchedule.result.current.newSubTitle).toBe("子A"),
    );
    await withSchedule.result.current.addSubitem();
    await waitFor(() =>
      expect(withSchedule.result.current.subPolicyDialog).toBe(true),
    );
    expect(apiMock).not.toHaveBeenCalled(); // 弹窗待选,尚未创建

    // 已有子 → 直接建,不再弹
    const withChild = setup({
      schedule: { startDate: "2026-12-02", dueDate: "2026-12-03" },
    });
    apiMock.mockResolvedValue([item("S1", "I1")]);
    await withChild.result.current.loadSubitems();
    await waitFor(() =>
      expect(withChild.result.current.timelineLocked).toBe(true),
    );
    apiMock.mockClear();
    withChild.result.current.setNewSubTitle("子B");
    await waitFor(() =>
      expect(withChild.result.current.newSubTitle).toBe("子B"),
    );
    await withChild.result.current.addSubitem();

    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({ title: "子B", parentItemId: "I1" }),
    });
    expect(withChild.result.current.subPolicyDialog).toBe(false);
  });

  it("列表未就绪(subitems=null)也无子判定安全;只有 dueDate 也算有排期", async () => {
    apiMock.mockImplementation(
      (() => new Promise(() => {})) as never, // 首拉悬挂 → subitems 保持 null
    );
    const { result } = setup({
      schedule: { startDate: "", dueDate: "2026-12-03" },
    });
    result.current.setNewSubTitle("子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("子"));
    await result.current.addSubitem();
    await waitFor(() => expect(result.current.subPolicyDialog).toBe(true));
  });

  it("createSubitem 失败 setError、输入保留", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(result.current.subitems).toEqual([]));

    apiMock.mockRejectedValueOnce(new Error("建不了"));
    result.current.setNewSubTitle("子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("子"));
    await result.current.addSubitem();

    expect(setError).toHaveBeenCalledWith("建不了");
    expect(result.current.newSubTitle).toBe("子");
  });

  it("addSubitemWithPolicy(migrate):建原排期子 → PATCH 日期 → 清父排期 → 建子 → reloadItem", async () => {
    const { result, clearSchedule, reloadItem } = setup({
      title: "父",
      schedule: { startDate: "2026-12-02T09:00", dueDate: "2026-12-03T18:00" },
    });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();
    apiMock.mockImplementation(async (url, init) => {
      if (url === "/api/projects/P/items" && init?.method === "POST")
        return { itemId: "LEGACY" };
      if (url === "/api/items/LEGACY") return undefined;
      if (url === "/api/items/I1") return undefined;
      return [];
    });

    result.current.setNewSubTitle("新子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("新子"));
    await result.current.addSubitemWithPolicy("migrate");

    expect(apiMock).toHaveBeenNthCalledWith(1, "/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({ title: "父·原排期", parentItemId: "I1" }),
    });
    expect(apiMock).toHaveBeenNthCalledWith(2, "/api/items/LEGACY", {
      method: "PATCH",
      body: JSON.stringify({
        startDate: "2026-12-02T09:00",
        dueDate: "2026-12-03T18:00",
      }),
    });
    expect(apiMock).toHaveBeenNthCalledWith(3, "/api/items/I1", {
      method: "PATCH",
      body: JSON.stringify({ startDate: "", dueDate: "" }),
    });
    expect(clearSchedule).toHaveBeenCalledTimes(1);
    expect(reloadItem).toHaveBeenCalledTimes(1);
    // 最后一步才是新子创建(第 4 次调用)
    expect(apiMock).toHaveBeenNthCalledWith(4, "/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({ title: "新子", parentItemId: "I1" }),
    });
    expect(result.current.subPolicyDialog).toBe(false);
    await waitFor(() => expect(result.current.newSubTitle).toBe(""));
  });

  it("addSubitemWithPolicy(ignore):不建原排期子,只清父排期并建新子", async () => {
    const { result, clearSchedule } = setup({
      schedule: { startDate: "2026-12-02", dueDate: "2026-12-03" },
    });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();
    result.current.setNewSubTitle("新子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("新子"));
    await result.current.addSubitemWithPolicy("ignore");

    expect(apiMock).not.toHaveBeenCalledWith(
      "/api/items/LEGACY",
      expect.anything(),
    );
    expect(clearSchedule).toHaveBeenCalledTimes(1);
    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({ title: "新子", parentItemId: "I1" }),
    });
  });

  it("addSubitemWithPolicy:标题为空只关弹窗", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();
    await result.current.addSubitemWithPolicy("migrate");
    expect(apiMock).not.toHaveBeenCalled();
    expect(result.current.subPolicyDialog).toBe(false);
  });

  it("addSubitemWithPolicy 失败 setError", async () => {
    const { result, setError } = setup({
      schedule: { startDate: "2026-12-02", dueDate: "2026-12-03" },
    });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();
    apiMock.mockRejectedValueOnce(new Error("失败了"));
    result.current.setNewSubTitle("子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("子"));
    await result.current.addSubitemWithPolicy("ignore");
    expect(setError).toHaveBeenCalledWith("失败了");
  });
});
