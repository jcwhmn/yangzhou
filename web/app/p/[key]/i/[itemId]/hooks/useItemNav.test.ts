import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";
import { t } from "@/lib/texts";

import type { Item, SprintLite, Status } from "../types";
import { useItemNav } from "./useItemNav";

const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push }) }));
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const navItem = (
  id: string,
  number: string,
  status: string,
  extra: {
    boardOrder?: number | null;
    assignee?: string | null;
    blocked?: boolean;
  } = {},
) =>
  ({
    itemId: id,
    number,
    status,
    boardOrder: extra.boardOrder ?? null,
    assignee: extra.assignee ?? null,
    blocked: extra.blocked ?? false,
  }) as unknown as Item;

const status = (name: string): Status => ({
  statusId: `s-${name}`,
  name,
  statusType: "ACTIVE",
  position: 0,
  requireCloseReason: false,
});

const sprint = (id: string, statusName = "active"): SprintLite => ({
  sprintId: id,
  name: id,
  status: statusName,
});

const statuses = [status("To Do"), status("In Progress"), status("Done")];

const setup = (opts: {
  item?: Item | null;
  itemId?: string;
  sprints?: SprintLite[];
  beforeNavigate?: () => Promise<void>;
}) => {
  const hook = renderHook(() =>
    useItemNav(
      opts.item === undefined
        ? navItem(opts.itemId ?? "I1", "#1", "To Do")
        : opts.item,
      opts.itemId ?? "I1",
      "P",
      opts.sprints ?? [],
      statuses,
      opts.beforeNavigate,
    ),
  );
  return hook;
};

beforeEach(() => {
  apiMock.mockReset();
  push.mockReset();
  window.localStorage.clear();
  apiMock.mockResolvedValue({ items: [] });
});

describe("useItemNav", () => {
  it("item 为空不拉数据、nav 为 null", async () => {
    const { result } = setup({ item: null });
    await Promise.resolve();
    expect(apiMock).not.toHaveBeenCalled();
    expect(result.current.nav).toBeNull();
  });

  it("看板内:按状态列序 × boardOrder 排序求 prev/next", async () => {
    apiMock.mockResolvedValue({
      items: [
        navItem("A", "#1", "To Do", { boardOrder: 1 }),
        navItem("B", "#2", "To Do", { boardOrder: 2 }),
        navItem("C", "#3", "In Progress"),
        navItem("I1", "#4", "To Do", { boardOrder: 3 }),
      ],
    });
    const { result } = setup({ itemId: "I1" });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    // 列序 To Do(0) → In Progress(1):A,B,I1(列内 boardOrder 1,2,3) → C
    expect(result.current.nav).toEqual({
      prev: "#2",
      next: "#3",
      index: 2,
      total: 4,
    });
  });

  it("看板无此 item → backlog(API 序);都不在 → planned 组内命中", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/board"))
        return { items: [navItem("X", "#9", "To Do")] };
      if (url.endsWith("/backlog"))
        return [navItem("I1", "#1", "To Do"), navItem("B", "#2", "To Do")];
      return [];
    });
    const { result } = setup({});
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav).toEqual({
      prev: null,
      next: "#2",
      index: 0,
      total: 2,
    });
  });

  it("planned 组内命中(跳过 completed 组)", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/board")) return { items: [] };
      if (url.endsWith("/backlog")) return [];
      if (url.includes("/groups/G1/items"))
        return [navItem("A", "#1", "To Do"), navItem("I1", "#2", "To Do")];
      return [];
    });
    const { result } = setup({
      sprints: [sprint("G0", "completed"), sprint("G1", "active")],
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav?.index).toBe(1);
    expect(result.current.nav?.total).toBe(2);
    expect(
      apiMock.mock.calls.some(([u]) => u.includes("/groups/G0/items")),
    ).toBe(false);
  });

  it("全桶都不在 → nav=null", async () => {
    apiMock.mockImplementation(async (url) => {
      if (url.endsWith("/board")) return { items: [] };
      if (url.endsWith("/backlog")) return [navItem("B", "#2", "To Do")];
      return [];
    });
    const { result } = setup({ sprints: [] });
    await waitFor(() => expect(apiMock).toHaveBeenCalled());
    expect(result.current.nav).toBeNull();
  });

  it("看板 assignee 过滤改变可见集(localStorage)", async () => {
    window.localStorage.setItem("yz.board.filter.P", JSON.stringify(["bob"]));
    apiMock.mockResolvedValue({
      items: [
        navItem("A", "#1", "To Do", { boardOrder: 1, assignee: "alice" }),
        navItem("B", "#2", "To Do", { boardOrder: 2, assignee: "bob" }),
        navItem("I1", "#3", "To Do", { boardOrder: 3, assignee: "bob" }),
      ],
    });
    const { result } = setup({ itemId: "I1" });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav).toEqual({
      prev: "#2",
      next: null,
      index: 1,
      total: 2,
    });
  });

  it("Ctrl+←/→:命中则 router.push,边界给 navEdge 提示", async () => {
    apiMock.mockResolvedValue({
      items: [
        navItem("B", "#2", "To Do", { boardOrder: 1 }),
        navItem("I1", "#3", "To Do", { boardOrder: 2 }),
      ],
    });
    const { result } = setup({ itemId: "I1" });
    await waitFor(() => expect(result.current.nav).not.toBeNull());

    const fire = (key: string, target?: HTMLElement) => {
      const e = new KeyboardEvent("keydown", {
        key,
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      });
      (target ?? window).dispatchEvent(e);
      return e;
    };

    fire("ArrowLeft");
    await waitFor(() => expect(push).toHaveBeenCalledWith("/p/P/i/#2"));

    fire("ArrowRight");
    await waitFor(() => expect(result.current.navEdge).toBe(t.item.navLast));

    // 非 ctrl / 其它键 / 输入框聚焦 → 拦截不算命中
    push.mockClear();
    const plain = new KeyboardEvent("keydown", {
      key: "ArrowLeft",
      bubbles: true,
    });
    window.dispatchEvent(plain);
    expect(push).not.toHaveBeenCalled(); // 无 ctrl 不导航

    push.mockClear();
    const input = document.createElement("input");
    document.body.appendChild(input);
    const inInput = fire("ArrowLeft", input);
    expect(push).not.toHaveBeenCalled();
    expect(inInput.defaultPrevented).toBe(false);
    document.body.removeChild(input);
  });

  it("spec 0279:传 beforeNavigate 则先 await 交草稿再 push", async () => {
    apiMock.mockResolvedValue({
      items: [
        navItem("B", "#2", "To Do", { boardOrder: 1 }),
        navItem("I1", "#3", "To Do", { boardOrder: 2 }),
      ],
    });
    const order: string[] = [];
    const beforeNavigate = vi.fn(async () => {
      order.push("flush");
    });
    push.mockImplementation(() => order.push("push"));
    const { result } = setup({ itemId: "I1", beforeNavigate });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    window.dispatchEvent(
      new KeyboardEvent("keydown", {
        key: "ArrowLeft",
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      }),
    );
    await waitFor(() => expect(push).toHaveBeenCalledWith("/p/P/i/#2"));
    expect(beforeNavigate).toHaveBeenCalledTimes(1);
    expect(order).toEqual(["flush", "push"]); // 显式保存序:flush 落盘后才导航
  });

  it("boardOrder 为空 / 状态不在 workflow:回退数字序与末位列", async () => {
    apiMock.mockResolvedValue({
      items: [
        navItem("B", "#10", "Unknown"),
        navItem("I1", "#2", "To Do"),
        navItem("A", "#1", "To Do"),
      ],
    });
    const { result } = setup({ itemId: "I1" });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    // To Do 列(0)内数字序 A(#1) → I1(#2);Unknown 状态 rank=MAX 排最后
    expect(result.current.nav).toEqual({
      prev: "#1",
      next: "#10",
      index: 1,
      total: 3,
    });
  });

  it("首条再左 → navFirst 提示", async () => {
    apiMock.mockResolvedValue({
      items: [
        navItem("I1", "#1", "To Do", { boardOrder: 1 }),
        navItem("B", "#2", "To Do", { boardOrder: 2 }),
      ],
    });
    const { result } = setup({ itemId: "I1" });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    window.dispatchEvent(
      new KeyboardEvent("keydown", { key: "ArrowLeft", ctrlKey: true }),
    );
    await waitFor(() => expect(result.current.navEdge).toBe(t.item.navFirst));
  });

  it("nav 未就绪时按键不导航、不提示", async () => {
    apiMock.mockImplementation(() => new Promise(() => {}) as never);
    const { result } = setup({ itemId: "I1" });
    window.dispatchEvent(
      new KeyboardEvent("keydown", { key: "ArrowLeft", ctrlKey: true }),
    );
    expect(push).not.toHaveBeenCalled();
    expect(result.current.navEdge).toBeNull();
  });

  it("卸载后慢响应不写状态", async () => {
    let resolve!: (v: { items: Item[] }) => void;
    apiMock.mockImplementation(
      () => new Promise((r) => (resolve = r as never)) as never,
    );
    const { result, unmount } = setup({ itemId: "I1" });
    unmount();
    resolve({ items: [navItem("I1", "#1", "To Do")] });
    await Promise.resolve();
    expect(result.current.nav).toBeNull();
  });
});
