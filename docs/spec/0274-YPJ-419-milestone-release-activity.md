# spec 0274 — YPJ-419 item 活动日志二期:Release / 里程碑留痕

> 来源:YPJ-388 拆出(2026-12-10 用户拍板拆三票:388 主体 / 418 清单依赖 / 419 Release 里程碑),挂在容器票 YPJ-420 下。
> 台账单一真相源:`docs/architecture/events-item-activity.md`(§三 kind 清单 / §四 缺口 8 / §五 拍板 I2)。本票同步 §三、§四。
> 范围守住 388/418 的边界:**只补留痕,不动挂接语义**(release 不变量 0133、milestone gate 站、甘特泳道全不动)。

## 影响面清单(五列)

| 面 | 答案 |
|---|---|
| 入口 | `PUT /api/projects/{key}/milestones/{milestoneId}/items`(全量替换,里程碑侧)、`PUT /api/items/{itemId}/release-membership`(单条挂/摘,item 侧)。人生在 Web 里程碑管理页与 item 详情 Release 选择器,走同一端点。 |
| 数据面 | 只写 `item_activity`;迁移 **V93** 扩 `ck_item_activity_kind` 白名单 26 → 28,不建表不加列,无回填。`milestone_item`/`release_item`/`release_item_history` 语义不动(已有的 release 侧 history **不替代**本票活动流,两条各管一层:release 管理页看挂接史,item 详情看活动)。 |
| 视图 | item 详情「活动」页签新增 2 类行(通用 old→new 渲染);甘特泳道/里程碑管理页/release 管理页不变。 |
| 可观测面 | 2 个新 kind + `activityLabel` 2 键;不进组时间线、不发通知。 |
| 反向操作 | 摘除各一行(old 有名,new=null);**不做撤销**;release 终态(`released`)不可挂接 → 无行;里程碑全量替换 = **按差集逐 item 写行**(同集合重放零行);release 删除受「有成员拒删」约束(0133),无级联行。 |

## ① 需求

### 范围

1. `milestone_changed`:item 被加入里程碑 → old=null,new=里程碑名;被移出 → old=里程碑名,new=null。**一行一个 item**(批量替换按差集展开)。
2. `release_changed`:item 挂上 release → old=原 release 名(null=本来没挂),new=新 release 名;摘除 → old=release 名,new=null。
3. 迁移 V93 扩 2 kind;`activityLabel` 加 2 键中文(「里程碑变更」/「发布变更」,与甘特 scope 选择器同词);台账 §三/§四 同步。
4. actor = 当前登录成员(与 388/418 同口径);同事务。

### 非目标(写清为什么)

- 不记里程碑/Release **自身**的字段变更(name/targetDate/status):那是里程碑实体的编辑,不是 item 的编辑动作;本票只在 item 活动页签留痕。
- 不记 release `released` 冻结、里程碑 gate 站判定变化:派生视图,非编辑动作。
- 不合并 `release_item_history`:那张表是 release 维度(管理页按 release 看谁挂过),`item_activity` 是 item 维度(详情页看这张票经历了什么)。两处各写一行是**有意为之**,不抽公共表。
- 不补"批量替换时的单行汇总"(如「里程碑 M 增 3 减 1」):item 活动页签是 per-item 视角,汇总行挂在哪个 item 上都说不通。

## ② 详细设计(代码级)

### 2.1 迁移 `V93__item_activity_milestone_release.sql`

照 V78/V81/V83/V91/V92 惯例只扩白名单(26 → 28):

```sql
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in (...V92 全部 26 个...,
                    'milestone_changed', 'release_changed'));
```

无新表 → `AbstractApiTest.cleanDatabase()` 清单不动;`entities.puml` 不画 CHECK,不动。

### 2.2 `MilestoneService.setGateItems`(`MilestoneService.kt:311`)

现状:先 `deleteByMilestoneObjectId(m.objectId)` 全删,再逐条 save —— 全量替换,无差集。改为**先算差集**,同一事务内写活动:

```kotlin
val oldIds = milestoneItems.findByMilestoneObjectId(m.objectId).map { it.itemObjectId }.toSet()
val added = ids - oldIds        // 新增挂接
val removed = oldIds - ids      // 解除挂接
...原有 delete + save...
added.forEach   { activityLogger.log(it, "milestone_changed", null, m.name, actor) }
removed.forEach { activityLogger.log(it, "milestone_changed", m.name, null, actor) }
```

- `added`/`removed` 是 Set 差集,**同集合重放零行**(幂等,与现端点"全量替换但语义幂等"一致)。
- 新增注入:`ItemActivityLogger`(`yangzhou.api.business.item`)、`MemberService`。两者无环(ItemService → MilestoneService? 无此依赖)。
- `m.name` 改动会被历史行"冻在写入时刻",与 `parent_changed` 存编号同款取舍。

### 2.3 `ReleaseService.setMembership`(`ReleaseService.kt:238`)

| 位置 | 改动 |
|---|---|
| 摘除分支(`request.releaseId == null`) | 逐条 `releaseItems.delete(it.first)` 后,补 `activityLogger.log(item.objectId!!, "release_changed", it.second.name, null, actor)`(**只对 planned 行走留痕**,released 历史行本就不删、也不留行) |
| 挂接分支(成功 save 后) | `val from = current.firstOrNull()` 不适用(不变量保证无并列)→ `log(item.objectId!!, "release_changed", null, target.name, actor)`;**幂等早退分支**(已挂同一 release)不留行 |
| `recordHistory` | 不动(0135 的 release 维度史) |

- 先摘后挂换 release 时产生**两行**(old→null,再由 null→new)? 不:换挂必须"先摘后再挂"是两次请求(不变量 0133 拒并列),自然是两行,语义正确。
- 新增注入:`ItemActivityLogger`、`MemberService`(现已有 `memberService` → `val actor` 在摘除分支已取;挂接分支复用)。
- actor 允许为空(现 `memberService.current().objectId` 非空;若将来后台调用,按 387 `recordTransition` 显式传)。

### 2.4 前端 `web/app/p/[key]/i/[itemId]/types.ts`

```ts
milestone_changed: "里程碑变更", // new = 里程碑名(加入);old = 里程碑名(移出)
release_changed: "发布变更",     // new = 发布名(挂上);old = 发布名(摘除)
```

ActivityTab 通用 old→new 渲染,零组件改动。

### 2.5 真值表(动作 × 写入)

| # | 动作 | 写入行 | old | new |
|---|---|---|---|---|
| T1 | 里程碑 M 全量设为 [A,B](原本空) | 2 × `milestone_changed`(A、B 上) | null | M 名 |
| T2 | 同集合重放(再设 [A,B]) | **0 行** | — | — |
| T3 | 改为 [B,C] | A/C 各 1 行:A 删、C 加;B 无行 | A: M 名 → null / C: null → M 名 | |
| T4 | item X 挂 release R | 1 × `release_changed`(X 上) | null | R 名 |
| T5 | 同 release 重挂(幂等早退) | 0 行 | — | — |
| T6 | X 摘除 release | 1 × `release_changed` | R 名 | null |
| T7 | X 已属 planned R1,再挂 R2 | 409(**先摘后再挂**)→ 0 行 | — | — |
| T8 | 挂已 `released` 的 R | 409 → 0 行 | — | — |
| T9 | 里程碑被删(有挂接) | 无行(挂接行随删,不写活动) | — | — |

### 2.6 测试矩阵

| 用例 | 断言 |
|---|---|
| M1 集成:里程碑全量加两项 | 两 item 各 1 行 `milestone_changed`,new = 里程碑名 |
| M2 集成:同集合重放 | 活动行数不变 |
| M3 集成:差集(删 A 加 C) | A 一行(old=M 名),C 一行(new=M 名),B 无行 |
| M4 集成:release 挂 | X 一行,new = R 名 |
| M5 集成:release 摘 | X 一行,old = R 名 |
| M6 集成:release 幂等/409 路径 | 行数不变 |
| U1 前端:`activityLabel` 2 键 | `ActivityTab.test` AT3 追加 2 行断言 |
| U2 CHECK 白名单 | 同 0273:**不单测**(禁 JDBC 直插),由 M1/M4 隐式覆盖 |

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-11-YPJ-419.md`(front matter 必填):

1. 里程碑管理页把 item A 加入里程碑 M → A 活动页签「里程碑变更: → M」。
2. 同页保存(集合未变)→ 活动页签无新行。
3. 把 A 移出、B 加入 → A「里程碑变更: M → 」,B「里程碑变更: → M」。
4. item 详情 Release 选择器挂 release R → 「发布变更: → R」。
5. 摘除 → 「发布变更: R → 」。
6. 中文标签齐全,不露英文 kind。
7. `backend/script/api.http` 对应段可复跑(新增 419 段)。

## 风险

- 里程碑名/release 名可改:活动行冻住写入时刻的名字,改名后旧行仍显示旧名(与 parent_changed 存编号同类取舍;要改需另票做 id→名解析)。
- 批量替换差集在**同事务**内计算:并发两次替换可能互看旧值(现端点本身也是全量覆盖语义,一致性不比现状差)。
- 甘特 release/milestone 泳道读 `milestone_item`/`release_item`,本票零影响。
## As-built(2026-12-11)

落地与 §② 一致,偏差一处:

| 文件 | 改动 |
|---|---|
| `persistence/.../V93__item_activity_milestone_release.sql` | 白名单 26 → 28(§2.1 原文照落) |
| `api/.../business/milestone/MilestoneService.kt` | 构造器加 `activityLogger`/`memberService`;`setGateItems` 删前先取 `oldIds`,替换后按差集两轮 log |
| `api/.../business/release/ReleaseService.kt` | 构造器加 `activityLogger`;摘除分支逐条 log(released 历史行不碰不留行),挂接成功 log;幂等/409 路径早退零行 |
| `web/.../i/[itemId]/types.ts` | `activityLabel` 加 2 键(「里程碑变更」/「发布变更」) |
| `backend/script/api.http` | 补 419 段(里程碑加入/重放零行/移出 + release 留痕断言) |
| `docs/architecture/events-item-activity.md` | §三 26 → 28 行、§四 缺口 7 置 ✅ |

测试落地:

| 用例 | 位置 |
|---|---|
| M1/M2/M3(里程碑差集 + 幂等) | `activity/ActivityMilestoneReleaseApiTest` 第 1 例 |
| M4/M5/M6 + T7 409(release) | 同文件第 2 例 |
| U1(2 键标签) | `ActivityTab.test.tsx` AT3 增 2 行 |
| U2(CHECK 白名单直插) | **不做**,同 0273:禁 JDBC client;由 M1/M4 的插入路径隐式覆盖 |
| 单测 | `MilestoneServiceUnitTest`/`ReleaseServiceUnitTest` 仅补两个 mock 入参(现有分支未变) |
