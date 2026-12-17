# spec 0186 — YPJ-307 web·账号治理动作 + 停用候选提示(YPJ-290 切片 c / S6 第三片;纯前端)

> 主 spec:`docs/spec/0177` §2 行 23(重置他人密码)/ 行 27(禁用/复职)/ 行 28(删号守卫)/ 行 29(授/收 admin)· §4.4 端点表 · §8 M-166-4 / M-166-6。拆分正本:`docs/planning/2026-11-29-YPJ-290-291-拆分方案.md`(M-166-2 授 editor 归 308)。依赖 306 的 `admin` / `status` / `projectIds` 三字段与 `CreateAccountDialog` 的对话框范式。

## §0 切片定位

| 子票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-307** | 290 S6 | `/members` 账号行**操作菜单**:重置密码(对话框 ≥8)/ 禁用⇄复职(确认)/ 删号(确认)/ 授⇄收 admin · 409 透传文案 · 状态 chip 配色 · **停用候选**:`projectIds` 空 → 行内提示「无任何项目,考虑禁用」(C8) | 2.5h | tsc+format;e2e N4/N5;手测 M-166-4 / M-166-6 / M-307-1~4 |

## ① 需求(票面 + 0177)

- **行操作(admin 场景;`/members` 已由 305 守卫挡非 admin)**:
  - 重置密码 → 对话框输入新密码 ≥8 → `PUT /api/members/{id}/credentials {password}`;成功关框;后端同时黑名单踢该人全部会话(行 23)。
  - 禁用 ⇄ 复职 → 确认框 → `PUT /api/members/{id}/status {status:"disabled"|"active"}`;禁用 = 黑名单即刻生效,复职 = 删行可重登(行 27)。
  - 删号 → 确认框 → `DELETE /api/members/{id}`;守卫全在后端(非终态 assignee 409 / 引用计数 409 / 自删 409,行 28)。
  - 授 ⇄ 收 admin → `PUT /api/members/{id}/admin {admin}`(幂等;最后 admin 不可收 409,行 29)。
- **409 / 400 透传后端 `message`**,变更类错误就地反馈(0184 决策 4):对话框流程(重置 / 确认框)红字留在框内、**框不关**;无框流程(授/收 admin)落在页级既有红字。文案取后端原文,**不前端复写**:「最后 admin 不可收」「最后 admin 不可禁用自己」「不可删除自己」「该成员仍有进行中 item(N 个),请先改派或完成」「该成员仍有引用数据(…),先删除相关项目或数据」「密码至少 8 位」。
- **状态 chip**:active 维持 306 的 outlined「启用」;disabled「已停用」加 `color="warning"`(一眼可辨)。
- **停用候选(C8)**:登录账号行且 `status==="active"` 且 `projectIds.length===0` → 名称旁 warning chip「无任何项目,考虑禁用」;禁用后自然消失(已禁用无需提示);虚拟成员不提示(无登录语义)。
- **非目标**(留后续片):授 editor UI(308)· 项目内建号 / 池内重置(309)· 虚拟成员经 credentials 端点「升级为登录账号」的 UI(后端 S1 已支持但绕过 C8,不暴露)· 批量操作 · 操作审计日志 · 前端预判守卫(后端是真相源,前端只按「自己一行」规则隐藏自伤入口)· api.http(四端点 S2 段已覆盖,零改动)。

## 勘察实锤(动工前,2026-11-29)

1. **后端零改动**:四端点自 S1/S2 起在 `MemberController` L50 `PUT /members/{id}/credentials`(`ResetCredentialsRequest{username?, password @Size(min=8)}`)/ L76 `PUT /members/{id}/status`(`SetMemberStatusRequest{status}`)/ L86 `PUT /members/{id}/admin`(`SetMemberAdminRequest{admin}`)/ L95 `DELETE /members/{id}`;api.http §S2 L3684–3767 已覆盖。`MemberResponse` 的 `admin`/`status`/`projectIds`(306)即本片全部数据来源。
2. **409 规则实况(`MemberService`)**——票面「不可禁用自己」**只对最后 admin 成立**:`setStatus` L325–330 条件 = 目标是自己 ∧ 自己是 admin ∧ `countWorkspaceAdmins()==1` 才抛「最后 admin 不可禁用自己」;**≥2 admin 时自禁用后端放行**(会把自己踢出)。`delete` L171 任何人自删 409「不可删除自己」;L177 非终态 assignee 409;L191 引用计数 409(评论/动态/状态历史/工时/视图/通知)。`setAdmin` L351 仅「收」时查 `countWorkspaceAdmins()==1` → 409「最后 admin 不可收」;授幂等。
3. `resetCredentials` L249–259:真账号 = 换 hash + `blacklist.upsert`(旧会话即刻 401);虚拟成员 = 升级(需 username;**不校验 C8**)。本片只对登录账号行提供,虚拟行不暴露(非目标)。
4. 登录侧:`AuthService` L69 disabled 账号密码正确时 401「账号已禁用」(与凭据错误分文案);web 登录页透传 `ApiError.message`(302/304 既有)。
5. 前端 `app/members/page.tsx`(669 行,306 后):行 = 名称 + chip(登录账号/虚拟)+ **虚拟行 🗑**(`deleteMember` L125,无确认,M-306-4 验过)→ admin chip/「—」→ 状态 chip(outlined)→ `projectIds.length` → GitHub → 能力。页级错误 = L249–252 红字 `Typography`(`setError`)。`me = useMe()` 已有,`Me.memberId` 与 `Member.memberId` 同为 objectId → `m.memberId === me.memberId` 判自己。
6. 对话框先例:`CreateAccountDialog.tsx`(306)——挂载即开、关闭即卸载,`api()` 抛 `ApiError(status, message)` → 框内红字、框不关。本片两个新对话框沿用同范式。
7. e2e:`support/helpers.ts` 已有 `apiCreateAccount` / `apiDeleteAccount` / `uiLoginAs` / `injectToken` / `apiCall` / `apiMeId`;`auth.spec.ts` serial,N1–N3 在尾。**既有 e2e 无禁用/已禁用用例**(M-295-11 仅手测),N4 为首覆盖。
8. MUI 7.3.11 定位坑(0185 As-built ①②③):对话框内 `TextField` 用 `getByRole("textbox",{name,exact:true})`;Menu 项用 `getByRole("menuitem",{name})`;确认框与 Menu 不同时开(点菜单项即关菜单再开框)。

## ② 设计

### 2.1 后端

零改动。

### 2.2 前端 `web/app/members/`

**行尾新增「操作」列**(表头 `rowSpan={2}`,文案 `t.members.actionsCol`):

- 登录账号行:`<IconButton aria-label={`${t.members.actions}:${m.displayName}`}>`(MoreVert 图标)→ MUI `Menu`,项随行状态:
  - 「重置密码」→ 开 `ResetPasswordDialog`
  - `status==="active"` ?「禁用」:「复职」→ 开 `ConfirmDialog`(danger 仅禁用)
  - `m.admin` ?「收 admin」:「授 admin」→ **直接调用**(无确认,幂等可逆;票面只要求禁用/删号确认)
  - 「删号」(`color="error"`)→ 开 `ConfirmDialog`(danger)
- **自己一行(`m.memberId === me.memberId`)**:隐藏「重置密码」「禁用」「删号」(自伤:重置会踢自己会话、自禁用在 ≥2 admin 时后端放行会把自己锁外面、自删必 409);**保留「收 admin」**——≥2 admin 时可自退,唯一 admin 时 409「最后 admin 不可收」透传页级红字(这正是票面「最后 admin 409 提示」的 UI 可达路径)。自助改密走 304 的 nav 账号菜单,不走此处。
- **虚拟成员行**:不放「操作」按钮,既有 🗑 原样(无确认,零回归;虚拟无登录语义,重置/禁用无意义,授 admin 不暴露)。

**停用候选**:`!m.virtual && m.status==="active" && m.projectIds.length===0` → 名称旁 `<Chip size="small" color="warning" variant="outlined" label={t.members.noProjectHint}/>`。

**状态 chip**:`disabled` → `color="warning"`;其余不变。

**`ResetPasswordDialog.tsx`(新,仿 CreateAccountDialog)**:props `{ member, onClose, onDone }`;单字段「新密码」(`type="password"`,helperText「至少 8 位」);「重置」`disabled = password.length < 8`(前端镜像 `@Size(min=8)`,后端真相源)→ `PUT /api/members/{member.memberId}/credentials {password}` → 成功 `onDone()`(页面包 `load().catch(setError)`);失败 `ApiError.message` 框内红字、框不关;「取消」/ Esc 关框即卸载。

**`ConfirmDialog.tsx`(新,通用)**:props `{ title, body, confirmLabel, danger?, error, busy?, onConfirm, onClose }`;错误由父持有传入(409 文案留框内、框不关);`onConfirm` 抛错由父 catch 置 `error`。

**`page.tsx` 状态**:`menuFor: Member | null`(Menu 锚点)· `dlg: { kind: "reset"|"status"|"delete"; member: Member } | null` · `dlgError: string` · `busy: boolean`。三 handler:`resetPassword(m, pw)` / `setStatus(m, "disabled"|"active")` / `deleteMember(m)`(既有,扩为可带确认)/ `toggleAdmin(m)`(无框,`setError` 落页级)。成功一律 `await load()`。

**文案全部进 `lib/texts.ts` `members` 段**(~18 条:actionsCol / resetPassword / newPassword / resetHint / resetAction / disable / enable / grantAdmin / revokeAdmin / deleteAccount / confirmDisable / confirmEnable / confirmDelete / noProjectHint / 操作菜单 aria 前缀 等)。

### 状态 × 动作 → 行为(真值表)

| 行状态 | 「操作」菜单项 | 动作 → 行为 |
|---|---|---|
| 登录账号 · active · 非自己 · 有项目 | 重置密码 / 禁用 / 授⇄收 admin / 删号 | 见下各行 |
| 登录账号 · active · 非自己 · **无项目** | 同上 + 名称旁「无任何项目,考虑禁用」 | 禁用后提示消失(行变 disabled) |
| 登录账号 · disabled · 非自己 | 重置密码 / **复职** / 授⇄收 admin / 删号 | 复职 → `status:"active"` → chip 回「启用」 |
| **自己一行** | 仅「收 admin」(自己 `admin=true` 时) | 唯一 admin → 页级红字「最后 admin 不可收」;≥2 admin → 收成功,自己 nav「成员/词表」**消失需硬刷新**(me-store 不自动刷新,0184 已接受) |
| 虚拟成员 | 无「操作」;既有 🗑 | 直接删,无确认(零回归) |
| 重置密码框:密码 <8 | 看「重置」 | 禁用(不发请求) |
| 重置密码框:≥8 → 「重置」 | `PUT credentials` | 成功 → 框关 + 目录重拉;对方会话即刻 401 |
| 禁用 / 删号 → 「确认」 | `PUT status` / `DELETE` | 成功 → 框关 + 目录重拉;**409**(最后 admin / 自删 / 进行中 item / 引用数据)→ 框内红字、框不关 |
| 授 / 收 admin(无框) | `PUT admin` | 成功 → 目录重拉(admin chip 翻转);409「最后 admin 不可收」→ 页级红字 |
| 任一菜单 | 点菜单项 / Esc / 遮罩 | 菜单关;菜单关后才开对话框(不同时栈两层) |

### 页面示意(贴合实况)

```
成员管理                                             [页级红字:最后 admin 不可收]
[GitHub PAT 卡片 …]
[新成员显示名________] [建虚拟成员] [新建账号]

┌──────────────────────────────────────────────────────────────────────────────┐
│ 成员                  │admin│状态  │项目数│GitHub│ 能力(分类 colspan…)│ 操作 │
│  张三 [登录账号]       │ admin│ 启用 │  2   │  ⌨   │ …                 │  ⋮   │
│  alice [登录账号]      │  —   │ 启用 │  1   │  ⌨   │ …                 │  ⋮   │
│  bob [登录账号] [无任何项目,考虑禁用] │ — │ 启用 │ 0 │ ⌨ │ …         │  ⋮   │
│  小李 [虚拟] 🗑        │  —   │ 启用 │  0   │  ⌨   │ …                 │      │
│  (disabled 行)        │  —   │⚠已停用│  1  │  ⌨   │ …                 │  ⋮   │
│  me(自己)             │ admin│ 启用 │  3   │  ⌨   │ …                 │  ⋮→仅「收 admin」│
└──────────────────────────────────────────────────────────────────────────────┘
   点 ⋮ → ┌──────────────┐    重置密码 → ┌─ 重置密码:alice ───────────┐
          │ 重置密码      │               │ 新密码 [________] 至少 8 位 │
          │ 禁用          │               │ (红字:密码至少 8 位)        │
          │ 授 admin      │               │            [取消] [重置]   │
          │ 删号   (红)   │               └─────────────────────────────┘
          └──────────────┘    禁用/删号 → ┌─ 禁用 alice ────────────────┐
                                          │ 禁用后 alice 已登录会话立即…  │
                                          │ (红字:该成员仍有进行中 item(1 个)…)│
                                          │            [取消] [禁用]    │
                                          └─────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081,镜像含本票代码;admin = bootstrap;两浏览器上下文)

| # | 场景 | 步骤 | 预期 |
|---|---|---|---|
| **M-166-4** | **主路径**·禁用 → 对方即刻 401 → 复职 | 上下文 B alice 已登录;admin `/members` → alice 行 ⋮ → 禁用 → 确认 | 框关;alice 行 chip「已停用」(warning);B 点任意导航 → 跳 /login;alice 重登 → 红字「账号已禁用」;admin ⋮ → 复职 → 确认 → alice 可登录 |
| **M-166-6** | **主路径**·授/收 admin;最后 admin | admin ⋮ alice → 授 admin;B 硬刷新;再收;B 硬刷新;bootstrap(自己)行 ⋮ → 收 admin | 授后 alice 行 admin chip;B 硬刷新后 nav 出现「成员」「词表」;收后消失;自己一行菜单**只有**「收 admin」→ 点 → 页级红字「最后 admin 不可收」,admin chip 不变 |
| M-307-1 | 重置密码 | admin ⋮ alice → 重置密码 → 7 位看「重置」→ 改 ≥8 → 重置;B(alice)点导航;alice 分别用旧密 / 新密登录 | <8「重置」禁用;成功框关;B 跳 /login;旧密 401 凭据错误;新密登录成功 |
| M-307-2 | 删号守卫透传 + 干净删号 | 给 alice 指派一个非终态 item → admin ⋮ alice → 删号 → 确认;改派后重试 | 框内红字「该成员仍有进行中 item(1 个),请先改派或完成」,框不关;改派后确认 → 行消失,alice 登录 404/401 |
| M-307-3 | 停用候选 + 自己一行 | 新建账号仅挂 1 项目 → 把它移出该项目;看行;禁用它;看 bootstrap 行 | 项目数 0 时名称旁出现「无任何项目,考虑禁用」;禁用后提示消失、chip「已停用」;自己一行菜单仅「收 admin」 |
| M-307-4 | 虚拟行零回归 | 既有 🗑 删「小赵」;看虚拟行有无 ⋮ | 直接删无确认(同 M-306-4);虚拟行无「操作」按钮 |

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加 N4 / N5)

- **N4 治理三连**:`apiCreateAccount(A)` → context2 `uiLoginAs(A)` 落首页 → admin `injectToken` → `/members` → alice 行 `getByRole("button",{name:"操作:<displayName>"})` → menuitem「重置密码」→ 填 `newpass123` → 「重置」→ 框关 → context2 点导航 → URL `/login`(黑名单)→ `uiLoginAs(A, 旧密)` → 红字凭据错误;新密 → 落首页 → admin ⋮ →「禁用」→ 确认框「禁用」→ 行「已停用」→ context2 点导航 → `/login`;`uiLoginAs(A, 新密)` → 红字「账号已禁用」→ admin ⋮ →「复职」→ 确认 → `uiLoginAs(A, 新密)` 成功 → ⋮ →「删号」→ 确认 → 行 count 0;finally `apiDeleteAccount` best-effort。
- **N5 admin 可见性 + 最后 admin 409**(前置:测试库 workspace admin 唯一 = bootstrap;实跑前 `apiCall GET /api/members` 断言 `admin=true` 仅 1 行,否则先用 API 收掉残留):`apiCreateAccount(B)` → context2 `uiLoginAs(B)` → nav「成员」count 0 → admin `/members` → B 行 ⋮ →「授 admin」→ 行 admin chip → context2 `reload()` → nav「成员」可见 → ⋮ →「收 admin」→ context2 `reload()` → 不可见 → **自己一行** ⋮ → menuitem 仅「收 admin」→ 点 → 页级红字「最后 admin 不可收」→ 自己 admin chip 仍在;finally 删 B。
- 回归:N1–N3 与既有用例全绿。

## 验收

- [x] `tsc --noEmit` 0 错 + `npm run format` 绿;e2e N4 / N5 绿 + auth.spec 既有用例回归绿 —— agent:tsc 0 错 / format 绿;N4/N5 绿 + auth.spec 10/10(本机 8082+3002);全量 e2e 用户 2026-11-29「e2e 测试全过」
- [x] 手测 M-166-4 / M-166-6(0177 §8 主路径)/ M-307-1~4 —— 逐条归因见 `docs/testing/manual-test-cases.md` §YPJ-307(M-166-4/-6 与 M-307-2 守卫段用户实跑;其余整批自述 + e2e 覆盖)
- [x] 自动化只打 8082 —— agent 全程 8082+3002;用户环境按红线
- [x] 后端零改动(`git diff --stat main` 仅 `web/` + docs)

## 开放决策(已拍板:2026-11-29 用户「all agree」,1–4 全按推荐实施)

1. **操作入口形态 → 推荐行尾「操作」列单按钮 + MUI `Menu`**(表已宽,能力列按分类展开;四项内联按钮每行 +240px)。备选:行内四个小文字按钮(无 Menu 状态、e2e 少一跳,但更宽)。**待用户过目 spec 时拍板;未否决即按推荐实施。**
2. **自己一行规则 → 推荐隐藏「重置密码 / 禁用 / 删号」,保留「收 admin」**。理由:三项皆自伤(后端对 ≥2 admin 的自禁用**放行**,会把自己锁在外面);保留「收 admin」既是 ≥2 admin 的自退路径,也是票面「最后 admin 409 提示」唯一 UI 可达路径。备选:全部显示靠 409 兜底(自禁用在 ≥2 admin 时后端不兜)。
3. **虚拟行不进菜单、既有 🗑 不加确认**(零回归)vs 统一入菜单加确认(改 M-306-4 行为)。推荐前者。
4. **授/收 admin 不加确认框**(票面只点名禁用/删号;幂等可逆)vs 收 admin 加确认。推荐前者。

## As-built(2026-11-29;`d161d14` 前端 + e2e → `5c57a9b` 修菜单不关)

- 开放决策 1–4 按推荐实施。
- 文件:`ResetPasswordDialog.tsx`(新)、`ConfirmDialog.tsx`(新,通用:禁用 / 复职 / 删号共用,错误由组件持有、父 `onSubmit` 抛入)、`app/members/page.tsx`(操作列 + Menu + 三对话框挂载 + 停用候选 chip + 状态 chip warning;既有虚拟 🗑 的 `deleteMember` 改为调共享 `deleteAccount` 后 catch 落页级,行为不变)、`lib/texts.ts`(+18)、`e2e/auth.spec.ts`(+N4 / N5)。后端零改动。
- **MUI `Menu` 不因点 `MenuItem` 自动关**(官方示例皆手动 handleClose):首版 `toggleAdmin` 路径漏 close,N5 首跑实锤——菜单 modal 把页面 aria-hidden,e2e 表现为「行找不到」;修为每条 onClick 自关(`openDlg` 内含,`toggleAdmin` 后显式 `closeMenu()`)。
- **错误落点**:有框流程(重置 / 禁用 / 复职 / 删号)409 / 400 原文留框内、框不关;授/收 admin 无框 → 页级红字。`reload = load().catch(setError)`:写成功后重拉失败不回滚、落页级。
- N5 比 §自动化草图多一段**停用候选正例**(API 建号后 `DELETE /projects/{key}/members/{id}` 出池 → chip 可见);N5 前置「测试库 admin 唯一」以断言写实。
- 手测复盘派生(均不在本票):① 禁用成员的分配语义 → **YPJ-311**(候选剔除 / 「负责人已停用」chip / 禁止启动);② `/members`「项目数」只见数不见名 → 待拍板(建议 tooltip 列项目);③ 删号「引用数据」守卫不可行动 → 待拍板(删号语义)。

## 非目标

授 editor UI(308)· 项目内建号 / 池内重置 / 池内禁用(309)· 虚拟成员升级 UI · 批量操作 · 审计日志 · 前端复刻后端守卫(只做「自己一行」隐藏)· 收 admin 后对方 nav 自动刷新(me-store 不推送,硬刷新,0184 接受项)· api.http · 后端任何改动。
