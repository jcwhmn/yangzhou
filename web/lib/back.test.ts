import { describe, expect, it } from "vitest";

import { resolveBack } from "./back";
import { t } from "./texts";

const KEY = "YPJ";

describe("resolveBack(详情页返回目标,YPJ-31 白名单)", () => {
  it("null → 兜底看板", () => {
    expect(resolveBack(null, KEY)).toEqual({
      href: `/p/${KEY}`,
      label: t.item.back,
    });
  });

  it("空串 → 兜底看板", () => {
    expect(resolveBack("", KEY)).toEqual({
      href: `/p/${KEY}`,
      label: t.item.back,
    });
  });

  it("不在白名单的 token → 兜底", () => {
    expect(resolveBack("dashboard", KEY).href).toBe(`/p/${KEY}`);
  });

  it("大小写敏感:SEARCH 不命中白名单 → 兜底", () => {
    expect(resolveBack("SEARCH", KEY).href).toBe(`/p/${KEY}`);
  });

  it("路径穿越 ../x → 兜底", () => {
    expect(resolveBack("../x", KEY)).toEqual({
      href: `/p/${KEY}`,
      label: t.item.back,
    });
  });

  it("协议相对 URL //evil.com → 兜底(防开放跳转)", () => {
    expect(resolveBack("//evil.com", KEY).href).toBe(`/p/${KEY}`);
  });

  it("带协议 javascript:alert(1) → 兜底", () => {
    expect(resolveBack("javascript:alert(1)", KEY).href).toBe(`/p/${KEY}`);
  });

  it("search → 全局搜索页(不带项目前缀)", () => {
    expect(resolveBack("search", KEY)).toEqual({
      href: "/search",
      label: t.item.backTo.search,
    });
  });

  it("backlog → 项目 backlog", () => {
    expect(resolveBack("backlog", KEY)).toEqual({
      href: `/p/${KEY}/backlog`,
      label: t.item.backTo.backlog,
    });
  });

  it("table → 项目表格", () => {
    expect(resolveBack("table", KEY)).toEqual({
      href: `/p/${KEY}/table`,
      label: t.item.backTo.table,
    });
  });

  it("gantt → 项目甘特图", () => {
    expect(resolveBack("gantt", KEY)).toEqual({
      href: `/p/${KEY}/gantt`,
      label: t.item.backTo.gantt,
    });
  });

  it("calendar → 项目日历", () => {
    expect(resolveBack("calendar", KEY)).toEqual({
      href: `/p/${KEY}/calendar`,
      label: t.item.backTo.calendar,
    });
  });

  it("sprint-<id> → 剥前缀拼 sprint 详情", () => {
    expect(resolveBack("sprint-abc-1", KEY)).toEqual({
      href: `/p/${KEY}/sprint/abc-1`,
      label: t.item.backTo.sprint,
    });
  });

  it("sprint- 空 id(正则 {1,64} 下界)→ 兜底", () => {
    expect(resolveBack("sprint-", KEY).href).toBe(`/p/${KEY}`);
  });

  it("sprint- 后 64 字符(上界)→ 命中", () => {
    const id = "a".repeat(64);
    expect(resolveBack(`sprint-${id}`, KEY).href).toBe(
      `/p/${KEY}/sprint/${id}`,
    );
  });

  it("sprint- 后 65 字符(越界)→ 兜底", () => {
    const id = "a".repeat(65);
    expect(resolveBack(`sprint-${id}`, KEY).href).toBe(`/p/${KEY}`);
  });
});
