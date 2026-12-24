// YPJ-214(spec 0417):工作区 roadmap 泳道包络——从项目 gantt 可见行取起止包络。
import { parseLocal } from "@/lib/dates";
import { type GanttRow } from "../../p/[key]/gantt/types";

export type LaneEnvelope = { start: string; due: string };

const DATE_KEYS = [
  "startDate",
  "dueDate",
  "anchorDate",
  "actualStart",
  "actualEnd",
] as const;

/** 全局最早起始 ~ 最晚结束(计划/依赖锚/实际日期全参与);全行无日期返回 null。 */
export function laneEnvelope(rows: GanttRow[]): LaneEnvelope | null {
  let start: { t: number; s: string } | null = null;
  let due: { t: number; s: string } | null = null;
  for (const row of rows) {
    for (const k of DATE_KEYS) {
      const v = row[k];
      if (typeof v !== "string" || v === "") continue;
      const t = +parseLocal(v);
      if (!Number.isFinite(t)) continue;
      if (start === null || t < start.t) start = { t, s: v };
      if (due === null || t > due.t) due = { t, s: v };
    }
  }
  if (start === null || due === null) return null;
  return { start: start.s, due: due.s };
}
