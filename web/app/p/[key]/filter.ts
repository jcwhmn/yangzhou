// YPJ-277(spec 0204):看板 assignee 过滤唯一真相源——page 与详情页导航(useItemNav)共用
import type { Filter } from "./types";

/** 兼容旧单值(null/"all"/"unassigned"/"blocked"/裸成员名)与新 JSON 数组;坏值一律回 [] */
export function parseFilter(raw: string | null): Filter {
  if (!raw) return [];
  if (raw.startsWith("[")) {
    try {
      const parsed: unknown = JSON.parse(raw);
      return Array.isArray(parsed) ? (parsed as Filter) : [];
    } catch {
      return [];
    }
  }
  return raw === "all" ? [] : [raw];
}

/** 空集 = 全部;special 与成员集互斥(交互保证),按序判定作防御兜底 */
export function applyFilter<
  T extends { assignee: string | null; blocked: boolean },
>(items: T[], f: Filter): T[] {
  if (f.length === 0) return items;
  if (f.includes("unassigned")) return items.filter((i) => !i.assignee);
  if (f.includes("blocked")) return items.filter((i) => i.blocked);
  return items.filter((i) => i.assignee !== null && f.includes(i.assignee));
}
