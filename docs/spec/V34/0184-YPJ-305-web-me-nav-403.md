# spec 0184 — YPJ-305 web·me 基座 + 导航门 + 403 页(YPJ-290 切片 a / S6 首片)

> 主 spec:`docs/spec/0177` §2 行 3b/31 + §2.3 D 表(403 → 无权页;导航隐藏)+ §7 末 S6/S7 细分表。拆分与决策正本:`docs/planning/2026-11-29-YPJ-290-291-拆分方案.md`(2026-11-29 用户拍板)。后续 306/307/308/309 均依赖本片的 `useMe`。

## §0 切片定位

| 子票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-305** | 290 S6 | whoami 单例 store(`useMe`)· AppNav admin-only 入口(`/members` `/attributes`)· `/members` 页级守卫 → 403 块 | 2h | tsc+format;e2e N1/N2;手测 M-305-1~4 |

## ① 需求(票面 + 0177)

- **me 基座**:whoami(`GET /api/members/me`,形状 `memberId/displayName/username/virtual/…/lastProjectKey/admin/projectRoles[]`)全站单例,AppNav 与页面共用一次请求;替换 304 留下的「只取 displayName」局部 fetch。
- **导航门**(0177 行 31 词表 admin only;行 3b editor 的目录需求由项目成员面板选人满足,不走 `/members` 页):`/members`「成员」、`/attributes`「词表」仅 `admin` 渲染;其余入口不变。
- **`/members` 页级守卫**:非 admin 直访 → 403 块。守卫按 `me.admin` 判,**不靠后端 403**——`GET /api/members` 对 editor 是 200(行 3b),只拦 viewer 会漏 editor。
- **403 块**:仿 `app/not-found.tsx`(标题 + 一句说明 + 「← 返回上一页」),文案外置 `lib/texts.ts`。
- `api()` **不**做全局 403 跳转(决策 4):变更类 403 需就地反馈。

**非目标**(留后续片):`/attributes` 页级守卫(读公开、写 403 既有错误提示;306/307 不碰,309 若顺带再议)· 项目设置入口显隐(308)· `/p/[key]` 直访 403 接线(309)· 游客空态(309)· 任何后端改动(无)。

## 勘察实锤(动工前,2026-11-29)

1. `/api/members/me` 调用点 3 处:`login/page.tsx:46`(登录后取 lastProjectKey,**响应即全形状 whoami,可顺手喂 store**)· `AppNav.tsx:42`(只取 displayName,本片替换)· `useBoardData.ts:23`(PUT last-project,不相关)。
2. **可抄范式**:`lib/notifications-store.ts` = 模块级单例 store(`subscribeUnread(listener) → unsubscribe`,AppNav 用 `useEffect(() => subscribeUnread(setUnread), [])` 消费)。`useMe` 照此形态,不引 React context(仓内唯一 `createContext` 在 ProjectToolbar,是 slot 用途,不是数据 store)。
3. `AppNav.tsx`:`links` 静态数组 L118–123;`logout()` L110 清 token + push /login;根 layout 持久挂载、`ssr:false`(AppNavClient);`onLogin`(pathname==="/login")时 `return null`。
4. `members/page.tsx`:client 页;`load()` L70 并发拉 `/api/members` `/api/teams` `/api/attributes` + `/api/workspace/github-token`(后者非 admin 403 被 catch 吞);顶层 `return (` L225。
5. `app/not-found.tsx`:"use client",`useRouter().back()`,Stack 居中 h4 + 说明 + Button。
6. e2e:`support/helpers.ts` 已有 `apiCreateAccount(username,pw,projectIds)`(建号即入池 = 纯池成员,非 admin)、`apiDeleteAccount`、`uiLoginAs`、`injectToken`、`apiProjectId`;`auth.spec.ts` serial,用例命名「spec 0183 E1/E2」先例。
7. dev 测试数据(8081):`alice` 纯池成员(非 admin,密码用户持有)、`bob`;admin = bootstrap。

## ② 设计

### 2.1 `web/lib/me-store.ts`(新,~40 行;镜像 notifications-store)

```ts
export type Me = { memberId: string; displayName: string; admin: boolean;
                   projectRoles: { projectId: string; role: string }[] };
let me: Me | null = null;            // null = 未知(无 token / 未取 / 取失败)→ 门一律 fail-closed
export async function refreshMe(): Promise<void>   // hasToken() 才取;api<Me>("/api/members/me") → set;非 401 失败静默(ConnectivityBanner 兜底)
export function setMe(m: Me): void                 // login 页喂(免登录后闪动)
export function clearMe(): void                    // logout
export function subscribeMe(l: (me: Me | null) => void): () => void   // 立即回放当前值;me===null 则 void refreshMe()
export function useMe(): Me | null                 // useEffect(() => subscribeMe(setState), [])
```

否决备选:React context + Provider(Providers.tsx 加层;与仓内 store 范式不一致,多文件)。

### 2.2 `AppNav.tsx`

- 删 L36–45 的 `displayName` state + 局部 fetch,改 `const me = useMe();`,`me?.displayName ?? t.nav.account` 显账号按钮。
- `links` 每项加 `adminOnly?: true`(`/attributes` `/members`),渲染前 `links.filter(l => !l.adminOnly || me?.admin === true)`。
- `logout()` 在清 token 前 `clearMe()`。
- 304 的 `onLogin` 注释改写:触发点不再是「离开登录页」而是 login 页 `setMe` + 订阅即刷新。

### 2.3 `web/components/Forbidden.tsx`(新,~20 行;仿 not-found.tsx)

Stack 居中:`<Typography variant="h4">{t.forbidden.code}</Typography>` + 说明 + `<Button onClick={() => router.back()}>{t.forbidden.back}</Button>`。文案 `lib/texts.ts` 加 `forbidden: { code: "403", body: "无权访问该页面。", back: "← 返回上一页" }`。

**形态决策见「开放决策 1」**:推荐内联组件(页面直接渲染),不做独立路由。

### 2.4 `web/app/members/page.tsx` 守卫

```ts
const me = useMe();
useEffect(() => { if (me?.admin) load().catch((e) => setError(e.message)); }, [load, me?.admin]);
// …其余 hooks 原样…
if (me === null) return <PageShell><Skeleton variant="rectangular" height={80} /></PageShell>;
if (!me.admin) return <Forbidden />;
return ( <PageShell>…既有…</PageShell> );
```

早返回放在全部 hooks 之后( hook 顺序不变);`load` 门在 admin 上,非 admin **不发**任何 admin API。

### 2.5 `web/app/login/page.tsx` L46

现有 `api<{ lastProjectKey }>(…)` 改 `api<Me>(…)` 并 `setMe(me)`(同一请求,零增量);登录成功 → store 已就绪 → AppNav 账号名与 admin 入口无闪动。

### 状态 × 动作 → 行为(真值表)

| me 状态 | 入口 | 行为 |
|---|---|---|
| `null`(加载中 / 无 token / 取失败) | AppNav | 不渲染「成员」「词表」(fail-closed);账号按钮显「账号」 |
| `null` | `/members` | Skeleton,不发 admin API |
| `admin=true` | AppNav | 全部入口;账号按钮显 displayName |
| `admin=true` | `/members` | 既有页;`load()` 照旧 |
| `admin=false`(editor / viewer / 游客) | AppNav | 无「成员」「词表」;「我的能力/站会/回收站/⭐/铃铛/跳转」照旧 |
| `admin=false` | `/members` 直访 | 403 块;URL 保持 `/members`;不发 admin API;「返回上一页」可用 |
| 任意 | 退出登录 | `clearMe()` → AppNav 回 `null` 态 → push /login |
| 任意 | 登录成功 | login 页 `setMe(whoami)` → AppNav 即时就位(无闪动) |
| admin | 硬刷新任意页 | 订阅即 `refreshMe()`;首帧无「成员/词表」,≈1 次请求后出现(可接受,M-305-4 观察) |

### 页面示意(贴合实况)

```
AppNav(admin)  扬州  主页  我的能力  [词表]  [成员]  站会  回收站   ⭐收藏  [编号跳转…]  🔔  张三 ▾
AppNav(非admin)扬州  主页  我的能力          (无)    站会  回收站   ⭐收藏  [编号跳转…]  🔔  alice ▾

/members(非 admin 直访,URL 不变)
┌──────────────────────────────────────────────┐
│                    403                       │
│              无权访问该页面。                  │
│              [ ← 返回上一页 ]                 │
└──────────────────────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081,镜像含本票代码;admin = bootstrap;非 admin = `alice` 纯池成员)

| # | 场景 | 步骤 | 预期 |
|---|---|---|---|
| M-305-1 | 导航门·非 admin | alice 登录 → 看 AppNav | 无「成员」「词表」;有「我的能力」「站会」「回收站」;账号按钮显 alice |
| M-305-2 | 403·直访 | alice 地址栏直访 `/members` | 403 块「无权访问该页面。」;URL 仍 `/members`;点「返回上一页」回首页;Network 无 `/api/members` `/api/teams` 请求 |
| M-305-3 | admin 不变 + store 切换 | admin 登录 → nav 有「成员」「词表」;`/members` 既有功能(建虚拟成员/能力/Teams/PAT)可用 → 退出 → alice 登录 → 退出 → admin 登录 | admin 侧零回归;每次登录后账号按钮名字与入口即时正确,无残留 |
| M-305-4 | 硬刷新观察 | admin 在 `/members` 按 F5 | 首帧 nav 短暂无「成员/词表」后出现(≤1 请求);页面内容正常 |

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加)

- **N1** 纯池成员不见 admin 入口 + 直访 403:`apiCreateAccount` 建号挂独享项目 → `uiLoginAs` → 断言 `link「成员」`/`link「词表」` count 0、`link「我的能力」` 可见 → `goto("/members")` → 断言「无权访问该页面。」可见、URL 仍 `/members`;finally 删号。
- **N2** admin 入口齐:`injectToken` → `goto("/")` → `link「成员」`「词表」可见 → `goto("/members")` → `heading t.members.title` 可见。

## 验收

- [x] `tsc --noEmit` 0 错 + `npm run format` 绿(agent,2026-11-29)
- [x] e2e N1/N2 绿 + auth.spec 既有 E1/E2/V13-S2 回归绿(用户 2026-11-29「e2e passed」)
- [x] M-305-1~4(2026-11-29 dev 3001;用户实跑 M-305-2/3,M-305-1/4 由 e2e N1/N2 覆盖;归因到条见 `manual-test-cases.md` §YPJ-305)
- [x] 自动化只打 8082

## 开放决策(已拍板)

1. **403 块形态 → 内联组件 `<Forbidden />`(2026-11-29 用户拍板)**。票面写「独立路由(仿 not-found.tsx)」,但 `not-found.tsx` 本身不是路由而是内联渲染;内联 URL 保持、无 `router.replace` 竞态、少一个文件,309 的 `/p/[key]` 同样直接复用。(备选独立路由 `/403`:`app/403/page.tsx` + 守卫 `useEffect(() => me && !me.admin && router.replace("/403"))`,多一次导航与首帧 Skeleton——未采用。)

## As-built(2026-11-29,commit `de849b4`)

- 开放决策 1 = 内联 `components/Forbidden.tsx`,无 `/403` 路由。
- `Me` 类型比 §2.1 草图多 `lastProjectKey: string | null`:login 页既有 whoami 调用改用 `Me` 对齐类型,零额外请求(响应本就带)。
- `lib/me-store.ts` 导出 `useMe / subscribeMe / refreshMe / setMe / clearMe / Me`;`refreshMe` 以 `inflight` 防重,`subscribeMe` 在 `me===null` 时拉一次;`setMe` 由 login 页喂(§2.5),`clearMe` 由 AppNav `logout()` 调(§2.2)。304 的 `[onLogin]` 局部 fetch 已删。
- `members/page.tsx`:守卫早返回放在全部 hooks 之后;`load` 效应依赖 `[load, me?.admin]`,非 admin 不发任何 admin API。
- e2e `auth.spec.ts` +N1/N2;全绿(用户 2026-11-29)。文件:`lib/me-store.ts`(新)、`components/Forbidden.tsx`(新)、`AppNav.tsx`、`app/members/page.tsx`、`app/login/page.tsx`、`lib/texts.ts`、`e2e/auth.spec.ts`;+167/−18;无后端改动。

## 非目标

`/attributes` 页级守卫 · 项目设置入口显隐(308)· `/p/[key]` 直访 403(309)· 游客空态(309)· `api()` 全局 403 拦截 · 后端任何改动。
