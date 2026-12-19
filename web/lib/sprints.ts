// spec 0100 切片C:sprint = level-1 组(不再按 typeKey 寻型);本 helper 把统一组端点映射成 sprint 语义,页面零散调用收敛于此。
import { api, type ApiOptions } from "./api";
// YPJ-582 返工:meta(580 的 5 分钟 TTL 缓存)含 sprints/groupTypes,组写操作不 evict 会让页面拿旧表
// (QA e2e 实锤:侧栏建 Sprint 后详情页 Sprint 下拉不出现)。环依赖只是调用期用(两向引号皆在函数体内)。
import { evictProjectMeta } from "./projectMeta";
import { t } from "./texts";

export type Sprint = {
  sprintId: string;
  name: string;
  status: string;
  startDate: string | null;
  endDate: string | null;
  /** spec 0111:父层组公开 ID;顶层/无父恒 null(spec 0114 多层泛化)。 */
  parentGroupId: string | null;
  /** spec 0114:组类型 key——详情页按自身层位找 L+1 候选/workflow。 */
  typeKey: string;
  /** YPJ-269(spec 0174):生命周期派生值,GET /groups/{id} 读时算;列表端点恒 null。 */
  createdAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  firstItemStartedAt: string | null;
  lastItemCompletedAt: string | null;
  /** spec 0315(YPJ-464):主题与容量(开跑录入;planned 可空;存量 null)。 */
  theme: string | null;
  capacityValue: number | null;
  capacityUnit: string | null;
};

/** spec 0112:树节点(非叶层组带 isParent 标记);spec 0252 增 level/childTypeKey。 */
export type TreeSprint = Sprint & {
  isParent: boolean;
  /** 组类型 level(1=叶层;builtin 无 level 恒 null)。 */
  level: number | null;
  /** spec 0252:下一层类型 key/名(level−1;level≤1 或未知为 null)——行内 + 建子组用。 */
  childTypeKey: string | null;
  childTypeName: string | null;
};

/** spec 0114:递归树节点(多层缩进渲染)。 */
export type GroupNode = { sprint: TreeSprint; children: GroupNode[] };

export type GroupTree = {
  /** 顶层组(无父的非叶层组)及其子链;每层按 active→planned→completed 排序。 */
  nodes: GroupNode[];
  /** 悬空叶层组(无父的 level-1 组),平面区渲染。 */
  orphans: TreeSprint[];
  /** level-2 组全集(叶层新建挂父候选;两层项目=原 parents)。 */
  parentCandidates: TreeSprint[];
  /** level-2 类型名(「所属X」标签);无 level-2 类型为 null(=平面模式)。 */
  parentTypeName: string | null;
  /** level-1 组全集(叶层;syncCurrentParent 判定用)。 */
  leafSprints: TreeSprint[];
  /** spec 0252:最高层(顶级)类型 key/名——段头显示与 + 建顶级组用;平面模式即 level-1 类型。 */
  topTypeKey: string | null;
  topTypeName: string | null;
  /** spec 0252:顶级类型 level(平面项目=1;≥2 即多级树)。判定「有无上层类型」用类型而非组,避免空树误判平面。 */
  topLevel: number | null;
  /** spec 0336(YPJ-571):level-1 类型显示名(无 level-1 类型为 null);layout 复用它,免二次拉 group-types。 */
  leafTypeName: string | null;
};

export type GroupDto = {
  groupId: string;
  typeKey: string;
  name: string;
  status: string;
  startDate: string | null;
  endDate: string | null;
  parentGroupId: string | null;
  createdAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  firstItemStartedAt: string | null;
  lastItemCompletedAt: string | null;
  theme?: string | null;
  capacityValue?: number | null;
  capacityUnit?: string | null;
};

type GroupTypeDto = { typeKey: string; name: string; level: number | null };

/** level-1 类型(typeKey+显示名);未配置返回 null(= 项目无组概念,S0)。 */
export async function level1Type(
  key: string,
): Promise<{ typeKey: string; name: string } | null> {
  const types = await api<GroupTypeDto[]>(`/api/projects/${key}/group-types`);
  const l1 = types.find((tp) => tp.level === 1);
  return l1 ? { typeKey: l1.typeKey, name: l1.name } : null;
}

/** level-1 类型 key(本项目唯一口径);项目未配置 level-1 时报错引导。 */
export async function level1TypeKey(key: string): Promise<string> {
  const l1 = await level1Type(key);
  if (!l1) throw new Error(t.sprints.noLevel1);
  return l1.typeKey;
}

export function toSprint(g: GroupDto): Sprint {
  return {
    sprintId: g.groupId,
    name: g.name,
    status: g.status,
    startDate: g.startDate,
    endDate: g.endDate,
    parentGroupId: g.parentGroupId,
    typeKey: g.typeKey,
    createdAt: g.createdAt,
    startedAt: g.startedAt,
    completedAt: g.completedAt,
    firstItemStartedAt: g.firstItemStartedAt,
    lastItemCompletedAt: g.lastItemCompletedAt,
    // spec 0315(YPJ-464):列表端点已回字段;缺失(旧后端/其他调用)按 null 兜底
    theme: g.theme ?? null,
    capacityValue: g.capacityValue ?? null,
    capacityUnit: g.capacityUnit ?? null,
  };
}

/** YPJ-577:opts 透传 api 的 retries(轮询 tick 传 0,报告 D9)。 */
export async function listSprints(
  key: string,
  opts?: ApiOptions,
): Promise<Sprint[]> {
  const groups = await api<GroupDto[]>(
    `/api/projects/${key}/groups?level=1`,
    {},
    opts,
  );
  return groups.map(toSprint);
}

/** spec 0114:全量组(含中层)——处置目标树/开始提示按本组类型取候选用 */
export async function listGroups(key: string): Promise<Sprint[]> {
  const groups = await api<GroupDto[]>(`/api/projects/${key}/groups`);
  return groups.map(toSprint);
}

/** spec 0114:多层树数据——一次全量组,按 parentGroupId 组装递归结构;无 level-2 → parentCandidates 空(=平面模式)。 */
export async function listGroupTree(key: string): Promise<GroupTree> {
  const types = await api<GroupTypeDto[]>(`/api/projects/${key}/group-types`);
  const l1 = types.find((tp) => tp.level === 1)?.typeKey;
  const l2 = types.find((tp) => tp.level === 2);
  // spec 0252:level 双向表——行内 + 按当前组 level−1 取下一层类型;最高 level = 顶级
  const levelOf = new Map(types.map((tp) => [tp.typeKey, tp.level]));
  const keyOfLevel = new Map(
    types.flatMap((tp) => (tp.level === null ? [] : [[tp.level, tp.typeKey]])),
  );
  const typeByKey = new Map(types.map((tp) => [tp.typeKey, tp]));
  const groups = await api<GroupDto[]>(`/api/projects/${key}/groups`);
  const toTree = (g: GroupDto): TreeSprint => {
    const level = levelOf.get(g.typeKey) ?? null;
    return {
      ...toSprint(g),
      isParent: g.typeKey !== l1,
      level,
      childTypeKey: level === null ? null : (keyOfLevel.get(level - 1) ?? null),
      childTypeName:
        level === null
          ? null
          : (typeByKey.get(keyOfLevel.get(level - 1) ?? "")?.name ?? null),
    };
  };
  const rank = { active: 0, planned: 1, completed: 2 } as const;
  const byRank = (a: TreeSprint, b: TreeSprint) =>
    (rank[a.status as keyof typeof rank] ?? 9) -
    (rank[b.status as keyof typeof rank] ?? 9);
  const nodeOf = new Map<string, GroupNode>(
    groups.map((g) => [g.groupId, { sprint: toTree(g), children: [] }]),
  );
  const nodes: GroupNode[] = [];
  const orphans: TreeSprint[] = [];
  for (const g of groups) {
    const n = nodeOf.get(g.groupId)!;
    const p = g.parentGroupId ? nodeOf.get(g.parentGroupId) : null;
    if (p) p.children.push(n);
    else if (g.typeKey === l1) orphans.push(n.sprint);
    else nodes.push(n);
  }
  const sortNodes = (ns: GroupNode[]) => {
    ns.sort((a, b) => byRank(a.sprint, b.sprint));
    ns.forEach((n) => sortNodes(n.children));
  };
  sortNodes(nodes);
  orphans.sort(byRank);
  const parentCandidates = groups
    .filter((g) => g.typeKey === l2?.typeKey)
    .map(toTree)
    .sort(byRank);
  const top = [...types]
    .filter((tp) => tp.level !== null)
    .sort((a, b) => (b.level ?? 0) - (a.level ?? 0))[0];
  return {
    nodes,
    orphans,
    parentCandidates,
    parentTypeName: l2?.name ?? null,
    leafSprints: groups.filter((g) => g.typeKey === l1).map(toTree),
    topTypeKey: top?.typeKey ?? null,
    topTypeName: top?.name ?? null,
    topLevel: top?.level ?? null,
    leafTypeName: l1 ? (typeByKey.get(l1)?.name ?? null) : null,
  };
}

/** spec 0114:active 叶层组的父链节点 id(侧栏默认展开);无 active 叶层返回空。 */
export function activeChainIds(tree: GroupTree): string[] {
  const leafIds = new Set(tree.leafSprints.map((s) => s.sprintId));
  const walk = (n: GroupNode, path: string[]): string[] | null => {
    if (leafIds.has(n.sprint.sprintId))
      return n.sprint.status === "active" ? path : null;
    for (const c of n.children) {
      const hit = walk(c, [...path, n.sprint.sprintId]);
      if (hit) return hit;
    }
    return null;
  };
  for (const r of tree.nodes) {
    const hit = walk(r, []);
    if (hit) return hit;
  }
  return [];
}

/** spec 0112:当前 epic 判定——active 子组的父 → localStorage 记忆 → null;发现即回写记忆。 */
export function syncCurrentParent(
  key: string,
  sprints: { status: string; parentGroupId: string | null }[],
): string | null {
  const cur =
    sprints.find((s) => s.status === "active" && s.parentGroupId)
      ?.parentGroupId ?? null;
  if (!cur && typeof window !== "undefined") {
    try {
      return window.localStorage.getItem(`yz-current-parent:${key}`);
    } catch {
      /* 忽略 */
    }
  }
  if (cur && typeof window !== "undefined") {
    try {
      window.localStorage.setItem(`yz-current-parent:${key}`, cur);
    } catch {
      /* 忽略 */
    }
  }
  return cur;
}

export async function getSprint(
  key: string,
  sprintId: string,
): Promise<Sprint> {
  return toSprint(
    await api<GroupDto>(`/api/projects/${key}/groups/${sprintId}`),
  );
}

/** spec 0114:某组类型 L 的上一层组候选(L+1 类型组列表);无上层类型返回 null(顶层/平面项目,不渲染选择器)。 */
export async function listParentCandidates(
  key: string,
  groupTypeKey: string,
): Promise<{ name: string; options: TreeSprint[] } | null> {
  const types = await api<GroupTypeDto[]>(`/api/projects/${key}/group-types`);
  const self = types.find((tp) => tp.typeKey === groupTypeKey);
  const up =
    self?.level != null
      ? types.find((tp) => tp.level === self.level! + 1)
      : undefined;
  if (!up) return null;
  const groups = await api<GroupDto[]>(`/api/projects/${key}/groups`);
  const options = groups
    .filter((g) => g.typeKey === up.typeKey)
    .map((g) => ({
      ...toSprint(g),
      isParent: true,
      level: null,
      childTypeKey: null,
      childTypeName: null,
    }));
  options.sort(byRank);
  return { name: up.name, options };
}
const rank3 = { active: 0, planned: 1, completed: 2 } as const;
const byRank = (a: TreeSprint, b: TreeSprint) =>
  (rank3[a.status as keyof typeof rank3] ?? 9) -
  (rank3[b.status as keyof typeof rank3] ?? 9);

export async function createSprint(
  key: string,
  body: {
    name: string;
    startDate?: string | null;
    endDate?: string | null;
    /** spec 0112:挂父层组(当前 epic 默认);空 = 无父,向后兼容。 */
    parentGroupId?: string | null;
    /** spec 0252:建子组时显式给类型(level−1);缺省=level-1 类型(平面模式/既有调用)。 */
    typeKey?: string;
  },
): Promise<Sprint> {
  const { parentGroupId, typeKey, ...rest } = body;
  const created = toSprint(
    await api<GroupDto>(`/api/projects/${key}/groups`, {
      method: "POST",
      body: JSON.stringify({
        typeKey: typeKey ?? (await level1TypeKey(key)),
        ...rest,
        parentGroupId: parentGroupId || null,
      }),
    }),
  );
  evictProjectMeta(key); // meta.sprints 并入新建组
  return created;
}

/** 0237/0264:旧 sprint 未完成 item 去向。 */
export type CarryOver = "to-new" | "to-backlog" | "keep";
export type RolloverMode = "rollover" | "parallel";

/** spec 0264(YPJ-397):开始动作请求体——并行恒 {closeActive:false}(禁 carryOver),收尾带去向。 */
export function rolloverStartBody(
  mode: RolloverMode,
  carryOver: CarryOver,
): { closeActive: boolean; carryOver?: CarryOver } {
  return mode === "parallel"
    ? { closeActive: false }
    : { closeActive: true, carryOver };
}

/** 状态变更走动作白名单:active=start / completed=complete / planned=backward。 */
export async function sprintAction(
  key: string,
  sprintId: string,
  // YPJ-120/0114:自定义工作流出边 function 可能是 switch 等,按出边实际名传
  fn: string,
  body?: Record<string, unknown>, // 0110:complete 可携处置计划,与状态迁移同事务
): Promise<Sprint> {
  const s = toSprint(
    await api<GroupDto>(
      `/api/projects/${key}/groups/${sprintId}/actions/${fn}`,
      { method: "POST", body: JSON.stringify(body ?? {}) },
    ),
  );
  // YPJ-74/0105:组状态变化广播,sidebar 即时重拉(sprint 详情页手工派发收口至此)
  evictProjectMeta(key); // meta.sprints 含 status:不 evict 会让处置/开始候选读到旧 active/planned
  if (typeof window !== "undefined") {
    window.dispatchEvent(new Event("sprints-changed"));
  }
  return s;
}

/** spec 0249(YPJ-325):侧栏 sprint 段默认展开行数上限;单点可调(5 未必科学,改这里即可;项目级配置另立票)。 */
export const SIDEBAR_SPRINT_LIMIT = 5;

/** spec 0263(YPJ-395):active/planned 按创建时间正序,completed 按完成时间逆序(无完成史用创建时间近似),未知状态垫底。 */
export function sortSidebarSprints<
  T extends {
    status: string;
    createdAt?: string | null;
    completedAt?: string | null;
  },
>(all: T[]): T[] {
  const rank: Record<string, number> = { active: 0, planned: 1, completed: 2 };
  const time = (v?: string | null) => {
    const n = v ? Date.parse(v) : NaN;
    return Number.isNaN(n) ? null : n;
  };
  return [...all].sort((a, b) => {
    const ra = rank[a.status] ?? 9;
    const rb = rank[b.status] ?? 9;
    if (ra !== rb) return ra - rb;
    const ta = time(
      a.status === "completed" ? (a.completedAt ?? a.createdAt) : a.createdAt,
    );
    const tb = time(
      b.status === "completed" ? (b.completedAt ?? b.createdAt) : b.createdAt,
    );
    if (ta === null || tb === null)
      return ta === null ? (tb === null ? 0 : 1) : -1;
    return a.status === "completed" ? tb - ta : ta - tb;
  });
}

/** spec 0249:active→planned→completed 取前 limit;active 超限全显;路由 sprint 保底追加(picked 可超 1)。 */
export function pickSidebarSprints<
  T extends {
    sprintId: string;
    status: string;
    createdAt?: string | null;
    completedAt?: string | null;
  },
>(
  all: T[],
  routeSprintId: string | null,
  limit: number = SIDEBAR_SPRINT_LIMIT,
): { picked: T[]; restCount: number } {
  const sorted = sortSidebarSprints(all);
  const activeCount = sorted.filter((s) => s.status === "active").length;
  const picked =
    activeCount > limit
      ? sorted.filter((s) => s.status === "active")
      : sorted.slice(0, limit);
  if (routeSprintId && !picked.some((s) => s.sprintId === routeSprintId)) {
    const route = sorted.find((s) => s.sprintId === routeSprintId);
    if (route) picked.push(route);
  }
  return { picked, restCount: all.length - picked.length };
}

/** 指派/移出 sprint(groupId=null = 移出);按类型替换归属,release 正交不受影响。 */
export async function assignSprint(
  key: string,
  itemId: string,
  sprintId: string | null,
): Promise<void> {
  const body =
    sprintId === null
      ? { groupId: null, groupType: await level1TypeKey(key) }
      : { groupId: sprintId };
  await api(`/api/items/${itemId}/group-membership`, {
    method: "PUT",
    body: JSON.stringify(body),
  });
}

/** spec 0113(YPJ-160):组改父——PATCH groups 扩 parentGroupId;置空由后端拒绝(两级项目不变量)。 */
export async function updateGroupParent(
  key: string,
  groupId: string,
  parentGroupId: string,
): Promise<void> {
  await api(`/api/projects/${key}/groups/${groupId}`, {
    method: "PATCH",
    body: JSON.stringify({ parentGroupId }),
  });
  evictProjectMeta(key); // meta.sprints 含 parentGroupId
}
