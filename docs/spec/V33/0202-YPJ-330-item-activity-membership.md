# spec 0202 — YPJ-330 item 活动归属变更行(V78 扩 kind 白名单)

> 来源:YPJ-328 拆子票②(依赖①= spec 0201/YPJ-329 的来源去向上下文);YPJ-263 全范围由本票覆盖,263 验收四条逐条过(263 已 superseded 留痕)。本 spec = 票面三件套,**用户过目后才编码**。涉 Flyway(V78,只扩 CHECK)→ 开放决策 ①② 请拍板。

## ① 需求

### 现状(勘察实锤,2026-12-01)

- `item_activity` 14 个 kind(白名单 `ck_item_activity_kind` 最近一次扩在 **V76** `label_changed`),**归属变更零留痕**(263 票描述实锤:只有 create/estimate/dates_changed)。写入 helper `ItemService.logActivity`(:1064,**私有**)是唯一格式化写入口;`GithubSyncService`/`GithubBranchService` 直写 repo(无 actor)。
- 归属变更写入口两处函数:`replaceMembership`(ItemGroupService :749;退板/处置/手工挪三路都经它,0201 后 `fromGroupObjectId`/`target`/`reason` 三事实已在手,**无需再查**)+ `boardMembershipInternal` 有组拉入直写 `recordAdd`(:849,不经 replaceMembership join 侧)。S0 无组项目拉入只置 `onBoard` 标记。
- `ItemService` 新建直挂(:228)/自动挂首个 active(:618)两处直写 0201 已裁「不标注」。
- 前端 `ActivityTab.tsx` 通用渲染 `{时间} · {人} · {label}: {old} → {new}`;kind→中文映射在 `web/app/p/[key]/i/[itemId]/types.ts` `activityLabel`(:217;handoff 写的 ActivityTab.tsx/texts.ts 均不对,0201 已裁「映射留 types.ts,搬迁另立票」)。
- `status_changed` 已有「newValue 尾缀理由标签」范式:`"Done(被取代:备注)"`(ItemServiceUnitTest `转终态带理由与备注` 实锤)→ 归属 reason **复用此范式,不加列**。
- `ItemGroupService` 已注入 `itemService`(单测 14 参手工构造)→ 走 `itemService` 薄包装**零构造变更**。
- 调用点计数对照票面:票面「replaceMembership / 看板拉入 / 退回 backlog / 处置」四路 → 实锤 **2 处函数**(replaceMembership 一处覆盖手工挪/退板/处置;boardMembershipInternal 有组拉入一处)。下一迁移号 **V78**(实查最新 `V77__member_history_provenance.sql`)。

### 目标

1. **V78**:`ck_item_activity_kind` 加 `membership_changed`(只扩 CHECK;不建表不加列 → `cleanDatabase` 不动;`ItemActivity` 实体零字段变化 → `entities.puml` 不动)。
2. `ItemService` 公开薄包装 `logMembershipActivity(itemId, fromGroup: String?, toGroup: String?, reason: String?)` → `logActivity(kind = "membership_changed", old = fromGroup ?: "Backlog", new = (toGroup ?: "Backlog") + MEMBERSHIP_REASON_LABELS[reason].orEmpty())`;actor = 当前成员(与 status_changed 等同源 `actorId()`)。
3. `replaceMembership` 写入段末同事务调 ②(from = 来源组名 = `rowGroups[fromGroupObjectId]?.name`,to = `target?.name`,reason 透传);`boardMembershipInternal` 有组拉入 `recordAdd` 后调 ②(from = null → Backlog,reason = null)。
4. 前端 `activityLabel.membership_changed = "归属变更"`;`ActivityTab.tsx` **零改动**(old→new 通用渲染即所需)。

### 验收(票面原文,含 263 四条)

- [ ] 挂 sprint 成功 → 日志页签可见归属活动(含目标组名)
- [ ] 看板拉入(boardMembership 自动挂 sprint)→ 同上
- [ ] 退回 backlog → 记一条
- [ ] 处置转入 → reason 显示「随『组A』完成处置」

### 非目标

- S0 无组项目拉入(只置 onBoard,无 sprint 语义)、新建直挂/自动挂首个 active → **不写**(对齐 0201「不标注」;S0 如需见开放决策 ③)
- **不加 `reason` 列、不改 `ActivityDto`/REST 形状**(api.http 只加一行注释)
- `GroupHistoryLog` 重复 key(0175 遗留,0201 顺带发现)不碰
- 回填存量:不造(算不出即不造,V72/V77 先例)

## ② 详细设计(代码级)

### 数据语义(真值表:写入口 → 活动行 old / new)

| 写入口 | reason | oldValue | newValue | 备注 |
|---|---|---|---|---|
| Controller `PUT group-membership`(target 非 null:手工挪/331 拉回) | manual | 来源组名 / `Backlog` | 目标组名 | 329 同款 manual,不显标签(开放决策 ②) |
| Controller `PUT group-membership`(target null:退回 Backlog) | manual | 来源组名 | `Backlog` | |
| `applyDispositions` → replaceMembership(→ 组 B) | disposition | **被处置组 A 名**(stale 兜底,0201 实锤) | `B(随组完成处置)` | |
| `applyDispositions` → replaceMembership(target null:回池) | disposition | A 名 | `Backlog(随组完成处置)` | |
| `boardMembershipInternal` 有组拉入(:849 直写) | null | `Backlog` | 目标组名(最早 active / 激活的 planned) | 自动挂,无标签(对齐 329) |
| `boardMembershipInternal` 退板(有组) | manual | 来源组名 | `Backlog` | 经 replaceMembership 同一行,不另写 |
| `boardMembershipInternal` 拉入(S0 `l1 == null`) | — | — | — | 只置标记,**不写** |
| `ItemService` :228/:618 直写 | — | — | — | **不写**(对齐 329) |
| replaceMembership 幂等早返(已在目标组) | — | — | — | 无变更不写 |

不变式:**`membership_changed` 行 ⇔ 本次请求实际改了成员表**(delete/save 发生);old/new 永非空(Backlog 兜底);标签只认 `disposition`。

### V78 迁移 `backend/persistence/src/main/resources/db/migration/V78__item_activity_membership.sql`

```sql
-- YPJ-330(spec 0202):活动日志新类型 membership_changed(归属变更;old=来源组/Backlog,new=去向组/Backlog,
-- 处置路径 new 尾缀理由标签,同 status_changed 范式)。同 V16/V40/V71/V76 惯例只扩白名单,不建表不加列。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed'));
```

### 后端改动

1. `ItemService.kt`
   - 文件级常量旁加 `val MEMBERSHIP_REASON_LABELS = mapOf("disposition" to "(随组完成处置)")`(紧邻 `CLOSE_REASON_LABELS` :1288,同范式)。
   - `logActivity` 下方加:
     ```kotlin
     /** spec 0202(YPJ-330):归属变更活动行,供 ItemGroupService 两处写入口同事务调;null 侧 = Backlog(派生桶,非实体)。 */
     fun logMembershipActivity(itemId: UUID, fromGroup: String?, toGroup: String?, reason: String?) =
         logActivity(itemId, "membership_changed", fromGroup ?: "Backlog", (toGroup ?: "Backlog") + MEMBERSHIP_REASON_LABELS[reason].orEmpty(), actorId())
     ```
2. `ItemGroupService.kt`
   - `replaceMembership`:写入段(`if (target != null && live.none { … }) { … }`)之后、`return itemService.get` 之前加
     `itemService.logMembershipActivity(item.objectId!!, fromGroupObjectId?.let { rowGroups[it]?.name }, target?.name, reason)`。
     早返路径在其前,天然不写。
   - `boardMembershipInternal` 有组拉入:`memberHistory.recordAdd(target.objectId!!, …)` 下一行加
     `itemService.logMembershipActivity(item.objectId!!, null, target.name, null)`。
3. 单测 `ItemGroupServiceUnitTest.Membership`:`replaceMembershipSwapsLiveRowOfSameType` 加 `verify { itemService.logMembershipActivity(item.objectId!!, "S1", "S2", "manual") }`;`membershipRemoveRequiresType` 加 `verify { itemService.logMembershipActivity(item.objectId!!, "S1", null, null) }`;`membershipTargetFinalRejected` 加 `verify(exactly = 0) { itemService.logMembershipActivity(any(), any(), any(), any()) }`。
4. 单测 `ItemServiceUnitTest` 新 `@Nested inner class LogMembershipActivity`(slot 捕获 `activityRepo.save` 范式,同文件 :470):
   - `(null, "V33", null)` → kind `membership_changed`、old `Backlog`、new `V33`
   - `("V32", "V33", "disposition")` → old `V32`、new `V33(随组完成处置)`
   - `("V33", null, "disposition")` → new `Backlog(随组完成处置)`;actor = `me`
5. 集成 `GroupDispositionTransactionApiTest`(抄本文件 329 用例 `成员留痕来源去向——…` 脚手架,同事务断言):
   - 扩 329 用例末尾:`GET /api/items/{id}/activity` —「转进B」首行 `membership_changed` old=`A` new=`B(随组完成处置)`;「回Backlog」首行 new=`Backlog(随组完成处置)`;「手工挪入」首行 old=`Backlog` new=`B`;「直挂成员」**无** `membership_changed`。
   - 新用例 `看板拉入与退板——item 活动记 Backlog→组 与 组→Backlog`:Backlog item `PUT /api/items/{id}/board-membership {onBoard:true}` → 活动首行 `Backlog → A`;再 `{onBoard:false}` → 首行 `A → Backlog`,前一行仍在。
   - 库内实锤一条:`select kind, old_value, new_value from item_activity where kind='membership_changed'` 行数对账。
6. `backend/script/api.http` :3542 activity 块上方加注释:`# kind 含 membership_changed(YPJ-330):old=来源组/Backlog,new=去向组/Backlog(处置尾缀理由)`。
7. `docs/architecture/entities.puml`:**不动**(`ItemActivity` 无字段变化,kind 值集不进领域图)。

### 前端改动 `web/app/p/[key]/i/[itemId]/types.ts`(唯一前端文件)

`activityLabel` 末尾加 `membership_changed: "归属变更"`。`ActivityTab.tsx` 零改动——既有 `a.oldValue || a.newValue ? ": old → new" : ""` 恒命中(old/new 永非空)。

渲染真值表(行 = 活动行,渲染 = `{label}: {old} → {new}`):

| 场景 | kind | old | new | 页面文案 |
|---|---|---|---|---|
| 手工挪 Backlog → V33 | membership_changed | Backlog | V33 修补与基建 | `归属变更: Backlog → V33 修补与基建` |
| 看板拉入(自动挂 V33) | membership_changed | Backlog | V33 修补与基建 | 同上(与手工挪不可区分,对齐 329) |
| 退板 / 手工退回 | membership_changed | V33 修补与基建 | Backlog | `归属变更: V33 修补与基建 → Backlog` |
| 处置 A → B | membership_changed | A | B(随组完成处置) | `归属变更: A → B(随组完成处置)` |
| 处置 A → 回池 | membership_changed | A | Backlog(随组完成处置) | `归属变更: A → Backlog(随组完成处置)` |
| 幂等重拉 / 新建直挂 / S0 拉入 | — | — | — | 无新行 |

### 页面示意(ASCII,贴合实况;详情页「日志」页签,DESC)

```text
活动日志
12-01 22:10 · 陈工 · 归属变更: Backlog → V33 修补与基建                    ← 看板拉入/手工挪
12-01 22:05 · 陈工 · 归属变更: V32 修补与基建 → V33 修补与基建(随组完成处置)  ← 处置转入
12-01 22:05 · 陈工 · 归属变更: V32 修补与基建 → Backlog(随组完成处置)        ← 处置回池
12-01 21:40 · 陈工 · 归属变更: V33 修补与基建 → Backlog                     ← 退板/手工退回
12-01 20:30 · 陈工 · 日期变更: — ~ — → 2026-12-02 15:00 ~ 2026-12-02 18:00  (既有行,不变)
12-01 20:30 · 陈工 · 预估变更: — → 3小时                                    (既有行)
12-01 20:30 · 陈工 · 创建:  → item 活动归属变更行                            (既有行)
```

### 文件清单(8 文件 + 手测档)

1. `V78__item_activity_membership.sql`(新)
2. `api/.../item/ItemService.kt`(常量 + 薄包装)
3. `api/.../itemgroup/ItemGroupService.kt`(两处调用,各 1 行)
4. `api/src/test/.../itemgroup/ItemGroupServiceUnitTest.kt`(3 处 verify)
5. `api/src/test/.../item/ItemServiceUnitTest.kt`(新 nested 3 例)
6. `api/src/integrationTest/.../itemgroup/GroupDispositionTransactionApiTest.kt`(扩 1 + 新 1)
7. `backend/script/api.http`(1 行注释)
8. `web/app/p/[key]/i/[itemId]/types.ts`(1 行)
9. `docs/testing/manual-test-cases.md` §YPJ-330(交付时落档)

### 否决的备选

- **两 kind `group_joined`/`group_left`(镜像 member_history join/leave)** — item 活动是 item 中心「一事件一行 X→Y」,status_changed/assigned 范式即此;拆两行只为一组信息,弃。
- **`item_activity` 加 `reason` 列** — 多一列多一契约字段只服务一个 kind;status_changed 尾缀范式已在用且前端零解码,弃。
- **`ItemGroupService` 注入 `ItemActivityRepository` 直写(GithubBranchService 范式)** — 单测 14 参构造要改 + actor 要再注入 memberService;已有 `itemService` 且 `logMembershipActivity` 把格式化留在 ItemService(与 `(清空)`/`Done(被取代)` 同处),弃。
- **新建直挂/自动挂也写** — 对齐 329「不标注」,且 `created` 行与表单已显 sprint,弃。
- **Backlog 侧写 null(不造字面量)** — ActivityTab 会渲染成「归属变更:  → V33」(`unassigned` 既有丑状);329 时间线已用 `Backlog` 字面量,弃。
- **S0 拉入写「Backlog → 看板」** — 票面括号限定「自动挂 sprint」,S0 无 sprint 语义;列开放决策 ③。

### 开放决策(请拍板)

- **① 处置标签文案**:A)`(随组完成处置)`(推荐;old 侧已显组 A,与 329 时间线 `← 来自 A · 随组完成处置` 同款,不重复组名);B)`(随「A」完成处置)`(票面字面「随『组A』完成处置」,同组名一行出现两次)。
- **② manual 是否也显 `(手工指派)`**:本 spec 只显处置(票面唯一要求;退板 manual 显「手工指派」读起来别扭);要显即 `MEMBERSHIP_REASON_LABELS` 加一项,退板行会成「V33 → Backlog(手工指派)」。
- **③ S0 无组项目拉入**:不写(非目标);如需「Backlog → 看板」请指示,加一行即成。

### 自证与停等边界

- agent 自证:`gradle ktlintFormat` + `gradle :api:test`(单测)+ `gradle :api:compileIntegrationTestKotlin`;`gradle :api:integrationTest --tests 'yangzhou.api.business.itemgroup.*' --tests 'yangzhou.api.activity.*'`(Testcontainers,V78 过 Flyway);web `tsc` + `npm run format`
- 用户环境:`gradle build` + `integrationTest` 全量 + dev 3001 手测 M-330-1~4
- 完成后停,等用户 build/debug → PR

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-330,环境 dev 3001)

- [ ] **M-330-1 手工挂 sprint(263-1)**:Backlog item 详情页右侧 sprint 下拉选 V33 → 日志页签首行「归属变更: Backlog → V33 修补与基建」
- [ ] **M-330-2 看板拉入(263-2)**:看板 Backlog 泳道把 item 拉入 → 日志首行「归属变更: Backlog → V33 修补与基建」(与 M-330-1 同型)
- [ ] **M-330-3 退回 Backlog(263-3)**:item 从 V33 移出(sprint 下拉清空或看板退回)→ 日志首行「归属变更: V33 修补与基建 → Backlog」,前行保留
- [ ] **M-330-4 处置转入(263-4)**:建组 A(active)+B;item 挂 A;完成 A 处置进 B → 日志首行「归属变更: A → B(随组完成处置)」;另一 item 处置回 Backlog → 「A → Backlog(随组完成处置)」
- [ ] **M-330-5 回归**:幂等重拉(已在 V33 再选 V33)不新增行;新建 item 直挂 V33 → 只有「创建」无归属行;S0 项目拉入不新增行;组时间线(329)照旧

## ⑦ As-built(#304,2026-12-01 合并,main `c76db19d`)

- **与 spec 零语义偏差**(三项开放决策按拍板:①A `(随组完成处置)` 不重复组名 / ② manual 不显 / ③ S0 不写):V78 只扩 CHECK 加 `membership_changed`(不建表不加列,cleanDatabase / entities.puml 不动)/ `ItemService.MEMBERSHIP_REASON_LABELS` + `logMembershipActivity` 薄包装(actor 同源 `actorId()`,格式化留 ItemService)/ `replaceMembership` 写入段末 + `boardMembershipInternal` 有组拉入各 +1 行 / 前端 `types.ts` `activityLabel` 一行,`ActivityTab` 零改。真值表、验收、非目标不变。
- **落码 = ②清单 8 文件 + 手测档**(V78 / ItemService / ItemGroupService / ItemGroupServiceUnitTest / ItemServiceUnitTest / GroupDispositionTransactionApiTest / api.http / types.ts / manual-test-cases);分支 `feat/YPJ-330-item-activity-membership` 7 commits(`b4a7ba19` spec → `9d09a4f8` 手测档留痕),squash 合并。
- **小偏差(零语义)**:api.http 注释没放 :3542,改放 group-membership / board-membership 写块旁 + 一个 GET activity 验证块(手测脚本顺手);编码期补了 spec 未列的幂等早返单测(`membershipIdempotentWhenAlreadyInTargetLogsNothing`,真值表末行钉死)。
- **验证**:agent `:api:test` 523/523(+6)、集成 `itemgroup.*`+`activity.*`+`item.*` 155/155(Testcontainers;V78 过 Flyway;`BoardMembershipApiTest` 7 / `ItemsAutoSprintApiTest` 5 等既有 board 消费方零破坏)、`gradle build` 全模块、ktlint/tsc/format;用户全量 `integrationTest` 绿 + dev 手测 M-330-1~5 全过(DEMO1107,agent 只读探针逐条实锤 item 日志文案)。
- **误报排除留痕**:手测前半段 7 次变更无归属行——`yz-dev-api-1 created=23:05:01`,全打在旧镜像,非缺陷(development.md「验收前先确认 dev 镜像」实锤一例)。
- **测试写法坑(新)**:mockk 不允许一个 `slot` 捕获多次匹配的同一调用(`execution is being verified more than once… use a mutableList`)——一测一 save,拆例比 `mutableListWith` 贴本文件范式。
- **下游与挂账**:YPJ-331 独立(方案甲不动 0108「成员与历史不变」);父票 328 保持 In Progress 随 331 Done 而 Done;prod 未迁 **V76+V77+V78**,下次 8080 首启连迁。看板拉入与手工挂 sprint 活动行同型不可区分(329 裁决延续,要区分 = `MEMBERSHIP_REASON_LABELS` 加一项)。
- **顺带发现未立票**(沿 0201):`GroupHistoryLog` join/leave 两行共用 `key={r.objectId}`(React 重复 key 警告,0175 遗留)。
