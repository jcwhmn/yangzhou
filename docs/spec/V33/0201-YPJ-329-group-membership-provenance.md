# spec 0201 — YPJ-329 组归属留痕:来源上下文 + 组时间线去向/来源(V77)

> 来源:YPJ-296 手工验收 dogfood(2026-12-01),父票 YPJ-328 拆子票①(330/331 消费本票上下文)。本 spec = 票面三件套,**用户过目后才编码**。涉 schema(V77)→ 开放决策 ①③ 请拍板。

## ① 需求

### 现状(勘察实锤,2026-12-01)

- 成员留痕表 `item_group_member_history`(V32 建,V41 改 object_id 列)只有 `added_at/removed_at`,**零来源/去向**;时间线构造 `ItemGroupService.getGroupTimeline`(:402)按行出 join/leave 两行,前端 `GroupHistoryLog.tsx` 渲染 `成员 · ± KEY-N 标题` 到此为止。
- `replaceMembership`(:736)= **归属变更唯一写入口**(`recordRemove` 旧行 → `recordAdd` 新行),三个调用点:Controller `PUT /api/items/{id}/group-membership`(:162,手工挪/看板拉入/退板)、`applyDispositions`(:665,组完成处置,**与状态迁移同事务**)、`boardMembership` S0 退板(:842)。
- 另三处 `recordAdd` 直写不经 replaceMembership:`ItemService` :228 新建直挂 sprint、:618 自动挂首个 active、`boardMembership` :833 看板拉入自动挂——均无「来源组」语义。
- 调用点计数对照票面:票面「手工指派/看板拉入/处置/CLI」四路 → 实锤 CLI/看板拉入均落 Controller 同一端点,写入口收敛为 replaceMembership 一处。下一迁移号 **V77**(实查最新 `V76__item_label.sql`)。

### 目标

1. **V77**:`item_group_member_history` 加 `from_group_object_id`/`to_group_object_id`/`reason` 三列(均可空;存量不回填,对齐 V72「算不出即不造」)。
2. `replaceMembership` 加**服务端**来源上下文参数 `reason`(缺省 null=不标注);join 行记 from 组、leave 行记 to 组,reason 两行同值。处置路径传 `disposition`,手工/退板路径传 `manual`。
3. 时间线 DTO member 行:join 带 `from`=来源组名 + `reason`;leave 带 `to`=去向组名(null=回 Backlog)。**复用既有 `from`/`to` 字段**(语义:对端名;status 行=状态名,member 行=组名),新增 `reason`。
4. `GroupHistoryLog` 渲染:join `· ← 来自 X · 随组完成处置` / `· 手工指派`;leave `· → X` / `· → Backlog`。

### 验收(票面原文)

- [ ] 完成组A处置(1 进组B、1 回 Backlog)→ A 时间线 leave 行带去向、B join 行带「← 来自 组A · 随组完成处置」
- [ ] 手工挪 item 进组C → join 行标「手工指派」
- [ ] 存量组时间线正常(新列空不炸)

### 非目标

- item 活动日志「归属变更」行 → **YPJ-330**(消费本票三列)
- 重开组拉回散落成员 → YPJ-331
- **REST `MembershipRequest` 不加 reason/from 字段**(契约不变;来源由服务端按调用路径判定,客户端不可伪造)
- V72 组状态史、metrics episode 重放(`findByGroupObjectId` 读旧列)零改动;不回填存量

## ② 详细设计(代码级)

### 数据语义(真值表:写入口 → 行标注)

| 写入口(调用点) | reason | join 行 from | leave 行 to | 备注 |
|---|---|---|---|---|
| `applyDispositions` → replaceMembership(处置进组B) | `disposition` | = 被离开的 live 行组(A) | = B | A leave `→ B`;B join `← 来自 A · 随组完成处置` |
| `applyDispositions` → replaceMembership(targetGroupId=null) | `disposition` | —(无 join 行) | = null | A leave `→ Backlog` |
| Controller PUT group-membership(手工挪/看板拉入/331 拉回) | `manual` | live 行组或 null(自 Backlog) | 目标组或 null | 自 Backlog → 仅「手工指派」 |
| `boardMembership` S0 退板(:842) | `manual` | — | = null | `→ Backlog` |
| `ItemService` :228/:618、`boardMembership` :833 直写 recordAdd | null | null | — | 新建直挂/自动挂,**不标注**(现状不变) |
| 存量行 | null | null | null | 不标注 |

不变式:**`reason != null` ⇔ 该行由 replaceMembership 写入、带上下文**;leave 行 `to == null ∧ reason != null` ⇒ 回 Backlog。

### V77 迁移 `backend/persistence/src/main/resources/db/migration/V77__member_history_provenance.sql`

```sql
-- YPJ-329(spec 0201):成员留痕来源/去向。join 行记 from 组、leave 行记 to 组(null=自/回 Backlog);
-- reason=进出原因(disposition=随组完成处置/manual=手工指派),对齐 V72 group_status_history.source「String+CHECK」范式。
-- 存量行不回填(算不出即不造,V72/V31 先例;UI 对 reason 空行不标注)。
-- from/to 指向他组:set null 不级联——本行归属本组历史,不随去向组消失。
-- shortcut: 曾为去向的空组被删后,原「→ B」退化为「→ Backlog」;需精确时改存组名快照(开放决策①)
alter table item_group_member_history
    add column from_group_object_id uuid,
    add column to_group_object_id   uuid,
    add column reason               varchar(20);

alter table item_group_member_history
    add constraint fk_item_group_member_history_from_group foreign key (from_group_object_id) references item_group (object_id) on delete set null,
    add constraint fk_item_group_member_history_to_group   foreign key (to_group_object_id)   references item_group (object_id) on delete set null,
    add constraint ck_item_group_member_history_reason     check (reason in ('disposition', 'manual'));
```

约束命名沿 V41 同表现行全名风格(`fk_item_group_member_history_group_object_id`);CHECK 对 null 放行(Postgres 语义)。加列不建表 → `AbstractApiTest.cleanDatabase` 清单不动。

### 后端改动

1. `Entities.kt` `ItemGroupMemberHistory`:+`fromGroupObjectId: UUID? = null`、`toGroupObjectId: UUID? = null`、`reason: String? = null`(驼峰自动映射 snake_case,同表既有列)。
2. `Repositories.kt` `recordAdd(groupObjectId, itemObjectId, at, fromGroupObjectId: UUID? = null, reason: String? = null)`;`recordRemove(groupObjectId, itemObjectId, at, toGroupObjectId: UUID? = null, reason: String? = null)`(`copy(removedAt = at, toGroupObjectId = toGroupObjectId, reason = reason)`)。缺省 null → 三处直写调用点零改动。
3. `ItemGroupService.replaceMembership(itemObjectId, request, reason: String? = null)`:
   - `from = live.firstOrNull()?.groupObjectId`(live = 同类型非终态在册行 = 真正被离开的组;stale 残行不作来源)
   - `(live + stale).forEach { … recordRemove(m.groupObjectId, m.itemObjectId, now, toGroupId = target?.objectId, reason) }`
   - `recordAdd(target.objectId!!, item.objectId!!, now, fromGroupObjectId = from, reason)`
4. 调用点显式传 reason:`applyDispositions` → `reason = "disposition"`;Controller → `reason = "manual"`;S0 退板 → `reason = "manual"`。
5. `GroupTimelineDto` +`reason: String? = null`;KDoc 补「member 行:from=来源组名(join)/to=去向组名(leave),null=无/Backlog」。`getGroupTimeline`:收集 `mh.flatMap { listOfNotNull(it.fromGroupObjectId, it.toGroupObjectId) }` → 非空时 `groups.findAllByObjectIdIn` 一次查名;join 行 `from = names[m.fromGroupObjectId]`、leave 行 `to = names[m.toGroupObjectId]`,均带 `reason`。

### 前端改动 `GroupHistoryLog.tsx`(唯一前端文件)

`Row` +`reason?: string | null`;组件内 `REASON_ZH = { disposition: "随组完成处置", manual: "手工指派" }`(对齐本组件 0175 既有 `SOURCE_ZH` 局部表范式)。member 行文案 = `成员 · {+|-} {KEY-N} {标题}` + 下表后缀:

| 行 | reason | from/to | 后缀 |
|---|---|---|---|
| join | null(存量/新建直挂/自动挂) | — | (无) |
| join | manual | from=null(自 Backlog) | ` · 手工指派` |
| join | manual | from=X | ` · ← 来自 X · 手工指派` |
| join | disposition | from=A | ` · ← 来自 A · 随组完成处置` |
| leave | null(存量) | — | (无) |
| leave | 任意非空 | to=B | ` · → B` |
| leave | 任意非空 | to=null | ` · → Backlog` |

leave 行**只显去向**(票面原文;reason 已落库,330 可用,开放决策②)。

### 页面示意(ASCII,贴合实况;组详情页底部「时间线」段,DESC)

```text
时间线
12-01 21:02 · 成员 · − YPJ-401 登录页改版            · → V34 修补与基建        ← A 的 leave(处置进 B)
12-01 21:02 · 成员 · − YPJ-402 导出 CSV               · → Backlog              ← A 的 leave(处置回池)
12-01 21:02 · 操作 · 进行中 → 已完成                                           (V72 组迁移行,不变)
12-01 20:55 · 成员 · + YPJ-403 看板列宽              · 手工指派                (自 Backlog 手工挪入)
12-01 20:40 · 成员 · + YPJ-404 修复排序              · ← 来自 V32 · 手工指派   (自 V32 手工挪入)
11-28 10:12 · 成员 · + YPJ-390 旧票                  (无后缀)                  ← 存量行
```

### 文件清单(10 文件 + 手测档)

1. `V77__member_history_provenance.sql`(新)
2. `persistence/.../Entities.kt`
3. `persistence/.../Repositories.kt`
4. `api/.../itemgroup/ItemGroupService.kt`(签名/写入口/调用点/DTO/时间线)
5. `api/.../itemgroup/ItemGroupController.kt`(传 `manual`)
6. `api/src/test/.../ItemGroupServiceUnitTest.kt` — `replaceMembershipSwapsLiveRowOfSameType` 两处 verify 新参改 `any()`,断言 `recordRemove(old, item, any(), new, "manual")`/`recordAdd(new, item, any(), old, "manual")`;`membershipRemoveRequiresType` 断言 `recordRemove(live, item, any(), null, "manual")`
7. `api/src/integrationTest/.../GroupDispositionTransactionApiTest.kt` — 抄本文件脚手架加用例「成员留痕来源去向」:建 A(active)+B、2 item 挂 A → complete A 带 dispositions(1→B、1→null)→ `GET groups/A/timeline` 断言 leave 行 `to=B 名`/`to=null`+`reason=disposition`;`groups/B/timeline` join 行 `from=A 名`;另 PUT group-membership 手工挪 Backlog item 进 B → join `reason=manual`;新建直挂行 `reason=null` 不炸
8. `backend/script/api.http` :797 timeline 块加注释:member 行新增 `reason`/`from`/`to`
9. `docs/architecture/entities.puml` `class ItemGroupMemberHistory` +3 字段(领域字段)
10. `web/app/p/[key]/sprint/[id]/components/GroupHistoryLog.tsx`
11. `docs/testing/manual-test-cases.md` §YPJ-329(交付时落档)

### 否决的备选

- **REST 请求体加 `reason`/`fromGroupId`** — 契约变更且来源可被客户端伪造;来源是服务端按调用路径的事实,弃。
- **单列 `counterpart_group_object_id`(join=from/leave=to 合一)** — 少一列但语义双关,330/metrics 消费须按 action 解码,弃。
- **存组名快照而非 id** — 免 FK/免查名、去向组删除不丢,但组改名不传播、偏离票面与 V72 id 引用范式;列于开放决策①供选。
- **回填存量行(相邻 episode 配对推 from/to)** — 时间戳/批处理不可靠,V72「算不出即不造」,弃。
- **文案进 `texts.ts`** — 本组件 0175 已有 `SOURCE_ZH` 局部表,同范式追加;整体搬迁另立票,不顺手重构。

### 开放决策(请拍板)

- **① 列形态**:A) id + FK `on delete set null`(推荐;票面字面、改名传播)——已知极限:曾为去向的空组被删后 leave 行退化「→ Backlog」;B) 组名快照(日志即当时,删除不丢)。
- **② leave 行是否也显 reason**:本 spec 只显去向(票面原文);要显即加 ` · {REASON_ZH}` 一段。
- **③ reason 类型**:String + CHECK,对齐 V72 `GroupStatusHistory.source` 与 `item_activity.kind` 先例,**不引 Kotlin enum**(与 AGENTS「枚举 = Kotlin enum」字面有出入;该家族全为小写字符串,引 enum 需转换器且前端查表大小写分裂)。请复核。

### 实现修正(2026-12-01 编码期,集成测试实锤)

- **reason 拆为两列 `added_reason`(join)/`removed_reason`(leave)**:join/leave 在库里是同一行(added_at/removed_at),上表「reason 两行同值」只对 A-leave/B-join 两条**不同行**成立;单列时 `recordRemove` 会把 A 内该 item 的 join 原因(手工指派)覆盖成 leave 原因(随组完成处置)——集成用例 `expected:<manual> but was:<disposition>` 抓到。V77 共 **4 列**;DTO/前端仍单 `reason`(join 取 added、leave 取 removed),真值表与验收不变。
- **来源组 = 被删的同类型在册行(live 优先、stale 兜底)**:②原文「stale 残行不作来源」对主用例写反——处置流是组先置 FINAL 再跑 dispositions(`action()` 先 save 状态),A 行此刻已属 stale,限定 live 会让 B 的 join 行 `from` 为空(集成用例 `expected:<A> but was:<null>` 抓到)。

### 自证与停等边界

- agent 自证:`gradle ktlintFormat` + `gradle test`(单测)+ `compileIntegrationTestKotlin`;web `tsc` + `npm run format`;entities.puml 目视对齐
- 用户环境:`gradle integrationTest`(Docker,至少 `GroupDispositionTransactionApiTest`)+ dev 3001 手测 M-329-1~4
- 完成后停,等用户 build/debug → PR

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-329,环境 dev 3001)

- [ ] **M-329-1 处置留痕(新)**:建组 A(active)、B;2 item 挂 A;完成 A → 处置 1 进 B、1 回 Backlog → A 时间线两条 leave 行分别「→ B」「→ Backlog」;B 时间线 join 行「← 来自 A · 随组完成处置」
- [ ] **M-329-2 手工指派(新)**:Backlog item 挪进 C → C 时间线 join 行「手工指派」;再把 C 内 item 手工挪进 D → C leave「→ D」、D join「← 来自 C · 手工指派」
- [ ] **M-329-3 存量不炸(新)**:打开 V33/V32 等存量组时间线,旧行无后缀、页面不报错;新建 item 直挂 sprint → join 行无后缀
- [ ] **M-329-4 回归**:看板拉入自动挂 active 组 → join 行无后缀(非手工路径);退板 → leave 行「→ Backlog」;组详情派生字段(首末 item)与 metrics 页照旧

## ⑦ As-built(#303,2026-12-01 合并,main `396ccdd4`)

- **与 spec 的偏差 = 「实现修正」节两处,其余零偏差**:V77 四列(from/to 组 + added/removed_reason,String+CHECK 对齐 V72)/ `replaceMembership` reason 服务端按路径判定(applyDispositions → disposition;Controller PUT group-membership 与 S0 退板 → manual)/ 三处直写点不标注 / 时间线 member 行复用 from/to 为对端组名 + `reason` / GroupHistoryLog 后缀渲染。真值表、验收、非目标不变。
- **落码 = ②清单 11 文件**(迁移/Entities/Repositories/ItemGroupService/Controller/单测/集成测试/api.http/entities.puml/GroupHistoryLog.tsx/手测档);分支 `feat/YPJ-329-group-provenance` 6 commits(`df4f08d8` spec → `ef5cf3d6` 手测档),squash 合并。
- **验证**:agent `:api:test` 517/517、集成 `itemgroup.*` 58/58 + `metrics.*` 16/16(Testcontainers;V77 过 Flyway)、ktlintCheck/tsc/format;用户全量 `integrationTest` 绿 + dev 手测 M-329-1~4 全过(DEMO1107,含重开后再处置、存量组无误标「→ Backlog」)。
- **过程留痕**:两次假红已记 handoff 坐标(`--tests` 不带模块前缀;VS Code Java 扩展 Gradle daemon 并发 → jar 锁 + 陈旧测试类 `NoSuchMethodError`)。
- **品味决策**:看板拉入(board-membership 自动挂)按 spec 不标注,用户未另指。**顺带发现未立票**:GroupHistoryLog join/leave 两行共用 `key={r.objectId}`(同一 DB 行)→ React 重复 key 警告(0175 遗留)。
- **下游与挂账**:YPJ-330 消费本票四列写 item 活动归属行;YPJ-331 独立;父票 328 随 330/331 全 Done 而 Done(已移 In Progress)。prod 未迁 V76+V77,合并后首启连迁。
