"use client";

import { api } from "@/lib/api";
import { pollWhileVisible } from "@/lib/poll";

/**
 * V9-Q4:未读数模块级单例 store。
 * 全局唯一 30s 定时器 + focus 刷新;订阅者(AppNav)只管显示;通知页已读后 bump()。
 */
type Listener = (count: number) => void;

let count = 0;
let stopTimer: (() => void) | null = null;
const listeners = new Set<Listener>();
let inflight = false;

function hasToken(): boolean {
  return typeof window !== "undefined" && !!localStorage.getItem("yz-token");
}

async function refresh(): Promise<void> {
  if (!hasToken() || inflight) return;
  inflight = true;
  try {
    // YPJ-577(spec 0340 D1):轮询请求不重试(全局常驻 + 多标签页,过载时 3× 放大最贵)
    const res = await api<{ count: number }>(
      "/api/notifications/unread-count",
      {},
      { retries: 0 },
    );
    set(res.count);
  } catch {
    /* 静默:铃铛只是提示 */
  } finally {
    inflight = false;
  }
}

function set(v: number) {
  if (v === count) return;
  count = v;
  listeners.forEach((l) => l(count));
}

/** 通知页已读等操作后调用,强制重拉。 */
export function bumpUnread(): void {
  void refresh();
}

export function subscribeUnread(l: Listener): () => void {
  listeners.add(l);
  l(count);
  if (!stopTimer) {
    // YPJ-577(spec 0340 §2.2):改 pollWhileVisible(隐藏跳过 + 回前台补刷);focus 保留不动(语义不同,D4)
    stopTimer = pollWhileVisible(() => void refresh(), 30000);
    void refresh();
    if (typeof window !== "undefined") {
      window.addEventListener("focus", refresh);
    }
  }
  return () => {
    listeners.delete(l);
    if (listeners.size === 0 && stopTimer) {
      stopTimer();
      stopTimer = null;
      // YPJ-359:focus 监听与 timer 成对移除,否则全退订→再订阅会叠加 handler
      if (typeof window !== "undefined") {
        window.removeEventListener("focus", refresh);
      }
    }
  };
}
