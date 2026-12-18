// YPJ-257(spec 0168):桶内 consecutive 浏览——桶 = 看板(跨列连续:状态列序 × boardOrder)→ backlog(API 序)→ planned L1 组(API 序);
// spec 0098:board ∩ backlog = ∅,planned 组成员两处皆不在;多组命中取首个(createdAt 序,正常一票一 L1 组)
import { useEffect, useRef, useState } from "react";

import { useRouter } from "next/navigation";

import { t } from "@/lib/texts";

import type { Item, Status } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

import { applyFilter, parseFilter } from "../../../filter";

/** YPJ-580 S3(spec 0344):聚合 nav 段——服务端只回桶内原列表与来源,prev/next 与过滤排序仍在客户端(看板过滤是 localStorage 状态,服务端算会分叉) */
export type NavBucket = {
  source: "board" | "backlog" | "group" | "none";
  items: Item[];
  groupId?: string | null;
};

export function useItemNav(
  item: Item | null,
  itemId: string,
  key: string,
  statuses: Status[],
  /** spec 0279(YPJ-424):切票前先交草稿(主列脏时 flush);存 ref——page 每渲染都是新函数,进 deps 会每键重挂监听 */
  beforeNavigate?: () => Promise<unknown> | void,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的桶数据(未到传 PREFETCH_WAIT)——桶选择与排序在服务端,prev/next 仍客户端算 */
  initial?: NavBucket | typeof PREFETCH_WAIT,
) {
  const router = useRouter();

  const beforeNavigateRef = useRef(beforeNavigate);
  beforeNavigateRef.current = beforeNavigate;

  const [nav, setNav] = useState<{
    prev: string | null;
    next: string | null;
    index: number;
    total: number;
  } | null>(null);

  // 首/尾边界轻提示(用户拍板 2026-11-25:无反应要有感知)
  const [navEdge, setNavEdge] = useState<string | null>(null);

  useEffect(() => {
    if (!item || initial === PREFETCH_WAIT || !initial) return;
    const byBoardOrder = (a: Item, b: Item) =>
      (a.boardOrder ?? Number.MAX_SAFE_INTEGER) -
        (b.boardOrder ?? Number.MAX_SAFE_INTEGER) ||
      a.number.localeCompare(b.number, undefined, { numeric: true });
    // 同看板 assignee 过滤(chip 多选集合语义,localStorage 持久化,YPJ-257/0168 + YPJ-277/0204):导航只在过滤后的可见集内
    const f = parseFilter(localStorage.getItem(`yz.board.filter.${key}`));
    const visible = (l: Item[]) => applyFilter(l, f);
    let list: Item[] | null = null;
    if (initial.source === "board") {
      // 用户拍板 2026-11-25:跨列连续浏览——状态按看板列序(workflow),列内 boardOrder 序,列尾接下一列首
      const rank = new Map(statuses.map((st, i) => [st.name, i]));
      list = visible(initial.items).sort(
        (a, b) =>
          (rank.get(a.status) ?? Number.MAX_SAFE_INTEGER) -
            (rank.get(b.status) ?? Number.MAX_SAFE_INTEGER) ||
          byBoardOrder(a, b),
      );
    } else if (initial.source === "backlog" || initial.source === "group") {
      // 同 backlog 页/组页表格口径:API 返回序,不重排
      list = visible(initial.items);
    }
    if (!list) {
      setNav(null);
      return;
    }
    const idx = list.findIndex((i) => i.itemId === itemId);
    setNav({
      prev: idx > 0 ? list[idx - 1].number : null,
      next: idx < list.length - 1 ? list[idx + 1].number : null,
      index: idx,
      total: list.length,
    });
  }, [item, itemId, key, statuses, initial]);

  // Ctrl+←/→ 桶内导航;文本编辑焦点让位(spec 0168)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!e.ctrlKey || (e.key !== "ArrowLeft" && e.key !== "ArrowRight"))
        return;
      const el = e.target as HTMLElement | null;
      if (
        el &&
        (el.isContentEditable ||
          ["INPUT", "TEXTAREA", "SELECT"].includes(el.tagName))
      )
        return;
      if (!nav) return;
      const target = e.key === "ArrowLeft" ? nav.prev : nav.next;
      if (target) {
        e.preventDefault();
        void (async () => {
          await beforeNavigateRef.current?.();
          router.push(`/p/${key}/i/${target}`);
        })();
      } else {
        e.preventDefault();
        setNavEdge(e.key === "ArrowLeft" ? t.item.navFirst : t.item.navLast);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [nav, key, router]);

  return { nav, navEdge, setNavEdge };
}
