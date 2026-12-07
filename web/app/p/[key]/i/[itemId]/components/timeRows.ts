// YPJ-272:工时争议判定纯函数(spec 0255 §2.3)——auto 行与同成员 manual 行区间半开重叠即标
import type { TimeEntry } from "../types";

/** 区间 [startedAt, endedAt);排除 running(endedAt=null);首尾相接不算重叠 */
export function disputedIds(entries: TimeEntry[]): Set<string> {
  const manual = entries.filter(
    (e) => e.source === "manual" && e.endedAt !== null,
  );
  const disputed = new Set<string>();
  for (const a of entries) {
    if (a.source !== "auto" || a.endedAt === null) continue;
    const overlap = manual.some(
      (m) =>
        m.member === a.member &&
        m.startedAt < a.endedAt! &&
        a.startedAt < m.endedAt!,
    );
    if (overlap) disputed.add(a.timeEntryId);
  }
  return disputed;
}
