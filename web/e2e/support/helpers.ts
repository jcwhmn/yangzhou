// API 预置/清理 helpers:数据准备全走 API,用例本体只测 UI 行为
import { randomUUID } from "node:crypto";
import { tmpdir } from "node:os";
import path from "node:path";
import fs from "node:fs";
import {
  expect,
  type BrowserContext,
  type Locator,
  type Page,
} from "@playwright/test";
import { config } from "../config";

function pathTokenFile(apiURL: string): string {
  // YPJ-476:键归一(与 e2e/token-file.mjs 同公式)——localhost ≡ 127.0.0.1,同一后端同一 token 域
  const url = new URL(apiURL);
  const host = url.hostname === "localhost" ? "127.0.0.1" : url.hostname;
  const key = `${host}:${url.port}`.replace(/[^a-zA-Z0-9.-]+/g, "-");
  return path.join(tmpdir(), `yangzhou-e2e-api-token-${key}.json`);
}

let cachedToken: string | null = null;
let loginPromise: Promise<string> | null = null;
/** spec 0240/0243:globalSetup 写一次、全 worker 只读——各自登录会因单点登录互相踢;文件按 API 实例命名(与 e2e/token-file.mjs 公式同步)。 */
const API_TOKEN_FILE = pathTokenFile(config.apiURL);

/** 带鉴权的 fetch:401(如 me 被踢入黑名单,A64)时清缓存重登再试一次——踢出后重登的新 token 必然放行(JwtAuthFilter 语义);只重试一次防循环;断言语义留在调用方(409 容忍各异) */
async function authFetch(
  method: string,
  path: string,
  body?: unknown,
): Promise<Response> {
  let res = await fetch(`${config.apiURL}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${await apiToken()}`,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  // spec 0240:8082 关闭单点校验;若 401,直接交回调用方断言,不做自动重登——
  // 自动重登会旋转共享 token,连带踢掉其它 worker 已注入的会话、引发 401 雪崩。
  return res;
}

/** worker 级缓存一个 token(bootstrap 幂等,已有账号 409 → login) */
/** 失败时带后端统一错误体的 message,便于定位(e2e 基建;YPJ-125 期间 409 无信息促生)。 */
async function assertOk(res: Response, what: string): Promise<void> {
  if (res.ok) return;
  const body = await res.text().catch(() => "");
  let detail = body;
  try {
    detail = (JSON.parse(body) as { message?: string }).message ?? body;
  } catch {
    /* 非 JSON 原样保留 */
  }
  throw new Error(`${what}: ${res.status} ${detail}`.trimEnd());
}

function jwtExpired(token: string): boolean {
  try {
    const payload = JSON.parse(
      Buffer.from(token.split(".")[1], "base64url").toString("utf8"),
    ) as { exp?: number };
    return (
      typeof payload.exp === "number" &&
      payload.exp * 1000 < Date.now() + 60_000
    );
  } catch {
    return true;
  }
}

async function login(): Promise<string> {
  if (loginPromise) return loginPromise;
  loginPromise = (async () => {
    const boot = await fetch(`${config.apiURL}/api/auth/bootstrap`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        username: config.username,
        password: config.password,
      }),
    });
    if (!boot.ok && boot.status !== 409) await assertOk(boot, "bootstrap");
    const res = await fetch(`${config.apiURL}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        username: config.username,
        password: config.password,
        // spec 0240:同类型会话踢旧。e2e API 预置走 CLI 型,不与浏览器 UI 的 web 会话互踢。
        clientType: "cli",
      }),
    });
    if (!res.ok) await assertOk(res, "login");
    const token = ((await res.json()) as { token: string }).token;
    cachedToken = token;
    try {
      fs.writeFileSync(API_TOKEN_FILE, JSON.stringify({ token }), "utf8");
    } catch {
      /* 写失败则回退各 worker 自登录 */
    }
    return token;
  })().finally(() => {
    loginPromise = null;
  });
  return loginPromise;
}

export async function apiToken(): Promise<string> {
  if (cachedToken && !jwtExpired(cachedToken)) return cachedToken;
  try {
    const shared = JSON.parse(fs.readFileSync(API_TOKEN_FILE, "utf8")) as {
      token: string;
    };
    if (shared.token && !jwtExpired(shared.token)) {
      cachedToken = shared.token;
      return cachedToken;
    }
  } catch {
    /* globalSetup 未写(如单测直调 helpers):回退自登录 */
  }
  return login();
}

/** 通用 API 调用:预置小操作直接内联,不再逐个包 helper */
export async function apiCall<T = unknown>(
  method: string,
  path: string,
  body?: unknown,
): Promise<T> {
  const res = await authFetch(method, path, body);
  if (!res.ok) await assertOk(res, `${method} ${path}`);
  return res.status === 204 ? (undefined as T) : ((await res.json()) as T);
}

let seq = 0;

/** 并行安全的唯一项目 key(9 位:随机 hex6 + 进程内序号2;≤10 留 1 位给表单用例的「P」后缀) */
export function uniqueKey(): string {
  return (
    "K" +
    randomUUID().replace(/-/g, "").slice(0, 6).toUpperCase() +
    (seq++).toString(36).toUpperCase().padStart(2, "0")
  ).slice(0, 9);
}

export async function apiCreateProject(
  key: string,
  opts?: { s0?: boolean },
): Promise<void> {
  const res = await authFetch("POST", "/api/projects", {
    key,
    name: `E2E ${key}`,
  });
  // 409 = 并行下同名 key 已存在(理论不发生),容忍
  if (!res.ok && res.status !== 409) await assertOk(res, `创建项目 ${key}`);
  // spec 0100 切片B:新项目不再种子 sprint;按 V48 存量形状补种 timed level-1 类型
  // spec 0117:拉入语义按有无 L1 类型分流——S0 用例传 s0:true 不补种(YPJ-165 后新项目无任何内建类型)
  if (!opts?.s0) await ensureSprintType(key);
}

/** sprint 类型不存在则补种(409=已有,容忍);UI/接口建 sprint 依赖它。 */
async function ensureSprintType(key: string): Promise<void> {
  const res = await authFetch("POST", `/api/projects/${key}/group-types`, {
    typeKey: "sprint",
    name: "Sprint",
    timed: true,
  });
  if (!res.ok && res.status !== 409)
    await assertOk(res, `补种 sprint 类型 ${key}`);
}

export async function apiCreateMember(displayName: string): Promise<void> {
  const res = await authFetch("POST", "/api/members", { displayName });
  // 409 = 并行下同名成员已存在,容忍
  if (!res.ok && res.status !== 409)
    await assertOk(res, `建成员 ${displayName}`);
}

export async function apiCreateItem(
  key: string,
  title: string,
  opts?: { estimate?: boolean; description?: string }, // YPJ-216(spec 0164):拉入 sprint 的票传 true(硬校验需预估;其余保持三无语义)
): Promise<string> {
  const res = await authFetch("POST", `/api/projects/${key}/items`, {
    title,
    description: opts?.description ?? null,
    estimateValue: opts?.estimate ? "3" : null,
    estimateUnit: opts?.estimate ? "hour" : null,
  });
  if (!res.ok) await assertOk(res, "创建 item");
  return ((await res.json()) as { itemId: string }).itemId;
}

export async function apiMeId(): Promise<string> {
  // 身份只来自 whoami:A63——原取「第一个非虚拟成员」,多账号 + 无 ORDER BY 下会拿到别人(指派 409 / 能力写错人)
  const me = await apiCall<{ memberId: string }>("GET", "/api/members/me");
  return me.memberId;
}

/** spec 0183 E1:项目 UUID(建号挂池 C8 要 projectId) */
export async function apiProjectId(key: string): Promise<string> {
  const p = await apiCall<{ projectId: string }>("GET", `/api/projects/${key}`);
  return p.projectId;
}

/** spec 0183 E1/E2:一次性登录账号(S2 全局建号,必挂 ≥1 项目 C8);返回 memberId */
export async function apiCreateAccount(
  username: string,
  password: string,
  projectIds: string[],
): Promise<string> {
  const me = await apiCall<{ memberId: string }>("POST", "/api/members", {
    displayName: username,
    username,
    password,
    projectIds,
  });
  return me.memberId;
}

/** 删号(admin;非终态 assignee/引用 409,调用方按需吞) */
export async function apiDeleteAccount(memberId: string): Promise<void> {
  await apiCall("DELETE", `/api/members/${memberId}`);
}

/** 以指定账号走 UI 登录(auth.spec 的 uiLogin 变体,供一次性账号用) */
export async function uiLoginAs(
  page: Page,
  username: string,
  password: string,
): Promise<void> {
  await page.goto("/login");
  await page.getByLabel("用户名").fill(username);
  await page.getByLabel("密码").fill(password);
  await page.getByRole("button", { name: "登录" }).click();
}

export async function apiCreateSprint(
  key: string,
  name: string,
): Promise<string> {
  const res = await authFetch("POST", `/api/projects/${key}/groups`, {
    typeKey: "sprint",
    name,
    startDate: null,
    endDate: null,
  });
  if (!res.ok) await assertOk(res, "创建 sprint");
  return ((await res.json()) as { groupId: string }).groupId;
}

/** 0047:池=合法指派范围;虚拟成员入池后才可指派/进候选 */
export async function apiAddPoolMember(
  projectKey: string,
  memberId: string,
): Promise<void> {
  await apiCall("POST", `/api/projects/${projectKey}/members`, { memberId });
}

export async function apiAssignMe(itemId: string): Promise<void> {
  const meId = await apiMeId();
  const res = await authFetch("PUT", `/api/items/${itemId}/assignee`, {
    assigneeItemId: meId,
  });
  if (!res.ok) await assertOk(res, "指派");
}

/** 设置成员状态(YPJ-311:禁用/复职,候选剔除与启动门用) */
export async function apiSetMemberStatus(
  memberId: string,
  status: "active" | "disabled",
): Promise<void> {
  const res = await authFetch("PUT", `/api/members/${memberId}/status`, {
    status,
  });
  if (!res.ok) await assertOk(res, "成员状态");
}

/** 页面导航前注入 token(绕 UI 登录;登录/登出行为本身在 auth.spec 用 UI 测) */
export async function injectToken(page: Page): Promise<void> {
  await page.addInitScript(
    (t) => localStorage.setItem("yz-token", t),
    await apiToken(),
  );
}

/** spec 0243:应保持登录的用例意外落 /login → 显式「会话被踢」,替代外层 "element(s) not found"。
 *  仅在预期登录态的断言点调用;auth.spec 里预期跳 /login 的用例(退出/改密/被踢)不要调。 */
export function assertNotKicked(page: Page, context = "会话被踢"): void {
  if (new URL(page.url()).pathname !== "/login") return;
  throw new Error(
    `${context}:页面已跳 /login,多为后端单点登录未关闭或共享 token 被轮换(见 spec 0243);` +
      "先看 globalSetup 前置探测输出确认 8082/CI 已关单点。",
  );
}

/** spec 0272(YPJ-401):根壳水合完成硬信号(产品侧 Providers 置);导航后首击前统一等它。
 *  超时 15s:超过即真故障,应当红(不再"点了没开"的随机落空)。 */
export const HYDRATED = 'html[data-hydrated="1"]';

export async function waitHydrated(page: Page): Promise<void> {
  await page.locator(HYDRATED).waitFor({ state: "attached", timeout: 15_000 });
}

/** 把「导航返回即等水合」装到 page 的 goto/reload 上——新 DOM 进入测试视野只有这两扇门(幂等,重装不叠等待) */
const NAV_PATCHED = Symbol.for("yz.navPatched");
export function patchNavWait(page: Page): void {
  const mark = page as unknown as Record<symbol, unknown>;
  if (mark[NAV_PATCHED]) return;
  mark[NAV_PATCHED] = true;
  const goto = page.goto.bind(page);
  page.goto = async (url, options) => {
    const res = await goto(url, options);
    if (res) await waitHydrated(page); // 非 HTTP 导航(下载)返回 null,无 DOM 可等
    return res;
  };
  const reload = page.reload.bind(page);
  page.reload = async (options) => {
    const res = await reload(options);
    if (res) await waitHydrated(page);
    return res;
  };
}

/** 一个 context 内所有页(含后续 newPage)都走导航水合门 */
export function patchContext(context: BrowserContext): void {
  const seen = new WeakSet<Page>();
  const patch = (p: Page) => {
    if (seen.has(p)) return;
    seen.add(p);
    patchNavWait(p);
  };
  context.pages().forEach(patch);
  context.on("page", patch);
}

/** MUI select 打开:hydration 期 SSR 原生 select 会被替换,首点可能落空;菜单没开就补一下 */
export async function openSelect(page: Page, label: string): Promise<void> {
  const box = page.getByRole("combobox", { name: label, exact: true });
  await box.click();
  const opened = await page
    .getByRole("listbox")
    .waitFor({ state: "visible", timeout: 1500 })
    .then(
      () => true,
      () => false,
    );
  if (!opened) await box.click();
}

/** MUI select 选选项:页面 settle 期菜单可能开了又被关,点在卸载节点上会无声无效;
 *  以「combobox 显示值变为目标文本」为选中生效的硬信号,否则重开菜单重试 */
export async function selectOption(
  page: Page,
  label: string,
  name: string,
  expectText?: string,
): Promise<void> {
  const box = page.getByRole("combobox", { name: label, exact: true });
  const opt = page.getByRole("option", { name });
  const lb = page.getByRole("listbox");
  for (let i = 0; i < 8; i++) {
    if (!(await lb.isVisible().catch(() => false))) await box.click();
    if (!(await opt.isVisible().catch(() => false))) {
      await opt.waitFor({ state: "visible", timeout: 1500 }).catch(() => {});
    }
    if (await opt.isVisible().catch(() => false)) {
      await opt.click({ timeout: 2000 }).catch(() => {});
    }
    // 回读双轨:Dropdown=原生 input(toHaveValue);旧 MUI Select 是 div(toHaveText)。B 阶段全量替换后可收敛为单轨。
    const isInput = await box
      .evaluate((el) => el instanceof HTMLInputElement)
      .catch(() => false);
    const readback = isInput
      ? expect(box).toHaveValue(expectText ?? name, { timeout: 2500 })
      : expect(box).toHaveText(expectText ?? name, { timeout: 2500 });
    if (
      await readback.then(
        () => true,
        () => false,
      )
    )
      return;
  }
  throw new Error(`下拉「${label}」未能选中「${name}」`);
}

// 分段日期输入(spec 0019 / YPJ-19):group aria-label=label,三段 月/日/年;focus+Home 强制光标位首后 fill,
// 组件 beforeinput 逐位接管——insertText 落点确定,不与预填拼串;末段 blur 提交
export async function fillDate(
  page: Page | Locator,
  label: string,
  iso: string,
): Promise<void> {
  const [y, m, d] = iso.split("-");
  const g = page.getByRole("group", { name: label, exact: true });
  const put = async (seg: string, digits: string) => {
    const box = g.getByLabel(seg, { exact: true });
    await box.focus();
    await box.press("Home");
    await box.fill(digits);
  };
  await put("月", m);
  await put("日", d);
  await put("年", y);
  await g.getByLabel("年", { exact: true }).blur();
}

export function expectDate(page: Page | Locator, label: string, iso: string) {
  return expect(
    page.getByRole("group", { name: label, exact: true }),
  ).toHaveAttribute("data-value", iso);
}
