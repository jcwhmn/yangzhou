/** spec 0400(YPJ-619):稳定提及 `@{uuid}` —— 切段、收集与批量解析(形态与 itemRefs.ts 同构)。 */

export type MentionSegment =
  { kind: "text"; value: string } | { kind: "mention"; id: string };

/** 未知成员回落文案(与后端 MentionCodec.UNKNOWN 同文;不裸露 uuid) */
export const MENTION_UNKNOWN = "未知成员";

/** 稳定 token:合法 hex UUID;非法形态(短/非 hex)按纯文本走 */
const TOKEN_RE =
  /@\{([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\}/g;

export function parseMentions(text: string): MentionSegment[] {
  const out: MentionSegment[] = [];
  let last = 0;
  for (const m of text.matchAll(TOKEN_RE)) {
    const i = m.index;
    if (i > last) out.push({ kind: "text", value: text.slice(last, i) });
    out.push({ kind: "mention", id: m[1] });
    last = i + m[0].length;
  }
  if (last < text.length) out.push({ kind: "text", value: text.slice(last) });
  return out;
}

/** 去重保序,仅收提及 id(渲染体一次请求用)。 */
export function collectMentionIds(text: string): string[] {
  return [
    ...new Set(
      parseMentions(text)
        .filter(
          (s): s is { kind: "mention"; id: string } => s.kind === "mention",
        )
        .map((s) => s.id),
    ),
  ];
}

// 模块级缓存:与 itemRefs 同构(spec 0400 §2.3);未命中的 id 记在 misses,跨渲染不重复请求
const hits = new Map<string, string>();
const misses = new Set<string>();

export function clearMentionCache(): void {
  hits.clear();
  misses.clear();
}

/** 批量解析(只发缓存未覆盖的 id,一次请求);失败按「未解析」处理,不抛。未知 id 端点不返回 → 落 misses。 */
export async function resolveMentions(
  ids: string[],
  fetcher: (ids: string[]) => Promise<Record<string, string>>,
): Promise<Map<string, string>> {
  const pending = ids.filter((k) => !hits.has(k) && !misses.has(k));
  if (pending.length > 0) {
    try {
      const rows = await fetcher(pending);
      for (const [id, name] of Object.entries(rows)) hits.set(id, name);
      for (const k of pending) if (!hits.has(k)) misses.add(k);
    } catch {
      return new Map(hits); // 网络失败不落 misses,下次重试
    }
  }
  return new Map(hits);
}
