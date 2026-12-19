"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { toSprint } from "@/lib/sprints";
import { getProjectMeta } from "@/lib/projectMeta";
import {
  type Burndown,
  type GroupPage,
  type Item,
  type Sprint,
  type SprintTimelineRow,
  type Status,
  type TypeWorkflow,
} from "../types";

/** 选择器候选排序:active→planned→completed(未知状态排末)。 */
const rank = (status: string) =>
  (({ active: 0, planned: 1, completed: 2 }) as Record<string, number>)[
    status
  ] ?? 9;

/** useSprintData(YPJ-252 spec 0155 拍板 1:单屏单一数据球收数据层;动作编排与弹窗态留 page) */
export function useSprintData(projectKey: string, groupId: string) {
  const [sprint, setSprint] = useState<Sprint | null>(null);
  // 0110:版本号防乱序覆盖——初始加载的慢响应不得覆盖动作后的本地状态(单步弹出后点击更快,竞态实测)
  const sprintVer = useRef(0);
  const [items, setItems] = useState<Item[] | null>(null);
  const [statuses, setStatuses] = useState<Status[]>([]);
  const [error, setError] = useState("");
  const [gone, setGone] = useState(false);
  // spec 0114:全量组——处置目标树/开始提示按本组类型取候选(L1-only 不再够用)
  const [groups, setGroups] = useState<Sprint[]>([]);
  // spec 0114:上一层组选项(null=顶层组/平面项目,不渲染选择器)
  const [parentSel, setParentSel] = useState<{
    name: string;
    options: { sprintId: string; name: string }[];
  } | null>(null);
  // spec 0114:level-1 类型 key(判定本组是否叶层;null=项目无组类型)
  const [l1Key, setL1Key] = useState<string | null>(null);
  // spec 0114:本组类型显示名(按钮/确认弹窗文案「开始{类型名}」动态化)
  const [typeName, setTypeName] = useState<string | null>(null);
  const [wf, setWf] = useState<TypeWorkflow[]>([]);
  /** YPJ-582 S2(spec 0348):燃尽随聚合带回;null = 组无起止日期(渲染空态,不再发会 400 的请求)。 */
  const [burndown, setBurndown] = useState<Burndown | null>(null);
  const [timeline, setTimeline] = useState<SprintTimelineRow[]>([]);

  /** 组页首屏:一次 `GET /groups/{id}/page` 拿全部(YPJ-582 S2)。 */
  const load = useCallback(async (): Promise<GroupPage | null> => {
    const ver = ++sprintVer.current;
    // spec 0319(YPJ-551):重载成功即清上一次报错(失败由 catch 覆写)
    setError("");
    try {
      // statuses 仍吃 meta(S1);meta 按项目 TTL 缓存,第二次进同项目 0 条
      const [m, p] = await Promise.all([
        getProjectMeta(projectKey),
        api<GroupPage>(`/api/projects/${projectKey}/groups/${groupId}/page`),
      ]);
      if (sprintVer.current === ver) setSprint(toSprint(p.group)); // YPJ-345(A77):守卫为 sprint 唯一写入口,慢首响不覆盖动作后本地状态
      setItems(p.items);
      setStatuses(m.project.statuses);
      // 线型是统一组 DTO(groupId):处置/开始流的候选都按 sprintId 取,必领映射(YPJ-582 返工)
      setGroups(p.groups.map(toSprint));
      // spec 0114:level-1 类型 key 判定叶层;类型名供「开始{类型名}」按钮
      setL1Key(p.typeLevel === 1 ? p.group.typeKey : null);
      setTypeName(p.typeName ?? null);
      setWf(p.workflow ?? []);
      setTimeline(p.timeline ?? []);
      setBurndown(p.burndown ?? null);
      // spec 0114/YPJ-582:上层组候选随组页一次回(原按本组类型自拉 /group-types + /groups 两条)
      setParentSel(
        p.parentTypeName
          ? {
              name: p.parentTypeName,
              options: [...p.parentCandidates]
                .map(toSprint)
                .sort((a, b) => rank(a.status) - rank(b.status))
                .map((s) => ({ sprintId: s.sprintId, name: s.name })),
            }
          : null,
      );
      return p;
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) setGone(true);
      else setError(e instanceof Error ? e.message : "加载失败");
      return null;
    }
  }, [projectKey, groupId]);

  useEffect(() => {
    void load();
  }, [load]);

  return {
    sprint,
    setSprint,
    sprintVer,
    items,
    setItems,
    statuses,
    groups,
    l1Key,
    typeName,
    wf,
    burndown,
    timeline,
    load,
    parentSel,
    error,
    setError,
    gone,
  };
}
