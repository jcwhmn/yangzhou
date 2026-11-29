# 0193 — YPJ-316 禁用成员授/收角色 409 + 池面板禁用灰显

> 状态:**待用户过目**(spec 门;过目后编码)
> 票:YPJ-316(2h,V34);来源:YPJ-314 实施讨论,用户拍板「变灰 + 新票」

## 契约变更(置顶)

**Additive 扩展,无 breaking**:

- `GET /api/projects/{key}/members`(池列表)`MemberDto` **新增字段** `disabled: Boolean`(既有字段一字不动,旧客户端忽略未知字段不受影响)。
- `PUT /api/projects/{key}/members/{memberId}/role` **新增错误分支**:目标成员为禁用状态 → **409**(此前零校验会成功)。
- 无迁移、无 schema 变更(最新迁移仍 V75;本票不新增表,`cleanDatabase` 清单不动)。

## ① 需求

现状:池面板「授/收 lead」对禁用成员照常可用——禁用=整体冻结(0177/0191 语义)被授权链路漏过;且池列表不透出禁用状态,前端无从灰显。

- 后端:`setRole` 对禁用成员(授 lead 或收回到 member)一律 409 拒绝;复职即恢复可操作。
- 契约:池列表 `MemberDto` 增 `disabled`。
- 前端:池面板禁用成员**变灰不消失**——整行降透明度 + 「已停用」chip(复用 311 文案)+ 授/收按钮隐藏;禁用成员的 lead 角色行保留(0177 US-2 角色不动),复职按钮即回来。

**非目标 / 边界**(票面拍板):

- 池加入 `add` 不校验 status(加禁用成员无害,入池后灰显覆盖);候选区 `+ 成员` chip 不灰显不加 chip。
- 不动复职语义、不动 `remove`(禁用成员仍可出池)、不扩 admin/池语义、不动 workspace 成员页(311 已有完整禁用 UI)。

## ② 详细设计(代码级)

### 后端 `backend/api/.../projectmember/ProjectMemberService.kt`(单文件)

1. `MemberDto` 增 `val disabled: Boolean`(无缺省值——唯一构造点 `toDto` 编译期强制补齐,防新调用点漏填)。
2. `toDto`:`disabled = (status == MemberStatus.DISABLED)`,import `yangzhou.persistence.MemberStatus`。
3. `setRole` 在虚拟成员 400 判定**之后**追加:

```kotlin
if (member.status == MemberStatus.DISABLED) throw ConflictException("成员已停用,不可变更角色")
```

**setRole 错误分支真值表**(判定顺序自上而下,先命中先返回):

| 条件(按现有顺序叠加) | 结果 |
|---|---|
| role 非 lead/member | 400(不变) |
| 项目/成员/池行不存在 | 404(不变) |
| 虚拟成员授 lead | 400 Q19(不变;虚拟成员无论状态永不可授 lead,先于 disabled 判定) |
| **成员已禁用(授或收)** | **409 成员已停用,不可变更角色(新增)** |
| 其余 | 200 |

文案对齐 311 家族(`负责人已停用,请先改派后再启动`)。禁用虚拟成员授 lead 命中 400 而非 409——虚拟成员 role 语义先行,集成测试锁定该顺序。

### 前端 `web/components/ProjectMembersPanel.tsx` + `web/lib/texts.ts`

4. `PoolMember` 类型增 `disabled: boolean`。
5. 池行外层 `Stack` 加 `sx={{ opacity: m.disabled ? 0.5 : 1 }}`(灰显;行不消失)。
6. role chip 后追加:`m.disabled && <Chip size="small" variant="outlined" label={t.membersPanel.disabledChip} />`;`texts.ts` membersPanel 节增 `disabledChip: "已停用"`(复用 311 `members.disabled` 同文案,独立 key 因文案分节)。
7. 授/收按钮块条件 `!m.virtual` → `!m.virtual && !m.disabled`;重置密码/移除按钮不动(边界)。

**池行「状态 × 动作」真值表**(spec 门要求):

| 成员 | 角色 | 行样式 | chips(左→右) | 行内按钮 |
|---|---|---|---|---|
| 正常 | lead | 正常 | lead | 收回 lead · 重置密码 · 移除 |
| 正常 | member | 正常 | member | 授 lead · 重置密码 · 移除 |
| 正常 | member | 正常 | member · 虚拟 | 移除(虚拟无授/收、无重置密码,Q19 不变) |
| **禁用** | lead | **opacity 0.5** | lead · **已停用** | **重置密码 · 移除(授/收隐藏)** |
| **禁用** | member | **opacity 0.5** | member · **已停用** | **重置密码 · 移除(授/收隐藏)** |
| **禁用** | member | **opacity 0.5** | member · 已停用 · 虚拟 | 移除 |

复职(工作区成员页/`PUT /members/{id}/status`)后下次打开面板:灰显与 chip 消失、授/收按钮回来(禁用期间 lead 行未删,复职即原角色恢复)。

**页面示意(ASCII,禁用 lead 行 vs 正常 member 行)**:

```
┌─ 项目成员池 ────────────────────────────────────────────┐
│ 已配置池:仅池内成员可被指派/进候选。                     │
│                                                          │
│ 🟢 小李 [lead]                          [收回 lead] [重置密码][移除] │
│ ⚪ 小王 [member]                        [授 lead] [重置密码][移除]   │
│ ⚪ 老赵 [lead][已停用]        ← 整行 50% 透明          [重置密码][移除] │
│      (授/收按钮消失;lead chip 保留,复职即恢复)                      │
│                                                          │
│ 可添加的成员                       [+ 项目内建号]        │
│ + 小张  + 小陈(禁用成员出现在候选区,不加灰不加 chip)              │
└──────────────────────────────────────────────────────────┘
```

### 否决的备选

- 403 替代 409:否——状态是成员生命周期而非调用者权限,对齐 311 启动门 409 家族。
- 前端禁用行隐藏整行:否——用户拍板「变灰不消失」(禁用成员仍在池、仍占指派语义,消失会让「为何不能指派他」无解释)。
- `add` 拒绝禁用成员:否——票面边界,加禁用成员无害且灰显可见。
- `disabled` 缺省 `= false`:否——编译期强制 `toDto` 显式填充,防未来调用点静默漏填。

## ③ 手工测试用例(dev 3001;落档 manual-test-cases.md)

前置:admin 登录,建项目 P;工作区成员页建真人账号「小李」,项目成员池加入「小李」并授 lead。

1. 池面板:小李行正常、「收回 lead」可见。
2. 工作区成员页停用小李 → 重开池面板:小李行灰显、「已停用」chip 在、「收回 lead」消失、lead chip 仍在、行未消失。
3. 复职小李 → 重开池面板:灰显消失、chip 消失、「收回 lead」回来(角色未丢)。
4. (对照 409)停用小李期间,若用 API 直调 `PUT /role lead` → 409「成员已停用,不可变更角色」(面板已无入口,API 直调验证后端门)。

## 验证清单

- 单元:`ProjectMemberServiceUnitTest` — setRole 禁用 409(授/收各一)、add 禁用成员成功(边界)、toDto disabled 映射。
- 集成:`ProjectAuthzApiTest` — 禁用真人授 lead 409 / 收回 409 / 复职后授成功(409→200 反证);池列表含 disabled 字段。
- e2e:`member.spec.ts` — 禁用池成员行灰显 + 已停用 chip + 无授/收按钮(复用 311 `apiSetMemberStatus`)。
- `api.http` 角色节追加禁用 409 / 复职 200 两例。
- `gradle build` + `integrationTest` 绿;`npx tsc --noEmit` + `npm run format`;全量 e2e(用户侧)。

## As-built(2026-11-30)

实现与 §② 一致,改动面 7 文件(+236/−4):

- `ProjectMemberService.kt`:MemberDto + `disabled`(无缺省);`toDto` 映射 `status == MemberStatus.DISABLED`;setRole 虚拟 400 之后追加 409「成员已停用,不可变更角色」
- `ProjectMembersPanel.tsx`:PoolMember + disabled;行 opacity 0.5;role chip 后「已停用」outlined chip;授/收条件 `!m.virtual && !m.disabled`
- `texts.ts`:membersPanel 增 `disabledChip: "已停用"`
- 测试:单测 4 例(Disabled 嵌套类)/ 集成 1 例(禁用409×2、复职200、池列表 disabled 字段、虚拟禁用授 lead 仍 400 锁序)/ e2e member.spec 1 例(禁用→灰显+chip+按钮隐藏→复职恢复)/ api.http YPJ-316 节(真账号演示,禁用409×2 + 池列表断言 + 复职200)
- 手测用例落档 `docs/testing/manual-test-cases.md` §YPJ-316(M-316-1..4)

与设计的偏差(一处,机械性):

- 集成断言原写 `isConflict()` 在本仓 RestTestClient DSL 无此方法,改按仓内惯例 `expectStatus().isEqualTo(409)`(行为断言不变)

验证留痕(agent 编码阶段):

- [x] `gradle test` 全量 + 新增 Disabled 4 例绿
- [x] `gradle :api:integrationTest --tests ProjectAuthzApiTest` 12/12 绿(含新用例)
- [x] `gradle integrationTest` 全量绿(7m11s)+ `gradle build` 绿
- [x] `gradle ktlintFormat` / `npm run format` / `npx tsc --noEmit` 干净
- [x] 全量 e2e + 手测 = 用户验收绿(2026-11-30「自动化测试和手工测试全过」,含新用例;首轮用例口径错已修并记 A67)(bootRun 启动检查未单独跑:本票无迁移/无配置变更,integrationTest 已全链起 Spring+HTTP;默认 profile bootRun 会直连 yangzhou 库跑 Flyway,不代跑)
