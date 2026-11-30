# 0195 — YPJ-317 池面板 admin 标注:MemberDto 增 `admin`(additive)→ admin chip + 隐藏授/收 lead

> 前后端小票。零 schema、零迁移;契约 **additive**(池列表 DTO 多一布尔字段)。分支 `feat/YPJ-317-pool-admin-flag`。

## ① 需求

来源:YPJ-315 验收时用户实问「admin 已有 lead 权限,面板还让授 lead」(2026-12-01);票面自含方案 A/A1 已拍板。现状 `ProjectMembersPanel.tsx` 按池行 `role` 渲染:workspace admin(无 lead 行)显示「member」chip + 「授 lead」——admin 经 `ProjectGuard` 单缝 `isAdmin()` 短路(spec 0177 §5)已有全部 lead 权限,面板展示与实际权限不符(授 = 冗余行、不授似无权)。

目标(方案 A = 如实标注 + 隐藏按钮):

- 池列表 `MemberDto` 新增 `admin: Boolean`(additive,无 breaking、无迁移)
- 池行 `admin=true` → 显示「workspace admin」chip;**隐藏「授 lead」**
- role chip 保持池行真值(不报 lead∨admin);admin+lead 并存 → 双 chip 并列,**「收回 lead」保留**(清冗余行入口)
- 虚拟成员不可能 admin(`!m.virtual` 已覆盖);`PUT /role` 对 admin 目标**不加 409**(前端隐藏入口即够)

**范围**:后端 `business/projectmember`(MemberDto + toDto + 构造注入 AdminGuard + 单测/集成测试);前端 `ProjectMembersPanel.tsx` + `texts.ts`(1 键)。**非目标**:lead 门/设置入口不动;`PUT /role` 语义不变;members 页(`/members`)admin 列不动;不加 e2e 新用例(见 ②)。

## ② 详细设计(代码级)

### 后端 `ProjectMemberService.kt`

```kotlin
data class MemberDto(
    val memberId: UUID, val displayName: String, val virtual: Boolean,
    val role: String,
    val disabled: Boolean,
    /** YPJ-317(spec 0195):workspace admin 透出(additive);admin 经 ProjectGuard 兜底已有全部 lead 权限,面板据此标注 + 隐藏授 lead。 */
    val admin: Boolean,
)
```

- **数据源走单缝**:注入 `AdminGuard`(已有 `workspaceAdminMemberIds(): Set<Long>` = `member_role(admin, project_id IS NULL)` 的 memberId 集,`MemberService` 同源用法),**不**在业务代码散落 `Role.ADMIN` 判断(ProjectGuard.kt L22 纪律)。
- `list()`:一次取 `adminIds`,逐行 `toDto(..., admin = member.id!! in adminIds)`——**零 N+1**(池列表本就逐行查 member,本票不加查询)。
- `add()` / `setRole()` 返回的单行 DTO 同样填真值(`admin = it.id in adminGuard.workspaceAdminMemberIds()`,单次调用,与 list 同源);两方法均为 admin/lead 调用,多一次轻查询可忽略。
- `toDto` 签名:`private fun Member.toDto(role: String = Role.MEMBER.value, admin: Boolean = false)`——默认值只为保留现有调用点可编译,**所有出口显式传真值**(单测锁)。

**否决的备选**:

- A2 前端 join `GET /api/members`(目录)取 admin——多一次全目录请求,且 admin 属成员属性放池 payload 更内聚。否决(票面已否)。
- 直接用 `memberRoles.findByRoleAndProjectIdIsNull(ADMIN)`——可行但绕开 AdminGuard 单缝;AdminGuard 已有现成查询,用它。否决。

### 前端 `web/components/ProjectMembersPanel.tsx` + `lib/texts.ts`

- `PoolMember` 类型增 `admin: boolean`。
- role chip **之后**追加:`{m.admin && <Chip size="small" color="secondary" variant="outlined" label={t.membersPanel.adminChip} />}`。
- 授/收按钮条件:
  - 「收回 lead」:`!m.virtual && !m.disabled && m.role === Role.lead`(**不变**,admin+lead 保留)
  - 「授 lead」:`!m.virtual && !m.disabled && m.role === Role.member && !m.admin`(**加 `!m.admin`**)
- `texts.ts` `membersPanel` 增 1 键:`adminChip: "workspace admin"`(词汇表 §授权:admin = workspace 兜底,文案与 CONTEXT 一致)。

### 状态×动作→行为 真值表(池行)

| 行 | chips(顺序) | 授 lead | 收回 lead | 重置密码 / 移除 |
|---|---|---|---|---|
| 非 admin · 无 lead 行(池基础 member) | 🟦 member | **显示** | — | 不变 |
| 非 admin · lead 行 | ■ lead | — | **显示** | 不变 |
| **admin · 无 lead 行** | 🟦 member + **workspace admin** | **隐藏** | — | 不变 |
| **admin · lead 行**(冗余行) | ■ lead + **workspace admin** | — | **显示**(清冗余行;收后仍 admin 全权) | 不变 |
| 任意 · disabled | 上述 chips + 已停用(行灰显) | 隐藏(316) | 隐藏(316) | 不变 |
| 虚拟成员 | 虚拟 + member(admin 恒 false) | 隐藏 | — | 重置隐藏 / 移除 |

admin 行不回归 lead 门:⚙/项目设置入口由 me-store `whoami.admin` 与 projectRoles 决定,本票不触。

### 页面示意图(ASCII,贴合实况)

```
项目成员池
🟢 小李  [member] [workspace admin]              🔑 重置密码  移除
🟢 阿梅  [lead]                                  ← 收回 lead  🔑 重置密码  移除
⚪ 老王  [lead] [workspace admin]                ← 收回 lead  🔑 重置密码  移除
⚪ 机器人 [虚拟] [member]                                      移除
⚪ 赵六  [member] [已停用]  (灰)                  🔑 重置密码  移除
```

### 测试

- **单测** `ProjectMemberServiceUnitTest`:构造增 `adminGuard` mock;新增 `dtoAdminMapping`——`workspaceAdminMemberIds()` 含/不含 `member.id` → `list().single().admin` true/false;`add()`/`setRole()` 返回行 admin 真值各一断言。
- **集成** `ProjectAuthzApiTest`:在 `admin兜底 无池行无角色行可管理` 用例里加 secondAdmin 入池 → 池行 `admin=true`、`role=member`(反证不虚报 lead);bee(非 admin)`admin=false`;316 用例补 `admin` 字段存在断言(`asBoolean()` 已覆盖 false)。
- **api.http**:YPJ-317 节——授某成员 workspace admin(`PUT /api/members/{id}/admin {"admin":true}`)→ 入池 → 池列表该行 `admin===true && role==="member"`;收 admin → `admin===false`。
- **e2e**:不新增。现有断言复核:`member.spec` YPJ-316 用例「授 lead 恰 1 / me 行只出收回 lead」——e2e 的 me 为 admin+lead(建项目自动落 lead 行),「收回 lead」保留、「授 lead」计数目标行是非 admin 新成员 → **计数不变**;`auth.spec` N6 对 alice(非 admin)授 lead → 不变。

## ③ 手工测试用例(dev 3001;落档 manual-test-cases.md)

- M-317-1 admin 无 lead 行:另一 workspace admin(未授 lead)入池 → 行显示 `member` + `workspace admin` 双 chip;**无**「授 lead」;重置密码/移除在;该账号登录可见项目设置入口(lead 门不回归)
- M-317-2 admin+lead 并存:给上述 admin 再授 lead(经 API 直调 `PUT /role`,前端已无入口)→ 重开面板:`lead` + `workspace admin` 双 chip;「收回 lead」在;点收回 → lead chip 消失、admin chip 仍在、设置入口仍可见
- M-317-3 零回归:非 admin 真账号行 chips/按钮同前;虚拟行无 admin chip;禁用行灰显 + 已停用 chip、授/收隐藏(同 M-316-2)
- M-317-4 契约:api.http YPJ-317 节脚本断言全绿;集成测试绿

## 验证清单

- 后端:`gradle ktlintFormat` + `gradle build` + `integrationTest` 全量(动 DTO 必跑)
- 前端:`npm run format` + `tsc`;e2e `member.spec` + `auth.spec`(只打 8082/3002;baseURL 核 3002)
- 手测 M-317-1..4(用户 build/debug 阶段)

## As-built(2026-12-01,编码轮)

- 实装与设计一致。后端:`ProjectMemberService` 构造增 `AdminGuard`;`list()` 一次取 `workspaceAdminMemberIds()`,`add()`/`setRole()` 单行经 `isAdmin(member)`;`toDto(role, admin)` 的 `admin` 无默认值(强制所有出口传真值,比设计「默认 false」更严)。
- 前端:`PoolMember.admin` + `secondary/outlined` chip 置于 role chip 与「已停用」之间;授 lead 三元改 `lead ? 收回 : !admin ? 授 : null`。
- 测试:单测 `dtoAdminMapping`(admin true/false + role 不虚报 lead);集成 `admin兜底` 用例加 secondAdmin 入池断言(`admin=true && role=member`;创建者 admin+lead 行双真值);api.http YPJ-317 节(建号带 `projectIds` 直接入池 → 授 admin → 池行断言 → 收 admin 反证 → 出池清理)。
- 验证:`gradle ktlintFormat` + `build` + `integrationTest` 全绿(365/365,ProjectAuthzApiTest 12/12);web `npm run format` + `tsc` 绿。e2e 全量绿 + api.http YPJ-317 节绿 + 手测 M-317-1..4 全过(用户 2026-12-01 验收)。
