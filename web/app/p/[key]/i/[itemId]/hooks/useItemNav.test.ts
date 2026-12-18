import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { t } from "@/lib/texts";

import type { Item, Status } from "../types";
import { useItemNav, type NavBucket } from "./useItemNav";
import { PREFETCH_WAIT } from "./prefetch";

const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push }) }));

// YPJ-580 S3(spec 0344):nav 改吃聚合首屏,桶选择在服务端;客户端只做过滤/排序/prev-next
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

const statuses = [status("To Do"), status("In Progress"), status("Done")];

const setup = (opts: {
  item?: Item | null;
  itemId?: string;
  bucket?: NavBucket | typeof PREFETCH_WAIT;
  beforeNavigate?: () => Promise<void>;
}) => {
  const item =
    opts.item === undefined
      ? navItem(opts.itemId ?? "I1", "#1", "To Do")
      : opts.item;
  const bucket = opts.bucket ?? {
    source: "none" as const,
    items: [],
  };
  return renderHook(() =>
    useItemNav(
      item,
      opts.itemId ?? "I1",
      "P",
      statuses,
      opts.beforeNavigate,
      bucket,
    ),
  );
};

const board = (items: Item[]): NavBucket => ({ source: "board", items });

beforeEach(() => {
  push.mockReset();
  window.localStorage.clear();
});

describe("useItemNav", () => {
  it("item 为空不计算、nav 为 null", async () => {
    const { result } = setup({ item: null, bucket: board([]) });
    await Promise.resolve();
    expect(result.current.nav).toBeNull();
  });

  it("看板内:按状态列序 × boardOrder 排序求 prev/next", async () => {
    const { result } = setup({
      itemId: "I1",
      bucket: board([
        navItem("A", "#1", "To Do", { boardOrder: 1 }),
        navItem("B", "#2", "To Do", { boardOrder: 2 }),
        navItem("C", "#3", "In Progress"),
        navItem("I1", "#4", "To Do", { boardOrder: 3 }),
      ]),
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    // 列序 To Do(0) → In Progress(1):A,B,I1(列内 boardOrder 1,2,3) → C
    expect(result.current.nav).toEqual({
      prev: "#2",
      next: "#3",
      index: 2,
      total: 4,
    });
  });

  it("backlog 桶:API 序不重排", async () => {
    const { result } = setup({
      itemId: "I1",
      bucket: {
        source: "backlog",
        items: [navItem("I1", "#1", "Done"), navItem("B", "#2", "To Do")],
      },
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav).toEqual({
      prev: null,
      next: "#2",
      index: 0,
      total: 2,
    });
  });

  it("group 桶:同组页表格口径,API 序", async () => {
    const { result } = setup({
      itemId: "I1",
      bucket: {
        source: "group",
        groupId: "G1",
        items: [navItem("A", "#1", "To Do"), navItem("I1", "#2", "To Do")],
      },
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav).toEqual({
      prev: "#1",
      next: null,
      index: 1,
      total: 2,
    });
  });

  it("source=none(服务端全桶都不在) → nav=null", async () => {
    const { result } = setup({ bucket: { source: "none", items: [] } });
    await waitFor(() => expect(result.current.nav).toBeNull());
  });

  it("看板 assignee 过滤改变可见集(localStorage)", async () => {
    window.localStorage.setItem("yz.board.filter.P", JSON.stringify(["bob"]));
    const { result } = setup({
      itemId: "I1",
      bucket: board([
        navItem("A", "#1", "To Do", { boardOrder: 1, assignee: "alice" }),
        navItem("B", "#2", "To Do", { boardOrder: 2, assignee: "bob" }),
        navItem("I1", "#3", "To Do", { boardOrder: 3, assignee: "bob" }),
      ]),
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    expect(result.current.nav).toEqual({
      prev: "#2",
      next: null,
      index: 1,
      total: 2,
    });
  });

  it("Ctrl+←/→:命中则 router.push,边界给 navEdge 提示", async () => {
    const { result } = setup({
      itemId: "I1",
      bucket: board([
        navItem("B", "#2", "To Do", { boardOrder: 1 }),
        navItem("I1", "#3", "To Do", { boardOrder: 2 }),
      ]),
    });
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
    const order: string[] = [];
    const beforeNavigate = vi.fn(async () => {
      order.push("flush");
    });
    push.mockImplementation(() => order.push("push"));
    const { result } = setup({
      itemId: "I1",
      beforeNavigate,
      bucket: board([
        navItem("B", "#2", "To Do", { boardOrder: 1 }),
        navItem("I1", "#3", "To Do", { boardOrder: 2 }),
      ]),
    });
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
    const { result } = setup({
      itemId: "I1",
      bucket: board([
        navItem("B", "#10", "Unknown"),
        navItem("I1", "#2", "To Do"),
        navItem("A", "#1", "To Do"),
      ]),
    });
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
    const { result } = setup({
      itemId: "I1",
      bucket: board([
        navItem("I1", "#1", "To Do", { boardOrder: 1 }),
        navItem("B", "#2", "To Do", { boardOrder: 2 }),
      ]),
    });
    await waitFor(() => expect(result.current.nav).not.toBeNull());
    window.dispatchEvent(
      new KeyboardEvent("keydown", { key: "ArrowLeft", ctrlKey: true }),
    );
    await waitFor(() => expect(result.current.navEdge).toBe(t.item.navFirst));
  });

  it("聚合未到(PREFETCH_WAIT):按键不导航、不提示", async () => {
    const { result } = setup({ itemId: "I1", bucket: PREFETCH_WAIT });
    window.dispatchEvent(
      new KeyboardEvent("keydown", { key: "ArrowLeft", ctrlKey: true }),
    );
    expect(push).not.toHaveBeenCalled();
    expect(result.current.navEdge).toBeNull();
    expect(result.current.nav).toBeNull();
  });
});
