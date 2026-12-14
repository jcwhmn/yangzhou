"use client";

// YPJ-410(spec 0295 §2.2):日历数据源 = 甘特同源(只读计划条)。叶 item 判定:无任何子条目的 item。
import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import type { GanttRow } from "../../gantt/types";
import type { CalendarRow } from "../utils/monthGrid";

export type CalendarData = {
  rows: CalendarRow[] | null;
  loading: boolean;
  error: string | null;
  reload: () => void;
};

const toRow = (r: GanttRow): CalendarRow => ({
  itemId: r.itemId,
  number: r.number,
  title: r.title,
  startDate: r.startDate,
  dueDate: r.dueDate,
});

export default function useCalendarData(key: string): CalendarData {
  const [rows, setRows] = useState<CalendarRow[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const seqRef = useRef(0);

  const load = useCallback(async () => {
    const seq = ++seqRef.current;
    setError(null);
    try {
      const data = await api<{ rows: GanttRow[] }>(
        `/api/projects/${key}/gantt`,
      );
      if (seq !== seqRef.current) return; // 后发响应优先
      const parents = new Set(
        data.rows.map((r) => r.parentItemId).filter((p): p is string => !!p),
      );
      setRows(data.rows.filter((r) => !parents.has(r.itemId)).map(toRow));
    } catch {
      if (seq !== seqRef.current) return;
      setRows(null); // 失败不得伪装成「本月无任务」(spec 0295 §0)
      setError("load");
    }
  }, [key]);

  useEffect(() => {
    setRows(null);
    load().catch(() => {});
  }, [load]);

  return {
    rows,
    loading: rows === null && error === null,
    error,
    reload: load,
  };
}
