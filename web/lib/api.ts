// API 瘦客户端:token 存 localStorage;401 → 登录页。
// 默认同源(经 Next rewrites 代理到后端,浏览器零 CORS);自部署 API 时用 NEXT_PUBLIC_API_URL 覆盖。
import { setDown, setUp } from "@/lib/connection-store";

export const API_BASE = process.env.NEXT_PUBLIC_API_URL ?? "";

// 连接失败退避重试间隔(0104):仍失败才置全局不可达
const RETRY_DELAYS_MS = [1000, 2000];

/** YPJ-577(spec 0340 D1):请求选项——`retries` 缺省跟退避表长度(2 次)。 */
export type ApiOptions = {
  /** 重试次数;轮询类传 0(后端过载时不再 ×3 放大,报告 D9) */
  retries?: number;
};

/** 连接失败(TypeError/代理 502/504)退避重试;耗尽则 setDown + 抛 ApiError(0)。业务错误不进这里。 */
async function fetchWithRetry(
  path: string,
  init: RequestInit,
  retries: number = RETRY_DELAYS_MS.length,
): Promise<Response> {
  for (let attempt = 0; ; attempt++) {
    try {
      const res = await fetch(`${API_BASE}${path}`, init);
      if (res.status !== 502 && res.status !== 504) {
        setUp(); // 有响应即可达,横幅自愈
        return res;
      }
    } catch (e) {
      if (!(e instanceof TypeError)) throw e; // abort 等非网络层错误不重试
    }
    if (attempt >= retries) {
      setDown();
      throw new ApiError(0, "后端不可达");
    }
    await new Promise((r) =>
      setTimeout(
        r,
        RETRY_DELAYS_MS[Math.min(attempt, RETRY_DELAYS_MS.length - 1)],
      ),
    );
  }
}

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    /** 统一错误形状的 fields(YPJ-648/spec 0394):后端 400 的字段级提示原样透出 */
    public fields?: Record<string, string>,
  ) {
    super(message);
  }
}

/** 401 统一处置(YPJ-369/spec 0240 §8 + V9-S2):清 token 并跳登录;被单点踢出带 reason 提示。 */
async function handleUnauthorized(res: Response): Promise<boolean> {
  if (res.status !== 401 || typeof window === "undefined") return false;
  localStorage.removeItem("yz-token");
  const reason = await res
    .clone()
    .json()
    .then((b: { code?: string }) =>
      b.code === "SESSION_REPLACED" ? "session-replaced" : "",
    )
    .catch(() => "");
  if (window.location.pathname !== "/login") {
    window.location.href = reason ? `/login?reason=${reason}` : "/login";
  }
  return true;
}

export async function api<T = unknown>(
  path: string,
  init: RequestInit = {},
  opts: ApiOptions = {},
): Promise<T> {
  const token = localStorage.getItem("yz-token");
  const res = await fetchWithRetry(
    path,
    {
      ...init,
      headers: {
        "Content-Type": "application/json",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(init.headers ?? {}),
      },
    },
    opts.retries,
  );
  if (await handleUnauthorized(res)) throw new ApiError(401, "未认证");
  if (!res.ok) {
    let message = `${res.status}`;
    let fields: Record<string, string> | undefined;
    try {
      const body = await res.json();
      message = body.message ?? message;
      if (body.fields) fields = body.fields;
    } catch {
      /* 非 JSON 错误体 */
    }
    throw new ApiError(res.status, message, fields);
  }
  return res.status === 204 ? (undefined as T) : ((await res.json()) as T);
}

/** YPJ-593(spec 0362 §2):条件 GET 的结果 —— 304 回 `notModified`,调用方沿用旧数据。 */
export type EtagResult<T> =
  { notModified: true } | { notModified: false; data: T; etag: string | null };

/** YPJ-593:带上次 ETag 打 GET(`If-None-Match`);304 不解析体。除 304 外行为同 `api()`。 */
export async function apiEtag<T>(
  path: string,
  etag: string | null,
  opts: ApiOptions = {},
): Promise<EtagResult<T>> {
  const token = localStorage.getItem("yz-token");
  const res = await fetchWithRetry(
    path,
    {
      headers: {
        "Content-Type": "application/json",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(etag ? { "If-None-Match": etag } : {}),
      },
    },
    opts.retries,
  );
  if (await handleUnauthorized(res)) throw new ApiError(401, "未认证");
  if (res.status === 304) return { notModified: true };
  if (!res.ok) {
    let message = `${res.status}`;
    try {
      const body = await res.json();
      message = body.message ?? message;
    } catch {
      /* 非 JSON 错误体 */
    }
    throw new ApiError(res.status, message);
  }
  return {
    notModified: false,
    data: (await res.json()) as T,
    etag: res.headers.get("ETag"),
  };
}

/** spec 0183 §2.2 自助改密:直调 fetchWithRetry,不走 api() 的 401 清 token/跳转分支——401 = 原密码错,就地抛给对话框;400 透传后端 message。 */
export async function changeMyPassword(
  oldPassword: string,
  newPassword: string,
): Promise<void> {
  const token = localStorage.getItem("yz-token");
  const res = await fetchWithRetry("/api/members/me/password", {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify({ oldPassword, newPassword }),
  });
  if (res.status === 401) throw new ApiError(401, "原密码错误");
  if (!res.ok) {
    let message = `${res.status}`;
    try {
      message = ((await res.json()).message as string) ?? message;
    } catch {
      /* 非 JSON 错误体 */
    }
    throw new ApiError(res.status, message);
  }
}

export function setToken(token: string) {
  localStorage.setItem("yz-token", token);
}

export function clearToken() {
  localStorage.removeItem("yz-token");
}

/** 全新服务器 bootstrap,否则 login(同 CLI 语义)。 */
export async function bootstrapOrLogin(
  username: string,
  password: string,
): Promise<string> {
  // spec 0177 §4.1:web 端显式 ct=web(TTL 8h);后端缺省同值,显式优于隐式
  const body = JSON.stringify({ username, password, clientType: "web" });
  let res = await fetchWithRetry("/api/auth/bootstrap", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body,
  });
  if (res.status === 409) {
    res = await fetchWithRetry("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body,
    });
  }
  if (!res.ok) {
    const body = await res
      .json()
      .catch(() => ({ message: String(res.status) }));
    throw new ApiError(res.status, body.message ?? "登录失败");
  }
  const data = (await res.json()) as { token: string };
  return data.token;
}

// ===== YPJ-648(spec 0394):内容模板(M2-6a API 瘦客户端) =====

export type ContentTemplate = {
  templateId: string;
  alias: string;
  name: string;
  content: string;
  sortOrder: number;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
};

export type ContentTemplateInput = {
  alias: string;
  name: string;
  content: string;
  sortOrder?: number;
  enabled?: boolean;
};

export function listContentTemplates(): Promise<ContentTemplate[]> {
  return api<ContentTemplate[]>("/api/content-templates");
}

export function createContentTemplate(
  body: ContentTemplateInput,
): Promise<ContentTemplate> {
  return api<ContentTemplate>("/api/content-templates", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function updateContentTemplate(
  templateId: string,
  body: ContentTemplateInput,
): Promise<ContentTemplate> {
  return api<ContentTemplate>(`/api/content-templates/${templateId}`, {
    method: "PUT",
    body: JSON.stringify(body),
  });
}

export function deleteContentTemplate(templateId: string): Promise<void> {
  return api<void>(`/api/content-templates/${templateId}`, {
    method: "DELETE",
  });
}
