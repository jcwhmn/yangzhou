# 0354 — YPJ-591 甘特读路径:单快照装配 / 历史与工时下推 / 轻量 board ids / metrics 单组

> 编号说明:`node script/spec-next.mjs` 回 **0353**,但 0353 已被老二在**未推送**的 `yangzhou-wt-590`(`docs/spec/0353-YPJ-590-batch-n-plus-one.md`)占用,远程扫不到。本票取 **0354**。
> 生成方式:本 spec = 本分支**第一个 commit**(硬门 4)。

## 0. 影响面清单

| # | 文件 | 改动 | 来源 |
|---|---|---|---|
| 1 | `backend/api/.../project/ProjectService.kt` | `gantt()` 单快照装配 + 历史/工时下推 + `@Transactional(readOnly)` | 票面 1/2/4 |
| 2 | `backend/api/.../dependency/DependencyService.kt` | 抽纯函数快照:一次依赖行 → `blocked` + `anchors` | 票面 2 |
| 3 | `backend/api/.../itemgroup/ItemGroupService.kt` | `boardItemObjectIds` 轻量实现(不再组装 board DTO) | 票面 1 |
| 4 | `backend/api/.../metrics/MetricsService.kt` | `findGroup` 单组下推 + 读方法 `@Transactional(readOnly)` | 票面 3/4 |
| 5 | `backend/persistence/.../Repositories.kt` | **+1** 条 `MetricsRepository.group(key, groupObjectId)` | 票面 3 |
| 6 | `backend/script/api.http` | gantt / metrics 片段补注释(端点形状不变,仅记录快照口径) | 硬约束(REST 变更同步) |
| 7 | `backend/api/src/test/...` 同名单测 + `GanttApiTest`/`MetricsApiTest` | 等价断言(§5) | 门禁 |

## 1. 目的与范围

把 `GET /api/projects/{key}/gantt`(默认 `scope=board`)的 SQL 条数从**随项目规模/active 组数增长**压到**与该两者无关的常数**,且**输出逐字段不变**。

范围 = 票面四项:① 轻量 `boardItemObjectIds`;② 甘特一次装配快照 + 历史/工时按 `keep` 下推;③ `MetricsService.findGroup` 单组下推;④ 本票触及的读方法补只读事务。

## 2. 术语

- **快照**:`(all items, statusById, dependencies 行)` 三件只取一次的读结果;下游函数只吃快照、不再自己查库。
- **keep**:`resolveScope` 命中集 ∪ 后代 ∪ 祖先链(spec 0141)——甘特唯一真正消费的行集。
- **下推**:把「全项目取回 + 内存求和/筛选」换成「带 id 集的 SQL 聚合/批量取」。

## 3. 现状实锤(2026-12-19,main `8dd9841b`)

1. `ProjectService.gantt()`(`:354-485`,无 `@Transactional`):同一方法里两次重复加载 items/statuses——
   - `dependencyService.blockedItemObjectIds()`(`DependencyService.kt:170-175`)自己查 `projects + items + statuses + dependencies` 四张;
   - `dependencyService.predecessorAnchors()`(`:178-189`)再查 `items + dependencies` 两张;
   - 而 `gantt` 手上的 `all`(`:361`)与 `statusById`(`:366`)就是这两份的前半。
2. `historyRepo.forProject(projectId)`(`:372`)取**全项目**状态史,实际只被 `histories[item.objectId]`(`:443/:451/:467`)按 keep 消费。
3. `timeEntries.findByItemObjectIdIn(keep)`(`:408-411`)拉全量工时行,在内存里 `sumOf(minutes ?: 区间折算)`。
   **YPJ-575(spec 0339 D2)已把这些下推落到 `Repositories.kt`,本票只欠接线**:
   - `TimeEntryRepository.sumMinutesByItemIn(ids, now)`(`:466-474`,口径 = `TimeEntryService.minutesOf`);
   - `ItemStatusHistoryRepository.findByItemObjectIdInOrderByCreatedAtAscIdAsc(ids)`(`:123`)。
   (`startedAtByItemIn`/`completedAtByItemIn` 仅适用于「只要首末时刻」的端点;甘特还要 `prevSegments` 全行,故用批量全行,不追 DISTINCT ON。)
4. `boardItemObjectIds`(`ItemGroupService.kt:1100`)= `board(key).items.map { itemId }`:为拿 id 组装整套看板 DTO(含 `itemService.list` 全量装配)。而 `board()` 自己真正需要的三件(`:1083-1093`)是 active 组、组员行、`itemRepo.findActiveObjectIdsIn` 投影。
5. `MetricsService.findGroup`(`:653-656`)用 `repo.groups(key, null)` 拉**全项目**组再 `find` —— 被 `burndown`/`burnup`/`scopeChange`/`sprintData`/`memberItemObjectIds` 五处单 sprint 端点共用,每组一次全量。
6. 票面「`:490,516` 按 sprint 循环每组再查 `memberHistory`」**不成立(实测)**:`MetricsService` 内**没有**按 sprint 循环查 `memberHistory` 的调用点——`:490`/`:516` 各自是 `burnup`/`scopeChange` 的**单 sprint** 端点;多 sprint 的 `velocity()`(`:577-595`)已用 `repo.groupMembers(key)` 一次批量 + 内存分组;`workload()`(`:267-321`)不碰 `memberHistory`。→ **本票不为这条假设新增 `findByGroupObjectIdIn`,票面口径按实测更正**(见 §8)。

## 4. 切片设计(按合并顺序,每片自成一绿点)

### A(依赖单快照 → 甘特不再重复加载)

`DependencyService` 把纯计算从查询里剥出来(现有 `blockedSnapshot(projectKey, projectItems, statusById)` 已是纯的,缺 anchors 侧):

```kotlin
data class DependencySnapshot(val blockedIds: Set<UUID>, val anchors: Map<UUID, LocalDateTime>)

/** 一次依赖行 → blocked + 锚点(纯函数;调用方自带 items/statusById/依赖行)。 */
fun snapshot(projectKey: String, projectItems: List<Item>, statusById: Map<UUID, Status>, depRows: List<ItemDependency>): DependencySnapshot
```

`blockedItemObjectIds`/`predecessorAnchors`/`blockedByMap` 改为「查一遍 → 调 `snapshot`」的薄壳(行为不变);`gantt()` 改为自己取一次 `depRows`(新增注入 `ItemDependencyRepository`)后调 `snapshot`,删掉那两次重复查。

### B(历史与工时按 keep 下推)

`gantt()` 内把 `keep` 的计算**提前**到 scope 之后(它只依赖 items/scope,不依赖 history),然后:

- `histories = historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(keep).groupBy { itemObjectId }`(替换 `forProject`);
- `minutesByItem = timeEntries.sumMinutesByItemIn(keep, Instant.now()).associate { it.itemId to it.minutes }`(替换全量行求和)。

`now` 有两处口径:`LocalDateTime.now()`(日期比较,维持不动)与聚合用的 `Instant`(575 口径,新取一次)。**两句都保留现状语义,不合并**。

### C(轻量 `boardItemObjectIds`)

```kotlin
fun boardItemObjectIds(key: String): Set<UUID> {
    val p = project(key); val l1 = level1Key(p.objectId!!)
    val active = groups.findByProjectObjectIdOrderByCreatedAt(p.objectId!!).filter { it.type == l1 && it.status == "active" }
    if (active.isEmpty()) return itemService.list(key, scope = ListScope.NON_BACKLOG).map { it.itemId }.toSet()  // 退化分支保持现状(见 §8 开放决策 2)
    val rows = memberships.findByGroupObjectIdIn(active.mapNotNull { it.objectId })
    return itemRepo.findActiveObjectIdsIn(rows.map { it.itemObjectId }.toSet()).toSet()
}
```

三件查询(组 / 组员批量 / 未删投影)与 `board()` 段 `:1083-1093` 同口径同顺序;不再走 `itemService.list` 装配。

### D(`MetricsRepository.group` 单组下推)

`+1` 条查询(metrics 段,`:826-836` 旁):

```sql
SELECT g.object_id AS group_object_id, g.type, g.name, g.status, g.start_date, g.end_date, g.created_at
FROM item_group g JOIN project p ON p.object_id = g.project_object_id
WHERE p.key = :key AND g.object_id = :groupObjectId
```

`findGroup` 改用它;`groups(key, type)` 保留(velocity 需要全 level-1 列表)。

### E(只读事务)

`gantt`、`MetricsService` 本票触及的读方法(`burndown`/`burnup`/`scopeChange`/`workload`/`velocity` 等已有库读的公开读端点)补 `@Transactional(readOnly = true)`。**不扫全仓**(票面「不做」)。

## 5. 真值表(断言:输出不变,读面收敛)

| 场景 | 改前 | 改后 | 断言 |
|---|---|---|---|
| `gantt`(scope=board,有 3 个 active sprint) | items×3 + statuses×2 + deps×2 + board 段 4~5 + 看板 DTO 装配一批 + history 全项目 + 工时全量行 | items×1 + statuses×1 + deps×1 + board 段 3 + history 按 keep + 工时聚合×1 | `GanttDto.rows` **逐字段相等**(含 `blocked`/`anchorDate`/`actualStart`/`prevSegments`/`totalMinutes`/序) |
| `gantt`(scope=group/milestone/all) | 同上(scope 不同仍重复加载) | 同上常数 | 同上;`scope=group` 仍走 `groupMemberItemObjectIds`(票外) |
| `boardItemObjectIds` vs `board().items` id 集 | 恒等(定义即此) | 恒等 | 单测:fixture 含「有 active 组」「无 level-1 组」两种项目 → 两实现 id 集相等 |
| 无 active 组项目 | `itemService.list(NON_BACKLOG)` | 同 | id 集相等 |
| `totalMinutes` | 内存 `sumOf(minutes ?: 折算)`,多次求和 | `sumMinutesByItemIn(ids, now)`(575 口径) | 单测:同一 fixture 两法相等(含 `minutes=null` 与进行中行) |
| `metrics/burndown`·`burnup`·`scopeChange`·`workload`·`velocity` | `groups(key,null)` 全量后 find | 单组查询 / 现状 | 数值逐字段相等(`MetricsApiTest` 已有断言) |
| 未知 groupId | 404 `sprint 不存在` | 同 | 404 码与 message 不变 |

## 6. 验收标准

- 上表断言全绿;后端 `gradle build` + `gradle integrationTest` 绿;`ktlintFormat` 干净。
- `backend/script/api.http` 对应片段可在 test 8082 跑通(gantt / metrics 200,行数与改前一致)。
- 不改任何 DTO 字段、不改端点形状、不改前端(纯读面下推)。

## 7. 本次不做

- 不重写甘特前端(票面「不做」)。
- 不做全仓 `readOnly` 扫尾(票面「不做」;另票)。
- 不新增 `memberHistory` 批量查询(§3-6 实测无此 N+1;真需要时随扫尾票加)。
- 不动 `TimeEntryService` 日期下推、通知排序、索引(YPJ-592 范围)。

## 9. As-built(2026-12-19)

- **A**:`DependencyService.snapshot(projectKey, items, statusById, depRows)` = `blockedSnapshot(...)` + `anchorsOf(...)` 共用一份依赖行;`blockedSnapshot` 拆成 3 参(自取依赖行)/4 参(外部给)两个重载(**不用默认参数** —— 默认表达式在 mockk 打桩阶段会被求值,`dependencies` 为 null 直接 NPE,已踩)。`predecessorAnchors` 委托 `anchorsOf`;`blockedItemObjectIds`/`blockedByMap` 行为不变。UT:`DependencyServiceUnitTest.Snapshot` 断言「一份依赖行产出 blocked+锚点」且 `verify(exactly=0) { dependencies.findByItemObjectIdIn(any()) }`。
- **B**:`gantt` 内 `histories = historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(keep)`(替换 `forProject`)、`minutesByItem = timeEntries.sumMinutesByItemIn(keep, Instant.now())`(替换全量行内存求和)。**空集必须短路**:原生 `@Query` 不解空 `IN` — 空项目导出(`ExcelExportService` 内部调 `gantt(scope=all)`)曾因此 500,由 `ExcelExportApiTest` 抓出;现 `keep.isEmpty()` 直接空 map。
- **C**:`boardItemObjectIds` = 组 + `memberships.findByGroupObjectIdIn` + `itemRepo.findActiveObjectIdsIn` 三查询;无 active 组退化仍走 `board(key)`(该类项目无 sprint 概念,非热路径)。
- **D**:`MetricsRepository.group(key, groupObjectId)` 单行查询(metrics 段,`:836` 后);`findGroup` 改用它。**与 590/592 无文件段重叠**:590 改 members/milestone/groupMember 段、592 改时间/通知段,本票只碰 metrics 段(且 587 的索引已合 main)。
- **E**:`gantt` 加方法级 `@Transactional(readOnly = true)`;`MetricsService` 用**类级**只读事务(全类皆读端点,逐方法加多 10 行)。
- 验证:`:api:test` 全绿;`:api:integrationTest` **全量 619 例绿**(首跑 11m37s;rebase 到含 590/592 的 main 后 12m31s 绿)。
- rebase 到 592 后第三次全量跑:`api/build/test-results/integrationTest/*.xml` 复核 **619 testcase / 0 failure**,但 Gradle 收尾报 `NoSuchFileException: in-progress-results-generic.bin`(Windows 上测试结果二进制文件 IO 故障,与本票代码无关)→ 以 XML 为准判绿,未再烧一轮 12 分钟。

## 8. 开放决策(默认已给,不另行等)

1. **与 YPJ-590/592 的文件冲突**:排期注「`Repositories.kt` 唯一共享文件,先合 587/590/592 再动」。实测本票**只需 +1 条查询**(§4-D,metrics 段),与 592 的「时间/通知查询段」、590 的「members/milestone/dependency/groupMember 批量化段」**均不重叠**;工时与历史的下推查询 575 已落 main,本票零新增。**默认:按本票直接改,590/592 合并后 rebase**。若坚持串行,本票只能空等 —— 需人拍板。
2. **无 level-1 组项目的看板退化分支**(§4-C 保留调用 `itemService.list`):该类项目不存在 sprint,非甘特热路径。**默认:保留现状不做下推**;若实测该分支仍慢,另票。
3. 切片顺序 A→B→C→D→E:每片可独立验证;若中途被 590/592 合并打乱,只 rebase,不重排。
