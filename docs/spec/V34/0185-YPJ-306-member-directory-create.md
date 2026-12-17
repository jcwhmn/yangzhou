# spec 0185 — YPJ-306 web·全局目录增强 + 全局建号 C8(YPJ-290 切片 b / S6 第二片;含后端 DTO 扩展)

> 主 spec:`docs/spec/0177` §2 行 24(全局建号,必挂 ≥1 项目 C8)/ 行 30(建虚拟成员)/ §2 注「游客=过渡态」/ §4.4 `POST /api/members` / §8 M-166-1。拆分与决策正本:`docs/planning/2026-11-29-YPJ-290-291-拆分方案.md`(2026-11-29 用户拍板;**决策 1:本票含后端 `MemberResponse` 扩展 = 契约变更,已批**)。依赖 305 的 `useMe`(页级守卫已在)。

## §0 切片定位

| 子票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-306** | 290 S6 | **后端** `MemberResponse` += `admin` / `projectIds`(池∪角色≡池)· **前端** `/members` 目录加 admin/状态/项目数 三列 · 建号两入口(新建账号对话框 / 既有建虚拟成员)· 409/400 透传 | 3h | gradle build + integrationTest;tsc+format;e2e N3;手测 M-306-1~4 |

## ① 需求(票面 + 0177)

- **后端契约扩展**(决策 1 已批):`GET /api/members` 每行 += `admin: Boolean`(workspace 级 admin 行判定)、`projectIds: List<UUID>`(该成员所涉项目 objectId:池 ∪ 角色)。纯新增字段、向后兼容;同一 DTO 供 `POST /api/members` 与 `PUT /members/{id}/admin|status` 等单成员端点回包,**所有出口同形状**(不得只在 list 填、其它端点回默认值——307 的授 admin 回包要读 `admin`)。api.http 同步;集成测试覆盖两字段。
- **前端目录列**:`/members` 表加「admin」「状态」「项目数」列;「账号/虚拟」沿用既有名称旁 chip(label 已是「登录账号」/「虚拟」),不另立列(开放决策 1)。
- **前端建号两入口**:
  - 「新建账号」(0177 行 24,C8):displayName + username + password(≥8) + 项目 ≥1 多选(候选 `GET /api/projects`)→ `POST /api/members {displayName, username, password, projectIds}`;成功关对话框 + 重拉目录。
  - 「新建虚拟成员」(行 30):既有内联表单原样保留(displayName only)。
  - 409(重名 / 用户名占用)/ 400(缺项目 / 密码 <8)→ **透传后端 message**,显示在对话框内(变更类错误就地反馈,spec 0184 决策 4)。
- **非目标**(留后续片):行级治理动作(重置密码 / 禁用⇄复职 / 删号 / 授收 admin → **307**)· 停用候选提示(307,读本片 `projectIds`)· 项目内建号(309)· 项目候选过滤 archived(未要求)· `/attributes` 守卫。

## 勘察实锤(动工前,2026-11-29)

1. `MemberService.kt`:`MemberResponse` L56–64(8 字段,无 admin/项目);**唯一构造点** `private fun Member.toResponse()` L389,被 `list()` L101 / `create()` L148 / `setStatus` / `setAdmin` / `setGithubUsername` / `resetCredentials` / `createProjectAccount` / `resetProjectCredentials` 共用——改这一处,全端点同形状。
2. **池∪角色 ≡ 池(双向不变量,代码保证)**:`ProjectMemberService.setRole` L99–100 成员不在池 → 404,即**有角色必在池**;`remove` L79–82 出池即删 editor/viewer 行,即**不在池必无角色**。故 `projectIds` 直接取 `project_member.project_object_id`,无需并 `member_role`(其 `project_id` 是内部 Long,并集要多一次 id 换算,对不可能态不写)。**断言请复核**:若将来放开「有角色不在池」,此处补并集。
3. admin 判定单缝:`AdminGuard.isAdminMember` 私有,`countWorkspaceAdmins()` 已直接查 `findByRoleAndProjectIdIsNull(ROLE_ADMIN)`;`MemberService` 已注入 `adminGuard`。批量标 admin 走守卫新方法,不在 service 散落查叉表(§5 注)。
4. `ProjectMemberRepository`(`Repositories.kt` L182)只有按单成员 / 单项目的查法,无批量 → 加一条派生查询 `findByMemberObjectIdIn`(零 SQL,ADR-0004 授权扩展点)。**不做 N+1**(`list()` 内逐成员查)。
5. 前端 `app/members/page.tsx`(615 行):`Member` 类型 L32(5 字段)· `load()` L75 · `addMember` L104(只 displayName)· 内联「建虚拟成员」表单 L318–335 · 表头 L339–366(成员 / GitHub 用户 / 能力两级)· 名称单元格 L370–389 已有 `Chip` 登录账号/虚拟。`lib/api.ts` `api()` 对非 2xx 抛 `ApiError(status, body.message)`——**409/400 透传已内建**,对话框 `catch` 后 `setText(err.message)` 即可。
6. `GET /api/projects` 回 `{projectId, key, name, archived, …}[]`(`app/page.tsx:102` 同用)。
7. e2e:`support/helpers.ts` 已有 `apiCreateProject` / `apiProjectId` / `apiDeleteAccount` / `apiCall` / `injectToken` / `uiLoginAs` / `uniqueKey`;`auth.spec.ts` serial,既有 E1 用 helper 建号后登录验「所挂项目可见」——本片 N3 改走 **UI 对话框建号** + 两项目验「仅见所挂」。
8. 集成测试先例:`MemberAdminApiTest.建真账号挂池入库…` L81 已造「admin + 真账号挂 S2P」数据,顺手在该测试加 `GET /api/members` 两字段断言;`授收 admin` L250 可加一行验目录随翻转。

## ② 设计

### 2.1 后端(契约变更,决策 1 已批)

**`Repositories.kt`** `ProjectMemberRepository` += :

```kotlin
/** YPJ-306:目录 projectIds 批取(池∪角色≡池:setRole 必在池、remove 出池即撤角色)。 */
fun findByMemberObjectIdIn(memberObjectIds: Collection<UUID>): List<ProjectMember>
```

**`AdminGuard`** += :

```kotlin
/** YPJ-306:目录批量标 admin——workspace 级 admin 行的 member 内部 id 全集(判定单缝,service 不散落查叉表)。 */
fun workspaceAdminMemberIds(): Set<Long> = memberRoles.findByRoleAndProjectIdIsNull(MemberRole.ROLE_ADMIN).mapTo(HashSet()) { it.memberId }
```

**`MemberService.kt`**:

```kotlin
data class MemberResponse(…既有 8 字段…, val admin: Boolean, val projectIds: List<UUID>)   // 无默认值 → 编译器逼所有出口填真值

fun list(): List<MemberResponse> = members.findByWorkspaceObjectId(workspaceService.required().objectId!!).toResponses()

/** 306:admin / projectIds 按批取——目录 N 行 2 查询;单成员端点经 toResponse() 走同一出口,全端点同形状。 */
private fun List<Member>.toResponses(): List<MemberResponse> {
    val adminIds = adminGuard.workspaceAdminMemberIds()
    val pool = projectMembers.findByMemberObjectIdIn(map { it.objectId!! }).groupBy({ it.memberObjectId }, { it.projectObjectId })
    return map { m -> MemberResponse(objectId, displayName, username, virtual = passwordHash == null, githubUsername, color, lastProjectKey, status.name.lowercase(), admin = m.id!! in adminIds, projectIds = pool[m.objectId!!].orEmpty().distinct()) }
}
private fun Member.toResponse() = toResponses().single()
```

否决备选:① `admin`/`projectIds` 带默认值、只 `list()` 填 → `PUT /members/{id}/admin {admin:true}` 回包 `admin:false`,误导 307;② `list()` 内逐成员 `findByMemberObjectId` + `findByMemberId` → N+1,零 repository 改动但列表端点不该逐行查;③ 并 `member_role.project_id`(Long)→ 多一次 `findAllById` 换算 objectId,对不可能态(勘察 2)不写。

**集成测试**(`MemberAdminApiTest`,同测试内追加,不新建类):`建真账号挂池入库…` 末尾 `GET /api/members` → `dev2` 行 `admin=false`、`projectIds=[projectId]`、`virtual=false`;`me` 行 `admin=true`、`projectIds=[]`。`授收 admin…` 授后加一行:目录中 `dev2.admin=true`。

**api.http**:§2x 成员段 `GET /api/members` 处注释标明两新字段。

### 2.2 前端 `web/app/members/page.tsx`

- `Member` 类型 += `admin: boolean; status: string; projectIds: string[]`。
- 表头「成员」后插三列(rowSpan 2):`t.members.adminCol`「admin」· `t.members.statusCol`「状态」· `t.members.projectCol`「项目数」;行内对应:`admin ? <Chip label="admin"/> : "—"` · `<Chip label={status==="disabled" ? 已停用 : 启用}/>` · `projectIds.length`。
- 「建虚拟成员」表单行尾追加 `<Button type="button" variant="outlined" onClick={openAccountDialog}>{t.members.createAccount}</Button>`(留在 form 内但 `type="button"` 不提交)。
- **新建账号对话框**(同文件内联 `Dialog`,不拆组件——仓内 `ProjectToolbar` 等对话框均页内联):
  - state:`acctOpen` / `acct = {displayName, username, password, projectIds: string[]}` / `projects` / `acctError`。
  - 打开时 `api<Project[]>("/api/projects")` 拉候选(失败 → `acctError`,不静默)。
  - 字段:`TextField` 显示名 / 用户名 / 密码(`type="password"`,`helperText`=「至少 8 位」)/ `TextField select Select multiple` 项目(`MenuItem` + `CheckboxListItemTag`,label `name (KEY)`)。
  - 「创建」`disabled = !(displayName.trim() && username.trim() && password.length >= 8 && projectIds.length > 0)`(前端镜像后端 400 规则;后端仍是真相源)。
  - 提交 → `POST /api/members` → 成功:关框、清表单、`await load()`;失败:`setAcctError(err.message)`(409「用户名已被占用:…」/「成员已存在:…」、400 原文),**框不关**。
  - 「取消」关框清错。
- 文案全部进 `lib/texts.ts` `members` 段。

### 状态 × 动作 → 行为(真值表)

| 对话框状态 | 动作 | 行为 |
|---|---|---|
| 关 | 点「新建账号」 | 开框;拉 `/api/projects`(空列表也能开,提示「(无项目)」);表单空;「创建」禁用 |
| 开,任一必填空 / 密码 <8 / 未勾项目 | 看「创建」 | 禁用(不发请求) |
| 开,合法 | 点「创建」 | `POST /api/members`;成功 → 框关 + 目录重拉 + 新行可见 |
| 开,合法但 username 占用 | 点「创建」 | 后端 409;框内显示「用户名已被占用:xxx」;框不关;表单保留 |
| 开,合法但 displayName 已存在 | 点「创建」 | 后端 409;框内显示「成员已存在:xxx」 |
| 开 | 点「取消」/ Esc / 遮罩 | 关框;清表单与错误 |
| 任意 | 虚拟成员表单提交 | 既有路径不变(`POST {displayName}`),与对话框无交集 |

| 目录行(数据来源) | 账号/虚拟 chip | admin | 状态 | 项目数 |
|---|---|---|---|---|
| bootstrap(`member_role` admin 行,无池行) | 登录账号 | `admin` chip | 启用 | 0 |
| alice(真账号,挂 S5DEMO) | 登录账号 | — | 启用 | 1 |
| 小李(虚拟) | 虚拟 | — | 启用 | 0 |
| 被禁用账号(`status=disabled`) | 登录账号 | — | 已停用 | n |

### 页面示意(贴合实况)

```
成员管理
[GitHub PAT 卡片 …]
[新成员显示名________] [建虚拟成员] [新建账号]

┌──────────────────────────────────────────────────────────┐
│ 成员                 │GitHub│admin│状态 │项目数│ 能力(分类 colspan…)│
│  张三 [登录账号]       │  ⌨   │ admin│ 启用 │  0   │ …                 │
│  alice [登录账号]      │  ⌨   │  —   │ 启用 │  1   │ …                 │
│  小李 [虚拟] 🗑        │  ⌨   │  —   │ 启用 │  0   │ …                 │
└──────────────────────────────────────────────────────────┘

┌─ 新建登录账号 ────────────────────────────────┐
│ 显示名  [__________]                          │
│ 用户名  [__________]                          │
│ 密码    [__________]   至少 8 位              │
│ 项目    [S5DEMO ×]  ▾   (多选;不选不可创建)   │
│ (错误红字:用户名已被占用:carol)              │
│                        [取消]  [创建]         │
└──────────────────────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081,镜像含本票代码;admin = bootstrap)

| # | 场景 | 步骤 | 预期 |
|---|---|---|---|
| M-306-1 | **M-166-1 主路径**·UI 建号 → 新账号登录 | admin `/members` → 「新建账号」→ carol / carol / 密码 ≥8 / 勾 `S5DEMO` → 创建 → 看新行 → 退出 → carol 登录 | 框关;新行:carol [登录账号] · admin — · 启用 · 项目数 1;carol 登录落首页,**仅见 S5DEMO**,不见其他项目;nav 无「成员」「词表」(305 门) |
| M-306-2 | 目录三列·既有数据 | admin `/members` 看既有行 | 自己:admin chip · 启用 · 项目数 = 实际池数(可为 0);alice:— · 启用 · 1(S5DEMO);虚拟成员:虚拟 chip · — · 启用 · 0;数量与 `GET /api/projects/{key}/members` 目测一致 |
| M-306-3 | 负例·前端禁用 + 409/400 透传 | 「新建账号」:不勾项目 → 看创建;密码 7 位 → 看创建;再建 M-306-1 同 username → 创建 | 前两例「创建」禁用(不发请求);第三例框内红字「用户名已被占用:carol」,框不关,表单保留;取消后可正常再开 |
| M-306-4 | 虚拟成员入口零回归 | 既有「建虚拟成员」建「小赵」→ 删除 | 行出现(虚拟 · — · 启用 · 0)后可删;与对话框互不影响 |

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts` 追加)

- **N3** UI 建号 → 仅见所挂项目 + 409 透传:`apiCreateProject(A)`、`apiCreateProject(B)` → `injectToken`(admin)→ `goto("/members")` → 点「新建账号」→ 填 displayName/username(`u${Date.now()}`)/密码 → 多选勾 A(断言 B 未勾)→ 创建 → 断言框关、新行可见含「项目数」列值 1 → 再开框用同 username → 断言「用户名已被占用」可见 → 取消 → `uiLoginAs` 新号 → URL `/`、`a[href="/p/A"]` 可见、`a[href="/p/B"]` count 0;finally 按用户名查 `GET /api/members` 取 memberId → `apiDeleteAccount`(best-effort)。

## 验收

- [x] `gradle build` + `integrationTest` 绿;`api.http` 成员段绿 —— agent 全量 `build integrationTest` 7m41s 绿(`cef2636` 后)+ 用户 2026-11-29 复跑全过;`api.http` §成员段两字段 `client.assert` 已加,agent 未实跑、用户未点名
- [x] `tsc --noEmit` 0 错 + `npm run format` 绿;e2e N3 绿 + auth.spec 既有用例回归绿 —— agent 全量 e2e 143/143(8082+3002,3.4m)+ 合入 main 后 tsc 复绿(`9d84bcd`)+ 用户 2026-11-29 全过
- [x] M-306-1~4(M-306-1 = M-166-1 主路径)—— 用户 2026-11-29 整批自述全过,逐条归因(实跑 / 由 N3·集成覆盖 / 无自动化覆盖)见 `docs/testing/manual-test-cases.md` §YPJ-306
- [x] 自动化只打 8082 —— agent 全程 8082+3002;一次漏设变量复用了 prod 前端 3000,test token 对 prod API 401 即跳 /login,零写入

## 开放决策(已拍板)

1. **「账号/虚拟」是否另立列 → 沿用既有名称旁 chip,不另加列**(2026-11-29 用户「全部同意」)。备选独立「类型」列未采用;实施一致(`97be676`)。

## As-built(2026-11-29;`cef2636` 后端 → `97be676` 前端 → `804cc04`/`f10ff89` e2e N3 三修)

- 开放决策 1 = 沿用名称旁 chip,不另加列。
- **后端**与 §2.1 一致:`MemberResponse` += `admin` / `projectIds`(无默认值 → 编译器逼全出口填真值);唯一构造点改批量出口 `List<Member>.toResponses()`,`Member.toResponse() = listOf(this).toResponses().single()` → 单成员端点同形状;`AdminGuard.workspaceAdminMemberIds(): Set<Long>`;`ProjectMemberRepository.findByMemberObjectIdIn(Collection<UUID>)`。**集成测试预期修正**:bootstrap 建项目者入池(`ProjectService.create` L148)→ `me` 行 `projectIds=[S2P]` 而非 §2.1 写的 `[]`(真值表「bootstrap 无池行 → 0」作为规则仍成立;dev 环境 bootstrap 项目数按实际池行显示,M-306-2「= 实际池数」已兼容)。`MemberAdminApiTest` 加 `directory(admin)` helper + 两处断言。
- **前端偏差 1(实现细节,非架构偏离)**:§2.2 写「同文件内联 `Dialog`,不拆组件」并称「仓内 `ProjectToolbar` 等对话框均页内联」——勘察不准,仓内 `components/` 零内联、先例全是 `app/p/[key]/components/*Dialog.tsx` → 独立 `app/members/CreateAccountDialog.tsx`,**挂载即开、关闭即卸载**(`{acctOpen && <CreateAccountDialog />}`),表单/错误态免手动 reset;`onCreated` 由页面包 `load().catch(setError)`。多选 `TextField select SelectProps={{ multiple, renderValue }}`,`onChange` 需 `as unknown as string[]`。admin 列非 admin 显「—」。
- **e2e N3**(`auth.spec.ts` 尾)与 §自动化草图的差异:未单断「B 未勾」——`pickProject` 以 `toHaveText(opt)` 整值匹配隐含;新号登录走**同 context 新页** `uiLoginAs` 而非退出重登(避 `injectToken` 的 per-page init script);再建同 username 时 displayName 加 2(避重名 409 抢先)。**MUI 7.3.11 定位坑三条**(待沉淀 `docs/agent/testing.md`):① `TextField required` 星号 `aria-hidden` → 可访问名无星号,`getByLabel(…, { exact: true })` 永不匹配,用 `getByRole("textbox", { name, exact: true })`;② Select combobox 可访问名状态相关(空=标签 / 有值=标签+值 / 打开=空,label 被 aria-hidden)→ `selectOption` 按 name 回读不可用于多选,改框内唯一 `getByRole("combobox")` → 点 option → `Escape` → `toHaveText`;③ Escape 只关栈顶 modal(`useModal` `isTopModal`),Select 菜单开着的 Dialog 不受连带。
- 文件:`CreateAccountDialog.tsx`(新,+156)、`app/members/page.tsx`(+54)、`lib/texts.ts`(+16)、`e2e/auth.spec.ts`(+75)、`MemberService.kt` / `AdminGuard.kt` / `Repositories.kt` / `MemberAdminApiTest.kt`(+26)/ `api.http`。

## 非目标

行级治理动作与状态 chip 配色(307)· 停用候选提示(307)· 项目内建号 / 池内重置(309)· 项目候选排除 archived · 虚拟成员表单改造 · `member_role` 并集(勘察 2 不变量下无意义)。
