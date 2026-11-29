# spec 0189 — YPJ-308 项目成员面板·角色管理 + 项目设置入口 editor+ 显隐(YPJ-291 切片 a / S7 首片;纯前端)

> 主 spec `docs/spec/0177` §2 行 19(项目设置)/ 行 20(池加移)/ 行 21(授收 editor·viewer);拆分正本 `docs/planning/2026-11-29-YPJ-290-291-拆分方案.md`(决策 2:M-166-2 归本片;决策 5:设置入口整体按 editor+ 显隐,不只成员面板)。依赖 305 的 `useMe()`(admin / projectRoles)。

## §0 切片定位

| 票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-308** | 291 S7 | ① `ProjectMembersPanel` 池行:角色 chip + 授 editor / 授 viewer / 收回;② 项目设置入口(顶栏齿轮,含全部设置中枢)按 `admin || 该项目 editor` 显隐;③ 管理操作 403 就地反馈 | 2.5h | tsc+format;e2e N6;手测 M-166-2 / M-308-x |

## ① 需求(票面 + 0177)

- **角色 chip**:池行显示当前角色——`editor`(primary)/ `viewer`(default)/ 仅池(outlined「仅池」)。虚拟成员无角色(后端 Q19:只进池)。
- **授 / 收**:`PUT /api/projects/{key}/members/{id}/role {role}`;`role ∈ editor | viewer | member`(member = 收回,删角色行、池行保留)。按钮:非 editor 行显示「授 editor」,非 viewer 行显示「授 viewer」,有角色行显示「收回」。
- **设置入口显隐**(行 19):`me.admin || me.projectRoles` 含该项目 `editor` → 顶栏齿轮渲染;否则**不渲染**(viewer / 仅池 / 非成员都不见)。设置中枢内 workflow / itemType / groupTypes / github / export / basic 全部随之闭合(决策 5)。
- **403 就地反馈**:角色变更失败(含会话中途被降权)→ 面板内既有红字 `setError`,不跳页;成功后 `refreshMe()`(自己收回自己 editor 时入口要即时消失)。
- **非目标**:项目内建号 / 池内重置密码 / `/p/[key]` 直访 403 / 游客空态(309);前端预判 403(后端是真相源,面板按钮不按 actor 角色隐藏——面板本身只在 editor+ 可达);池行既有 🟢/⚪ 与「移除」零改动;`/members` 全局页。

## 勘察实锤(动工前,2026-11-29)

1. **后端零改动**:`ProjectMemberService.list` 已回 `MemberDto{memberId, displayName, virtual, role}`,`role ∈ editor | viewer | member`(`ROLE_POOL` 常量 = `"member"`);`setRole` L88 `requireEditor`,虚拟成员授角色 400「虚拟成员只进池不进 role(Q19)」;出池即撤角色。api.http L3860 / L4115 / L4547 已覆盖。
2. `me-store.ts` `Me.projectRoles: {projectId, role}[]`(whoami S2;S3 起落 editor/viewer 行,仅池不出现)。**layout 手头没有 projectId**——`loadFlags` 拉 `GET /api/projects/{key}` 只取 name / 两个 flag;同响应含 `projectId`(ProjectDto)。
3. 设置入口唯一出处:`app/p/[key]/layout.tsx` L644 `ProjectToolbar onOpenSettings` → `settingsHubOpen` → L713 `ProjectSettingsDialog`;详情页(`/p/{key}/i/{id}`)本就不渲染顶栏。`ProjectToolbar.tsx` L57 齿轮 `aria-label = t.settings.title`(「项目设置」)。layout **未引 `useMe`**。
4. `ProjectMembersPanel.tsx`(194 行):`PoolMember{memberId, displayName, virtual}`(**漏接 `role` 字段**);行 = 🟢 + 名 + 虚拟 chip + 「移除」;`add` / `remove` 走 `api()` → `setError` 范式;embedded 态挂在设置中枢「项目成员池」节。
5. 既有面板文案硬编码(「移除」「关闭」「虚拟」等,YPJ-187 遗留)——本片新文案入 `texts.ts`,**不顺手外迁**旧字串(外科手术)。
6. e2e helpers:`apiCreateAccount(username, pw, projectIds)`(建号即入池,role=member)、`apiAddPoolMember`、`apiCall`、`uiLoginAs`、`injectToken`、`apiProjectId`、`apiDeleteAccount`;`auth.spec.ts` serial,N5 在尾。

## ② 设计(只动 `web/`)

### 2.1 `me-store.ts`(零改动)

角色判断就地写在 layout(两处用不值得抽函数;309 若第三处再用再抽)。

### 2.2 `app/p/[key]/layout.tsx`

- `loadFlags` 的响应类型加 `projectId: string` → `setProjectId(p.projectId)`;新 state `projectId: string | null`。
- `const me = useMe();`
- `canManage = !!me && (me.admin || me.projectRoles.some(r => r.projectId === projectId && r.role === "editor"))`
- `<ProjectToolbar onOpenSettings={canManage ? () => setSettingsHubOpen(true) : undefined} />`

### 2.3 `components/ProjectToolbar.tsx`

`onOpenSettings?: () => undefined`;为 `undefined` 时**不渲染**齿轮 `IconButton`。

### 2.4 `components/ProjectMembersPanel.tsx`

- `PoolMember` += `role: string`。
- 池行(名 + 虚拟 chip 之后):角色 chip——`editor` → `<Chip size="small" color="primary" label="editor">`;`viewer` → `<Chip size="small" label="viewer">`;`member` → `<Chip size="small" variant="outlined" label="仅池">`。
- 行尾(「移除」左):登录账号行(`!m.virtual`)按需渲染 ≤2 个按钮——`role !== "editor"` →「授 editor」;`role !== "viewer"` →「授 viewer」;`role !== "member"` →「收回」。虚拟行无角色按钮。
- `setRole(m, role)`:`api(.../role, {method:"PUT", body:JSON.stringify({role})})` → `load()` → `onChanged()` → `refreshMe()`;失败 `setError(e.message)`(ApiError.message = 后端 403 / 400 原文)。

### 2.5 `lib/texts.ts` `membersPanel` +=

`roleEditor: "editor"` · `roleViewer: "viewer"` · `rolePool: "仅池"` · `grantEditor: "授 editor"` · `grantViewer: "授 viewer"` · `revokeRole: "收回"` · `setRoleFailed: "角色设置失败"`。

### 状态 × 动作 → 行为

| 行状态 | chip | 「授 editor」 | 「授 viewer」 | 「收回」 | 「移除」 |
|---|---|---|---|---|---|
| 登录账号 · member(仅池) | 仅池(outlined) | ✓ → role=editor | ✓ → role=viewer | — | ✓(既有) |
| 登录账号 · editor | editor(primary) | — | ✓ → role=viewer(切换) | ✓ → role=member | ✓ |
| 登录账号 · viewer | viewer(default) | ✓ → role=editor | — | ✓ → role=member | ✓ |
| 虚拟成员 | 虚拟 + 仅池 | — | — | — | ✓ |

| actor | 结果 | 反馈 |
|---|---|---|
| admin / editor | 2xx | `load()` 刷新 chip;`refreshMe()`;`onChanged()` |
| 任意(会话中途被降权 → 后端 403) | 403 | 面板内红字 = 后端 message,不跳页 |
| 虚拟成员授角色(理论不可达:按钮不渲染) | 400 | 同上 |

| actor 对当前项目 | 顶栏齿轮 |
|---|---|
| admin | 渲染 |
| editor | 渲染 |
| viewer / 仅池 / 非成员 | **不渲染** |
| me 未加载(null) | 不渲染(fail-closed) |

### 页面示意(贴合实况)

```
顶栏  [★] [⚙]                                   ← ⚙ 仅 admin / editor;viewer 这一行没有 ⚙
┌ 项目设置 ────────────────────────────────────────────────┐
│ 基本信息      │ 项目成员池                        [关闭] │
│ 工作流        │ 已配置池:仅池内成员可被指派/进候选。      │
│ 项目成员池 ←  │ 🟢 有进行中 item · ⚪ 空闲              │
│ Item 类型     │ 🟢 alice  [editor]   授 viewer 收回 移除 │
│ 组类型        │ ⚪ bob    [仅池]     授 editor 授 viewer 移除 │
│ GitHub        │ ⚪ zhang  [viewer]   授 editor 收回 移除   │
│ 导出          │ ⚪ 小赵 [虚拟][仅池]                 移除 │
│               │ ── 红字(403 / 400 原文,就地)────         │
│               │ 可添加的成员  [+ carol] [+ dave]          │
└──────────────────────────────────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081;admin = bootstrap;第二浏览器上下文 = zhang)

- **M-166-2**(主路径,自 290 移入):admin `/p/YPJ` ⚙ → 项目成员池 → zhang 行「授 editor」→ chip editor;zhang 硬刷新 → 顶栏出现 ⚙;zhang 进 ⚙ 建 milestone 成功。再「授 viewer」→ chip viewer;zhang 硬刷新 → ⚙ 消失。再「收回」→ 仅池。
- **M-308-1**(自撤):授 zhang editor → 以 zhang 登录 → ⚙ → 自己行「收回」→ 面板 chip 变仅池,**顶栏 ⚙ 即时消失**(refreshMe);再点面板任意按钮 → 红字 403 原文,不跳页。
- **M-308-2**(回归):仅池 / viewer 账号登录 `/p/YPJ` → 无 ⚙;池加 / 移照常;🟢/⚪ 照常;虚拟行无角色按钮。

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加 N6)

- admin 建号 alice(入池)+ bob(入池)→ `apiCall PUT bob role viewer`;admin 页 ⚙ → 项目成员池 → alice 行「授 editor」→ 断言行内 chip `editor`;bob 行 chip `viewer`。
- 新上下文 alice 登录 → `/p/{key}` → `getByRole("button",{name:"项目设置"})` 可见;`apiCall` 以 alice token `POST /milestones` 201(接口级佐证「可建 milestone」,UI 建 milestone 已有既有 e2e)。
- bob 登录 → `/p/{key}` → 同按钮 count 0。

## 验收

- [x] tsc --noEmit + format 绿;e2e N6 绿;自动化只打 8082 —— agent 实跑 `auth.spec.ts` 11/11(8082+3002)
- [x] 手测 M-166-2 / M-308-1 / M-308-2 —— 用户 2026-11-29「全部同意,go」(整批自述,未逐条点名;归因见 `manual-test-cases.md` §YPJ-308)

## 开放决策

1. **editor 行是否显示「授 viewer」**——**已拍板(2026-11-29 用户「全部同意」)**:显示,直切(幂等 upsert 后端支持)。
2. **齿轮完全不渲染 vs 渲染但禁用**——票面「viewer 不渲染(行 19 / 21)」已定:不渲染。

## 非目标

309 全部范围;旧面板文案外迁;前端按 actor 预判隐藏按钮;`/members` 全局页;CLI。

## As-built(2026-11-29)

- 改动:`ProjectToolbar.tsx`(`onOpenSettings?`,为空不渲染齿轮)· `app/p/[key]/layout.tsx`(`useMe` + `projectId` state + `canManage`)· `ProjectMembersPanel.tsx`(`PoolMember.role` / 角色 chip / 三按钮 / `setRole` + `refreshMe`)· `texts.ts` membersPanel +7 · `auth.spec.ts` +N6。后端零改动。
- **开放决策 1 已拍板**:editor 行保留「授 viewer」(直切),用户「全部同意」。
- N6 两次首红都是**用例**问题,非产品缺陷:①行 locator 用「授 editor」按钮锚定,授权后按钮集变了 filter 漂到外层 → 改用恒在的「移除」;②`uiLoginAs` 后直接 `goto(/p/key)` 撞上登录中的跳转被送回 /login → 补 `toHaveURL(/\/$/)` 等落地(N5 先例)。
- 「可建 milestone」用接口级断言(alice token `POST /milestones` 201),UI 建 milestone 由 `milestone.spec.ts` 既有覆盖。
- 验证:tsc 0 错 + format 绿;`auth.spec.ts` 11/11 绿(本机 8082+3002)。全量 e2e / 手测留用户。
