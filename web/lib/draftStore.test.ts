import { afterEach, describe, expect, it, vi } from "vitest";
import {
  DRAFT_TTL_MS,
  clearDraft,
  draftKey,
  readDraft,
  throttledDraftWriter,
  writeDraft,
} from "./draftStore";

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

describe("draftStore(spec 0386 / YPJ-633 S1)", () => {
  it("D1:写入后可读回;键按 scope+user+item 隔离", () => {
    writeDraft("comment", "u1", "i1", "草稿 A");
    writeDraft("comment", "u2", "i1", "草稿 B");
    writeDraft("description", "u1", "i1", "描述 C");
    expect(readDraft("comment", "u1", "i1")).toBe("草稿 A");
    expect(readDraft("comment", "u2", "i1")).toBe("草稿 B");
    expect(readDraft("description", "u1", "i1")).toBe("描述 C");
    expect(readDraft("comment", "u1", "i2")).toBeNull();
    expect(draftKey("comment", "u1", "i1")).toBe("yz-draft:comment:u1:i1");
  });

  it("D2:空文本/纯空白写入 = 删除", () => {
    writeDraft("comment", "u1", "i1", "有内容");
    writeDraft("comment", "u1", "i1", "   ");
    expect(readDraft("comment", "u1", "i1")).toBeNull();
    expect(localStorage.length).toBe(0);
  });

  it("D3:超过 7 天过期 → 读为 null 并顺手清理", () => {
    writeDraft("comment", "u1", "i1", "旧草稿", 1000);
    expect(readDraft("comment", "u1", "i1", 1000 + DRAFT_TTL_MS)).toBe(
      "旧草稿",
    );
    expect(
      readDraft("comment", "u1", "i1", 1000 + DRAFT_TTL_MS + 1),
    ).toBeNull();
    expect(localStorage.getItem(draftKey("comment", "u1", "i1"))).toBeNull();
  });

  it("D4:损坏的 JSON 视为无草稿并清理", () => {
    localStorage.setItem(draftKey("comment", "u1", "i1"), "{not json");
    expect(readDraft("comment", "u1", "i1")).toBeNull();
    expect(localStorage.getItem(draftKey("comment", "u1", "i1"))).toBeNull();
  });

  it("D5:未登录(userId 空)不落盘不读盘", () => {
    writeDraft("comment", "", "i1", "匿名草稿");
    expect(localStorage.length).toBe(0);
    expect(readDraft("comment", "", "i1")).toBeNull();
  });

  it("D6:节流——delay 内多次写合并为最后一次,flush 立即落盘", () => {
    vi.useFakeTimers();
    const w = throttledDraftWriter("comment", "u1", "i1", 500);
    w.write("a");
    w.write("ab");
    w.write("abc");
    expect(readDraft("comment", "u1", "i1")).toBeNull();
    vi.advanceTimersByTime(500);
    expect(readDraft("comment", "u1", "i1")).toBe("abc");

    w.write("abcd");
    w.flush();
    expect(readDraft("comment", "u1", "i1")).toBe("abcd");
  });

  it("D7:clearDraft 删除;cancel 丢弃未落盘的一次", () => {
    vi.useFakeTimers();
    const w = throttledDraftWriter("comment", "u1", "i1", 500);
    w.write("待落盘");
    w.cancel();
    vi.advanceTimersByTime(1000);
    expect(readDraft("comment", "u1", "i1")).toBeNull();

    writeDraft("comment", "u1", "i1", "已落盘");
    clearDraft("comment", "u1", "i1");
    expect(readDraft("comment", "u1", "i1")).toBeNull();
  });
});
