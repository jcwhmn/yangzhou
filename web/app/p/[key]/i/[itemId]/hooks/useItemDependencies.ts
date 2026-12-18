// YPJ-257 页面重构(纯结构):依赖域状态与动作自 page 下沉
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import type { Dep } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export type DepList = { dependencies: Dep[]; blocked: boolean };

export function useItemDependencies(
  itemId: string,
  setError: (msg: string) => void,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的依赖(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?: DepList | typeof PREFETCH_WAIT,
) {
  const [deps, setDeps] = useState<Dep[] | null>(null);

  const [depBlocked, setDepBlocked] = useState(false);

  const [depAddOpen, setDepAddOpen] = useState(false);

  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setDeps(initial.dependencies);
      setDepBlocked(initial.blocked);
      return;
    }
    if (!itemId) return;
    api<DepList>(`/api/items/${itemId}/dependencies`)
      .then((d) => {
        setDeps(d.dependencies);
        setDepBlocked(d.blocked);
      })
      .catch(() => {});
  }, [itemId, initial]);

  const addDependency = useCallback(
    async (dependsOnItemId: string) => {
      if (!dependsOnItemId) return;

      setError("");

      try {
        await api(`/api/items/${itemId}/dependencies`, {
          method: "POST",

          body: JSON.stringify({ dependsOnItemId }),
        });

        setDepAddOpen(false);

        const d = await api<{ dependencies: Dep[]; blocked: boolean }>(
          `/api/items/${itemId}/dependencies`,
        );

        setDeps(d.dependencies);
        setDepBlocked(d.blocked);
      } catch (e) {
        setError(e instanceof Error ? e.message : "添加失败");
      }
    },
    [itemId, setError],
  );

  const removeDep = useCallback(
    async (rowId: string) => {
      await api(`/api/dependencies/${rowId}`, { method: "DELETE" }).catch(
        () => {},
      );

      const d = await api<{ dependencies: Dep[]; blocked: boolean }>(
        `/api/items/${itemId}/dependencies`,
      );

      setDeps(d.dependencies);
      setDepBlocked(d.blocked);
    },
    [itemId],
  );

  return {
    deps,
    depBlocked,
    depAddOpen,
    setDepAddOpen,
    addDependency,
    removeDep,
  };
}
