// YPJ-257 页面重构(纯结构):工时域状态与动作自 page 下沉(reloadItem 供计时起止后回刷 item 工时合计)
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import { t } from "@/lib/texts";

import type { TimeEntry, SuggestedEntry } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export function useItemTime(
  itemId: string,
  setError: (msg: string) => void,
  reloadItem: () => Promise<void>,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的工时(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?:
    { entries: TimeEntry[]; totalMinutes: number } | typeof PREFETCH_WAIT,
) {
  const [timeLog, setTimeLog] = useState<{
    entries: TimeEntry[];
    totalMinutes: number;
  } | null>(null);

  const [manualMinutes, setManualMinutes] = useState("");

  const [manualNote, setManualNote] = useState("");

  const [suggestions, setSuggestions] = useState<SuggestedEntry[] | null>(null);

  const [suggestionsBusy, setSuggestionsBusy] = useState(false);

  const reloadTimeLog = useCallback(async () => {
    if (!itemId) return;
    await api<{ entries: TimeEntry[]; totalMinutes: number }>(
      `/api/items/${itemId}/time-entries`,
    )
      .then(setTimeLog)
      .catch(() => {});
  }, [itemId]);

  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setTimeLog(initial);
      return;
    }
    if (!itemId) return;
    api<{ entries: TimeEntry[]; totalMinutes: number }>(
      `/api/items/${itemId}/time-entries`,
    )
      .then(setTimeLog)
      .catch(() => {});
  }, [itemId, initial]);

  const startTimer = useCallback(async () => {
    setError("");

    try {
      await api(`/api/items/${itemId}/time-entries`, {
        method: "POST",
        body: JSON.stringify({ minutes: null }),
      });

      await Promise.all([reloadItem(), reloadTimeLog()]);
    } catch (e) {
      setError(e instanceof Error ? e.message : t.time.failed);
    }
  }, [itemId, reloadItem, setError]);

  const loadSuggestions = useCallback(async () => {
    setError("");

    setSuggestionsBusy(true);

    try {
      setSuggestions(
        await api<SuggestedEntry[]>(
          `/api/items/${itemId}/time-entry-suggestions`,
        ),
      );
    } catch (e) {
      setError(e instanceof Error ? e.message : t.time.failed);
    } finally {
      setSuggestionsBusy(false);
    }
  }, [itemId, setError]);

  const logSuggestion = useCallback(
    async (s: SuggestedEntry) => {
      setError("");

      setSuggestionsBusy(true);

      try {
        await api(`/api/items/${itemId}/time-entries`, {
          method: "POST",

          body: JSON.stringify({
            minutes: null,
            startedAt: s.startedAt,
            endedAt: s.endedAt,
            note: s.note,
          }),
        });

        setSuggestions((prev) => (prev ?? []).filter((x) => x.ref !== s.ref));

        await Promise.all([reloadItem(), reloadTimeLog()]);
      } catch (e) {
        setError(e instanceof Error ? e.message : t.time.failed);
      } finally {
        setSuggestionsBusy(false);
      }
    },
    [itemId, reloadItem, setError],
  );

  const stopTimer = useCallback(
    async (entryId: string) => {
      setError("");

      try {
        await api(`/api/time-entries/${entryId}/stop`, { method: "POST" });

        await Promise.all([reloadItem(), reloadTimeLog()]);
      } catch (e) {
        setError(e instanceof Error ? e.message : t.time.failed);
      }
    },
    [itemId, reloadItem, setError],
  );

  const addManual = useCallback(async () => {
    const m = Number(manualMinutes);

    if (!m || m <= 0) return;

    setError("");

    try {
      await api(`/api/items/${itemId}/time-entries`, {
        method: "POST",

        body: JSON.stringify({ minutes: m, note: manualNote.trim() || null }),
      });

      setManualMinutes("");

      setManualNote("");

      await Promise.all([reloadItem(), reloadTimeLog()]);
    } catch (e) {
      setError(e instanceof Error ? e.message : t.time.failed);
    }
  }, [itemId, manualMinutes, manualNote, reloadItem, setError]);

  const updateEntry = useCallback(
    async (
      entryId: string,
      patch: { minutes?: number; note?: string | null; confirm?: boolean },
    ) => {
      setError("");

      try {
        await api(`/api/time-entries/${entryId}`, {
          method: "PATCH",

          body: JSON.stringify(patch),
        });

        await Promise.all([reloadItem(), reloadTimeLog()]);
      } catch (e) {
        setError(e instanceof Error ? e.message : t.time.failed);
      }
    },
    [reloadItem, reloadTimeLog, setError],
  );

  const deleteEntry = useCallback(
    async (entryId: string) => {
      setError("");

      try {
        await api(`/api/time-entries/${entryId}`, { method: "DELETE" });

        await Promise.all([reloadItem(), reloadTimeLog()]);
      } catch (e) {
        setError(e instanceof Error ? e.message : t.time.failed);
      }
    },
    [reloadItem, reloadTimeLog, setError],
  );

  return {
    timeLog,
    reloadTimeLog,
    manualMinutes,
    setManualMinutes,
    manualNote,
    setManualNote,
    suggestions,
    suggestionsBusy,
    startTimer,
    stopTimer,
    addManual,
    updateEntry,
    deleteEntry,
    loadSuggestions,
    logSuggestion,
  };
}
