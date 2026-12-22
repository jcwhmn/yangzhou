/** spec 0395(YPJ-620):正文 `KEY-编号` 引用——切段、批量解析与模块级缓存。 */

export type ItemRefSegment =
  { kind: "text"; value: string } | { kind: "ref"; key: string };

export type ResolvedItemRef = {
  key: string;
  itemId: string;
  projectKey: string;
  title: string;
  status: string;
};

/** 引用键:大写项目 KEY + 非 0 开头编号;前后不得紧邻字母/数字/连字符(避免吞 `ABC-YPJ-1`) */
const REF_RE =
  /(?<![A-Za-z0-9_-])([A-Z][A-Z0-9]*-[1-9][0-9]*)(?![0-9A-Za-z_-])/g;

export function parseItemRefs(text: string): ItemRefSegment[] {
  const out: ItemRefSegment[] = [];
  let last = 0;
  for (const m of text.matchAll(REF_RE)) {
    const i = m.index;
    if (i > last) out.push({ kind: "text", value: text.slice(last, i) });
    out.push({ kind: "ref", key: m[1] });
    last = i + m[0].length;
  }
  if (last < text.length) out.push({ kind: "text", value: text.slice(last) });
  return out;
}

/** 去重保序,仅收引用段键(渲染体一次请求用)。 */
export function collectRefKeys(text: string): string[] {
  return [
    ...new Set(
      parseItemRefs(text)
        .filter((s): s is { kind: "ref"; key: string } => s.kind === "ref")
        .map((s) => s.key),
    ),
  ];
}

// 模块级缓存:命中结果直接复用;未命中的键记在 misses,跨渲染不重复请求(§3.3)
const hits = new Map<string, ResolvedItemRef>();
const misses = new Set<string>();

export function clearItemRefCache(): void {
  hits.clear();
  misses.clear();
}

/** 批量解析(只发缓存未覆盖的键,一次请求);失败按「未解析」处理,不抛。 */
export async function resolveItemRefs(
  keys: string[],
  fetcher: (keys: string[]) => Promise<ResolvedItemRef[]>,
): Promise<Map<string, ResolvedItemRef>> {
  const pending = keys.filter((k) => !hits.has(k) && !misses.has(k));
  if (pending.length > 0) {
    try {
      const rows = await fetcher(pending);
      for (const r of rows) hits.set(r.key, r);
      for (const k of pending) if (!hits.has(k)) misses.add(k);
    } catch {
      return new Map(hits); // 网络失败不落 misses,下次重试
    }
  }
  return new Map(hits);
}
