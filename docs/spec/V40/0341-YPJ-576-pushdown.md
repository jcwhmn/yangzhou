# Spec 0341 — YPJ-576 性能 P1-2:搜索可见性条件下推 + 通知列表 SQL 下推

> 来源:YPJ-576(V40,父票 YPJ-578;报告 §7 D10/D11)。**与 YPJ-566 的关系**:566 已 Done(PR #516,`108251a0`),其排序语义在本票 SQL 化时**原样保留**(见 §3.2),不存在撞车。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | `GET /api/search`、`GET /api/notifications` 两端点内部实现替换;**响应形状、排序语义零变化** |
| 数据面 | 零迁移(V108 已备好 trigram/复合索引,本票是它的消费者);只改 repository @Query |
| 正确性红线 | ①搜索:可见条件下推后 **LIMIT 50 在过滤后生效**(修复先全局 50 再内存过滤导致不足 50);②通知:排序键 = `(read_at IS NULL) DESC, created_at DESC, id DESC`,与 566 应用层逐字等价 |
| 回退 | revert 两个 repository 方法签名/SQL 即回退;无数据损失 |

## 1. 需求

### 1.1 范围

1. 搜索:`SearchRepository.search` 加 `AND i.project_object_id = ANY(:visible)`,可见集由 `ProjectGuard.visibleProjectObjectIds()` 传入;`SearchService` 删内存 filter。
2. 通知列表:`findByRecipientMemberObjectId` → 带 ORDER BY/LIMIT 的定向查询;`projects.findByObjectId` N+1 → 按 distinct projectId 一次批量查。
3. 排序/分页语义与现状逐字等价(见 §4 真值表)。

### 1.2 非目标

- 不改搜索匹配算法(ILIKE + V108 trigram 索引已是加速器)。
- 不做通知分页(cursor/offset 均不做,LIMIT 50 语义不变)。
- 不动 item/actor/status 的批量装配(itemMap/actorMap/statusCache 已是批量)。

## 2. 现状实锤(改前)

| 项 | 现状 | 位置 |
|---|---|---|
| 搜索可见性 | `visible == null \|\| it.projectObjectId in visible` **在 SQL LIMIT 50 之后**内存过滤;可见项目少时返回不足 50 | `SearchService.kt:24-26` |
| 搜索 SQL | `WHERE (4 个 ILIKE …) AND i.deleted_at IS NULL ORDER BY p.key, i.number LIMIT 50`,**无 project 条件** | `Repositories.kt:850-862` |
| 通知读取 | `findByRecipientMemberObjectId(meId)` 全量拉内存 → `sortedWith(compareByDescending{readAt==null}.thenByDescending{createdAt}.thenByDescending{id})` → `take(50)` | `NotificationService.kt:211-218` |
| 通知 N+1 | `rows.map { projects.findByObjectId(item.projectObjectId) }` — 每行一次 project 查询 | `NotificationService.kt:226` |
| 566 语义 | 未读在前 → createdAt 降序 → **id 降序兜底**(id 是内部自增,与 createdAt 同向;随机 UUID objectId **不参与**) | 同上 + spec 0336 |
| V108 索引 | `idx_notification_recipient_created (recipient_member_object_id, created_at desc)` 已就位;trigram ×3 已就位 | `V108__perf_indexes.sql` |
| visibleProjectObjectIds | 返回 `null` = 全可见(lead/admin)或集合 | `ProjectGuard.kt` |

## 3. 详细设计

### 3.1 搜索下推

```kotlin
// SearchRepository
fun search(q: String, visible: Array<UUID>): List<SearchHitRow>
// SQL 追加:AND (:anyVisible OR i.project_object_id = ANY(:visible))
//   —— null(全可见)由 service 侧决定:visible==null 时不传条件,走原 SQL(两方法或 one optional param)
```

取**双方法**方案:`search(q)`(全可见,原样)+ `searchVisible(q, visible)`(带 `AND i.project_object_id = ANY(:visible)`),service 一处分支。SQL 零重复风险接受(两查询 ORDER BY/LIMIT 相同);可选合并用 `:allVisible boolean`,倾向双方法(可读、可各自 EXPLAIN)。

`SearchService` 改为:

```kotlin
val rows = when (visible) {
    null -> searchRepo.search(pattern)
    else -> searchRepo.searchVisible(pattern, visible.toTypedArray())
}
```

### 3.2 通知下推(566 语义 SQL 化)

```sql
SELECT * FROM notification
WHERE recipient_member_object_id = :recipientId
ORDER BY (read_at IS NULL) DESC, created_at DESC, id DESC
LIMIT 50
```

- `(read_at IS NULL) DESC` = 未读在前;`created_at DESC` 与 566 一致;`id DESC` 兜底与 566 一致(内部自增 id,非随机 objectId)。
- 命中 V108 `idx_notification_recipient_created` 前缀(created_at desc 同向);`(read_at IS NULL)` 排序键需对 50 行窗口排序,索引后仍需小顶堆/排序步,50 行成本可忽略(如 EXPLAIN 显示放大,后续可加 `(recipient, read_at, created_at)` 变体,不在本票)。
- N+1 修复:`val projectMap = projects.findAllByObjectIdIn(rows.map { it.itemObjectId→projectId }.distinct())`… 实为经 item 的 projectObjectId 集合,一次 `findAllByObjectIdIn` 后 map 查;`project?.key ?: "?"` 容错保留。

### 3.3 service 层形状

- `NotificationService.list()`:`rows` 来源换 repo 定向查询,删内存 sort/take;后续装配(itemMap/actorMap/statusCache)不动。
- `readAt == null` 布尔改由 SQL 已排序的行直接映射(行内判断保留,零行为差)。

## 4. 分支真值表(语义等价)

| 场景 | 改前 | 改后 |
|---|---|---|
| 全可见账号搜「常用词」 | SQL 全量取 50 → 全保留 | 同 SQL,结果一致 |
| 只可见 1 个项目,该项目命中 >50 | 全局 50 中可能只剩几条可见 | 过滤后取 50,**条数恢复完整**(本票核心修复) |
| 通知 1000 条,50 未读 | 内存排序取 50 = 最新未读 50 | SQL 同序同 50 |
| 通知同 createdAt 秒级并列 | id 降序兜底 | 同(ORDER BY id DESC) |
| 通知第 51 条起 | 不返回 | 不返回(LIMIT 50 不变) |
| 读信后刷新 | 该条沉到未读组之后 | 同(read_at 非空即沉底,组内仍 created_at 降序) |

## 5. 验收标准 / 测试

- **集成(搜索)**:账号只可见项目 A,B 中有 30 条命中 A 有 30 条命中 → 返回 50(改前 <50);B 独有命中不出现;全可见账号结果与改前一致。
- **集成(通知)**:造「50 未读 + 50 已读」→ 返回最新未读 50;标记 1 条已读 → 沉底;同 createdAt 并列按 id 降序(集成里用两次快速写入验证组序即可,不较真时钟)。
- **单元**:SearchService 分支(visible null vs 集合)。
- **回归**:build + integrationTest 全量绿;e2e dashboard 票面已列。
- **实测(手测)**:/api/notifications 耗时对比报告 §8 基线 279ms;EXPLAIN 确认通知查询走 idx_notification_recipient_created、搜索走 trigram。

## 6. 手工测试用例(供 QA/manual)

- [ ] 用只可见少量项目的账号搜索高频词,返回条数完整(≤50 且把可见项目命中收满)
- [ ] /api/notifications 耗时对比报告 §8 基线 279ms,记录数值
- [ ] 通知列表顺序:未读在前、组内时间倒序;读一条后它沉底
- [ ] 全局搜索结果与改前一致(全可见账号)
- [ ] 甘特/看板回归正常(不涉本票,防装配回归)

## 7. 开放决策清单(需用户拍板)

| # | 问题 | 候选 | 建议 |
|---|---|---|---|
| **D1** | 搜索下推 SQL 形态 | ①双方法(search / searchVisible)②单方法 + `:allVisible` 开关参数 | **①**——两条 SQL 各自可读可 EXPLAIN;开关参数把分支藏进 SQL 字符串,维护差 |
| **D2** | 通知排序索引是否再加变体 | ①只用 V108 现索引 ②加 `(recipient, read_at, created_at)` 变体 | **①**——50 行窗口排序成本可忽略;先 EXPLAIN 取证,放大再立票 |
| **D3** | project N+1 修复方式 | ①`findAllByObjectIdIn` 批量 ②JOIN 进主查询 | **①**——装配层已有 itemMap/actorMap 同款惯例;JOIN 会让主查询返回宽行,拆散单一职责 |

其余为设计细节,已按上表定:双方法、LIMIT 50 不变、排序键与 566 逐字等价、statusCache 不动。

## 8. As-built

- `SearchRepository.searchVisible(q, visible)`(新);`SearchService.search` 改三分支:全可见走原 `search`、可见集空直接空结果(不查库)、其余走 `searchVisible`。可见条件下推后 LIMIT 50 在过滤之后生效。
- `NotificationRepository.findLatestForRecipient(recipientId)`(新):`ORDER BY (read_at IS NULL) DESC, created_at DESC, id DESC LIMIT 50` —— 与 YPJ-566 应用层排序逐字等价。
- `NotificationService.list()`:删内存 `sortedWith/take(50)`;project 装配改 `findAllByObjectIdIn(distinct projectIds)` 批量(原每行一次 N+1);另接 YPJ-574 的 status 缓存(合流时按两边都保留解冲突)。
- 与 YPJ-574 的合流:574 给 NotificationService 注入 `lookupCache` 并改 status 读缓存,576 改 project 批量 —— rebase 时两处都保留。
- 测试:`PushdownApiTest`(集成 2 例)双项目 × 30 命中验证「可见侧收满 30 且不可见侧零命中」、通知「未读在前 + 读中间那条沉底(n3,n1,n2)」;单测删 3 例纯排序断言(排序已入 SQL,由集成覆盖),保留/新增装配断言(空结果短路、projectKey/actor 缺失容错)。
- 验证(2026-12-19):`gradle build`(含覆盖率门禁 branches ≥0.85)绿;`gradle :api:integrationTest` 全量绿(12m08s,重定基到含 573/574 的 main 后)。
- 未做:EXPLAIN 取证(手测环境)——搜索应命中 `idx_item_title_trgm`(V108),通知应命中 `idx_notification_recipient_created`。

## 9. 验证清单

- [ ] manual test:用只可见少量项目的账号搜索高频词,确认返回条数完整(≤50 且把可见项目命中收满)
- [ ] manual test:/api/notifications 耗时对比报告 §8 基线 279ms,记录数值
- [ ] manual test:通知列表顺序:未读在前、组内时间倒序;读一条后它沉底
- [ ] api.http:backend/script/api.http 回归(本票未改端点形状,只做既有段全量回归)
- [ ] e2e:web/e2e/dashboard.spec.ts
