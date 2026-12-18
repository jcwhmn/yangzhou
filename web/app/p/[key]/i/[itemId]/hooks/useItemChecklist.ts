// YPJ-257 页面重构(纯结构):清单域状态与动作自 page 下沉
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import type { Checklist } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export function useItemChecklist(
  itemId: string,
  setError: (msg: string) => void,
  /** YPJ-580(spec 0344 S1):清单只在「依赖+清单」页签用——页面传 tab 条件实现懒取;缺省 true 保持旧语义 */
  enabled = true,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的清单(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?: Checklist | null | typeof PREFETCH_WAIT,
) {
  const [checklist, setChecklist] = useState<Checklist | null>(null);

  const [newCheckText, setNewCheckText] = useState("");

  const reloadChecklist = useCallback(async () => {
    setChecklist(
      await api<Checklist>(`/api/items/${itemId}/checklist`).catch(() => null),
    );
  }, [itemId]);

  // YPJ-580(spec 0344 S1):改「页签激活才拉」——首屏不再为一个隐藏页签发一条 GET。
  // YPJ-344(A76) 的原意(首开页签可见)由「首次进入页签时 enabled 变 true」保证。
  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setChecklist(initial);
      return;
    }
    if (enabled && itemId) void reloadChecklist();
  }, [enabled, itemId, reloadChecklist, initial]);

  const addCheckEntry = useCallback(async () => {
    if (!newCheckText.trim()) return;

    setError("");

    try {
      await api(`/api/items/${itemId}/checklist`, {
        method: "POST",

        body: JSON.stringify({ text: newCheckText.trim() }),
      });

      setNewCheckText("");

      await reloadChecklist();
    } catch (e) {
      setError(e instanceof Error ? e.message : "添加失败");
    }
  }, [itemId, newCheckText, reloadChecklist, setError]);

  const toggleCheckEntry = useCallback(
    async (entryId: string, done: boolean) => {
      await api(`/api/checklist/${entryId}`, {
        method: "PATCH",
        body: JSON.stringify({ done }),
      }).catch(() => {});

      await reloadChecklist();
    },
    [reloadChecklist],
  );

  const removeCheckEntry = useCallback(
    async (entryId: string) => {
      await api(`/api/checklist/${entryId}`, {
        method: "DELETE",
      }).catch(() => {});

      await reloadChecklist();
    },
    [reloadChecklist],
  );

  return {
    checklist,
    newCheckText,
    setNewCheckText,
    addCheckEntry,
    toggleCheckEntry,
    removeCheckEntry,
    reloadChecklist,
  };
}
