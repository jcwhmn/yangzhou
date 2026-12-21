// 草稿保护(spec 0386 / YPJ-633 S1):未保存的评论/描述按 item+user 落 localStorage,7 天过期。
// 键 = yz-draft:<scope>:<userId>:<itemId>;空文本视为删除。读过期顺手清理。
export const DRAFT_TTL_MS = 7 * 24 * 60 * 60 * 1000;

export type DraftScope = "comment" | "description";

const KEY = (scope: DraftScope, userId: string, itemId: string) =>
  `yz-draft:${scope}:${userId}:${itemId}`;

type Stored = { v: 1; text: string; at: number };

function storage(): Storage | null {
  return typeof window === "undefined" ? null : window.localStorage;
}

export function draftKey(
  scope: DraftScope,
  userId: string,
  itemId: string,
): string {
  return KEY(scope, userId, itemId);
}

/** 读草稿;过期或损坏 → 删除并返回 null。 */
export function readDraft(
  scope: DraftScope,
  userId: string,
  itemId: string,
  now: number = Date.now(),
): string | null {
  const s = storage();
  if (!s || !userId || !itemId) return null;
  const raw = s.getItem(KEY(scope, userId, itemId));
  if (!raw) return null;
  let parsed: Stored;
  try {
    parsed = JSON.parse(raw) as Stored;
  } catch {
    s.removeItem(KEY(scope, userId, itemId));
    return null;
  }
  if (
    !parsed ||
    typeof parsed.text !== "string" ||
    typeof parsed.at !== "number" ||
    now - parsed.at > DRAFT_TTL_MS
  ) {
    s.removeItem(KEY(scope, userId, itemId));
    return null;
  }
  return parsed.text;
}

export function writeDraft(
  scope: DraftScope,
  userId: string,
  itemId: string,
  text: string,
  now: number = Date.now(),
): void {
  const s = storage();
  if (!s || !userId || !itemId) return;
  if (!text.trim()) {
    s.removeItem(KEY(scope, userId, itemId));
    return;
  }
  s.setItem(
    KEY(scope, userId, itemId),
    JSON.stringify({ v: 1, text, at: now }),
  );
}

export function clearDraft(
  scope: DraftScope,
  userId: string,
  itemId: string,
): void {
  storage()?.removeItem(KEY(scope, userId, itemId));
}

/** 节流写工厂:delay 内的多次写入压成一次(取最后一次文本);flush() 立即写未落盘的那次。 */
export function throttledDraftWriter(
  scope: DraftScope,
  userId: string,
  itemId: string,
  delay = 500,
): { write: (text: string) => void; flush: () => void; cancel: () => void } {
  let timer: ReturnType<typeof setTimeout> | null = null;
  let pending: string | null = null;
  const flush = () => {
    if (timer) {
      clearTimeout(timer);
      timer = null;
    }
    if (pending !== null) {
      writeDraft(scope, userId, itemId, pending);
      pending = null;
    }
  };
  return {
    write: (text: string) => {
      pending = text;
      if (timer) return;
      timer = setTimeout(() => {
        timer = null;
        if (pending !== null) {
          writeDraft(scope, userId, itemId, pending);
          pending = null;
        }
      }, delay);
    },
    flush,
    cancel: () => {
      if (timer) clearTimeout(timer);
      timer = null;
      pending = null;
    },
  };
}
