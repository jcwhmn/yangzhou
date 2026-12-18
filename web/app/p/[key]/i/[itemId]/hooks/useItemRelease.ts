// YPJ-257 页面重构(纯结构):release 挂接域状态与动作自 page 下沉
// YPJ-201(US-R4,spec 0134):release 挂接——下拉只含 planned;released 历史不可达
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import { PREFETCH_WAIT } from "./prefetch";

export type ReleaseLite = {
  releaseId: string;
  name: string;
  status: string;
};

/** 聚合 release 段:挂接(1 次) + 项目 release 列表 */
export type ReleaseSection = {
  releaseId: string | null;
  releases: ReleaseLite[];
};

export function useItemRelease(
  key: string,
  itemId: string,
  setError: (msg: string) => void,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的挂接 + 项目 release 列表(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?: ReleaseSection | typeof PREFETCH_WAIT,
) {
  const [releases, setReleases] = useState<ReleaseLite[]>([]);

  const [releaseId, setReleaseId] = useState<string | null>(null);

  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setReleaseId(initial.releaseId);
      setReleases(initial.releases.filter((r) => r.status === "planned"));
      return;
    }
    if (itemId) {
      api<{ releaseId: string | null }>(
        `/api/items/${itemId}/release-membership`,
      )
        .then((m) => setReleaseId(m.releaseId))
        .catch(() => setReleaseId(null));
    }
    api<ReleaseLite[]>(`/api/projects/${key}/releases`)
      .then((rs) => setReleases(rs.filter((r) => r.status === "planned")))
      .catch(() => setReleases([]));
  }, [key, itemId, initial]);

  const setReleaseMembership = useCallback(
    async (next: string | null) => {
      try {
        const m = await api<{ releaseId: string | null }>(
          `/api/items/${itemId}/release-membership`,
          {
            method: "PUT",
            body: JSON.stringify({ releaseId: next }),
          },
        );
        setReleaseId(m.releaseId);
      } catch (e) {
        setError(e instanceof Error ? e.message : "挂接失败");
      }
    },
    [itemId, setError],
  );

  return { releases, releaseId, setReleaseMembership };
}
