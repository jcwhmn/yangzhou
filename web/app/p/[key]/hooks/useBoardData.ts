"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { api, apiEtag } from "@/lib/api";
import { pollWhileVisible } from "@/lib/poll";
import { listSprints } from "@/lib/sprints";
import { EstimateScale } from "@/lib/estimate";
import type { Item, SprintLite, Status } from "../types";

/** YPJ-577(spec 0340 §2.3):逐项引用相等 = 数据没变(轮询反序列化必然新数组,故只防重复 setState)。 */
function sameRefs<T>(a: T[], b: T[]): boolean {
  return a.length === b.length && a.every((v, i) => v === b[i]);
}

/** YPJ-589(spec 0352):同 itemId + 逐字段相等(数组字段按值比)= 环比没变,可沿用旧对象引用。 */
function sameItem(a: Item, b: Item): boolean {
  if (a === b) return true;
  if (a.itemId !== b.itemId) return false;
  const keys = Object.keys(a) as (keyof Item)[];
  if (keys.length !== Object.keys(b).length) return false;
  return keys.every((k) => {
    const x = a[k] as unknown;
    const y = b[k] as unknown;
    if (x === y) return true;
    return (
      Array.isArray(x) &&
      Array.isArray(y) &&
      JSON.stringify(x) === JSON.stringify(y)
    );
  });
}

/** 轮询响应必是全新反序列化对象:未变的票沿用上一轮引用,才让 BoardCard 的 memo 有意义。 */
function reuseItems(prev: Item[], next: Item[]): Item[] {
  if (sameRefs(prev, next)) return prev;
  // 顺序/长度与内容全等 → 整轮引用不变(零渲染)
  if (
    prev.length === next.length &&
    next.every((it, i) => sameItem(prev[i], it))
  )
    return prev;
  const byId = new Map(prev.map((it) => [it.itemId, it]));
  return next.map((it) => {
    const old = byId.get(it.itemId);
    return old && sameItem(old, it) ? old : it;
  });
}

/** 看板数据球:project+board+sprints 三拉并行(YPJ-571/spec 0336);30s 自动刷新(V9-Q3)+ `yz:project-changed` 广播重拉(YPJ-13)+ last-project 记忆(V11-S1)。setItems 外露供 moveTo 乐观更新。 */
export default function useBoardData(key: string) {
  const [statuses, setStatuses] = useState<Status[]>([]);
  const [items, setItems] = useState<Item[]>([]);
  const [activeSprints, setActiveSprints] = useState<SprintLite[]>([]);
  const [sprints, setSprints] = useState<SprintLite[]>([]);
  const [estScales, setEstScales] = useState<EstimateScale[]>([]);
  const [estRequired, setEstRequired] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  // YPJ-571(spec 0336):请求序号——并发/轮询/手动刷新交错时丢弃过期响应
  const seqRef = useRef(0);
  // YPJ-593(spec 0362):上次看板 ETag——轮询带 If-None-Match,304 时整板沿用(零 setState)
  const etagRef = useRef<string | null>(null);
  // YPJ-605(spec 0366):轮询 tick 计数——每 10 tick 一次 deep(全量拉 project/sprints),其余只打 /board
  const tickRef = useRef(0);
  // YPJ-605(spec 0366):上次 project/sprints 载荷——deep tick 且 304 时同内容沿用旧引用,免无谓渲染
  const projectRef = useRef<{
    statuses: Status[];
    estimateScales: EstimateScale[];
    estimateRequired: boolean;
  } | null>(null);
  const sprintsRef = useRef<SprintLite[] | null>(null);

  // V11-S1:记录最后访问的项目(spec 0183 §2.4:改走 api(),401 与页面其它请求一致踢出)
  useEffect(() => {
    if (localStorage.getItem("yz-token") && key) {
      api(`/api/members/me/last-project`, {
        method: "PUT",
        body: JSON.stringify({ key: String(key) }),
      }).catch(() => {});
    }
  }, [key]);

  // YPJ-577(spec 0340 D1):轮询 tick 传 polling=true → retries 0(后端过载不再 ×3 放大);手刷/挂载/广播仍走缺省重试
  const load = useCallback(
    async (polling = false) => {
      const seq = ++seqRef.current;
      const opts = polling ? { retries: 0 } : undefined;
      try {
        // YPJ-605(spec 0366):deep tick(每 10 个轮询 tick ≈5 分钟)才全量拉 project/sprints,
        // 其余 tick 只打 /board(ETag 304 时真零 setState、零渲染);手动刷新/挂载恒 deep
        const deep = !polling || (tickRef.current += 1) % 10 === 0;
        // V9-S1:item 列表自带 feasSignal 冗余,不再单 feasibility 调用
        // YPJ-29:看板数据范围由后端决定(active sprint 的 items;无 active → 全量)
        // YPJ-593(spec 0362):轮询带上次 ETag,后端命中 304 时不装配不传体
        const boardFetch = apiEtag<{
          activeGroups: {
            groupId: string;
            name: string;
            status: string;
            parentGroupId: string | null;
          }[];
          items: Item[];
        }>(
          `/api/projects/${key}/board`,
          polling ? etagRef.current : null,
          opts,
        );
        const [project, boardRes, sprintList] = await Promise.all([
          api<{
            statuses: Status[];
            estimateScales: EstimateScale[];
            estimateRequired: boolean;
          }>(`/api/projects/${key}`, {}, opts),
          // V9-S1:item 列表自带 feasSignal 冗余,不再单 feasibility 调用
          // YPJ-29:看板数据范围由后端决定(active sprint 的 items;无 active → 全量)
          // YPJ-593(spec 0362):轮询带上次 ETag,后端命中 304 时不装配不传体
          apiEtag<{
            activeGroups: {
              groupId: string;
              name: string;
              status: string;
              parentGroupId: string | null;
            }[];
            items: Item[];
          }>(
            `/api/projects/${key}/board`,
            polling ? (etagRef.current ?? 'W/"init"') : null, // YPJ-606(spec 0368 §2):后端无头不再回 ETag,轮询首 tick 占位头引导一次(必不命中→200+ETag)
            opts,
          ),
          listSprints(key, opts),
          deep
            ? api<{
                statuses: Status[];
                estimateScales: EstimateScale[];
                estimateRequired: boolean;
              }>(`/api/projects/${key}`, {}, opts)
            : null,
          boardFetch,
          deep ? listSprints(key, opts) : null,
        ]);
        if (seq !== seqRef.current) return; // 已被更新的 load 取代
        if (boardRes.notModified) {
          // YPJ-605(spec 0366):304 且非 deep = 全程零 setState,真零渲染
          if (!deep || !project || !sprintList) return;
          // deep tick 命中 304:project/sprints 同内容沿用旧引用,变了才更新
          if (JSON.stringify(projectRef.current) !== JSON.stringify(project)) {
            projectRef.current = project;
            setStatuses(project.statuses);
            setEstScales(project.estimateScales ?? []);
            setEstRequired(project.estimateRequired ?? false);
          }
          if (
            JSON.stringify(sprintsRef.current) !== JSON.stringify(sprintList)
          ) {
            sprintsRef.current = sprintList;
            setSprints(sprintList);
          }
          return;
        }
        etagRef.current = boardRes.etag ?? etagRef.current;
        if (project) {
          projectRef.current = project;
          setStatuses(project.statuses);
          setEstScales(project.estimateScales ?? []);
          setEstRequired(project.estimateRequired ?? false);
        }
        if (sprintList) {
          sprintsRef.current = sprintList;
          setSprints(sprintList);
        }
        const board = boardRes.data;
        setActiveSprints(
          (board.activeGroups ?? []).map((g) => ({
            ...g,
            sprintId: g.groupId,
          })),
        ); // YPJ-498:board 回 groupId,这里才映射成 sprintId
        // YPJ-577(spec 0340 §2.3):同引用短路;YPJ-589:新对象但内容未变的票复用旧引用,免整板重渲染
        setItems((prev) => reuseItems(prev, board.items));
      } catch (e) {
        if (seq !== seqRef.current) return;
        setError(e instanceof Error ? e.message : "加载失败");
      } finally {
        if (seq === seqRef.current) setLoading(false);
      }
    },
    [key],
  );

  useEffect(() => {
    load();
  }, [load]);

  // 项目级面板(工作流/成员)改动 → 刷新本页数据(面板已上移至 layout,YPJ-13)
  useEffect(() => {
    const h = () => load();
    window.addEventListener("yz:project-changed", h);
    return () => window.removeEventListener("yz:project-changed", h);
  }, [load]);

  // V9-Q3:看板 30s 自动刷新(手刷按钮同函数);YPJ-571:依赖 [load] 修 stale closure;
  // YPJ-577(spec 0340 §2.2):隐藏跳过 + 回前台补刷一次,统一走 pollWhileVisible
  useEffect(() => pollWhileVisible(() => void load(true), 30000), [load]);

  return {
    statuses,
    items,
    setItems,
    activeSprints,
    sprints,
    estScales,
    estRequired,
    loading,
    error,
    setError,
    load,
  };
}
