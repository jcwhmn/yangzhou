# spec 0183 — YPJ-295 web·认证与会话(S5:登录落地 / 收藏过滤 / 自助改密)

> 主 spec:`docs/spec/0177` §2 行 1/2 + §2「登录落地规则 / 收藏过滤」注(2026-11-28晚 用户拍板)+ §2.3 D 表 + §4.1 ct 分型 + §4.4 自助改密。依赖 S1/S2(whoami 形状 `admin` / `projectRoles`,#274/#276)。本票纯 web(`web/`),唯一后端触点 = 收藏列表过滤(切片 b)。

## §0 切片映射(2026-11-29 用户拍板:spec 过目后拆三片,各一分支一 PR;本文档 = 三切片共用总纲,随切片 a 的 PR 入 main)

| 切片 | 票号 | 范围(本文档节) | 层 / UI 窗 | 验证 | 估 |
|---|---|---|---|---|---|
| a 登录落地 + clientType + 401 收编 | **YPJ-302** | §2.1 + §2.4;e2e E1;M-295-1~5 | web / 1 | build+format、auth.spec 回归+E1、手测 | 2h |
| b 收藏列表按可见性过滤 | **YPJ-303** | §2.3 方案 A;集成测试 +1;M-295-6 | 后端 / 0 | gradle 双绿、手测 | 2h |
| c 自助改密 UI | **YPJ-304** | §2.2;e2e E2;M-295-7~12 | web / 3 | build+format、E2、手测 | 3h |

- 顺序 a → b → c(a 修现网 bug、b 堵可见性泄露、c 纯新功能最大);三片零代码依赖,a/c 都碰 `login/page.tsx` 但区块不同,顺序做无冲突。
- **⚠️ 特例声明**:三切片不另立子票 spec、共用本总纲,是 2026-11-29 用户对本票的特批;**不构成「子票免 spec」常规**(development.md「无 spec 不开工」与 workflow.md §2 spec 门不变,后续切片票仍各立 spec)。
- 开放决策 1–5 已全部拍板(2026-11-29「已阅,全部同意」):1-A nav 用户菜单(含「显示当前用户名」范围增量)/ 2 web 侧处理 401 / 3-A 后端过滤 / 4 0177 §8 M-166-1 文案对齐 C8 / 5 e2e E1+E2 做。

## ① 需求(票面 + 0177)

1. **登录传 clientType=web**:`bootstrapOrLogin` 两处 payload(bootstrap / login)显式加 `clientType: "web"`(后端缺省本就是 web;显式优于隐式,0177 §4.1)。
2. **401 统一走 api.ts 拦截(核对既有)**:`lib/api.ts` 已有「401 → 清 token → /login」,保留。核对绕过 `api()` 的裸 `fetch`:本票触及的两处收编(登录页落地探测改 whoami、`useBoardData` 的 last-project 写入),其余不动(§2.4)。
3. **自助改密 UI**(行 2,US-13):入口 + 对话框(旧密 / 新密 / 确认)。成功 → 后端已黑名单全部会话含当前 → web 清 token 跳登录页并提示「密码已修改,请重新登录」;原密码错 → 就地提示,**不**触发全局登出。
4. **登录落地规则**(用户拍板):`GET /api/members/me` 取 `lastProjectKey`;空 → home;非空 → `GET /api/projects/{key}` 探测,2xx → `/p/{key}`,403/404(不可见 / 被驱逐 / 已删)→ home。游客(无池无角色)→ home 空列表。**现状登录页用 `GET /api/members` 取「第一个非虚拟成员」= 单账号时代 hack**:多账号下取错人,且该端点 S3 起对 viewer/游客 403 → 必须换 whoami。
5. **收藏列表按可见性过滤**(驱逐 = 藏,重新入项自动恢复,收藏行不删):`GET /api/favorites` 现无过滤,被驱逐后下拉仍列出无权项目。落点见开放决策 3。

## 勘察实锤(动工前,2026-11-29)

| 事实 | 位置 |
|---|---|
| 登录后落地:`GET /api/members` 取首个非虚拟成员 `lastProjectKey` → 裸 `fetch('/api/projects/{last}')` ok 则直达 | `web/app/login/page.tsx:33-53` |
| whoami = MemberResponse 全字段 + `admin: Boolean` + `projectRoles[{projectId, role}]`;权限「登录即可」 | `MemberService.WhoamiResponse`;spec 0179 行 16 |
| `GET /api/members` 已挂 admin ∨ editor-anywhere(行 3b)→ viewer / 游客 403 | spec 0180 ⚠️-3 |
| 自助改密 `PUT /api/members/me/password {oldPassword, newPassword}` → 204;old 错 → `BadCredentialsException("原密码错误")` = **401**;新密 <8 位 400(Bean Validation);成功 → `blacklist.upsert` 踢全部会话 | `MemberController.kt:105-112, 217-222`;`MemberService.kt:201-212` |
| api.ts:任意 401 → `removeItem("yz-token")` + 跳 /login(已在 /login 则只清) | `web/lib/api.ts:60-66` |
| `GET /api/favorites` → `[{projectId, key, name}]`,无可见性过滤;消费方 = AppNav 下拉 + 项目页 header 星标(当前项目必可见,无需过滤) | `FavoriteService.kt:43-47`;`AppNav.tsx:40-45, 196-233`;`p/[key]/layout.tsx:211-219` |
| 可见性判定内联在 `ProjectService.list`(admin 全量 / 否则 池行 ∪ 角色行 的项目 id 集) | `ProjectService.kt:164-175` |
| last-project 写入 = 看板 mount 时裸 `fetch` PUT(绕过 api.ts,`.catch(() => {})`) | `web/app/p/[key]/hooks/useBoardData.ts:21-32` |
| 后端 `clientType` 缺省 WEB;bootstrap/login 请求体同名可选字段 | `AuthService.kt:38, 61`;`AuthController.kt:22, 27` |
| 登录 disabled 账号 → 401「账号已禁用」;`bootstrapOrLogin` 把 body.message 抛到登录页红字(既有链路可承载) | spec 0177 §2.3 A;`lib/api.ts:83-102` |
| 首页 `favKeys` 仅会话内 toggle 维护,初载不读 `/api/favorites`(既有缺口,非本票) | `web/app/page.tsx:89, 143-148` |
| e2e 既有:V11-S1(登录进上次项目)/ V13-S2(悬空 last-project 回首页 + 退出登录);API 直打 8082;无 lint 脚本 | `web/e2e/auth.spec.ts`;`e2e/config.ts:16`;`package.json` scripts |
| Next 15:读 query 用 `window.location.search`(仓内先例,免 Suspense 边界) | `app/p/[key]/i/[itemId]/page.tsx:231-234` |

## ② 设计

### 2.1 登录与落地(`app/login/page.tsx`、`lib/api.ts`)

- `bootstrapOrLogin`:两处 body 各加 `clientType: "web"`。
- 落地探测改为:

```text
setToken(token)
me = GET /api/members/me                     // 经 api();登录即可
last = me.lastProjectKey
if (!last)                                → router.replace("/")
else if GET /api/projects/{last} ok(2xx)  → router.replace(`/p/${last}`)
else                                      → router.replace("/")   // 403 不可见 / 404 已删 同归 home
```

- 探测走 `api()`(不再手拼 Authorization);刚签发的 token 不会 401,若发生则 api.ts 自清 token 留在 /login,可接受。
- **落地真值表(登录者状态 × lastProjectKey × 探测 → 去向)**:

| 登录者状态 | lastProjectKey | 探测 | 去向 |
|---|---|---|---|
| admin | 任意 | 2xx | `/p/{key}` |
| 有池 / 角色行 | 指向可见项目 | 2xx | `/p/{key}` |
| 曾可见、已被驱逐(池与角色清空) | 指向被驱逐项目 | 403 | `/`(home) |
| 任意 | 指向已删项目 | 404 | `/`(V13-S2 既有行为不变) |
| 游客(无池无角色) | null | 不探测 | `/`(空列表,`t.projects.empty` 既有) |
| 任意 | 指向可见但已归档项目 | 2xx | `/p/{key}`(归档不影响可见性,现状) |

- home 零改动:`GET /api/projects` 对游客已是空数组(S3 过滤),`projects.length === 0` 显示 `t.projects.empty`;`/api/dashboard` 对无项目用户返回空桶(后端既有,M-295-4 核对)。空态美化归 S7。

### 2.2 自助改密(入口 + 对话框)

**入口(开放决策 1,推荐 A)**:`components/AppNav.tsx` 右端「退出登录」按钮 → 「当前用户 ▾」菜单:显示 whoami `displayName`(mount 时 `GET /api/members/me` 一次;失败则只显示菜单不显示名字),菜单项「修改密码」「退出登录」。AppNav 本就 client-only(`AppNavClient.tsx` dynamic `ssr: false`),无 SSR 问题。对话框 = 新文件 `components/ChangePasswordDialog.tsx`(MUI Dialog,受控 open)。

```
… 主页 能力 词表 成员 站会 回收站 | ⭐收藏 | [编号直达…] | 🔔 | me ▾
                                                            └─ 修改密码
                                                            └─ 退出登录

┌─ 修改密码 ───────────────────────────────┐
│ (红字:原密码错误 / 后端 message)          │
│ 旧密码     [********]                     │
│ 新密码     [********]   至少 8 位         │
│ 确认新密码 [********]                     │
│ ℹ 修改成功后所有设备(含 CLI)都需重新登录  │
│                        [取消] [确认修改]   │
└──────────────────────────────────────────┘
```

**调用**:`lib/api.ts` 新增 `changeMyPassword(oldPassword, newPassword): Promise<void>`——用 `fetchWithRetry` 直调(带 token),**不走 `api()` 的 401 分支**:401 → `ApiError(401, "原密码错误")` 就地抛出(不清 token、不跳转);400 透传后端 message;204 返回。

**对话框真值表(状态 × 动作 → 行为)**:

| 状态 | 动作 | 行为 |
|---|---|---|
| 三字段任一为空 | — | 「确认修改」禁用 |
| 新密 <8 位 / 两次新密不一致 | 确认修改 | 前端拦截,字段 helperText 提示,不发请求 |
| 填妥 | 确认修改 | busy(按钮禁用 + 取消/Esc/Esc 关闭忽略,防半态) |
| 响应 204 | — | 关对话框 → `clearToken()` → `router.push("/login?reason=password-changed")` |
| 响应 401 | — | 顶部红字「原密码错误」,字段保留,**不登出** |
| 响应 400 | — | 顶部红字 = 后端 message(如「新密码至少 8 位」) |
| 响应 401 且实为会话失效(改密瞬间被禁用 / 被重置) | — | 同上显示「原密码错误」——**已知歧义**:后端对「old 错」与「会话失效」同用 401,web 无法区分;接受(概率极低),下次任意请求由 api.ts 正常踢出 |

- 登录页:`useEffect` 读 `window.location.search` 的 `reason=password-changed` → 顶部绿色提示「密码已修改,请使用新密码重新登录」(`t.login.passwordChanged`);其它 reason 忽略。
- 退出登录迁入菜单,行为不变(`removeItem("yz-token")` → `/login`)。

### 2.3 收藏可见性过滤(开放决策 3,推荐 A)

- **A 后端 1 处**:`ProjectService` 把 `list()` 内联的可见性 id 集抽成 `visibleProjectObjectIds(): Set<UUID>?`(null = admin 全量),`list()` 与 `FavoriteService.list()` 共用;后者按 `ids == null || projectId in ids` 过滤。收藏行不删(重新入项自动恢复 = 拍板语义)。web 零改动。+1 集成测试(被驱逐成员 `GET /api/favorites` 不含该项目;重新入池恢复)。api.http 无 favorite 断言(已 grep),不受影响。
- **B 纯 web**:AppNav `loadFavs` 并行拉 `GET /api/projects`(全量 DTO 含 statuses 等,重)取 key 集做交集;仅 web 生效,每次开下拉多一个重请求。
- `PUT / DELETE /projects/{key}/favorite` 写端点**不挂门**(0182 非目标「矩阵无行」维持;被驱逐者仍可收藏 / 取消不可见项目——无害但语义怪,挂门另议)。

```
┌─ ⭐ 收藏 ─────────────────┐
│ [收藏当前项目 YPJ]          │ ← 项目页内才有
│ ⭐ YPJ 项目管理系统          │
│ ⭐ Y33 基座        [移除]   │
│ (被驱逐项目不出现)          │
│ 浏览项目                   │
└───────────────────────────┘
```

### 2.4 401 收编清单

| 裸 fetch | 处置 |
|---|---|
| 登录页 `fetch("/api/members")`、`fetch("/api/projects/{last}")` | 删除,改 2.1 的 `api()` |
| `useBoardData` PUT last-project | 改 `api()`(401 时与页面其它请求一致地踢出;失败仍静默) |
| `bootstrapOrLogin` 两处(公开端点,无 token) | 维持 |
| 其它页面裸 fetch(若有) | 本票不动(S7 403 页时一并核) |

## ⚠️ 注记(非架构偏离)

- 无契约变更、无 schema 变更、无新端点。若采 3-A,后端仅 service 内复用可见性判定(行为变更 = list 对无权项目不再返回,即拍板语义)。
- 若改选「后端把 old 错改 400/403」→ 契约变更(api.http + S1 测试同步),需单独拍板,默认不做。

## ③ 手工测试用例(dev 3001 + 8081,镜像含本票代码;admin = bootstrap 账号;另备测试账号 A/B)

| # | 场景 | 步骤 | 预期 |
|---|---|---|---|
| M-295-1 | clientType | 登录后浏览器控制台 base64 解 token payload | `ct: "web"`;exp ≈ 8h |
| M-295-2 | 落地·可见 | A(池成员)访问项目 P → 退出 → 重登 | 直达 `/p/P` |
| M-295-3 | 落地·被驱逐 | admin 把 A 移出 P(池清空且无角色)→ A 重登 | 落 home;项目列表不含 P |
| M-295-4 | 落地·新号 / 游客 | admin 建号 B 挂项目 Q → B 登录 → 退出 → admin 把 B 移出 Q → B 重登 | 首次登录 home 仅见 Q;移出后重登 home 空列表「暂无项目」,dashboard 空桶无报错 |
| M-295-5 | 落地·已删 | (回归 V13-S2)last-project 指向已删项目 → 重登 | home |
| M-295-6 | 收藏·驱逐隐藏 | A 收藏 P → admin 驱逐 A → A 开收藏下拉 | 不含 P;重新入池 → 再开含 P(收藏行未丢) |
| M-295-7 | 改密·成功 | 菜单「修改密码」→ 填妥 → 确认 | 对话框关 → 登录页绿提示 → 旧密登录失败 → 新密登录成功 |
| M-295-8 | 改密·踢 CLI | 改密前 `yz` 已登录;改密后 `yz items list YPJ` | 401(全部会话被踢,US-13) |
| M-295-9 | 改密·原密错 | 旧密乱填 | 红字「原密码错误」,**仍在登录态**(刷新页面不跳登录) |
| M-295-10 | 改密·校验 | 新密 7 位 / 两次不一致 | 前端提示,不发请求 |
| M-295-11 | 禁用(M-166-4 web 侧) | A 已登录;admin 禁用 A → A 点任意导航 | 跳 /login;A 重登 → 红字「账号已禁用」;复职 → 可登录 |
| M-295-12 | 退出登录 | 菜单「退出登录」 | token 清空,回 /login(回归 V13-S2) |

> 落档:同步写入 `docs/testing/manual-test-cases.md` 新节(本 spec 同 commit),交付时给勾选清单。

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加)

- 新 helper(`e2e/support/helpers.ts`):`apiCreateAccount(username, password, projectIds)` / `apiDeleteAccount(memberId)`(S2 端点直调;一次性账号 `pw_<ts>`)+ `uiLoginAs(page, username, password)`。
- E1「新号无 last-project 登录落 home」:建号挂项目 → UI 登录 → URL `/`。
- E2「改密成功被踢并可重登」:建号 → UI 登录 → 菜单改密 → 登录页提示可见 → 新密重登成功 → 清号(best-effort)。
- 既有 V11-S1 / V13-S2 不改(落地换 whoami 后语义不变,即为回归)。

## 验收(按切片;总纲全勾 = 三片全绿)

- [x] **a/302**:`npm run build`(e2e webServer 隐含)+ `npm run format` 绿;e2e auth.spec 全绿含 E1(用户环境 2026-11-29「e2e 测试已全过」);手测 M-295-1~5 绿(dev,同日「手工测试全过 perfect」)
- [x] **b/303**:`gradle build` + 全量 `integrationTest` 绿(agent 78 类 361 条;用户 2026-11-29 复跑 integrationTest + api.http + e2e「全过」);手测 M-295-6 驱逐半段 dev 用户实跑,回池恢复半段集成测试覆盖(留痕正本 manual-test-cases §YPJ-295)
- [x] **c/304**:`npm run build` + `format` 绿;e2e E2 绿(用户 2026-11-29「e2e 全过」);手测 M-295-7~12 绿(M-295-8 agent 代跑 CLI,其余用户 dev 实跑;留痕正本 manual-test-cases §YPJ-295)
- [x] 主 spec §8 M-166-1 web 侧(a 已覆盖:新号登录仅见所挂项目)/ M-166-4 web 侧(c 的 M-295-11,2026-11-29 dev 用户实跑)
- [x] **本文档经用户 review 通过后才编码**(2026-11-29「已阅,全部同意」;切片拆分同日拍板,见 §0)

## As-built — 切片 a / YPJ-302(2026-11-29)

- 零偏移:`bootstrapOrLogin` 两处 body `clientType:"web"`;登录页落地 = `api('/api/members/me')` → `lastProjectKey` 空→home;非空 `api('/api/projects/{key}')` 2xx→直达,否则(403/404/网络)→home;`useBoardData` last-project PUT 改 `api()`。
- e2e:auth.spec +E1(新号无 last-project 落 home 且所挂项目可见);helpers +`apiProjectId/apiCreateAccount/apiDeleteAccount/uiLoginAs`(S2 建号 `projectIds` 为 UUID 列表);既有 V11-S1/V13-S2 不改即回归。删号清理 best-effort。
- dev 手测数据(仅 dev 8081,测完可删):账号 `alice`(DEMO1107 池成员 + S5DEMO)/ `bob`(仅 S5DEMO),密码用户持有;对照项目 `S5DEMO`「S5 登录落地测试(可删)」。303/304 手测可复用。
- 已知行为变化:`useBoardData` last-project 写入在 token 失效时不再静默——与页面其它请求一致由 api.ts 踢出到 /login(之前裸 fetch 吞 401)。

## As-built — 切片 b / YPJ-303(2026-11-29)

- 零偏移(开放决策 3 方案 A):`ProjectService.visibleProjectObjectIds(): Set<UUID>?`(admin → null 全量;否则池行 projectObjectId ∪ 角色行 → project objectId)自 `list()` 内联抽出,`list()` 与 `FavoriteService.list()` 共用;`ProjectRepository.findAllByObjectIdIn` +1 行派生查询(仓内 Member/AttributeDefinition/Status/Item 同形先例)。
- `FavoriteService.list()`:`filter { visible == null || it.projectObjectId in visible }`,收藏行不删;`PUT/DELETE /projects/{key}/favorite` 写端点不动(开放决策 3「挂门另议」维持)。web 零改动;REST 形状不变,api.http 无 favorite 断言不受影响。
- 测试:单测 `FavoriteServiceUnitTest.invisibleProjectsFiltered`;集成 `FavoriteApiTest`「被驱逐项目的收藏不可见 重新入池恢复」(`POST /api/members {projectIds}` 建号即入池 → `DELETE /projects/{k}/members/{id}` 出池 → 列表不含 → 回池 → 恢复);`ProjectServiceUnitTest` 既有 stub 对齐新调用形态。
- 验证:`gradle ktlintFormat build` + 全量 `integrationTest` 78 类 361 条绿(agent + 用户复跑);api.http / e2e 回归绿(用户)。

## As-built — 切片 c / YPJ-304(2026-11-29)

- 零偏移:`AppNav.tsx` 右端「退出登录」按钮 → 「当前用户 ▾」(`aria-label=账号`,显 whoami displayName,取失败显「账号」)+ Menu(修改密码 / 退出登录,退出行为不变);`components/ChangePasswordDialog.tsx` 新建,按 §2.2 真值表(三空 / <8 位 / 两次不一致 → 按钮禁用 + helperText;busy 忽略取消/Esc/遮罩;204 → onClose → `clearToken()` → `router.push("/login?reason=password-changed")`;401 顶部红字「原密码错误」不登出;400 透传后端 message);`lib/api.ts` `changeMyPassword()` 用模块私有 `fetchWithRetry` 直调,**不走 `api()` 的 401 清 token/跳转**;登录页 `useEffect` 读 `?reason=password-changed` → `<Alert severity="success">`;文案全部外置 `lib/texts.ts`。后端零改动(端点 `PUT /api/members/me/password` 为 S1 既有:204 / 原密错 401 / <8 位 400)。
- 实现细节修正(非架构偏离):§2.2 写「mount 时 GET /api/members/me 一次」——AppNav 是根 layout 持久挂载,登录页无 token 取不到、登录成功走 `router.replace` 不重挂载,`[ ]` 效应会让名字一直停在「账号」;改为以 `[onLogin]`(离开登录页)为触发点,语义仍是「每次进入应用取一次」。
- e2e:`auth.spec.ts` +E2(建号 → UI 登录 → 账号菜单 → 改密 → URL 带 `reason=password-changed` + 绿提示可见 → 旧密 `/api/auth/login` 401 → 新密 UI 重登落 home → 删号);**V13-S2 同步改**:退出登录迁入菜单,改点「账号」→ menuitem「退出登录」(断言不变)。
- 已知限制:401「原密错」与会话失效同码,web 不区分(§2.2 已接受);改密成功瞬间若 30s 铃铛轮询恰好撞上 401,`api()` 的 `window.location.href="/login"` 可能抢在带 `?reason` 的跳转前把绿提示冲掉(窗口极窄,手测未见)。
- 验证:`tsc --noEmit` 0 错 + `format` 绿(agent);e2e 全绿含 E2(用户);手测 M-295-7~12 绿(M-295-8 agent 代跑 CLI,其余用户 dev 实跑)。

## 开放决策(请拍板)

1. **改密入口**:A(推荐)AppNav「当前用户 ▾」菜单(显示 whoami displayName;修改密码 / 退出登录)——含范围增量「nav 显示当前用户名」,请一并确认归本票;B 独立 `/account` 页(nav 加链接);C 放 `/members` 页顶卡(S6 要重做该页,不推荐)。
2. **原密码错 401 的处理**:web 侧专用调用、就地提示不登出(推荐,零契约变更);备选 = 后端改 400(契约变更另议)。
3. **收藏过滤落点**:A(推荐)后端 `FavoriteService.list` 复用可见性判定(web 零改,各端一致;+1 集成测试);B 纯 web 交集(每次开下拉多拉一次全量 `/api/projects`)。
4. **0177 §8 M-166-1 文案**:「初始无任何项目可见」与 C8(建号必挂 ≥1 项目)冲突,建议改「仅见建号时所挂项目」,随本 PR 改 0177 一行。
5. **e2e 范围**:E1 / E2 做不做(0.5d 票;不做则手测覆盖)。

## 非目标

- 403 页、导航按角色隐藏、项目成员管理 UI(S7);全局成员页重做(S6);refresh(§4.5 defer);踢旧(YPJ-287);首页 `favKeys` 初载缺口(既有,另票);`PUT / DELETE favorite` 挂门(矩阵无行)。
