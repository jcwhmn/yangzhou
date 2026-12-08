import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";

import type { Item } from "../types";
import { useSubitems } from "./useSubitems";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

// 只关心父链字段,其余置空(类型对齐由生产代码保证)
const item = (
  id: string,
  parentItemId: string | null,
  over: Partial<Item> = {},
) =>
  ({
    itemId: id,
    parentItemId,
    number: id,
    title: `标题${id}`,
    ...over,
  }) as unknown as Item;

const setup = (opts?: {
  itemId?: string;
  title?: string;
  schedule?: { startDate: string; dueDate: string };
  allItems?: Item[]; // YPJ-384:命中判定源(首拉返回)
  parentSprintStatus?: string | null;
  estimate?: { value: string; unit: string } | null; // YPJ-255:必填项目顺势录入缺省预估
}) => {
  const setError = vi.fn();
  const clearSchedule = vi.fn();
  const reloadItem = vi.fn(async () => {});
  apiMock.mockResolvedValue(opts?.allItems ?? []);
  const hook = renderHook(() =>
    useSubitems(
      opts?.itemId ?? "I1",
      "P",
      opts?.title ?? "父",
      opts?.schedule ?? { startDate: "", dueDate: "" },
      clearSchedule,
      setError,
      reloadItem,
      opts?.parentSprintStatus ?? null,
      {
        subNumberNotFound: (n: string) => `未找到该编号的 item:${n}`,
        subAlreadyChild: "已在当前条目下",
      },
      opts?.estimate ?? null,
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

  // ---------- YPJ-384(spec 0260):编号直达关联 ----------

  it("编号非空 + 标题已填——编号优先,不新建零请求(拍板 C)", async () => {
    const { result } = setup({ allItems: [] });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    result.current.setNewSubTitle("草稿");
    await waitFor(() => expect(result.current.newSubTitle).toBe("草稿"));
    apiMock.mockClear();

    result.current.setNewSubNumber("9");
    await waitFor(() => expect(result.current.numberInput.state).toBe("ok"));
    await result.current.addSubitem();

    expect(apiMock).not.toHaveBeenCalled();
    await waitFor(() => expect(result.current.numberHint).not.toBeNull());
  });

  it("编号合法未命中——点击拒绝:numberHint + 零请求", async () => {
    const { result } = setup({ allItems: [] });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();

    result.current.setNewSubNumber("9");
    await waitFor(() => expect(result.current.numberInput.state).toBe("ok"));
    await waitFor(() => expect(result.current.allItems).toEqual([]));
    await result.current.addSubitem();
    await waitFor(() =>
      expect(result.current.numberHint).toBe("未找到该编号的 item:P-9"),
    );
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("编号命中无父——点击只发 PATCH 改挂,不新建", async () => {
    const { result } = setup({
      allItems: [item("S1", null, { number: "P-1" })],
    });
    result.current.setNewSubNumber("1");
    result.current.setNewSubNumber("1");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("S1"));
    apiMock.mockClear();

    await result.current.addSubitem();

    // PATCH + 关联后重拉列表
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith("/api/items/S1", {
        method: "PATCH",
        body: JSON.stringify({ parentItemId: "I1" }),
      }),
    );
    expect(apiMock).toHaveBeenCalledTimes(2);
    expect(apiMock).toHaveBeenCalledWith("/api/items/S1", {
      method: "PATCH",
      body: JSON.stringify({ parentItemId: "I1" }),
    });
  });

  it("编号命中已是当前条目直接子——零请求,inline 提示", async () => {
    const { result } = setup({
      allItems: [item("S1", "I1", { number: "P-1" })],
    });
    result.current.setNewSubNumber("1");
    result.current.setNewSubNumber("1");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("S1"));
    apiMock.mockClear();

    await result.current.addSubitem();

    expect(apiMock).not.toHaveBeenCalled();
    await waitFor(() =>
      expect(result.current.numberHint).toBe("已在当前条目下"),
    );
  });

  it("confirmDetach:DELETE /items/{id}/parent → 重拉子条目与详情(YPJ-407)", async () => {
    const { result, reloadItem } = setup({
      allItems: [item("S1", "I1", { number: "P-1" })],
    });
    await waitFor(() => expect(result.current.subitems).toHaveLength(1));
    apiMock.mockClear();

    result.current.setDetachTarget(item("S1", "I1", { number: "P-1" }));
    await waitFor(() => expect(result.current.detachTarget).not.toBeNull());
    await result.current.confirmDetach();

    expect(apiMock).toHaveBeenCalledWith("/api/items/S1/parent", {
      method: "DELETE",
    });
    expect(reloadItem).toHaveBeenCalled();
    await waitFor(() => expect(result.current.detachTarget).toBeNull());
  });

  it("confirmDetach 失败 setError;无目标时零请求", async () => {
    const { result, setError } = setup();
    apiMock.mockClear();
    await result.current.confirmDetach();
    expect(apiMock).not.toHaveBeenCalled();

    result.current.setDetachTarget(item("S1", "I1"));
    await waitFor(() => expect(result.current.detachTarget).not.toBeNull());
    apiMock.mockRejectedValueOnce(new Error("boom"));
    await result.current.confirmDetach();
    expect(setError).toHaveBeenCalledWith("boom");
  });

  it("编号命中已挂别父——先置 parentMoveTarget,确认后才 PATCH", async () => {
    const { result } = setup({
      allItems: [item("S1", "OTHER", { number: "P-1" })],
    });
    result.current.setNewSubNumber("1");
    result.current.setNewSubNumber("1");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("S1"));
    apiMock.mockClear();

    await result.current.addSubitem();
    await waitFor(() =>
      expect(result.current.parentMoveTarget?.itemId).toBe("S1"),
    );
    expect(apiMock).not.toHaveBeenCalled(); // 弹窗待确认

    await result.current.confirmParentMove();
    expect(apiMock).toHaveBeenCalledWith("/api/items/S1", {
      method: "PATCH",
      body: JSON.stringify({ parentItemId: "I1" }),
    });
  });

  it("命中自身——addSubitem 兑底不发请求(按钮禁用是前端第一道)", async () => {
    const { result } = setup({
      itemId: "S1",
      allItems: [item("S1", null, { number: "P-1" })],
    });
    result.current.setNewSubNumber("1");
    result.current.setNewSubNumber("1");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("S1"));
    apiMock.mockClear();

    await result.current.addSubitem();
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("新建子 POST 不带 sprintId(组籍由后端按父派生)", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();

    result.current.setNewSubTitle("子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("子"));
    await result.current.addSubitem();

    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({ title: "子", parentItemId: "I1" }),
    });
  });

  it("必填预估项目——新建子顺势录入缺省预估(YPJ-255 约定,不挡)", async () => {
    const { result } = setup({
      estimate: { value: "3", unit: "day" },
    });
    await waitFor(() => expect(result.current.subitems).toEqual([]));
    apiMock.mockClear();

    result.current.setNewSubTitle("子");
    await waitFor(() => expect(result.current.newSubTitle).toBe("子"));
    await result.current.addSubitem();

    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/items", {
      method: "POST",
      body: JSON.stringify({
        title: "子",
        parentItemId: "I1",
        estimateValue: "3",
        estimateUnit: "day",
      }),
    });
  });

  it("numberHitAncestor——祖先/根为 true,兄弟/无父子为 false", async () => {
    const { result } = setup({
      allItems: [
        item("ROOT", null, { number: "P-1" }),
        item("ANC", "ROOT", { number: "P-2" }),
        item("I1", "ANC", { number: "P-3" }),
        item("SIB", "I1", { number: "P-4" }),
        item("FREE", null, { number: "P-5" }),
      ],
    });
    await waitFor(() => expect(result.current.allItems).toHaveLength(5));

    result.current.setNewSubNumber("2");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("ANC"));
    expect(result.current.numberHitAncestor).toBe(true);

    result.current.setNewSubNumber("1");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("ROOT"));
    expect(result.current.numberHitAncestor).toBe(true);

    result.current.setNewSubNumber("4");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("SIB"));
    expect(result.current.numberHitAncestor).toBe(false);

    result.current.setNewSubNumber("5");
    await waitFor(() => expect(result.current.numberHit?.itemId).toBe("FREE"));
    expect(result.current.numberHitAncestor).toBe(false);
  });

  it("parentGroupFinal = completed/cancelled;否则 false", async () => {
    const done = setup({ parentSprintStatus: "completed" });
    expect(done.result.current.parentGroupFinal).toBe(true);
    const cancelled = setup({ parentSprintStatus: "cancelled" });
    expect(cancelled.result.current.parentGroupFinal).toBe(true);
    const active = setup({ parentSprintStatus: "active" });
    expect(active.result.current.parentGroupFinal).toBe(false);
    const none = setup({ parentSprintStatus: null });
    expect(none.result.current.parentGroupFinal).toBe(false);
  });
});
