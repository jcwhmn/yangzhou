# spec 0188 — YPJ-313 删号 409「引用数据」文案改可行动 + 确认框提示「离职用禁用」(0186 复盘 B1;后端文案 + 前端文案)

> 来源:YPJ-307 手测复盘(2026-11-29 用户拍板 **B1**)。B2(删号 = 匿名化墓碑)**已拍板不做**。守卫逻辑零改动——只换话。

## §0 切片定位

| 票 | 范围 | 估 | 验证 |
|---|---|---|---|
| **YPJ-313** | `MemberService.delete` 引用计数 409 文案 → 可行动;`/members` 删号确认框 body 同步提示;集成测试断言同步 | 0.5h | `gradle build` + `integrationTest`(MemberAdminApiTest / ProjectDeletionApiTest);tsc+format;手测 M-313-1 |

## ① 需求

- **现状问题**:`MemberService.delete` L191 → 「该成员仍有引用数据(评论 1、动态 3),先删除相关项目或数据」。引用来源六项(评论/动态/状态历史/工时/视图/通知)全是**审计数据**,用户不能也不应删;按现规则动过手的账号永远删不掉,文案指向的动作不可执行(手测实锤:改派后仍 409「动态 1」,不知该做什么)。0177 本意:**离职/退出走禁用**(US-2)。
- **新文案(后端 409)**:「该成员有 N 条审计记录(动态 1),不可删除;离职/退出请用「禁用」」——N = 六项计数之和;括号内保留分项明细。
- **前端 `ConfirmDialog` 删号 body**(`t.members.deleteBody`)加一句:「有操作记录的账号不可删除,离职请用禁用」。
- **非目标**:守卫逻辑、非终态 assignee 文案(「该成员仍有进行中 item(N 个),请先改派或完成」本就可行动)、api.http(无该断言)、删号语义重定义(B2)。

## 勘察实锤(动工前,2026-11-29)

1. 文案唯一出处 `MemberService.kt` L191;`refs` 列表元素形如 `"动态 3"`。
2. 既有断言:`ProjectDeletionApiTest` L266 `assertTrue(resp.contains("引用数据"))`——**新文案去掉「引用数据」四字会红**,同步改为断言「审计记录」+「禁用」。`MemberAdminApiTest` 无引用 409 用例;`api.http` 无断言。
3. 前端 `texts.ts` L217 `deleteBody: "删除后不可恢复;该成员的进行中 item 与引用数据需先清理,否则后端 409。"`——后半句同样不可行动,整句改写。`page.tsx` L774 直接引用,**只改 texts**。
4. 单测:`MemberService` 的 `*UnitTest` 若有断言旧文案需同步(grep 结果:仅上述一处集成测试)。

## ② 设计

### 2.1 后端(`MemberService.kt` 一行)

```kotlin
val total = refs.sumOf { it.substringAfter(' ').toInt() }
throw ConflictException("该成员有 $total 条审计记录(${refs.joinToString("、")}),不可删除;离职/退出请用「禁用」")
```

否决备选:改 `refs` 结构为 `Pair<String, Int>`(多改 6 行,为一句文案不值;`substringAfter(' ')` 依赖自家格式,加一行注释)。

### 2.2 前端(`texts.ts` 一行)

`deleteBody: "删除后不可恢复。有进行中 item 或操作记录的账号不可删除(后端 409);离职或退出请改用「禁用」。"`

### 2.3 测试

- `ProjectDeletionApiTest` L266:断言改 `contains("审计记录")` + `contains("禁用")`。
- `MemberAdminApiTest` 新增 `删真账号 - 有审计记录 409 新文案,禁用放行`:建号 → 以新号登录建 1 个 item(产生动态)→ admin DELETE → 409 且 body 含「1 条审计记录」「动态 1」「禁用」→ `PUT /status disabled` → 200。

## ③ 手工测试用例(dev 3001 + 8081;admin)

- **M-313-1** 对一个有操作记录的账号(如 zhang)点「删号」:确认框 body 含「离职请用禁用」;确认后框内红字「该成员有 N 条审计记录(动态 N),不可删除;离职/退出请用「禁用」」,可读、知道下一步。
- **M-313-2**(回归)无记录的新号删号仍 204;进行中 item 的 409 文案不变。

## 验收

- [x] `gradle build` + `integrationTest` 绿(MemberAdminApiTest / ProjectDeletionApiTest);ktlint —— agent 实跑 + 用户 2026-11-29「全部测试都过了」(全量 integrationTest 由用户侧)
- [x] tsc + format 绿
- [x] 手测 M-313-1 / 2 —— 用户整批自述(未逐条点名;后端文案由集成测试覆盖,归因见 `docs/testing/manual-test-cases.md` §YPJ-313)

## 开放决策

无(票面钉死 B1;引号用「」与仓内文案一致)。

## 非目标

守卫逻辑 / 前端预判 / B2。

## As-built(2026-11-29)

- 改动 4 文件:`MemberService.kt`(文案一行 + `total` 求和)、`texts.ts`(`deleteBody` 一句)、`ProjectDeletionApiTest` L266 断言、`MemberAdminApiTest` 新增 1 例。`page.tsx` / api.http 零改动。
- **fixture 实锤**(与票无关但会再踩):①`createProject` 默认 `seedSprint=true` 只种 sprint **类型**不种实例,此时 `createItem` 对 editor 直落板 → 409「无 active/planned sprint 可挂」(`ItemGroupService` L829);要建 item 传 `seedSprint=false`(S0 无组项目)。②建 1 个 item 实际产生 **2 条**审计记录(动态 1 + 状态历史 1),不是 1。③`PUT /members/{id}/status` 回 **200** 不是 204。
- 验证:`gradle build` 绿;`integrationTest` MemberAdminApiTest 11/11 + ProjectDeletionApiTest 6/6 绿;tsc 绿。全量 integrationTest 留 merge 前。
