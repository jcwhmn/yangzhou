# Spec 0217 — YPJ-349 前端单测:api 请求层 + 本地 store

> 票:YPJ-349(task,0.5d,V33,父 YPJ-318)。来源:spec 0205 §测试策略;承接 0216(表格 shared+filter)。
> 零生产代码改动(见 §②「票面与实码差异」:票面「URL/查询参数拼接」在实码中不存在,本票不新增该能力)。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

| 模块 | 行数 | 导出 | 覆盖 |
|---|---|---|---|
| `web/lib/api.ts` | 135 | `api` / `ApiError` / `API_BASE` / `changeMyPassword` / `setToken` / `clearToken` / `bootstrapOrLogin` | 零 |
| `web/lib/me-store.ts` | 68 | `Me` / `refreshMe` / `setMe` / `clearMe` / `subscribeMe` / `useMe` | 零 |
| `web/lib/notifications-store.ts` | 61 | `bumpUnread` / `subscribeUnread` | 零 |
| `web/lib/connection-store.ts` | 28 | `setDown` / `setUp` / `subscribeConnection` | 零 |
| `web/lib/tokens.ts` | 24 | `tokens`(常量表) | 零 |
| `web/lib/back.ts` | 25 | `resolveBack` | 零 |

这六处决定「每个请求怎么发、失败怎么显示、未读铃铛如何刷新、连接横幅何时亮」——错了不报错,只表现成「页面莫名跳登录」「铃铛不跳数」「横幅不消失」。

### 目标

1. 六文件补 **60–80 例**:`api()` 的请求头/204/4xx/5xx/非 JSON 错误体/401 跳登录;`fetchWithRetry` 的 502/504 退避重试、TypeError 重试、非网络错误直抛、重试耗尽 `setDown`;`changeMyPassword` 401 就地抛;`bootstrapOrLogin` 的 409 降级 login;三 store 的去重广播/定时器生命周期/SSR 无 window 兜底/并发 inflight;`resolveBack` 白名单全分支;`tokens` 常量形状。
2. 六文件全部进 `coverage.include`,目标 `api.ts`/`back.ts`/`connection-store.ts`/`tokens.ts` 行 100%,两带 React 的 store 行 ≥95%(`useMe` 走 `renderHook`)。
3. `npm test` / `tsc --noEmit` / `npm run format:check` 绿。

### 非目标(逐条理由)

- **不动生产代码**:票面允许「高价值纯逻辑最小抽取」,但本票六个模块都是模块级单例 + 直调 `fetch`,不存在可抽的纯函数(抽取会改变生产结构、扩大评审面),收益不成比例 → 不抽。
- **不测真实网络/跨域/CORS**:`fetch` 全程 mock;真实代理行为归 e2e。
- **不测 MUI/组件渲染**:`ConnectionBanner`/`AppNav`/铃铛组件归 YPJ-353。
- **不测 token 过期语义(服务端 TTL)**:归后端;本票只断言「401 → 清 token + 跳 /login」。
- **不测 `NEXT_PUBLIC_API_URL` 的构建期烘焙**:只测 env 存在时请求前缀生效(1 例),真实自部署形态归部署文档。

## ② 详细设计

### ⚠️ 票面与实码差异(显要标注,需人复核)

票面写「`web/lib/api.ts`(136 行):URL/查询参数拼接、fetch 封装、错误映射、JSON 兜底」,并给出「查询串编码」用例要点。实码:

| 期望(票面) | 实码 |
|---|---|
| `api.ts` 负责 URL/查询参数拼接 | **无**。`api(path, init)` 收已拼好的整路径;全仓 `web/lib`、`web/components` 内 `URLSearchParams` **零命中**,查询串由各调用方手写在模板串里 |
| api.ts 136 行 | 135 行(差 1 行,票面成文时的微差) |
| 「4 个 store/tokens/back」 | 实为 **3 个 store**(me/notifications/connection)+ tokens + back + api = 6 文件 |

**本票取与实码一致的读法**:不加「URL 拼接」能力(那是新增生产代码,与「零生产改动」冲突),只测现有行为;`?? ""` 的 env 兜底单独 1 例覆盖。

**提请**:票面若确实想要「统一查询串编码」能力,应另立功能票(现各调用方手写,存在编码不一致风险:`search` 参数未见统一 `encodeURIComponent`)。是否立票请人定。

### 改动文件

| 文件 | 动作 |
|---|---|
| `web/lib/api.test.ts` | 新增(约 34 例) |
| `web/lib/back.test.ts` | 新增(约 11 例) |
| `web/lib/tokens.test.ts` | 新增(3 例) |
| `web/lib/connection-store.test.ts` | 新增(5 例) |
| `web/lib/me-store.test.ts` | 新增(约 9 例) |
| `web/lib/notifications-store.test.ts` | 新增(约 10 例) |
| `web/vitest.config.mts` | `coverage.include` 追加 6 项 |

无依赖新增。模块级单例 **必须每例重置**:`beforeEach: vi.resetModules() + (await import(...))`,`vi.mock` 工厂用 `vi.hoisted` 拿稳定引用(`resetModules` 后工厂重跑,v1 引用会失效)。

### 用例矩阵

**A. `api()`(请求封装,含 `fetchWithRetry` 内核)**

| 断言点 |
|---|
| 成功:GET → 解析 JSON;`fetch` 收到 `API_BASE`(默认 `""`)拼接的原路径 |
| 头:localStorage 有 `yz-token` → `Authorization: Bearer <t>`;**无 token → 无该头**;`init.headers` 与默认头合并(自定义头保留) |
| `NEXT_PUBLIC_API_URL` 存在 → `API_BASE` 生效,`fetch` 首参带前缀(stubEnv + resetModules) |
| 204 → `undefined`(不尝试解析 JSON) |
| 5xx + `{message}` → `ApiError`,status 与 message 同源;`instanceof ApiError` |
| 5xx + **非 JSON 体** → message 兜底为 `${status}` |
| 401 + `window` 有 + `pathname !== "/login"` → 清 `yz-token`、`location.href = "/login"`、抛 `ApiError(401, "未认证")` |
| 401 + `pathname === "/login"` → 仍清 token,**不**改 href(避免 401→跳转死循环) |
| 502 → 1000ms 后重试,第二次 200 → 正常返回;`setUp()` 被调(横幅自愈) |
| 504 → 同 502;第二次仍 504 → 2000ms 后再试 |
| 三次全 502(初试 + 2 次重试)→ `setDown()` 一次 + `ApiError(0, "后端不可达")`,共 3 次 fetch |
| `fetch` 抛 `TypeError`(网络层)→ 重试;重试成功即返回 |
| `fetch` 抛非 `TypeError`(如 abort 的 `Error` / `DOMException`)→ **不重试**、不 `setDown`、原样抛出(1 次 fetch) |
| 退避严格用 `setTimeout`(fake timers:1000 / 2000 两档,断言「未到点不重试」) |

**B. `changeMyPassword`(spec 0183 §2.2,不走 401 清 token 分支)**

| 断言点 |
|---|
| 成功:PUT `/api/members/me/password`、JSON body 双字段、带 token 头、返回 `undefined` |
| 401(原密码错)→ `ApiError(401, "原密码错误")`,**不清 token、不改 href** |
| 400 + `{message}` → 透传后端 message;非 JSON 体 → `${status}` 兜底 |

**C. `bootstrapOrLogin`**

| 断言点 |
|---|
| bootstrap 200 → 返回 token;body 含 `clientType: "web"` |
| bootstrap 409 → 降级 `POST /api/auth/login`(同 body)→ 返回 token |
| bootstrap 409 + login 4xx + `{message}` → `ApiError(status, message)` |
| login 4xx + 非 JSON 体 → `json().catch` 兜底 → message = `${status}` |

**D. `setToken` / `clearToken`**:写入/清除 localStorage `yz-token`。

**E. `resolveBack`(YPJ-31 白名单,防开放跳转)**

| 断言点 |
|---|
| `null` / `""` / 非法 token(`foo`,`SEARCH` 大写)→ 兜底 `{/p/<key>, t.item.back}` |
| 路径穿越 `../x`、协议相对 `//evil.com`、含 `:`/`.` → 兜底 |
| `search` → `/search` + `t.item.backTo.search` |
| `backlog` / `table` / `gantt` → `/p/<key>/{backlog,table,gantt}` + 对应 label |
| `sprint-abc-1` → `/p/<key>/sprint/abc-1`(slice(7))+ `t.item.backTo.sprint` |
| `sprint-`(空 id)与 65 字符超长 id → 兜底(正则 {1,64} 边界) |

**F. `tokens`**:淡背景/文字/主色三键存在;所有颜色值符合 `#rrggbb`;`borderWidth`/`radius`/`spacing` 为正数。

**G. `connection-store`**

| 断言点 |
|---|
| 订阅即刻收到当前值(`false`) |
| `setDown` → 订阅者收到 `true`;**重复 `setDown` 不重复通知**(去重) |
| `setUp` 自愈 → 收到 `false`;重复 `setUp` 不通知 |
| 退订后不再收到 |
| 多订阅者各自收到(广播) |

**H. `me-store`**

| 断言点 |
|---|
| 无 token:`subscribeMe` 同步收到 `null`,且 **不发请求**(`api` 0 次) |
| 有 token:`subscribeMe` → `GET /api/members/me`,订阅者收到 Me |
| 并发两订阅只发 1 次请求(`inflight` 去重) |
| 请求失败 → 静默,订阅者保持 `null`(fail-closed) |
| 已缓存后再订阅 → 立即收到缓存值,且不重复请求 |
| `setMe` 广播给全部订阅者;`clearMe` 广播 `null` |
| 退订后 `setMe` 不再通知该订阅者 |
| `useMe`(renderHook):初值 `null` → 请求返回后重渲染为 Me |

**I. `notifications-store`**

| 断言点 |
|---|
| 无 token:订阅收到 0,不发请求 |
| 有 token:订阅 → `GET /api/notifications/unread-count`,收到 count |
| `set` 去重:两次同值只通知一次 |
| `bumpUnread` → 强制重拉(即使已 inflight 完成) |
| 首个订阅建 30s 定时器:推进 30000ms → 再拉一次 |
| 第二个订阅**不**再建定时器(定时器全局唯一) |
| 全部退订 → `clearInterval`,再推进 30s 无请求 |
| `window` focus 事件 → 触发刷新 |
| 请求失败 → 静默(count 不变、不抛) |
| inflight 期间再次触发(focus/bump)→ 只 1 次请求 |

### 手工测试用例(供用户 build/debug 阶段执行)

无 UI 变更,免真值表。

1. `cd web && npm test` → 新增 6 文件全绿,总例数在 325 基础上增加 60–80。
2. 单跑:`npx vitest run lib/api.test.ts`、`npx vitest run lib/back.test.ts`、`npx vitest run "lib/(me|notifications|connection)-store.test.ts"`。
3. `npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
4. 反向探针:改错三条断言(`401 在 /login 不跳转`、`重试耗尽 setDown`、`sprint- 空 id 兜底`)→ 对应红;还原即绿。

## 验收标准(票面)

- [ ] 60–80 例全绿(jsdom + mock fetch/localStorage);`tsc`/`format` 绿;进入 coverage include
- [ ] 反向探针绿点
- [ ] 零生产代码改动

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **用例数**:新增 **75 例**(`api.test.ts` 32 / `back.test.ts` 15 / `tokens.test.ts` 3 / `connection-store.test.ts` 5 / `me-store.test.ts` 9 / `notifications-store.test.ts` 11);全仓 `npm test` **325 → 400 例 / 26 文件**全绿。
- **覆盖率**:六文件 **四维全 100%**(api 行 48/48·分支 41/41;back 12/12;tokens 1/1;connection 11/11;me 22/22;notifications 28/28·分支 16/16)。全仓汇总:语句 99.49% · 行 99.41% · 分支 97.09% · 函数 96.87%。
  - 补测三轮才到 100%:首版留三个未覆盖分支(`changeMyPassword` 的 `?? message` 兜底两侧、`bootstrapOrLogin` 的 `"登录失败"` 兜底、`notifications-store` 的 SSR `typeof window` false 侧),各补 1 例后清空。
- **反向探针**:改错三处断言(`401 在 /login 不跳` 期望 `""`→`"/login"`、重试耗尽 `3`→`4` 次 fetch、`sprint-` 空 id 期望兜底→`/sprint/`)→ `4 failed | 43 passed`(第 4 例因 `changeMyPassword` 与 401 用例共用同一断言串);还原后 `47 passed`。
- **验证命令**:`npx tsc --noEmit` 0 错误;`npm run format:check` 绿;`npm test` 400 例绿。
- **零生产代码改动**:本分支只新增 6 个测试文件 + `vitest.config.mts` 六项 include。
- **免手工用例落档**:零 UI/行为变化(`development.md` §手工测试用例落档 例外条款);用例矩阵即回归清单。
- **断言到的现状(不是缺陷,未修)**
  1. `notifications-store` 退订到 0 只 `clearInterval`,**不移除 `window` focus 监听**(`addEventListener("focus", refresh)` 每次重建定时器都会再挂一个)→ 「全部退订后再订阅」会叠出多个 focus handler。本票规避法:测试用 `vi.spyOn(window, "addEventListener")` 捕获 handler 后直调,不 `dispatchEvent`(否则同文件旧实例的残留监听会一起触发,计数失真)。是否修留待评估。
  2. `api()` 的 401 分支**先清 token 再判 pathname**:在 `/login` 页也清 token(仅不跳转)—— 已按现状断言。
  3. 三个 store 都是模块级单例且无 reset 出口 → 测试统一 `vi.resetModules()` + 动态 import;`vi.mock` 工厂用 `vi.hoisted` 拿稳定引用。
  4. `NEXT_PUBLIC_API_URL` 在模块加载时读 env,测试需 `vi.resetModules()` 后动态 import 才能断言前缀(1 例)。