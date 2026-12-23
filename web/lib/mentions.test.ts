import { beforeEach, describe, expect, it, vi } from "vitest";

import {
  clearMentionCache,
  collectMentionIds,
  MENTION_UNKNOWN,
  parseMentions,
  resolveMentions,
} from "./mentions";

const ID_A = "11111111-1111-1111-1111-111111111111";
const ID_B = "22222222-2222-2222-2222-222222222222";

/** spec 0400(YPJ-619)S2:`@{uuid}` 切段/收集/批量解析缓存。 */
describe("parseMentions", () => {
  it("纯文本无提及 → 单文本段(不误伤)", () => {
    expect(parseMentions("@老二 普通文字")).toEqual([
      { kind: "text", value: "@老二 普通文字" },
    ]);
  });

  it("提及切段,段序保持", () => {
    expect(parseMentions(`hi @{${ID_A}} 与 @{${ID_B}}。`)).toEqual([
      { kind: "text", value: "hi " },
      { kind: "mention", id: ID_A },
      { kind: "text", value: " 与 " },
      { kind: "mention", id: ID_B },
      { kind: "text", value: "。" },
    ]);
  });

  it("非法形态(短 id / 非 hex / 大括号不闭合)按纯文本", () => {
    const text = "@{123} @{zzzzzzzz-1111-1111-1111-111111111111} @{xx}";
    expect(parseMentions(text)).toEqual([{ kind: "text", value: text }]);
  });
});

describe("collectMentionIds", () => {
  it("去重保序", () => {
    expect(collectMentionIds(`@{${ID_B}} @{${ID_A}} @{${ID_B}}`)).toEqual([
      ID_B,
      ID_A,
    ]);
  });
});

describe("resolveMentions", () => {
  beforeEach(() => {
    clearMentionCache();
  });

  it("批量请求未覆盖的 id,命中进 Map", async () => {
    const fetcher = vi.fn().mockResolvedValue({ [ID_A]: "老二" });
    expect(await resolveMentions([ID_A], fetcher)).toEqual(
      new Map([[ID_A, "老二"]]),
    );
    expect(fetcher).toHaveBeenCalledWith([ID_A]);
  });

  it("缓存命中不再发请求;未知 id 落 misses 不重试", async () => {
    const fetcher = vi
      .fn()
      .mockResolvedValueOnce({ [ID_A]: "老二" })
      .mockResolvedValueOnce({});
    await resolveMentions([ID_A], fetcher);
    expect(await resolveMentions([ID_A], fetcher)).toEqual(
      new Map([[ID_A, "老二"]]),
    );
    expect(await resolveMentions([ID_B], fetcher)).toEqual(
      new Map([[ID_A, "老二"]]),
    );
    expect(fetcher).toHaveBeenCalledTimes(2);
    expect(fetcher).toHaveBeenLastCalledWith([ID_B]);
  });

  it("请求失败按未解析处理,不落 misses 下次重试", async () => {
    const fetcher = vi
      .fn()
      .mockRejectedValueOnce(new Error("network"))
      .mockResolvedValueOnce({ [ID_A]: "老二" });
    expect(await resolveMentions([ID_A], fetcher)).toEqual(new Map());
    expect(await resolveMentions([ID_A], fetcher)).toEqual(
      new Map([[ID_A, "老二"]]),
    );
  });

  it("未知成员回落文案与后端同文", () => {
    expect(MENTION_UNKNOWN).toBe("未知成员");
  });
});
