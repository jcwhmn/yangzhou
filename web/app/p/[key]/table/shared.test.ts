import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
  COLUMN_DEFS,
  compareField,
  DEFAULT_COL_ORDER,
  DEFAULT_SORTS,
  EMPTY_FILTERS,
  matches,
  normalizeOrder,
  PAGE_SIZES,
  readPageSize,
  readQuery,
  readSelectedView,
  readSorts,
  type Item,
} from "./shared";

// Item 22 个必填字段,逐个手写太吵
const row = (p: Partial<Item>): Item => ({
  itemId: "i1",
  number: "YPJ-1",
  title: "t",
  status: "待办",
  assignee: null,
  feasSignal: null,
  startDate: null,
  dueDate: null,
  overdue: false,
  dueSoon: false,
  priority: null,
  estimateValue: null,
  estimateUnit: null,
  blocked: false,
  sprintName: null,
  closeReason: null,
  totalMinutes: 0,
  attributes: [],
  ...p,
});

const sign = (n: number) => (n < 0 ? -1 : n > 0 ? 1 : 0);
const cmp = (f: string, a: Item, b: Item, desc = false) =>
  compareField(f, a, b, desc);

describe("compareField:null 规则(恒排末,不随方向翻转)", () => {
  it("两边都 null → 0", () => {
    expect(cmp("assignee", row({}), row({}))).toBe(0);
  });

  it("a 为 null → a 排后(+1)", () => {
    expect(cmp("assignee", row({}), row({ assignee: "小王" }))).toBe(1);
  });

  it("b 为 null → b 排后(-1)", () => {
    expect(cmp("assignee", row({ assignee: "小王" }), row({}))).toBe(-1);
  });

  it("desc 不翻转 null 位置", () => {
    expect(cmp("assignee", row({}), row({ assignee: "小王" }), true)).toBe(1);
    expect(cmp("assignee", row({ assignee: "小王" }), row({}), true)).toBe(-1);
  });

  it("两 null 在 desc 下仍 0", () => {
    expect(cmp("sprint", row({}), row({}), true)).toBe(0);
  });
});

describe("compareField:number 自然序(YPJ-123)", () => {
  it("YPJ-2 排在 YPJ-10 前(字典序会反)", () => {
    expect(
      cmp("number", row({ number: "YPJ-2" }), row({ number: "YPJ-10" })),
    ).toBeLessThan(0);
    expect(
      cmp("number", row({ number: "YPJ-10" }), row({ number: "YPJ-2" })),
    ).toBeGreaterThan(0);
  });

  it("相同编号 → 0", () => {
    expect(
      cmp("number", row({ number: "YPJ-9" }), row({ number: "YPJ-9" })),
    ).toBe(0);
  });

  it("尾数字按数值比较", () => {
    expect(
      cmp("number", row({ number: "YPJ-9" }), row({ number: "YPJ-10" })),
    ).toBeLessThan(0);
    expect(
      cmp("number", row({ number: "YPJ-100" }), row({ number: "YPJ-99" })),
    ).toBeGreaterThan(0);
  });

  it("desc 翻转", () => {
    expect(
      cmp("number", row({ number: "YPJ-2" }), row({ number: "YPJ-10" }), true),
    ).toBeGreaterThan(0);
  });
});

describe("compareField:语义 rank(priority / feasSignal)", () => {
  it("priority P0<P1<P2<P3", () => {
    const p = (v: string) => row({ priority: v });
    expect(cmp("priority", p("P0"), p("P1"))).toBeLessThan(0);
    expect(cmp("priority", p("P2"), p("P3"))).toBeLessThan(0);
    expect(cmp("priority", p("P2"), p("P2"))).toBe(0);
  });

  it("priority 未知值落尾(rank 9)", () => {
    expect(
      cmp("priority", row({ priority: "P9" }), row({ priority: "P0" })),
    ).toBeGreaterThan(0);
    expect(
      cmp("priority", row({ priority: "P1" }), row({ priority: "P9" })),
    ).toBeLessThan(0);
  });

  it("feasSignal GREEN<YELLOW<RED", () => {
    const f = (v: "GREEN" | "YELLOW" | "RED") => row({ feasSignal: v });
    expect(cmp("feasSignal", f("GREEN"), f("YELLOW"))).toBeLessThan(0);
    expect(cmp("feasSignal", f("YELLOW"), f("RED"))).toBeLessThan(0);
    expect(cmp("feasSignal", f("RED"), f("GREEN"))).toBeGreaterThan(0);
  });

  it("rank 列 desc 翻转", () => {
    expect(
      cmp(
        "feasSignal",
        row({ feasSignal: "GREEN" }),
        row({ feasSignal: "RED" }),
        true,
      ),
    ).toBeGreaterThan(0);
  });
});

describe("compareField:布尔列(overdue / blocked)", () => {
  it("false < true", () => {
    expect(
      cmp("overdue", row({ overdue: false }), row({ overdue: true })),
    ).toBeLessThan(0);
    expect(
      cmp("blocked", row({ blocked: true }), row({ blocked: false })),
    ).toBeGreaterThan(0);
  });

  it("相同 → 0;desc 翻转", () => {
    expect(cmp("overdue", row({}), row({}))).toBe(0);
    expect(
      cmp("overdue", row({ overdue: false }), row({ overdue: true }), true),
    ).toBeGreaterThan(0);
  });
});

describe("compareField:estimate / timesheet", () => {
  it("estimate 按折算小时比较(hour/day/week)", () => {
    expect(
      cmp(
        "estimate",
        row({ estimateValue: 2, estimateUnit: "hour" }),
        row({ estimateValue: 1, estimateUnit: "day" }),
      ),
    ).toBeLessThan(0);
    expect(
      cmp(
        "estimate",
        row({ estimateValue: 1, estimateUnit: "week" }),
        row({ estimateValue: 4, estimateUnit: "day" }),
      ),
    ).toBeGreaterThan(0);
  });

  it("estimate 缺 unit 或值 → null 落末", () => {
    expect(
      cmp(
        "estimate",
        row({ estimateValue: 3, estimateUnit: null }),
        row({ estimateValue: 1, estimateUnit: "hour" }),
      ),
    ).toBe(1);
    expect(
      cmp(
        "estimate",
        row({ estimateValue: null }),
        row({ estimateValue: 1, estimateUnit: "hour" }),
      ),
    ).toBe(1);
  });

  it("timesheet:totalMinutes 为 0 视为 null 落末", () => {
    expect(
      cmp("timesheet", row({ totalMinutes: 0 }), row({ totalMinutes: 30 })),
    ).toBe(1);
    expect(
      cmp("timesheet", row({ totalMinutes: 90 }), row({ totalMinutes: 30 })),
    ).toBeGreaterThan(0);
  });
});

describe("compareField:字符串列", () => {
  it("title/status/assignee/sprint 走 localeCompare", () => {
    expect(
      cmp("title", row({ title: "apple" }), row({ title: "banana" })),
    ).toBeLessThan(0);
    expect(
      cmp("status", row({ status: "a" }), row({ status: "b" })),
    ).toBeLessThan(0);
    expect(
      cmp("assignee", row({ assignee: "a" }), row({ assignee: "b" })),
    ).toBeLessThan(0);
    expect(
      cmp("sprint", row({ sprintName: "V1" }), row({ sprintName: "V2" })),
    ).toBeLessThan(0);
  });

  it("反称性:sign(cmp(a,b)) = -sign(cmp(b,a))", () => {
    const a = row({ title: "alpha" });
    const b = row({ title: "zeta" });
    expect(sign(cmp("title", a, b))).toBe(-sign(cmp("title", b, a)));
  });

  it('labels 按 join(", ") 后比较;无标签 → null 落末', () => {
    expect(
      cmp("labels", row({ labels: ["a"] }), row({ labels: ["b"] })),
    ).toBeLessThan(0);
    expect(cmp("labels", row({}), row({ labels: ["b"] }))).toBe(1);
  });

  it("日期列按 ISO 串比较,date-only 小于同日 datetime", () => {
    expect(
      cmp(
        "startDate",
        row({ startDate: "2026-01-05" }),
        row({ startDate: "2026-01-05T09:00" }),
      ),
    ).toBeLessThan(0);
    expect(
      cmp(
        "dueDate",
        row({ dueDate: "2026-01-06" }),
        row({ dueDate: "2026-01-05" }),
      ),
    ).toBeGreaterThan(0);
  });

  it("字符串列 desc 翻转", () => {
    expect(
      cmp("title", row({ title: "apple" }), row({ title: "banana" }), true),
    ).toBeGreaterThan(0);
  });
});

describe("matches(表内搜索,YPJ-126)", () => {
  const hit = (p: Partial<Item>, q: string) => matches(row(p), q);

  it("空查询恒 true", () => {
    expect(matches(row({}), "")).toBe(true);
  });

  it("命中编号 / 父编号 / 标题 / 负责人 / sprint / 标签", () => {
    expect(hit({ number: "YPJ-123" }, "123")).toBe(true);
    expect(hit({ parentNumber: "YPJ-99" }, "ypj-99")).toBe(true);
    expect(hit({ title: "甘特图重构" }, "重构")).toBe(true);
    expect(hit({ assignee: "小王" }, "小王")).toBe(true);
    expect(hit({ sprintName: "V33 修补" }, "v33")).toBe(true);
    expect(hit({ labels: ["前端", "测试"] }, "测试")).toBe(true);
  });

  it("命中属性值", () => {
    expect(hit({ attributes: [{ name: "需求", value: "Java" }] }, "java")).toBe(
      true,
    );
  });

  it("命中描述全文(YPJ-122)", () => {
    expect(hit({ description: "把搜索范围扩到描述" }, "搜索范围")).toBe(true);
    expect(hit({ description: "Gantt Chart 草稿" }, "gantt")).toBe(true);
  });

  it("描述缺失 / null 不抛错", () => {
    expect(hit({}, "x")).toBe(false);
    expect(hit({ description: null }, "x")).toBe(false);
  });

  it("大小写不敏感", () => {
    expect(hit({ title: "Gantt Chart" }, "gantt")).toBe(true);
    expect(hit({ title: "gantt chart" }, "GANTT")).toBe(true);
  });

  it("不命中非可见字段(status/priority/closeReason)", () => {
    expect(hit({ status: "进行中", title: "t" }, "进行中")).toBe(false);
    expect(hit({ priority: "P0" }, "p0")).toBe(false);
    expect(hit({ closeReason: "过期" }, "过期")).toBe(false);
  });

  it("可选字段缺失不抛错(分支兜底)", () => {
    const bare: Record<string, unknown> = { ...row({}) };
    delete bare.parentNumber;
    delete bare.assignee;
    delete bare.sprintName;
    delete bare.labels;
    delete bare.attributes;
    expect(matches(bare as unknown as Item, "x")).toBe(false);
  });

  it("attributes 值为 null 不抛错", () => {
    expect(hit({ attributes: [{ name: "需求", value: null }] }, "x")).toBe(
      false,
    );
  });

  it("未命中返回 false", () => {
    expect(hit({ title: "abc", number: "YPJ-1" }, "zzz")).toBe(false);
  });
});

describe("normalizeOrder(列序归一,spec 0091 §6)", () => {
  it("null / undefined → 默认列序", () => {
    expect(normalizeOrder(null)).toEqual(DEFAULT_COL_ORDER);
    expect(normalizeOrder(undefined)).toEqual(DEFAULT_COL_ORDER);
  });

  it("空数组 → 默认列序", () => {
    expect(normalizeOrder([])).toEqual(DEFAULT_COL_ORDER);
  });

  it("未知 id 被剔除", () => {
    expect(normalizeOrder(["title", "nope", "status"])[0]).toBe("title");
    expect(normalizeOrder(["title", "nope"])).not.toContain("nope");
  });

  it("部分 id → 缺的按默认顺序补尾", () => {
    const out = normalizeOrder(["labels"]);
    expect(out[0]).toBe("labels");
    expect(out.slice(1)).toEqual(
      DEFAULT_COL_ORDER.filter((id) => id !== "labels"),
    );
  });

  it("全部已知 id 乱序 → 原样保留", () => {
    const reordered = [...DEFAULT_COL_ORDER].reverse();
    expect(normalizeOrder(reordered)).toEqual(reordered);
  });

  it("钉首位的 number 不在可移动集,传入即被剔除", () => {
    expect(normalizeOrder(["number", "title"])).not.toContain("number");
  });

  it("重复 id 保留重复(现状未去重),其余列仍按默认补尾", () => {
    const out = normalizeOrder(["title", "title"]);
    expect(out.slice(0, 2)).toEqual(["title", "title"]);
    expect(out).toHaveLength(DEFAULT_COL_ORDER.length + 1);
  });
});

describe("常量不变量", () => {
  it("COLUMN_DEFS:编号钉首位、id 唯一、其余进入可移动列序", () => {
    expect(COLUMN_DEFS[0].id).toBe("number");
    const ids = COLUMN_DEFS.map((c) => c.id);
    expect(new Set(ids).size).toBe(ids.length);
    expect(DEFAULT_COL_ORDER).toEqual(ids.slice(1));
  });

  it("DEFAULT_SORTS 按编号升序;PAGE_SIZES 三档;EMPTY_FILTERS 空值", () => {
    expect(DEFAULT_SORTS).toEqual([{ field: "number", dir: "asc" }]);
    expect(PAGE_SIZES).toEqual([20, 50, 100]);
    expect(EMPTY_FILTERS).toEqual({
      status: "",
      assignee: "",
      priority: "",
      labels: [],
    });
  });
});

describe("localStorage 读取器", () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => vi.unstubAllGlobals());

  it("readSorts:缺键 → 默认", () => {
    expect(readSorts("k")).toEqual(DEFAULT_SORTS);
  });

  it("readSorts:合法数组原样;空数组回默认", () => {
    localStorage.setItem(
      "yz-table-sorts:k",
      JSON.stringify([{ field: "title", dir: "desc" }]),
    );
    expect(readSorts("k")).toEqual([{ field: "title", dir: "desc" }]);
    localStorage.setItem("yz-table-sorts:k", "[]");
    expect(readSorts("k")).toEqual(DEFAULT_SORTS);
  });

  it("readSorts:坏 JSON / 非数组 → 默认", () => {
    localStorage.setItem("yz-table-sorts:k", "{oops");
    expect(readSorts("k")).toEqual(DEFAULT_SORTS);
    localStorage.setItem("yz-table-sorts:k", "5");
    expect(readSorts("k")).toEqual(DEFAULT_SORTS);
  });

  it("readQuery:缺键 → 空串;字符串原样;非字符串 → 空串", () => {
    expect(readQuery("k")).toBe("");
    localStorage.setItem("yz-table-query:k", JSON.stringify("甘特"));
    expect(readQuery("k")).toBe("甘特");
    localStorage.setItem("yz-table-query:k", "5");
    expect(readQuery("k")).toBe("");
  });

  it("readQuery:坏 JSON → 空串", () => {
    localStorage.setItem("yz-table-query:k", "[");
    expect(readQuery("k")).toBe("");
  });

  it("readSelectedView:缺键 → null;字符串原样(含空串);非字符串 → null", () => {
    expect(readSelectedView("k")).toBeNull();
    localStorage.setItem("yz-table-view:k", JSON.stringify("我的视图"));
    expect(readSelectedView("k")).toBe("我的视图");
    localStorage.setItem("yz-table-view:k", JSON.stringify(""));
    expect(readSelectedView("k")).toBe("");
    localStorage.setItem("yz-table-view:k", "5");
    expect(readSelectedView("k")).toBeNull();
    localStorage.setItem("yz-table-view:k", "{");
    expect(readSelectedView("k")).toBeNull();
  });

  it("readPageSize:缺键 → 20;合法档位原样", () => {
    expect(readPageSize()).toBe(20);
    localStorage.setItem("yz-table-page-size", "50");
    expect(readPageSize()).toBe(50);
    localStorage.setItem("yz-table-page-size", "100");
    expect(readPageSize()).toBe(100);
  });

  it("readPageSize:越界/空值 → 20", () => {
    localStorage.setItem("yz-table-page-size", "37");
    expect(readPageSize()).toBe(20);
    localStorage.setItem("yz-table-page-size", "");
    expect(readPageSize()).toBe(20);
  });

  it("readPageSize:window 未定义 → 20", () => {
    vi.stubGlobal("window", undefined);
    expect(readPageSize()).toBe(20);
  });
});
