"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { RoleValue } from "@/lib/roles";

/**
 * YPJ-305(spec 0184 §2.1):whoami 模块级单例 store(镜像 notifications-store)。
 * AppNav 导航门与页面守卫共用一次 GET /api/members/me;login 页登录成功后 setMe 免闪动;logout clearMe。
 * null = 未知(无 token / 未取 / 取失败)→ 门一律 fail-closed。
 */
export type Me = {
  memberId: string;
  displayName: string;
  admin: boolean;
  lastProjectKey: string | null;
  projectRoles: { projectId: string; role: RoleValue }[];
};

let me: Me | null = null;
let inflight = false;
const listeners = new Set<(me: Me | null) => void>();

function hasToken(): boolean {
  return typeof window !== "undefined" && !!localStorage.getItem("yz-token");
}

function set(v: Me | null) {
  me = v;
  listeners.forEach((l) => l(me));
}

/** 拉一次 whoami;无 token 跳过。401 由 api() 统一清 token 跳登录;其他失败静默(门 fail-closed,ConnectivityBanner 兜底)。 */
export async function refreshMe(): Promise<void> {
  if (!hasToken() || inflight) return;
  inflight = true;
  try {
    set(await api<Me>("/api/members/me"));
  } catch {
    /* 静默 */
  } finally {
    inflight = false;
  }
}

/** login 页:登录成功后用已有的 whoami 响应喂 store,AppNav 即时就位(spec 0184 §2.5)。 */
export function setMe(v: Me): void {
  set(v);
}

export function clearMe(): void {
  set(null);
}

export function subscribeMe(l: (me: Me | null) => void): () => void {
  listeners.add(l);
  l(me);
  if (me === null) void refreshMe();
  return () => {
    listeners.delete(l);
  };
}

export function useMe(): Me | null {
  const [state, setState] = useState<Me | null>(me);
  useEffect(() => subscribeMe(setState), []);
  return state;
}
