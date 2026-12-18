import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "./api";
import {
  pickSidebarSprints,
  sortSidebarSprints,
  rolloverStartBody,
  activeChainIds,
  assignSprint,
  createSprint,
  getSprint,
  level1Type,
  level1TypeKey,
  listGroupTree,
  listGroups,
  listParentCandidates,
  listSprints,
  sprintAction,
  syncCurrentParent,
  updateGroupParent,
  type GroupNode,
  type GroupTree,
  type Sprint,
  type TreeSprint,
} from "./sprints";
import { t } from "./texts";

vi.mock("./api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

beforeEach(() => {
  apiMock.mockReset();
});

function plain(
  id: string,
  status: string,
  typeKey = "sprint",
  parentGroupId: string | null = null,
): Sprint {
  return {
    sprintId: id,
    name: `G-${id}`,
    status,
    startDate: null,
    endDate: null,
    parentGroupId,
    typeKey,
    createdAt: null,
    startedAt: null,
    completedAt: null,
    firstItemStartedAt: null,
    lastItemCompletedAt: null,
    theme: null,
    capacityValue: null,
    capacityUnit: null,
  };
}

function treeSprint(
  id: string,
  status: string,
  typeKey = "sprint",
  parentGroupId: string | null = null,
  isParent = false,
): TreeSprint {
  return {
    ...plain(id, status, typeKey, parentGroupId),
    isParent,
    level: typeKey === "sprint" ? 1 : 2,
    childTypeKey: null,
    childTypeName: null,
  };
}

function group(
  id: string,
  typeKey: string,
  status: string,
  parentGroupId: string | null = null,
) {
  return {
    groupId: id,
    typeKey,
    name: `G-${id}`,
    status,
    startDate: null,
    endDate: null,
    parentGroupId,
    createdAt: null,
    startedAt: null,
    completedAt: null,
    firstItemStartedAt: null,
    lastItemCompletedAt: null,
    theme: null,
    capacityValue: null,
    capacityUnit: null,
  };
}

const node = (s: TreeSprint, children: GroupNode[] = []): GroupNode => ({
  sprint: s,
  children,
});

function tree(
  nodes: GroupNode[],
  leafSprints: TreeSprint[],
  orphans: TreeSprint[] = [],
): GroupTree {
  return {
    nodes,
    orphans,
    parentCandidates: [],
    parentTypeName: null,
    topTypeKey: null,
    topTypeName: null,
    topLevel: 1,
    leafTypeName: null,
    leafSprints,
  };
}

describe("listSprints / listGroups / getSprint", () => {
  it("listSprints 只拉 level-1 并映射为 Sprint", async () => {
    apiMock.mockResolvedValueOnce([group("A", "sprint", "active")]);
    const list = await listSprints("P");
    // spec 0340(YPJ-577):listSprints 加 opts 透传(retries),缺省 undefined
    expect(apiMock).toHaveBeenCalledWith(
      "/api/projects/P/groups?level=1",
      {},
      undefined,
    );
    expect(list).toEqual([plain("A", "active")]);
  });

  it("listGroups 拉全量组", async () => {
    apiMock.mockResolvedValueOnce([
      group("A", "sprint", "active"),
      group("E", "epic", "planned"),
    ]);
    const list = await listGroups("P");
    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/groups");
    expect(list.map((s) => s.sprintId)).toEqual(["A", "E"]);
  });

  it("getSprint 按 id 取单个组", async () => {
    apiMock.mockResolvedValueOnce(group("A", "sprint", "planned"));
    expect(await getSprint("P", "A")).toEqual(plain("A", "planned"));
    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/groups/A");
  });
});

describe("level1Type / level1TypeKey", () => {
  it("取 level-1 类型", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "epic", name: "Epic", level: 2 },
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    expect(await level1Type("P")).toEqual({
      typeKey: "sprint",
      name: "Sprint",
    });
  });

  it("无 level-1 类型返回 null / 抛引导错误", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "epic", name: "Epic", level: 2 },
    ]);
    expect(await level1Type("P")).toBeNull();

    apiMock.mockResolvedValueOnce([
      { typeKey: "epic", name: "Epic", level: 2 },
    ]);
    await expect(level1TypeKey("P")).rejects.toThrow(t.sprints.noLevel1);
  });

  it("level1TypeKey 命中返回 typeKey", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    expect(await level1TypeKey("P")).toBe("sprint");
  });
});

describe("listGroupTree", () => {
  const types = [
    { typeKey: "epic", name: "Epic", level: 2 },
    { typeKey: "sprint", name: "Sprint", level: 1 },
  ];

  it("组装父链、排序、orphans 与候选", async () => {
    apiMock.mockResolvedValueOnce(types);
    apiMock.mockResolvedValueOnce([
      group("R", "epic", "planned"),
      group("A1", "sprint", "planned", "R"),
      group("A2", "sprint", "active", "R"),
      group("R2", "epic", "completed"),
      group("R3", "epic", "archived"),
      group("O1", "sprint", "completed"),
      group("O2", "sprint", "planned"),
    ]);
    const result = await listGroupTree("P");

    expect(result.nodes.map((n) => n.sprint.sprintId)).toEqual([
      "R",
      "R2",
      "R3",
    ]);
    expect(result.nodes[0].sprint.isParent).toBe(true);
    expect(result.nodes[0].children.map((n) => n.sprint.sprintId)).toEqual([
      "A2",
      "A1",
    ]);
    expect(result.orphans.map((s) => s.sprintId)).toEqual(["O2", "O1"]);
    expect(result.parentCandidates.map((s) => s.sprintId)).toEqual([
      "R",
      "R2",
      "R3",
    ]);
    expect(result.parentTypeName).toBe("Epic");
    expect(result.leafSprints.map((s) => s.sprintId)).toEqual([
      "A1",
      "A2",
      "O1",
      "O2",
    ]);
    // spec 0252:两级——段头=Epic(顶级),Epic 行下一层=sprint,叶层无下一层
    expect(result.topTypeName).toBe("Epic");
    expect(result.topLevel).toBe(2);
    expect(result.topTypeKey).toBe("epic");
    // spec 0336(YPJ-571):level-1 类型显示名供 layout 复用(免二次拉 group-types)
    expect(result.leafTypeName).toBe("Sprint");
    expect(result.nodes[0].sprint.level).toBe(2);
    expect(result.nodes[0].sprint.childTypeKey).toBe("sprint");
    expect(result.nodes[0].sprint.childTypeName).toBe("Sprint");
    expect(result.nodes[0].children[0].sprint.level).toBe(1);
    expect(result.nodes[0].children[0].sprint.childTypeKey).toBeNull();
  });

  it("spec 0252 三层(年季月):段头=最高层,逐层 childTypeKey 下钻", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "year", name: "年", level: 3 },
      { typeKey: "quarter", name: "季", level: 2 },
      { typeKey: "month", name: "月", level: 1 },
    ]);
    apiMock.mockResolvedValueOnce([
      group("Y26", "year", "active"),
      group("Q1", "quarter", "active", "Y26"),
      group("M12", "month", "planned", "Q1"),
    ]);
    const result = await listGroupTree("P");
    expect(result.topTypeName).toBe("年");
    expect(result.topLevel).toBe(3);
    expect(result.leafTypeName).toBe("月");
    expect(result.nodes[0].sprint.childTypeKey).toBe("quarter");
    expect(result.nodes[0].children[0].sprint.childTypeKey).toBe("month");
    expect(result.nodes[0].children[0].sprint.childTypeName).toBe("月");
    expect(
      result.nodes[0].children[0].children[0].sprint.childTypeKey,
    ).toBeNull();
  });

  it("无 level-2 → 平面模式(全 orphan)", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    apiMock.mockResolvedValueOnce([
      group("X", "sprint", "planned"),
      group("Y", "sprint", "active"),
    ]);
    const result = await listGroupTree("P");
    expect(result.nodes).toEqual([]);
    expect(result.orphans.map((s) => s.sprintId)).toEqual(["Y", "X"]);
    expect(result.parentCandidates).toEqual([]);
    expect(result.parentTypeName).toBeNull();
    expect(result.leafSprints.map((s) => s.sprintId)).toEqual(["X", "Y"]);
    expect(result.leafTypeName).toBe("Sprint");
  });

  it("无任何组类型 → leafTypeName null(spec 0336)", async () => {
    apiMock.mockResolvedValueOnce([]);
    apiMock.mockResolvedValueOnce([]);
    const result = await listGroupTree("P");
    expect(result.leafTypeName).toBeNull();
    expect(result.topLevel).toBeNull();
  });
});

describe("activeChainIds", () => {
  it("嵌套 active 叶返回祖先链(不含叶自身)", () => {
    const leaf = treeSprint("L", "active", "sprint", "M");
    const mid = treeSprint("M", "planned", "epic", "R", true);
    const root = treeSprint("R", "planned", "epic", null, true);
    const result = activeChainIds(
      tree([node(root, [node(mid, [node(leaf)])])], [leaf]),
    );
    expect(result).toEqual(["R", "M"]);
  });

  it("顶层 active 叶(orphan 区)返回空", () => {
    const leaf = treeSprint("L", "active", "sprint");
    expect(activeChainIds(tree([], [leaf], [leaf]))).toEqual([]);
  });

  it("叶非 active / 父无 active 后代 → 空", () => {
    const leaf = treeSprint("L", "planned", "sprint", "M");
    const mid = treeSprint("M", "planned", "epic", "R", true);
    const root = treeSprint("R", "planned", "epic", null, true);
    expect(
      activeChainIds(tree([node(root, [node(mid, [node(leaf)])])], [leaf])),
    ).toEqual([]);
  });

  it("多根中第二个命中", () => {
    const leaf = treeSprint("L", "active", "sprint", "R2");
    const r1 = treeSprint("R1", "planned", "epic", null, true);
    const r2 = treeSprint("R2", "planned", "epic", null, true);
    const result = activeChainIds(
      tree([node(r1), node(r2, [node(leaf)])], [leaf]),
    );
    expect(result).toEqual(["R2"]);
  });
});

describe("listParentCandidates", () => {
  it("取 L+1 候选并排序", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
      { typeKey: "epic", name: "Epic", level: 2 },
    ]);
    apiMock.mockResolvedValueOnce([
      group("E1", "epic", "planned"),
      group("E2", "epic", "active"),
      group("S1", "sprint", "active"),
    ]);
    const result = await listParentCandidates("P", "sprint");
    expect(result?.name).toBe("Epic");
    expect(result?.options.map((s) => s.sprintId)).toEqual(["E2", "E1"]);
    expect(result?.options.every((s) => s.isParent)).toBe(true);
  });

  it("无上层类型 / 未知类型 / level 缺失 → null", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "epic", name: "Epic", level: 2 },
    ]);
    expect(await listParentCandidates("P", "sprint")).toBeNull();

    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
      { typeKey: "epic", name: "Epic", level: 2 },
    ]);
    expect(await listParentCandidates("P", "nope")).toBeNull();

    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: null },
    ]);
    expect(await listParentCandidates("P", "sprint")).toBeNull();
  });
});

describe("syncCurrentParent", () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  it("active 子组 → 返回其父并回写记忆", () => {
    expect(
      syncCurrentParent("P", [{ status: "active", parentGroupId: "E" }]),
    ).toBe("E");
    expect(window.localStorage.getItem("yz-current-parent:P")).toBe("E");
  });

  it("无 active 子组 → 读记忆", () => {
    window.localStorage.setItem("yz-current-parent:P", "OLD");
    expect(
      syncCurrentParent("P", [{ status: "planned", parentGroupId: "E" }]),
    ).toBe("OLD");
  });

  it("无 active 且无记忆 → null", () => {
    expect(
      syncCurrentParent("P", [{ status: "planned", parentGroupId: null }]),
    ).toBeNull();
  });

  it("active 的父覆盖旧记忆", () => {
    window.localStorage.setItem("yz-current-parent:P", "OLD");
    expect(
      syncCurrentParent("P", [{ status: "active", parentGroupId: "NEW" }]),
    ).toBe("NEW");
    expect(window.localStorage.getItem("yz-current-parent:P")).toBe("NEW");
  });

  it("读记忆抛异常仍安全回落 null", () => {
    const spy = vi
      .spyOn(Storage.prototype, "getItem")
      .mockImplementation(() => {
        throw new Error("blocked");
      });
    expect(
      syncCurrentParent("P", [{ status: "planned", parentGroupId: null }]),
    ).toBeNull();
    spy.mockRestore();
  });

  it("写记忆抛异常仍返回父 id", () => {
    const spy = vi
      .spyOn(Storage.prototype, "setItem")
      .mockImplementation(() => {
        throw new Error("quota");
      });
    expect(
      syncCurrentParent("P", [{ status: "active", parentGroupId: "E" }]),
    ).toBe("E");
    spy.mockRestore();
  });
});

describe("createSprint", () => {
  const created = group("S", "sprint", "planned", "E");

  it("注入 level-1 typeKey;父组空串归一为 null", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    apiMock.mockResolvedValueOnce(created);
    expect(
      await createSprint("P", {
        name: "S",
        startDate: "2026-12-02",
        endDate: null,
        parentGroupId: "",
      }),
    ).toEqual(plain("S", "planned", "sprint", "E"));
    const [, init] = apiMock.mock.calls[1];
    expect(apiMock.mock.calls[1][0]).toBe("/api/projects/P/groups");
    expect(JSON.parse(init?.body as string)).toEqual({
      typeKey: "sprint",
      name: "S",
      startDate: "2026-12-02",
      endDate: null,
      parentGroupId: null,
    });
  });

  it("spec 0252:显式 typeKey(建子组)优先于 level-1 推断,不再查类型表", async () => {
    apiMock.mockResolvedValueOnce(group("Q1", "quarter", "planned", "Y26"));
    await createSprint("P", {
      name: "2026-1季",
      typeKey: "quarter",
      parentGroupId: "Y26",
    });
    // 只有组 POST 一次调用(未发 group-types 查询)
    expect(apiMock).toHaveBeenCalledTimes(1);
    const [, init] = apiMock.mock.calls[0];
    expect(JSON.parse(init?.body as string)).toEqual({
      typeKey: "quarter",
      name: "2026-1季",
      parentGroupId: "Y26",
    });
  });

  it("未传父组也归一为 null", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    apiMock.mockResolvedValueOnce(group("S2", "sprint", "planned"));
    await createSprint("P", { name: "S2" });
    const [, init] = apiMock.mock.calls[1];
    expect(JSON.parse(init?.body as string).parentGroupId).toBeNull();
  });
});

describe("assignSprint", () => {
  it("移出(null)需带 groupType", async () => {
    apiMock.mockResolvedValueOnce([
      { typeKey: "sprint", name: "Sprint", level: 1 },
    ]);
    apiMock.mockResolvedValueOnce(undefined);
    await assignSprint("P", "I", null);
    const [url, init] = apiMock.mock.calls[1];
    expect(url).toBe("/api/items/I/group-membership");
    expect(JSON.parse(init?.body as string)).toEqual({
      groupId: null,
      groupType: "sprint",
    });
  });

  it("有组只传 groupId,不查类型", async () => {
    apiMock.mockResolvedValueOnce(undefined);
    await assignSprint("P", "I", "G");
    expect(apiMock).toHaveBeenCalledTimes(1);
    expect(apiMock.mock.calls[0][0]).toBe("/api/items/I/group-membership");
    expect(JSON.parse(apiMock.mock.calls[0][1]?.body as string)).toEqual({
      groupId: "G",
    });
  });
});

describe("sprintAction", () => {
  it("POST 动作、默认空 body、返回映射并广播", async () => {
    let fired = 0;
    const onChange = () => (fired += 1);
    window.addEventListener("sprints-changed", onChange);
    apiMock.mockResolvedValueOnce(group("S", "sprint", "completed"));
    const result = await sprintAction("P", "S", "complete");
    window.removeEventListener("sprints-changed", onChange);

    expect(apiMock).toHaveBeenCalledWith(
      "/api/projects/P/groups/S/actions/complete",
      { method: "POST", body: "{}" },
    );
    expect(result).toEqual(plain("S", "completed"));
    expect(fired).toBe(1);
  });

  it("透传动作 body(处置计划)", async () => {
    apiMock.mockResolvedValueOnce(group("S", "sprint", "completed"));
    await sprintAction("P", "S", "complete", { plan: ["backlog"] });
    expect(JSON.parse(apiMock.mock.calls[0][1]?.body as string)).toEqual({
      plan: ["backlog"],
    });
  });
});

describe("rolloverStartBody", () => {
  it("收尾并迁移:closeActive=true + 去向", () => {
    expect(rolloverStartBody("rollover", "to-backlog")).toEqual({
      closeActive: true,
      carryOver: "to-backlog",
    });
  });

  it("并行开启:仅 closeActive=false,不带 carryOver", () => {
    expect(rolloverStartBody("parallel", "keep")).toEqual({
      closeActive: false,
    });
  });
});

describe("updateGroupParent", () => {
  it("PATCH parentGroupId", async () => {
    apiMock.mockResolvedValueOnce(undefined);
    await updateGroupParent("P", "G", "E");
    expect(apiMock).toHaveBeenCalledWith("/api/projects/P/groups/G", {
      method: "PATCH",
      body: JSON.stringify({ parentGroupId: "E" }),
    });
  });
});

// spec 0263(YPJ-395):侧栏 sprint 排序——active/planned 按创建时间正序,completed 按完成时间逆序
describe("sortSidebarSprints", () => {
  const mk = (
    id: string,
    status: string,
    createdAt: string | null = null,
    completedAt: string | null = null,
  ) => ({ sprintId: id, status, createdAt, completedAt });
  const ids = (list: { sprintId: string }[]) => list.map((s) => s.sprintId);

  it("active 按创建时间正序,与输入顺序无关", () => {
    const all = [
      mk("a2", "active", "2026-02-02"),
      mk("a1", "active", "2026-01-01"),
    ];
    expect(ids(sortSidebarSprints(all))).toEqual(["a1", "a2"]);
  });

  it("planned 按创建时间正序,排在 active 之后", () => {
    const all = [
      mk("p2", "planned", "2026-02-02"),
      mk("a1", "active", "2026-03-03"),
      mk("p1", "planned", "2026-01-01"),
    ];
    expect(ids(sortSidebarSprints(all))).toEqual(["a1", "p1", "p2"]);
  });

  it("completed 按完成时间逆序", () => {
    const all = [
      mk("c1", "completed", null, "2026-01-01"),
      mk("c2", "completed", null, "2026-03-03"),
    ];
    expect(ids(sortSidebarSprints(all))).toEqual(["c2", "c1"]);
  });

  it("completed 无完成史时用创建时间近似,排在真实完成之后", () => {
    const all = [
      mk("legacy", "completed", "2026-02-02", null),
      mk("real", "completed", "2026-01-01", "2026-03-03"),
    ];
    expect(ids(sortSidebarSprints(all))).toEqual(["real", "legacy"]);
  });

  it("未知状态垫底,时间缺失垫同组末尾", () => {
    const all = [
      mk("x", "archived", "2026-01-01"),
      mk("p2", "planned", null),
      mk("p1", "planned", "2026-01-01"),
    ];
    expect(ids(sortSidebarSprints(all))).toEqual(["p1", "p2", "x"]);
  });
});

// spec 0249(YPJ-325):侧栏 sprint 收敛——pickSidebarSprints
describe("pickSidebarSprints", () => {
  const mk = (
    id: string,
    status: string,
    createdAt: string | null = null,
    completedAt: string | null = null,
  ) => ({ sprintId: id, status, createdAt, completedAt }) as Sprint;
  const a = (id: string, createdAt: string | null = null) =>
    mk(id, "active", createdAt);
  const p = (id: string, createdAt: string | null = null) =>
    mk(id, "planned", createdAt);
  const c = (id: string, completedAt: string | null = null) =>
    mk(id, "completed", null, completedAt);
  const ids = (r: { picked: Sprint[] }) => r.picked.map((s) => s.sprintId);

  it("active+planned 按优先级取满 5,其余进 rest", () => {
    const all = [a("a1"), a("a2"), p("p1"), p("p2"), p("p3"), c("c1"), c("c2")];
    const r = pickSidebarSprints(all, null);
    expect(ids(r)).toEqual(["a1", "a2", "p1", "p2", "p3"]);
    expect(r.restCount).toBe(2);
  });

  it("completed 补位取最近完成,不取输入顺序", () => {
    const all = [
      p("p1"),
      c("old", "2026-01-01"),
      c("new", "2026-03-03"),
      c("mid", "2026-02-02"),
    ];
    const r = pickSidebarSprints(all, null, 3);
    expect(ids(r)).toEqual(["p1", "new", "mid"]);
  });

  it("active 按创建时间正序(与输入顺序无关)", () => {
    const all = [a("a2", "2026-02-02"), a("a1", "2026-01-01")];
    expect(ids(pickSidebarSprints(all, null))).toEqual(["a1", "a2"]);
  });

  it("active 超限全显 active,不下探", () => {
    const all = [1, 2, 3, 4, 5, 6].map((i) => a(String(i)));
    const r = pickSidebarSprints(all, null);
    expect(r.picked).toHaveLength(6);
    expect(r.restCount).toBe(0);
  });

  it("无 active 时 planned/completed 补位", () => {
    const all = [p("p1"), p("p2"), c("c1"), c("c2"), c("c3")];
    const r = pickSidebarSprints(all, null);
    expect(ids(r)).toEqual(["p1", "p2", "c1", "c2", "c3"]);
    expect(r.restCount).toBe(0);
  });

  it("总数不超限时全量显示", () => {
    const all = [a("a1"), p("p1"), c("c1")];
    const r = pickSidebarSprints(all, null);
    expect(r.picked).toHaveLength(3);
    expect(r.restCount).toBe(0);
  });

  it("路由 sprint 不在默认集时保底追加,rest 不重复计", () => {
    const all = [a("a1"), p("p1"), c("c1"), c("c2"), p("p2"), c("route")];
    const r = pickSidebarSprints(all, "route");
    expect(ids(r)).toEqual(["a1", "p1", "p2", "c1", "c2", "route"]);
    expect(r.restCount).toBe(0);
  });

  it("路由 sprint 已在默认集时不重复", () => {
    const all = [a("route"), p("p1")];
    const r = pickSidebarSprints(all, "route");
    expect(ids(r)).toEqual(["route", "p1"]);
  });

  it("路由 id 不存在时同无路由", () => {
    const all = [a("a1"), p("p1")];
    const r = pickSidebarSprints(all, "ghost");
    expect(ids(r)).toEqual(["a1", "p1"]);
    expect(r.restCount).toBe(0);
  });

  it("显式 limit 生效", () => {
    const all = [a("a1"), p("p1"), p("p2"), c("c1")];
    const r = pickSidebarSprints(all, null, 3);
    expect(ids(r)).toEqual(["a1", "p1", "p2"]);
    expect(r.restCount).toBe(1);
  });
});
