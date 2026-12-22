import { beforeEach, describe, expect, it, vi } from "vitest";

import {
  clearItemRefCache,
  collectRefKeys,
  parseItemRefs,
  resolveItemRefs,
  type ResolvedItemRef,
} from "./itemRefs";

const row = (key: string): ResolvedItemRef => ({
  key,
  itemId: `id-${key}`,
  projectKey: key.split("-")[0],
  title: `标题 ${key}`,
  status: "To Do",
});

/** spec 0395(YPJ-620):引用切段/收集/批量解析缓存。 */
describe("parseItemRefs", () => {
  it("纯文本无引用 → 单文本段", () => {
    expect(parseItemRefs("普通文字")).toEqual([
      { kind: "text", value: "普通文字" },
    ]);
  });

  it("多个引用切段,段序保持", () => {
    expect(parseItemRefs("见 YPJ-1 与 ABC-22。")).toEqual([
      { kind: "text", value: "见 " },
      { kind: "ref", key: "YPJ-1" },
      { kind: "text", value: " 与 " },
      { kind: "ref", key: "ABC-22" },
      { kind: "text", value: "。" },
    ]);
  });

  it("小写/词内连字符/0 编号不识别", () => {
    expect(parseItemRefs("ypj-1 A-B-1 YPJ-007 ABC-DEF")).toEqual([
      { kind: "text", value: "ypj-1 A-B-1 YPJ-007 ABC-DEF" },
    ]);
  });

  it("紧邻字母数字不吞(URL/代码前缀)", () => {
    expect(parseItemRefs("xYPJ-1")).toEqual([
      { kind: "text", value: "xYPJ-1" },
    ]);
    expect(parseItemRefs("YPJ-1x")).toEqual([
      { kind: "text", value: "YPJ-1x" },
    ]);
  });
});

describe("collectRefKeys", () => {
  it("去重保序", () => {
    expect(collectRefKeys("YPJ-2 YPJ-1 YPJ-2")).toEqual(["YPJ-2", "YPJ-1"]);
  });
});

describe("resolveItemRefs", () => {
  beforeEach(() => {
    clearItemRefCache();
  });

  it("一次请求解全部未缓存键,命中入缓存", async () => {
    const fetcher = vi.fn(async (keys: string[]) => keys.map(row));

    const out = await resolveItemRefs(["YPJ-1", "YPJ-2"], fetcher);

    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(fetcher).toHaveBeenCalledWith(["YPJ-1", "YPJ-2"]);
    expect(out.get("YPJ-1")?.title).toBe("标题 YPJ-1");
  });

  it("重复调用只请求未缓存键;未命中键不再重问", async () => {
    const fetcher = vi
      .fn<(k: string[]) => Promise<ResolvedItemRef[]>>()
      .mockResolvedValueOnce([row("YPJ-1")]);

    await resolveItemRefs(["YPJ-1", "YPJ-9"], fetcher); // YPJ-9 未命中
    const out = await resolveItemRefs(["YPJ-1", "YPJ-9"], fetcher);

    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(out.has("YPJ-9")).toBe(false);
  });

  it("请求失败 → 不缓存未命中,可重试", async () => {
    const fetcher = vi
      .fn<(k: string[]) => Promise<ResolvedItemRef[]>>()
      .mockRejectedValueOnce(new Error("net"))
      .mockResolvedValueOnce([row("YPJ-1")]);

    expect((await resolveItemRefs(["YPJ-1"], fetcher)).size).toBe(0);
    const out = await resolveItemRefs(["YPJ-1"], fetcher);

    expect(fetcher).toHaveBeenCalledTimes(2);
    expect(out.get("YPJ-1")?.key).toBe("YPJ-1");
  });
});
