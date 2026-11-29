# spec 0190 — YPJ-309 项目内建号 + 池内重置密码 + `/p/[key]` 直访 403 + 游客空态(YPJ-291 切片 b / S7 末片;纯前端)

> 主 spec `docs/spec/0177` §2 行 22(项目内建号)/ 行 23(重置池内凭据)/ 行 6(项目列表可见性)/ 行 8(直访无行项目 NotFound 先于 403)/ 行 25(创建项目 editor+);拆分正本 `docs/planning/2026-11-29-YPJ-290-291-拆分方案.md`。依赖 308 的面板(同文件追加;308 未合前本分支基于 main,rebase 时手解)。**291 收口片。**

## §0 切片定位

| 票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-309** | 291 S7 | ① 面板「项目内建号」对话框(☑授予 editor);② 池内重置密码;③ `/p/[key]` 加载 403 → 403 页;④ 项目列表游客空态 + 隐藏「创建项目」表单 | 2.5h | tsc+format;e2e N7;手测 M-166-3 / M-166-7 / M-309-x |

## ① 需求(票面 + 0177)

- **项目内建号**(行 22):面板入口 → 对话框 displayName / username / password ≥8 / ☑授予 editor(默认不勾 = 仅入池)→ `POST /api/projects/{key}/members/account`;201 → 框关、池刷新;400(校验)/ 409(重名 / 用户名占用)/ 403 原文透传框内、框不关。
- **池内重置密码**(行 23 / C5):登录账号池行「重置密码」→ 新密码 ≥8 → `PUT /api/projects/{key}/members/{id}/credentials {password}`;成功踢该成员全部会话;虚拟成员后端 409「虚拟成员凭据升级请由 admin 在全局端点操作」——**前端对虚拟行不渲染按钮**(与 307 全局页一致;409 透传为 `api()` 既有通用路径)。
- **`/p/[key]` 直访 403**(行 8):layout 首个项目请求 `GET /api/projects/{key}` 回 403(存在但无行)→ 渲染 305 的 `<Forbidden/>`(URL 不变);404 / 0(离线)走现有处理(静默降级,本片不动)。
- **游客空态**(行 6 / 行 25):项目列表页 `projects.length === 0` 且 `!me.admin && me.projectRoles.length === 0` → 专属文案「你还没有加入任何项目…」;**「创建项目」表单只对 `me.admin || projectRoles 含 editor` 渲染**(C2:游客不可建;viewer / 仅池同样不可建,行 25),`me === null` fail-closed 不渲染。
- **非目标**:邀请自建账号(YPJ-292 backlog);全局 `/members` 页;虚拟成员升级 UI;404 页;CLI;M-166-5(CLI 并存,S1 集成测试覆盖,无 web 增量)。

## 勘察实锤(动工前,2026-11-29)

1. **后端零改动**:`MemberController` L60 `POST /projects/{key}/members/account`(`ProjectAccountCreateRequest{displayName @NotBlank, username @NotBlank, password @Size(min=8), grantEditor=false}` → 201 `MemberResponse`)、L68 `PUT /projects/{key}/members/{id}/credentials`(`ProjectCredentialResetRequest{password @Size(min=8)}`);`MemberService.resetProjectCredentials` L300 `requireEditor`,虚拟 409;api.http L4134–4230 已覆盖(含 403 / 400 负例)。
2. `web/app/members/ResetPasswordDialog.tsx`(307):props `{member:{displayName}, onClose, onSubmit(password): Promise<void>}`——**与端点解耦**,面板直接复用,零改动。
3. `CreateAccountDialog.tsx`(306):表单范式(MUI `TextField required` 星号 `aria-hidden` → e2e 用 `getByRole("textbox",{name,exact:true})`;`api()` 抛 `ApiError.message` 框内红字)。本片新对话框镜像之,去掉项目多选、加 `Checkbox`。
4. `app/p/[key]/layout.tsx`:`loadFlags()` L155 `GET /api/projects/${key}` `.catch(() => { setProjName(null); setFlags({release:true, milestone:true}) })`——**403 目前被静默吞成 fail-open**(非成员直访看到空壳页)。`Forbidden` 组件在 `components/Forbidden.tsx`(305),`t.forbidden.*` 文案在。
5. `app/page.tsx` L354–378:创建项目是**常显内联表单**(非按钮);L404 空态 `t.projects.empty`「还没有项目,建一个」;页面**未引 `useMe`**。
6. `me.projectRoles` 只含 editor / viewer 行(S2/S3 形状);仅池成员 `projectRoles` 空、`/api/projects` 回池行(行 6)。C8:建号必挂 ≥1 项目 → e2e 造游客 = 建号后 `DELETE /projects/{key}/members/{id}` 出池(N5 先例)。

## ② 设计(只动 `web/`)

### 2.1 `components/ProjectAccountDialog.tsx`(新,仿 CreateAccountDialog)

props `{ projectKey, onClose, onDone }`;挂载即开、关闭即卸载。字段:显示名 / 用户名 / 密码(`type="password"`,helperText「至少 8 位」)/ `Checkbox`「授予 editor」(helper「不勾 = 仅加入成员池」)。「创建」`disabled = busy || 三字段空 || password.length < 8`(镜像后端校验)→ `POST /api/projects/${projectKey}/members/account` → `onDone()`;失败 `ApiError.message` 框内红字、框不关。

### 2.2 `components/ProjectMembersPanel.tsx`

- 「可添加的成员」标题行右侧:`<Button size="small" startIcon={<AddIcon/>}>项目内建号</Button>` → 挂 `ProjectAccountDialog`(state `acctOpen`);`onDone = () => { load(); onChanged(); }`。
- 登录账号池行(`!m.virtual`):「移除」左加 `<Button size="small">重置密码</Button>` → state `resetFor: PoolMember | null` → 挂 `ResetPasswordDialog`,`onSubmit = (pw) => api(PUT credentials, {pw})`;成功后 `load()`。失败由对话框内部置红字(307 范式:`onSubmit` 抛出即留框)。
- 虚拟行:无「重置密码」。

### 2.3 `app/p/[key]/layout.tsx`

- state `forbidden: boolean`;`loadFlags().catch((e) => { if (e instanceof ApiError && e.status === 403) setForbidden(true); …现有降级 })`。
- `return` 顶部:`if (forbidden) return <Forbidden />;`(全部 hook 已在前;AppNav 在根 layout,导航仍在)。

### 2.4 `app/page.tsx`

- `const me = useMe();` `canCreate = !!me && (me.admin || me.projectRoles.some(r => r.role === "editor"))`;创建表单整段 `{canCreate && (…)}`。
- 空态:`projects.length === 0 && (isGuest ? t.projects.emptyGuest : t.projects.empty)`,`isGuest = !!me && !me.admin && me.projectRoles.length === 0`。

### 2.5 `lib/texts.ts`

`membersPanel` += `createAccount: "项目内建号"` · `acctTitle: "项目内建登录账号"` · `acctGrantEditor: "授予 editor"` · `acctGrantHint: "不勾 = 仅加入成员池"` · `resetPassword: "重置密码"` · `resetFailed: "重置失败"`;`projects` += `emptyGuest: "你还没有加入任何项目。请联系管理员或项目负责人把你加入项目。"`。建号对话框字段文案复用 `members.acct*`(306)。

### 状态 × 动作 → 行为

| 对话框 / 页面 | 状态 | 动作 | 结果 |
|---|---|---|---|
| 项目内建号 | 任一字段空 / 密码 <8 | 「创建」 | 禁用 |
| | 合法,☑ editor | 创建 | 201;框关;新行 chip editor(308);新人 whoami `projectRoles` 含该项目 editor |
| | 合法,不勾 | 创建 | 201;框关;新行仅池 |
| | username 占用 / 显示名重名 | 创建 | 409 原文框内红字,框不关,表单保留 |
| | actor 中途被降权 | 创建 | 403 原文框内,框不关 |
| 池内重置密码 | 登录账号行 | 重置密码 → ≥8 → 重置 | 200;框关;对方会话 401;旧密 401、新密可登 |
| | 虚拟行 | — | 无按钮 |
| `/p/[key]` | 非成员直访(存在) | 加载 | `<Forbidden/>`,URL 不变 |
| | 成员 / 不存在 / 离线 | 加载 | 现状不变 |
| 项目列表 | 游客,0 项目 | 加载 | 游客空态文案;无创建表单 |
| | 游客 / 仅池 / viewer,有项目 | 加载 | 列表照常;**无创建表单** |
| | admin / 任一项目 editor | 加载 | 创建表单照常 |

### 页面示意(贴合实况)

```
┌ 项目成员池 ─────────────────────────────────────────── [关闭] ┐
│ 已配置池:仅池内成员可被指派/进候选。                        │
│ 🟢 alice  [editor]    授 viewer  收回  重置密码  移除        │
│ ⚪ bob    [仅池]      授 editor  授 viewer  重置密码  移除    │
│ ⚪ 小赵 [虚拟][仅池]                               移除    │
│ ── 红字(403 / 400 / 409 原文,就地)──                       │
│ 可添加的成员                              [+ 项目内建号]     │
│ [+ carol] [+ dave]                                            │
└──────────────────────────────────────────────────────────────┘
┌ 项目内建登录账号 ───────────────────────┐   ┌ 重置密码 · bob ──────┐
│ 显示名 *  [张三        ]                │   │ 新密码(至少 8 位)    │
│ 用户名 *  [zhangsan    ]                │   │ [•••••••••]         │
│ 密码 *    [•••••••••]  至少 8 位        │   │ 取消  [重置]         │
│ [x] 授予 editor   不勾 = 仅加入成员池   │   └─────────────────────┘
│ 取消  [创建]                            │
└─────────────────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081;admin = bootstrap;第二浏览器上下文)

- **M-166-3**(主路径):bob(已出池的账号)登录 → 地址栏直访 `/p/YPJ` → 403 块「无权访问该页面。」,URL 不变;回首页列表不含 YPJ。
- **M-166-7**(主路径,回归):bootstrap admin 全功能无感;既有项目行为不变。
- **M-309-1**:admin ⚙ → 项目成员池 →「项目内建号」→ 填三字段、☑授予 editor → 创建 → 新行 chip editor;新人登录 → 见 ⚙。再建一个不勾 → 仅池;新人登录无 ⚙。同用户名再建 → 框内红字 409。
- **M-309-2**:bob 行「重置密码」→ 新密 ≥8 → 重置;bob 旧会话点导航 → 跳登录;旧密 401、新密可登。虚拟行无「重置密码」。
- **M-309-3**:bob(游客)登录首页 → 游客空态文案、无「创建项目」表单;admin 首页表单照常。

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加 N7)

- admin ⚙ → 成员池 →「项目内建号」→ 填 + ☑ → 创建 → 行可见;接口登录新人 → whoami `projectRoles` 含 `{projectId, role:"editor"}`。再建不勾 → whoami `projectRoles` 空。
- 同 username 再建 → 框内红字含「用户名已被占用」,框不关。
- 新人行「重置密码」→ 新密 → 关框;接口旧密登录 401、新密 200。
- 游客(建号后 `DELETE` 出池)登录 → `/p/{key}` → `无权访问该页面。` 可见,URL 不变;回首页 → 游客文案可见,「创建项目」表单 count 0。

## 验收

- [x] tsc --noEmit + format 绿;e2e N7 绿;自动化只打 8082 —— agent 全量 e2e 147/147(rebase 到含 308 的 main 后)+ 用户全量 e2e 过
- [x] 手测 M-166-3 / M-166-7 / M-309-1 / 2 / 3 —— 用户 2026-11-29「功能已实现,就先接受」(整批自述;空池授权路径用户实跑;归因见 `manual-test-cases.md` §YPJ-309)

## 开放决策

1. **创建表单显隐规则**——票面写「projectRoles 空且非 admin → 隐藏」;按 0177 行 25 viewer / 仅池同样不可建,本片取 **editor+**(`admin || projectRoles 含 editor`)更严且与 308 齿轮规则一致。游客空态文案仍只对 `projectRoles 空` 显示。
2. **虚拟行是否渲染「重置密码」**——票面「虚拟成员 409 透传」;按 307 先例不渲染(后端 409 仍守)。

3. **空池项目无「授 editor」入口**(2026-11-29 用户 dev 验收时发现):面板只对池内行渲染角色按钮,`pool.length === 0` 一行都没有;后端 `setRole` 也要求目标在池内(404)。选项 A 空池提示加一句 / B 候选 chip 旁放「授 editor」= 入池+授权两次调用 / C 不动。**取 A**(池 = 合法指派范围、editor 必在池内是 0177 行 20/21 分列本意;B 把加池与授权耦合进一个按钮)。用户 dev 实跑后「看到了」,A 接受。**派生 YPJ-314**:viewer 为基础权限无需授予,「授 viewer」实为降级 → 角色改名 editor→lead / viewer→member 并收敛按钮。

## 非目标

292 邀请自建;404 页;离线态;`/members` 全局页;CLI;前端预判 403。

## As-built(2026-11-29)

- **并入 fix(用户 2026-11-29 定:实现过程中发现的 bug 归当前票)**:Overview「我的」区块把「`/api/members` 第一个非虚拟成员」当当前用户,多账号 + 无 ORDER BY → 全量 e2e 间歇红;改读 `useMe().displayName`,删 `/api/members` 请求。台账 A62;`-g Overview` 12/12 绿。
- 改动:`ProjectAccountDialog.tsx`(新)· `ProjectMembersPanel.tsx`(「项目内建号」按钮 + 登录账号行「重置密码」+ 两框挂载)· `app/p/[key]/layout.tsx`(`forbidden` state + `loadFlags` catch 识别 `ApiError 403` + 早返 `<Forbidden/>`)· `app/page.tsx`(`useMe` + `canCreate` 包创建表单 + `isGuest` 空态)· `texts.ts` membersPanel +6 / projects +1 · `auth.spec.ts` +N7。`ResetPasswordDialog` 零改动复用。后端零改动。
- **开放决策 1 / 2 按推荐实施**:创建表单 editor+(严于票面字面,按 0177 行 25);虚拟行不渲染「重置密码」。★ 用户未单独拍板。
- **本分支基于 main(308 未合)**:面板改动与 308 的池行区域相邻,**308 合并后需 rebase** 并重跑 N6 / N7。
- N7 三次首红全是**用例**问题:①账号框关后 `getByRole("dialog").last()` 落到设置中枢框 → 按框标题 `filter({hasText})` 定位;②游客在 admin 页同 context 登录——`injectToken` 的 init script 每次导航把 admin token 塞回 → 新 `browser.newContext()`(N5/N6 先例);③同上。产品代码首版即过。
- 验证:tsc 0 错 + format 绿;`auth.spec.ts` 11/11 绿(含 N7;8082+3002)。全量 e2e / 手测留用户。
- **并入 fix 2(A63)**:e2e helper `apiMeId()` 取「第一个非虚拟成员」当我 → 改 `GET /api/members/me`;用户全量 e2e 7 红全消,**全量两轮 146/146**(8082+3002,agent)。
