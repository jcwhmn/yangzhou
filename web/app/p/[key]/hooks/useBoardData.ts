"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { listSprints } from "@/lib/sprints";
import { EstimateScale } from "@/lib/estimate";
import type { Item, SprintLite, Status } from "../types";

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

  // V11-S1:记录最后访问的项目(spec 0183 §2.4:改走 api(),401 与页面其它请求一致踢出)
  useEffect(() => {
    if (localStorage.getItem("yz-token") && key) {
      api(`/api/members/me/last-project`, {
        method: "PUT",
        body: JSON.stringify({ key: String(key) }),
      }).catch(() => {});
    }
  }, [key]);

  const load = useCallback(async () => {
    const seq = ++seqRef.current;
    try {
      // YPJ-571(spec 0336):project/board/sprints 由串行改并行(原 project → board → listSprints 三连 await)
      const [project, board, sprintList] = await Promise.all([
        api<{
          statuses: Status[];
          estimateScales: EstimateScale[];
          estimateRequired: boolean;
        }>(`/api/projects/${key}`),
        // V9-S1:item 列表自带 feasSignal 冗余,不再单 feasibility 调用
        // YPJ-29:看板数据范围由后端决定(active sprint 的 items;无 active → 全量)
        api<{
          activeGroups: {
            groupId: string;
            name: string;
            status: string;
            parentGroupId: string | null;
          }[];
          items: Item[];
        }>(`/api/projects/${key}/board`),
        listSprints(key),
      ]);
      if (seq !== seqRef.current) return; // 已被更新的 load 取代
      setStatuses(project.statuses);
      setEstScales(project.estimateScales ?? []);
      setEstRequired(project.estimateRequired ?? false);
      setActiveSprints(
        (board.activeGroups ?? []).map((g) => ({ ...g, sprintId: g.groupId })),
      ); // YPJ-498:board 回 groupId,这里才映射成 sprintId
      setItems(board.items);
      setSprints(sprintList);
    } catch (e) {
      if (seq !== seqRef.current) return;
      setError(e instanceof Error ? e.message : "加载失败");
    } finally {
      if (seq === seqRef.current) setLoading(false);
    }
  }, [key]);

  useEffect(() => {
    load();
  }, [load]);

  // 项目级面板(工作流/成员)改动 → 刷新本页数据(面板已上移至 layout,YPJ-13)
  useEffect(() => {
    const h = () => load();
    window.addEventListener("yz:project-changed", h);
    return () => window.removeEventListener("yz:project-changed", h);
  }, [load]);

  // V9-Q3:看板 30s 自动刷新(手刷按钮同函数);YPJ-571(spec 0336):依赖 [load] 修 stale closure,标签页隐藏时跳过
  useEffect(() => {
    const t = setInterval(() => {
      if (document.hidden) return;
      load();
    }, 30000);
    return () => clearInterval(t);
  }, [load]);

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
