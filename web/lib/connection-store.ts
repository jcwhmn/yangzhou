"use client";

// API 不可达状态:模块级单例 pub/sub(模式照 notifications-store;0104)。
// 连接失败(重试耗尽)→ setDown;任一请求拿到响应 → setUp 自愈,无需轮询。
import { useEffect, useState } from "react";

type Listener = (down: boolean) => void;

let down = false;
const listeners = new Set<Listener>();

function set(v: boolean) {
  if (v === down) return;
  down = v;
  listeners.forEach((l) => l(down));
}

export function setDown(): void {
  set(true);
}

export function setUp(): void {
  set(false);
}

export function subscribeConnection(l: Listener): () => void {
  listeners.add(l);
  l(down);
  return () => {
    listeners.delete(l);
  };
}

function isDown(): boolean {
  return down;
}

/** spec 0386(YPJ-633 S3):组件内订阅在线态(离线 = 后端不可达,同 ConnectivityBanner 口径)。 */
export function useConnection(): boolean {
  const [state, setState] = useState(isDown());
  useEffect(() => subscribeConnection(setState), []);
  return state;
}
