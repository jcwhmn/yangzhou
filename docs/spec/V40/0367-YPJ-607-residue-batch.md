# 0367 — YPJ-607 残留批:装配复用与批量化五项(Chrome 冷进 / 看板重排 / 工时 / 可行性 / 指标)

> 2026-12-20 立项(V40「最后一轮」,来源二轮 review §2-P1 残留)。五项相互独立,逐项 commit、逐项可验。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | 后端 5 文件 + Repositories.kt 派生查询若干;零端点形状变更、零契约变更 |
| **数据面** | 无迁移、无 schema 变更 |
| **行为语义** | 全部保持逐字节一致(仅 SQL 条数/行数变化);唯 §4.5 指标快照 TTL 是**新鲜度口径变化**,见开放决策 |
| **反向操作** | revert 对应 commit 即回退(逐项独立) |

## 1. 各项设计

### 1. listGroups 批量派生 completedAt(`ItemGroupService.kt:369-376`)

现状:有 completed 组时按 distinct type 逐类 `findByGroupTypeIdOrderByPosition`。改:`GroupStatusRepository` 加派生 `findByGroupTypeIdIn(groupTypeIds: Collection<Long>)`,一次取回后内存按 `groupTypeId` 分组,组内按 position 排序。FINAL 集合派生逻辑不变。

### 2. applyBoardOrder 复用一次装配(`ItemService.kt:450`)

现状:跨列重排循环内每列 `buildCtx(project, column)`——statusById/attrNames/memberMap/blockedSnapshot 全是项目级,列只是入参子集。改:循环外用 `valid` 全集(本次涉及的全部 item)buildCtx 一次,循环内复用;每列的 `findByProjectObjectIdAndStatusObjectId`(列成员本身各列不同)**保留**。blockedSnapshot 从「列子集」变「全集超集」,blockedIds/blockedBy 是按 item 查的 map/set,超集不改变判定。`move` 已是单列一次装配,不动。

### 3. WorkTimeEngine 按 items 批量预载(`WorkTimeEngine.kt:67-107`)

现状:`reconcileAll` 已预载 project/member/status(594),但每候选仍 5 查:timeEntries / gitRefs / activityEvents / histories / dismissals。改:五个仓库各加 `findByItemObjectIdIn(...)`,reconcileAll 一次预载成 `Map<UUID, List<...>>`,`reconcileItem` 私有签名加五个 map 参数(空 map = 单 item 直调路径回落逐查,行为不变);组内排序在内存对齐原 OrderBy 子句(`timeEntries` 按 startedAt desc、`activityEvents`/`histories` 按 createdAt asc)。候选 N 项 ≈ N×5+3 查 → **恒 8 查**。

### 4. FeasibilityService 两处(`FeasibilityService.kt:205/284`)

- `itemToDomain`:`projects.findAll().firstOrNull{...}` → `projects.findByObjectId(item.projectObjectId)`(全表扫 → 主键一行)。
- `recomputeWorkspace`:需求预加载从每项目一查 → 工作区全部 items 的 requirements 一次 `findByItemObjectIdIn`(先把全部 projectItems 取齐再查);每项目 item/status 查询保留(项目级语义 + 锁内一致性)。

### 5. Metrics 快照共用(`MetricsService.kt` + `Repositories.kt:884`)

现状:workload/flowTimes/cfd/aging/burndown/burnup/scope-change 等端点各自全量 `repo.items(key)`(3 处)/`repo.history(key)`(5 处);Flow/报表页一次挂载连打多个端点 = 同一批行反复装配。改:MetricsService 内加 Caffeine 快照缓存,**键 = objectId + responseVersionTuple(0362)**——任何写入换元组即失效,**零新鲜度窗口**(写后立读契约保持);lazy 字段未用到的查询不多付。

## 2. 术语

- **deep 项/快照**:无。TTL = 缓存条目过期秒数。

## 3. 现状实锤

| 位置 | 现状 |
|---|---|
| `ItemGroupService.kt:369-376` | completed 组按 distinct type 逐类查 groupStatuses |
| `ItemService.kt:450` | applyBoardOrder 每列一次 buildCtx(项目级查询重复) |
| `WorkTimeEngine.kt:67-107` | 每候选 5 查逐 item |
| `FeasibilityService.kt:284` | itemToDomain 每票全表 `projects.findAll()` |
| `MetricsService.kt` 7 端点 | items×3 + history×5 全量行各自加载 |

## 4. 用例矩阵(单测为主)

| 项 | 用例 |
|---|---|
| 1 | 多类型 completed 组:FINAL 集合派生与逐类版一致(类型无组状态行 → 空 FINAL 集,completedAt 不派生) |
| 2 | 跨列 applyBoardOrder:各列位次/ignored/applied 输出与改前一致(既有集成断言守住;单测补 ctx 复用不改变 currentSprint 判定) |
| 3 | 批量预载路径与单 item 回落路径产出相同工时;manual/ref/events 组内排序语义不变 |
| 4 | itemToDomain 编号仍 `${project.key}-${number}`(项目缺失回 `?`);recomputeWorkspace 输出不变 |
| 5 | 快照命中:同 key 二连打只查库一次;TTL 过期重查(fake clock) |

## 5. 验收标准

1. `gradle test` + `gradle integrationTest` 双绿(XML 口径);受影响端点既有断言不改一行全过。
2. web 不动;`e2e/gantt.spec.ts`(WorkTime/Feasibility 语义)归 QA。
3. 每项独立 commit,消息带 YPJ-607 + 小项号。

## 6. 开放决策清单(请人复核)

1. ~~§1.5 TTL=15s 新鲜度口径~~ **已解决(As-built 改版)**:首版 TTL 被集成用例证伪(「写后立读」是既有契约,改动落入 MetricsApiTest 红)→ 改版本元组键,零口径变化,无开放决策。
2. §1.4 recomputeWorkspace 只批量化 requirements 一次预载;跨项目 item/status 全量批量化涉及锁内一致性,本轮不做(收益小、风险大)。

## 8. As-built(2026-12-20 交付时回填)

- §1.1 批量取回:`types.findByProjectObjectIdOrderByCreatedAt` 一次 + `groupStatuses.findByGroupTypeIdIn` 一次(替代逐类两查×N);单测两条(改前用例适配 + 多类型隔离新用例)。
- §1.2 buildCtx 复用:列成员查询保留,项目级装配一次;既有单测 20/20 绿(含跨列场景)。
- §1.3 五类行批量 IN + `batch` 显式标志(弃 withDefault:语义不透明,单路径回退走逐查);单测补「批量路径逐查 0 次」断言 + stubCommon 双桩两路径等价。
- §1.4 **部分交付**:`itemToDomain` 主键一行 ✓;`recomputeWorkspace` 的 requirements 跨项目批量预载**放弃**——需求查询在 project 行锁内,预取即「锁外读」,并发变更下会用陈旧 items 落账 signal(YPJ-242/YPJ-10 的锁序纪律优先),收益小风险实,不破例。
- §1.5 快照(改版):键 = `objectId:responseVersionTuple`(0362 版本元组,任何写换键)→ 共享与写后立读两全;lazy 字段按需装配;单测「同 key 二连打只查一次 + 未用查询 0 次」。初版 TTL=15s 被 MetricsApiTest 的「写后立读」用例打回,当场改版。

## 9. As-built 二次修订(2026-12-22 手测打回,用户拍板「推荐 A」)

- 手测实锤:c70e88da 版 metrics 三端点单调用语句数 +2~+3,不达票面「语句数不增」——增量 = `snapshot()` 每次 `projects.findByKey` 直查 + 每次算 `responseVersionTuple`(约 30 子查询,最贵一条)。
- **契约变化(显要标注)**:快照键改只用 `objectId` + `expireAfterWrite(30s)`;project 行改走 `LookupCache.projectByKey`(574/603 写逐出 + TTL 兼底)。**「写后立读」契约放弃**:metrics 读在写入后 30s 内可能陈旧;报表低频,可接受。MetricsApiTest 两例「写后读」用例改为「写前于首次读」重排,数值断言不变。
- `requireProject`/typeNames 同改走 LookupCache;`ProjectRepository` 依赖从 MetricsService 移除。
