import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/**
 * api.ts 单测:v1 只钉「请求怎么发 / 错怎么报 / 跳不跳登录」,
 * fetch 全程 mock,真实代理与 CORS 归 e2e(spec 0217 §①)。
 */
const { setUpMock, setDownMock } = vi.hoisted(() => ({
  setUpMock: vi.fn(),
  setDownMock: vi.fn(),
}));
vi.mock("@/lib/connection-store", () => ({
  setUp: setUpMock,
  setDown: setDownMock,
}));

import {
  API_BASE,
  ApiError,
  api,
  apiEtag,
  bootstrapOrLogin,
  changeMyPassword,
  clearToken,
  setToken,
} from "./api";

const fetchMock = vi.fn();

function jsonRes(body: unknown, status = 200): Response {
  const res = {
    status,
    ok: status >= 200 && status < 300,
    json: async () => body,
  } as Response;
  // YPJ-369:401 分支读 clone() 判 code,真实 Response 恒有;mock 补同构
  (res as unknown as { clone: () => Response }).clone = () => res;
  return res;
}

/** YPJ-593(spec 0362):带 ETag 头的响应(304 无体)。 */
function etagRes(body: unknown, etag: string | null, status = 200): Response {
  const res = {
    status,
    ok: status >= 200 && status < 300,
    json: async () => body,
    headers: { get: (name: string) => (name === "ETag" ? etag : null) },
  } as unknown as Response;
  (res as unknown as { clone: () => Response }).clone = () => res;
  return res;
}

/** 错误体不是 JSON:json() 抛错,逼 message 走 `${status}` 兜底。 */
function nonJsonRes(status: number): Response {
  return {
    status,
    ok: false,
    json: async () => {
      throw new SyntaxError("Unexpected token < in JSON");
    },
  } as unknown as Response;
}

/** 替换 window.location:jsdom 默认 location 不可赋值,defineProperty 可写(spec 0217 探针实测)。 */
function stubLocation(pathname: string): { href: string } {
  const stub = { pathname, href: "" };
  Object.defineProperty(window, "location", {
    value: stub,
    writable: true,
    configurable: true,
  });
  return stub;
}

const realWindow: Window = window;
const originalLocation = window.location;

beforeEach(() => {
  fetchMock.mockReset();
  setUpMock.mockReset();
  setDownMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  localStorage.clear();
});

afterEach(() => {
  // SSR 用例把 globalThis.window 藏成 undefined:先复原 window 再复原 location
  if (typeof window === "undefined") {
    Object.defineProperty(globalThis, "window", {
      value: realWindow,
      configurable: true,
      writable: true,
    });
  }
  Object.defineProperty(window, "location", {
    value: originalLocation,
    writable: true,
    configurable: true,
  });
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
  vi.useRealTimers();
});

describe("api():请求与响应", () => {
  it("成功:GET 解析 JSON", async () => {
    fetchMock.mockResolvedValue(jsonRes({ ok: 1 }));
    await expect(api("/api/x")).resolves.toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledWith("/api/x", expect.anything());
  });

  it("默认 API_BASE 为空(同源,经 Next rewrites 代理)", () => {
    expect(API_BASE).toBe("");
  });

  it("有 token → 带 Authorization;Content-Type 恒为 JSON", async () => {
    localStorage.setItem("yz-token", "tok-1");
    fetchMock.mockResolvedValue(jsonRes([]));
    await api("/api/x");
    expect(fetchMock.mock.calls[0][1].headers).toEqual({
      "Content-Type": "application/json",
      Authorization: "Bearer tok-1",
    });
  });

  it("无 token → 不带 Authorization 头", async () => {
    fetchMock.mockResolvedValue(jsonRes([]));
    await api("/api/x");
    expect(fetchMock.mock.calls[0][1].headers).not.toHaveProperty(
      "Authorization",
    );
  });

  it("init 透传并合并自定义头", async () => {
    fetchMock.mockResolvedValue(jsonRes([]));
    await api("/api/x", { method: "POST", headers: { "X-Test": "1" } });
    const init = fetchMock.mock.calls[0][1];
    expect(init.method).toBe("POST");
    expect(init.headers).toMatchObject({
      "Content-Type": "application/json",
      "X-Test": "1",
    });
  });

  it("204 → undefined,不尝试解析 JSON", async () => {
    const res = {
      status: 204,
      ok: true,
      json: async () => {
        throw new Error("不应解析 204 体");
      },
    } as unknown as Response;
    fetchMock.mockResolvedValue(res);
    await expect(api("/api/x")).resolves.toBeUndefined();
  });
});

describe("api():错误映射", () => {
  it("5xx + {message} → ApiError(status, message)", async () => {
    fetchMock.mockResolvedValue(jsonRes({ message: "库崩了" }, 500));
    const err = await api("/api/x").catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({ status: 500, message: "库崩了" });
  });

  it("404 + {message} → 同形状(status 联动)", async () => {
    fetchMock.mockResolvedValue(jsonRes({ message: "没找到" }, 404));
    await expect(api("/api/x")).rejects.toMatchObject({
      status: 404,
      message: "没找到",
    });
  });

  it("非 JSON 错误体 → message 兜底为状态码", async () => {
    fetchMock.mockResolvedValue(nonJsonRes(503));
    const err = await api("/api/x").catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect((err as ApiError).status).toBe(503);
    expect((err as ApiError).message).toBe("503");
  });

  it("错误体 JSON 无 message 字段 → 状态码兜底", async () => {
    fetchMock.mockResolvedValue(jsonRes({ code: "X" }, 400));
    await expect(api("/api/x")).rejects.toMatchObject({
      status: 400,
      message: "400",
    });
  });

  it("401(非 /login)→ 清 token + 跳 /login", async () => {
    const loc = stubLocation("/p/YPJ");
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(jsonRes({}, 401));
    await expect(api("/api/x")).rejects.toMatchObject({
      status: 401,
      message: "未认证",
    });
    expect(localStorage.getItem("yz-token")).toBeNull();
    expect(loc.href).toBe("/login");
  });

  it("401 code=SESSION_REPLACED → 跳 /login?reason=session-replaced(YPJ-369)", async () => {
    const loc = stubLocation("/p/YPJ");
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(jsonRes({ code: "SESSION_REPLACED" }, 401));
    await expect(api("/api/x")).rejects.toMatchObject({ status: 401 });
    expect(localStorage.getItem("yz-token")).toBeNull();
    expect(loc.href).toBe("/login?reason=session-replaced");
  });

  it("401 已在 /login → 清 token 但不跳(防 401→跳转死循环)", async () => {
    const loc = stubLocation("/login");
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(jsonRes({}, 401));
    await expect(api("/api/x")).rejects.toBeInstanceOf(ApiError);
    expect(localStorage.getItem("yz-token")).toBeNull();
    expect(loc.href).toBe("");
  });

  it("401 且无 window(SSR)→ 不清 token、不跳转,按普通错误体兜底", async () => {
    Object.defineProperty(globalThis, "window", {
      value: undefined,
      configurable: true,
      writable: true,
    });
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(nonJsonRes(401));
    await expect(api("/api/x")).rejects.toMatchObject({
      status: 401,
      message: "401",
    });
    expect(localStorage.getItem("yz-token")).toBe("tok");
  });
});

describe("api():连接失败退避重试(0104)", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  it("502 → 1000ms 后重试,第二次 200 正常返回", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 502))
      .mockResolvedValueOnce(jsonRes({ ok: 1 }));
    const p = api("/api/x");
    await vi.advanceTimersByTimeAsync(1000);
    expect(await p).toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(setUpMock).toHaveBeenCalled();
    expect(setDownMock).not.toHaveBeenCalled();
  });

  it("504 → 重试(与 502 同档)", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 504))
      .mockResolvedValueOnce(jsonRes([]));
    const p = api("/api/x");
    await vi.advanceTimersByTimeAsync(1000);
    await expect(p).resolves.toEqual([]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("退避严格按表:未到 1000ms 不重试", async () => {
    fetchMock.mockResolvedValueOnce(jsonRes({}, 502));
    const p = api("/api/x").catch(() => undefined);
    await vi.advanceTimersByTimeAsync(999);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    fetchMock.mockResolvedValue(jsonRes({}));
    await vi.advanceTimersByTimeAsync(1);
    await p;
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("初试 + 2 次重试全失败 → setDown + ApiError(0,「后端不可达」)", async () => {
    fetchMock.mockResolvedValue(jsonRes({}, 502));
    const err = api("/api/x").catch((e: unknown) => e);
    await vi.advanceTimersByTimeAsync(1000);
    await vi.advanceTimersByTimeAsync(2000);
    const e = await err;
    expect(e).toBeInstanceOf(ApiError);
    expect(e).toMatchObject({ status: 0, message: "后端不可达" });
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(setDownMock).toHaveBeenCalledTimes(1);
  });

  it("网络层 TypeError → 重试并成功", async () => {
    fetchMock
      .mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce(jsonRes({ ok: 1 }));
    const p = api("/api/x");
    await vi.advanceTimersByTimeAsync(1000);
    await expect(p).resolves.toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  // spec 0340 §2.1(YPJ-577):轮询类传 retries:0 → 502 只发一次(后端过载不再 ×3 放大)
  it("retries:0 → 502 只发 1 次并 setDown + ApiError(0)", async () => {
    fetchMock.mockResolvedValue(jsonRes({}, 502));
    await expect(api("/api/x", {}, { retries: 0 })).rejects.toMatchObject({
      status: 0,
      message: "后端不可达",
    });
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(setDownMock).toHaveBeenCalledTimes(1);
  });

  it("retries:1 → 502 重试一次后成功", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 502))
      .mockResolvedValueOnce(jsonRes({ ok: 1 }));
    const p = api("/api/x", {}, { retries: 1 });
    await vi.advanceTimersByTimeAsync(1000);
    await expect(p).resolves.toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("非 TypeError(如 abort)→ 不重试、不 setDown、原样抛出", async () => {
    const abortErr = new Error("aborted");
    fetchMock.mockRejectedValue(abortErr);
    await expect(api("/api/x")).rejects.toBe(abortErr);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(setDownMock).not.toHaveBeenCalled();
  });
});

describe("changeMyPassword(spec 0183 §2.2:401 = 原密码错,不跳登录)", () => {
  it("成功:PUT + 双字段 body + token 头,返回 undefined", async () => {
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(jsonRes(null, 200));
    await expect(changeMyPassword("old", "new")).resolves.toBeUndefined();
    const [path, init] = fetchMock.mock.calls[0];
    expect(path).toBe("/api/members/me/password");
    expect(init.method).toBe("PUT");
    expect(init.headers).toMatchObject({ Authorization: "Bearer tok" });
    expect(JSON.parse(init.body)).toEqual({
      oldPassword: "old",
      newPassword: "new",
    });
  });

  it("401 → ApiError(401,「原密码错误」),不清 token 不改 href", async () => {
    const loc = stubLocation("/p/YPJ");
    localStorage.setItem("yz-token", "tok");
    fetchMock.mockResolvedValue(jsonRes({}, 401));
    await expect(changeMyPassword("old", "x")).rejects.toMatchObject({
      status: 401,
      message: "原密码错误",
    });
    expect(localStorage.getItem("yz-token")).toBe("tok");
    expect(loc.href).toBe("");
  });

  it("400 + {message} → 透传后端文案", async () => {
    fetchMock.mockResolvedValue(jsonRes({ message: "密码太短" }, 400));
    await expect(changeMyPassword("a", "b")).rejects.toMatchObject({
      status: 400,
      message: "密码太短",
    });
  });

  it("400 + 非 JSON 体 → 状态码兜底", async () => {
    fetchMock.mockResolvedValue(nonJsonRes(400));
    await expect(changeMyPassword("a", "b")).rejects.toMatchObject({
      status: 400,
      message: "400",
    });
  });

  it("400 + JSON 无 message 字段 → 状态码兜底", async () => {
    fetchMock.mockResolvedValue(jsonRes({ code: "X" }, 400));
    await expect(changeMyPassword("a", "b")).rejects.toMatchObject({
      status: 400,
      message: "400",
    });
  });
});

describe("bootstrapOrLogin(全新服务器 bootstrap,否则 login)", () => {
  it("bootstrap 200 → 返回 token,body 显式 clientType=web", async () => {
    fetchMock.mockResolvedValue(jsonRes({ token: "t-1" }));
    await expect(bootstrapOrLogin("u", "p")).resolves.toBe("t-1");
    const [path, init] = fetchMock.mock.calls[0];
    expect(path).toBe("/api/auth/bootstrap");
    expect(JSON.parse(init.body)).toEqual({
      username: "u",
      password: "p",
      clientType: "web",
    });
  });

  it("bootstrap 409 → 降级 POST /api/auth/login", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 409))
      .mockResolvedValueOnce(jsonRes({ token: "t-2" }));
    await expect(bootstrapOrLogin("u", "p")).resolves.toBe("t-2");
    expect(fetchMock.mock.calls[1][0]).toBe("/api/auth/login");
    expect(JSON.parse(fetchMock.mock.calls[1][1].body).clientType).toBe("web");
  });

  it("login 4xx + {message} → ApiError 透传", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 409))
      .mockResolvedValueOnce(jsonRes({ message: "密码错" }, 401));
    await expect(bootstrapOrLogin("u", "bad")).rejects.toMatchObject({
      status: 401,
      message: "密码错",
    });
  });

  it("login 4xx + JSON 无 message → 「登录失败」兜底", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 409))
      .mockResolvedValueOnce(jsonRes({ code: "X" }, 400));
    await expect(bootstrapOrLogin("u", "bad")).rejects.toMatchObject({
      status: 400,
      message: "登录失败",
    });
  });

  it("login 4xx + 非 JSON 体 → json().catch 兜底为状态码", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonRes({}, 409))
      .mockResolvedValueOnce(nonJsonRes(401));
    await expect(bootstrapOrLogin("u", "bad")).rejects.toMatchObject({
      status: 401,
      message: "401",
    });
  });
});

describe("token 存取", () => {
  it("setToken 写入 localStorage", () => {
    setToken("t");
    expect(localStorage.getItem("yz-token")).toBe("t");
  });

  it("clearToken 清除 localStorage", () => {
    localStorage.setItem("yz-token", "t");
    clearToken();
    expect(localStorage.getItem("yz-token")).toBeNull();
  });
});

describe("API_BASE(自部署时 NEXT_PUBLIC_API_URL 覆盖)", () => {
  it("env 存在 → fetch 首参带前缀", async () => {
    vi.resetModules();
    vi.stubEnv("NEXT_PUBLIC_API_URL", "https://api.example.com");
    const mod = await import("./api");
    fetchMock.mockResolvedValue(jsonRes([]));
    await mod.api("/api/x");
    expect(mod.API_BASE).toBe("https://api.example.com");
    expect(fetchMock.mock.calls[0][0]).toBe("https://api.example.com/api/x");
  });
});

describe("apiEtag():条件 GET(YPJ-593 spec 0362)", () => {
  it("200:回 data + ETag;无上次 ETag 时不带 If-None-Match", async () => {
    fetchMock.mockResolvedValue(etagRes([{ itemId: "I1" }], 'W/"P-items-abc"'));
    await expect(apiEtag("/api/x", null)).resolves.toEqual({
      notModified: false,
      data: [{ itemId: "I1" }],
      etag: 'W/"P-items-abc"',
    });
    expect(fetchMock.mock.calls[0][1].headers).not.toHaveProperty(
      "If-None-Match",
    );
  });

  it("有上次 ETag → 带 If-None-Match", async () => {
    fetchMock.mockResolvedValue(etagRes({}, 'W/"P-items-abc"'));
    await apiEtag("/api/x", 'W/"P-items-abc"', { retries: 0 });
    expect(fetchMock.mock.calls[0][1].headers["If-None-Match"]).toBe(
      'W/"P-items-abc"',
    );
  });

  it("304 → notModified,不解析体、不报错", async () => {
    fetchMock.mockResolvedValue(etagRes(null, 'W/"P-items-abc"', 304));
    await expect(apiEtag("/api/x", 'W/"P-items-abc"')).resolves.toEqual({
      notModified: true,
    });
  });

  it("401 → 清 token、跳登录并抛 ApiError(与 api() 同口径)", async () => {
    const loc = stubLocation("/p/YPJ");
    localStorage.setItem("yz-token", "t");
    fetchMock.mockResolvedValue(
      etagRes({ code: "SESSION_REPLACED" }, null, 401),
    );
    await expect(apiEtag("/api/x", null)).rejects.toBeInstanceOf(ApiError);
    expect(localStorage.getItem("yz-token")).toBeNull();
    expect(loc.href).toBe("/login?reason=session-replaced");
  });

  it("500 → 透传后端 message", async () => {
    fetchMock.mockResolvedValue({
      status: 500,
      ok: false,
      json: async () => ({ message: "炸了" }),
      headers: { get: () => null },
    } as unknown as Response);
    await expect(apiEtag("/api/x", null)).rejects.toMatchObject({
      status: 500,
      message: "炸了",
    });
  });
});

/** YPJ-648(spec 0394):400 统一错误形状的 fields 透出(ApiError.fields)。 */
describe("api():fields 透传", () => {
  it("错误体带 fields → ApiError.fields 原样保留", async () => {
    stubLocation("/templates");
    fetchMock.mockResolvedValue(
      jsonRes(
        {
          message: "alias 与内置命令冲突",
          fields: { alias: "「todo」是内置命令关键字,不可占用" },
        },
        400,
      ),
    );
    const err = await api("/api/content-templates", {
      method: "POST",
      body: "{}",
    }).catch((e: unknown) => e as ApiError);
    expect(err).toBeInstanceOf(ApiError);
    expect((err as ApiError).status).toBe(400);
    expect((err as ApiError).fields?.alias).toContain("内置");
  });

  it("错误体无 fields → ApiError.fields 为 undefined", async () => {
    stubLocation("/x");
    fetchMock.mockResolvedValue(jsonRes({ message: "boom" }, 500));
    const err = await api("/api/x").catch((e: unknown) => e as ApiError);
    expect((err as ApiError).fields).toBeUndefined();
  });
});
