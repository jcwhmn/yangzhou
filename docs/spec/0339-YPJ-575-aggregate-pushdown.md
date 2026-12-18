# 0339 — YPJ-575:聚合下推(time_entry SUM / history 时刻下推)+ /items 侧栏轻量投影

> 前置:报告 §7 D5 / §4.2。历史与工时随项目寿命无界增长,列表/看板每次全量拉。
> 语境:spec 0336(YPJ-571)已把 list() 改为 visible 裁剪后批量取;本票把其中两类批量取进一步下推 SQL。

## 1. 范围

1. `ItemService.list`(:515 起)的 `timeEntries.findByItemObjectIdIn` **全量拉行改 SQL SUM 聚合**(按 item 分组);
2. `historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc` **全量拉行改 SQL 下推**(详见 §2 D1——两时刻语义不等价,不可同为字面 DISTINCT ON);
3. `GET /api/projects/{key}/items` 加 **`view=nav` 轻量投影**(侧栏 layout.tsx 现拉全量 1006KB/552 项,只用 6 字段)。

## 2. 语义断言(实现前请人复核)

### D1:start/completed 时刻下推口径 ⚠️ 品味型决策,请拍板

- `completedAt` = `histories.lastOrNull { to in finalIds }?.createdAt` —— **可字面下推**:单条 `DISTINCT ON (item_object_id) … WHERE to_status IN (:finalIds) ORDER BY … created_at DESC, id DESC`,语义逐字等价。
- `startedAt` **不可字面下推**:LifecycleTimes.startedAt 是轮次逻辑(0262/YPJ-377 拍板:当前轮起点、回退待办后 null、`from` 缺失按前条 `to` 推断、fallback 首条 createdAt)。票面写的「DISTINCT ON 取首条 START」若按字面实现 = 语义变化(重开后退回首轮起点),**破坏 YPJ-377 既有拍板**。
- **建议(取与现有实现一致)**:`startedAt` 用 SQL 窗口复刻轮次:`lag(to_status) OVER (PARTITION BY item ORDER BY created_at, id)` 补 prevTo → `max(created_at) WHERE COALESCE(from_status, prev_to) IN (:start∪:final)` → 外层 CASE:末条 to∈start → NULL;origin 非空 → origin;否则首条 createdAt。一条 @Query 出 `(item_object_id, started_at)`。
- **备选(字面,语义变化)**:不做。若你接受重开语义退回首轮,实现更简单,但必须同步改 LifecycleTimes 与甘特口径(牵连大,不建议)。

### D2:time_entry SUM 口径

- 现口径(`TimeEntryService.minutesOf`):`minutes ?: Duration.between(startedAt, endedAt ?: now).toMinutes()`(进行中折算到 now,**截断取整**)。
- SQL:`SUM(COALESCE(minutes, FLOOR(EXTRACT(EPOCH FROM (COALESCE(ended_at, :now) - started_at)) / 60)::bigint))`,**传服务端同一 now(clock.instant())**,与内存口径逐字等价(截断语义一致)。
- 投影接口 `TimeMinutesByItem(itemObjectId, minutes)` 按仓内 LabelUsageCount 投影惯例;`started_at IS NULL AND minutes IS NULL` 脏行 SUM 记 0(Java 现状会 NPE,SQL 更稳,断言在此)。

### D3:view=nav 投影

- 新 `ItemNavDto(itemId, number, title, type, parentItemId, feasSignal)` —— 即 `web/app/p/[key]/layout.tsx:65 NavItem` 的 6 字段,其余消费方(DependencyAddForm/RelationsSection/useSubitems/overview 等)不受影响仍走全量端点。
- Controller 加 `@RequestParam(required=false) view`,仅 `view=nav` 走 `listNav`(1 次项目 item 查询 + 无批量表);其余参数缺省行为不变。**契约加法,不破坏存量**。

## 3. 设计落点

| # | 位置 | 改动 |
|---|---|---|
| 1 | `TimeEntryRepository` | 新 `@Query` GROUP BY SUM 投影(§D2) |
| 2 | `ItemStatusHistoryRepository` | 新 `@Query` completedAt(DISTINCT ON 末条 FINAL)与 startedAt(窗口轮次)两个投影查询(§D1) |
| 3 | `ItemService.list` | 三处批量取换投影;`LifecycleTimes` 保留为 get()/甘特出口不动 |
| 4 | `ItemController` + `ItemService.listNav` | view=nav 轻量投影 |
| 5 | `web/app/p/[key]/layout.tsx` | 改请求 `/api/projects/${key}/items?view=nav` |
| 6 | `backend/script/api.http` | 补 view=nav 手测段(改 REST API 必同步) |

索引:`item_status_history(item_object_id, created_at)`、`time_entry(item_object_id)` 预计已有(现批量 IN 查询同谓词);EXPLAIN 实测后不足再补(本票不加投机索引)。

## 4. 验证

- 单测:SUM 投影与 minutesOf 逐字等价(含 minutes null 折算、endedAt null 折算到 now);startedAt 窗口口径(回退待办 null/重开 origin/from null 推断)——以真库集成测为主(窗口 SQL 单测无意义)。
- 集成:ItemsApiTest 增「list totalMinutes/startedAt/completedAt 与旧口径一致」对照用例(同数据双算);view=nav 契约用例(6 字段,无 description/attributes)。
- 基线复测(manual):/items 响应体大小与耗时 vs 1006KB/1965ms;e2e 归 QA。

## 5. 开放决策

| # | 决策 | 建议 |
|---|---|---|
| D1 | startedAt:SQL 窗口复刻轮次(等价)vs 按票面字面首条 START(语义变化) | SQL 窗口复刻 |

## 6. As-built(2026-12-18 编码完成)

**D1 拍板(用户 2026-12-18)**:取 A —— SQL 窗口复刻轮次,严格等价既有 YPJ-377「当前轮起点」语义;字面首条 START 方案弃用。

落地与 spec §3 一致,偏差一处:

| # | 落点 | 实际 |
|---|---|---|
| 1 | `TimeEntryRepository.sumMinutesByItemIn(ids, now)` → `TimeMinutesByItem(itemObjectId, minutes)` | 同 spec D2;`now` 传 `clock.instant()`,与内存口径截断语义一致 |
| 2 | `ItemStatusHistoryRepository.completedAtByItemIn` / `startedAtByItemIn` | completedAt = DISTINCT ON 末条 FINAL;startedAt = 一条 CTE 查询(lag 补 eff_from + row_number/count 判末条) |
| 3 | `ItemService.list` 三处换投影;**`historiesByItem` 全量行拉取彻底移除** | 比 spec 更进一步:窗口 SQL 不再需要原始行,list 路径零 history 行传输 |
| 4 | `ItemService.listNav` + `ItemController` `view=nav` | `list()` 返回类型放宽为 `Any`(两 DTO 形状不同;OpenAPI 侧 `?view=nav` 未单列 schema,`api.http` 段已覆盖) |
| 5 | `layout.tsx` 侧栏请求加 `?view=nav` | 同 spec |
| 6 | `api.http` 补 `view=nav` 段(断言恰好 6 字段) | 同 spec |

验证:单测 `gradle build` 绿(含新投影回填/空投影分支);集成 `gradle integrationTest` 全量绿(新增 `ItemsApiTest.list` 双算对照 —— 进行中/已完成/停起点/重开回退待办四形态与 get() 旧口径逐字一致,`listNav` 6 字段契约 + 缺省全量不变);基线复测见 PR。

`LifecycleTimes` 未动(仍是 get()/甘特出口的唯一公式点),list 与 get() 的一致性靠集成对照用例守护。
