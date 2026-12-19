# spec 0354 — YPJ-592 TimeEntryService 日期下推 + 通知排序查询改写

> 来源:`docs/planning/2026-12-19-数据库读取审计.md` §2-#4、§3、§4;`docs/planning/2026-12-19-性能优化review.md` §4-P1 9。

## 1. 目的与范围

两处读路径查询下推 SQL,消除全量加载 + 内存过滤:

1. `TimeEntryService.summary` / `report`:原先 `findByItemObjectIdIn` 加载项目全部 time_entry,再内存按 `from/to` 过滤 → 新增 repository `@Query` 把 `started_at` 区间条件下推(区间可选)。
2. `NotificationRepository.findLatestForRecipient`:按 `(read_at IS NULL) DESC` 表达式排序,现有索引(V108 `idx_notification_recipient_created`)无法匹配 → 改写为未读/已读两段 `UNION ALL`(各走索引取前 50)再外层排序 `LIMIT 50`;并补部分索引 `idx_notification_recipient_unread (recipient_member_object_id, created_at DESC) WHERE read_at IS NULL`(V111,新迁移,V109/V110 不可再改)。

## 2. 数据语义与等价性

### 2.1 时间区间口径(不变)

`from/to` 为 ISO-8601 闭区间,锚 = `startedAt`;原内存过滤为:

```kotlin
(from == null || !startedAt.isBefore(from)) && (to == null || !startedAt.isAfter(to))
```

即 SQL 等价:`(:from IS NULL OR t.started_at >= :from) AND (:to IS NULL OR t.started_at <= :to)`。
`summary` 无 from/to 参数(全量),不改查询,只保持现状。

### 2.2 通知排序语义(逐字等价 YPJ-576 口径)

「未读在前 → 同组内 created_at 新→旧 → id 新→旧」,`LIMIT 50` 不变。改写后:

```sql
SELECT * FROM (
  (SELECT * FROM notification
    WHERE recipient_member_object_id = :id AND read_at IS NULL
    ORDER BY created_at DESC, id DESC LIMIT 50)
  UNION ALL
  (SELECT * FROM notification
    WHERE recipient_member_object_id = :id AND read_at IS NOT NULL
    ORDER BY created_at DESC, id DESC LIMIT 50)
) t
ORDER BY (read_at IS NULL) DESC, created_at DESC, id DESC
LIMIT 50
```

两段各取前 50 已足够:外层最终只取 50,任一段贡献不可能超过 50。已读段走 V108 索引 `(recipient, created_at desc)`;未读段走 V111 部分索引。

## 3. 分支真值表

| 场景 | 改前 | 改后 | 断言 |
|---|---|---|---|
| report 无 from/to | 全量加载 | 查询区间条件全空 → 同全量 | 数值一致 |
| report 跨月区间 | 内存过滤 | SQL 区间过滤 | 边界条目(from 当日 00:00 / to 当日)计入,一致 |
| report 区间内无记录 | 空列表 | 空列表 | byMember/byType/byDay 均空 |
| 通知全未读 | 表达式排序 | 未读段取全部前 50,已读段空 | 顺序一致 |
| 通知未读 < 50 | 同上 | 未读段全取 + 已读段补足 | 未读在前、各自新→旧 |
| 通知全已读 | 同上 | 已读段前 50 | 顺序一致 |

## 4. 不做

- 不改时间页前端与报表口径;不动 `readAll`;不建 `summary` 的日期参数。

## 5. 验收标准

- 单测:report 时间过滤边界(跨月含边界条目 / 区间内无记录)两例;通知排序「未读在前 + 组内新→旧、已读补足」一例。
- `gradle build`(ktlint + 覆盖率)+ `integrationTest` 绿。
- api.http:time summary/report 同一 from/to 下数值与改前一致;notifications 200、未读在前、条数 ≤ 50。

## 6. As-built

1. **空集合短路(实现期发现)**:`@Query` 的 `IN (:itemObjectIds)` 在空集合时生成 `IN ()` → Postgres 语法错 500(集成测试 `空项目三空数组` 实锤)。service 侧 `itemIds.isEmpty()` 直接返回空列表;派生查询有此能力、`@Query` 没有,以后写下推 `IN` 一律带短路。
2. **V111 未读部分索引**按计划落地(`idx_notification_recipient_unread`),未读段 EXPLAIN 走它、已读段走 V108。
3. **单测调整**:`ReportServiceCall` 三例改为断言「区间参数逐字下推给仓库」(null/null 与跨月边界)+「区间内无记录三空」;原「内存过滤」断言随实现废弃。
4. 验证:`api:test` 绿;`gradle build` 绿(ktlint + 覆盖率);`integrationTest` **619 tests / 0 fail**(12m10s)。
