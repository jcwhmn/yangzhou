# Spec 0336 — YPJ-571 看板/列表读路径提速 + 返回看板并行加载(含基线复测)

> item:YPJ-571 · V40 性能 · 分支 `feat/YPJ-571-board-read-path` · 2026-12-18
> 来源:`docs/planning/2026-12-18-性能体检.md` §1 / §4 / §7(D1/D5/D7/D8)/ §8 基线
> 状态:**spec 门,待用户过目**(§5 开放决策拍板后编码)

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
|---|---|
| 入口 | 读端点:`GET /api/projects/{key}/board`、`/items`、`/groups/{id}/items`、`/backlog`、`GET /api/items/{id}`(共用 `buildCtx`);前端:看板页挂载/30s 轮询/手动刷新/`yz:project-changed` 广播、项目 `layout` 挂载与切换。**零新增/删除端点;响应 JSON 字段与顺序不变** |
| 数据面 | 零 migration、零表/列变更、零写入。只读查询方式变化:blocked 一次快照、未删票过滤改 `SELECT object_id` 投影、读方法加只读事务 |
| 视图 | 看板/侧栏/列表/详情显示与排序**不变**;变化只在加载时序:看板三请求并行、layout 少 1 次 `group-types`、标签页隐藏时 30s 轮询不发请求 |
| 可观测面 | 无新增日志/活动/通知/指标(可观测性归 427/428/430/431) |
| 反向操作 | 纯读路径 + 前端加载编排,无写入/级联/恢复语义;`git revert` 该提交即整体回退 |

## 1. 需求

### 1.1 背景与目标(基线 §8,2026-12-18 17:30 prod 8080 实测,YPJ 552 张票)

| 接口 | p50 | p95 | 单次表扫描数 | 扫描 Top |
|---|---|---|---|---|
| `GET /api/projects/YPJ/board` | 2026 ms | 2133 ms | 834 | `item_group_type` 775、`item` 12 |
| `GET /api/projects/YPJ/items` | 1965 ms | 2159 ms | 706 | `item_group_type` 685 |
| `GET /api/projects/YPJ/groups?level=1` | 111 ms | 122 ms | — | — |

- 「看板 → 点票 → 返回看板」串行链:`project`(29ms)→ `board`(2026ms)→ `sprints`(111ms)+ `members`(101ms)+ `PUT last-project` ≈ **2.3 s**。
- 用户 2026-12-18 确认的验收目标(报告 §8.5):`board` p95 **≤ 300ms**;返回看板首屏可交互 p95 **≤ 1s**、该流程 Network 请求数 **≤ 6**。
- 本票是第一张性能票,**含基线复测口径**(同 token、同 8 次取 p50/p95、同 `pg_stat_user_tables` 差值法)。

### 1.2 范围

**后端(`ItemService` / `ItemGroupService` / `DependencyService` / `Repositories`)**

1. `buildCtx`:`level1Key(projectObjectId)` 提到循环外只算一次;`currentSprint` / `latestSprint` 合并为一次遍历(语义逐条等价,见 §2.2)。
2. blocked 合并:`DependencyService` 新增 `blockedSnapshot(projectKey, projectItems, statusById)` 一次产出 `blockedIds` + `blockedBy`;`buildCtx` 的 `list()` 路径复用已加载的 `projectItems`/`statusById`,不再分别重查全项目;旧 `blockedItemObjectIds`/`blockedByMap` 委托同一实现(单一口径)。
3. `toDto`:`reqs` 改 `groupBy(itemObjectId)` 索引;`now` 在 `ItemCtx` 取一次。
4. `ItemGroupService.board()`:`project(key)` 提一次;无 active 分支单次 `list(scope = NON_BACKLOG)` 去掉两遍全量 list;active 分支与 `items(groupId)` 用 `onlyIds` 裁剪后再查批量表;未删票过滤 `findAllByObjectIdIn` 改投影查询 `findActiveObjectIdsIn`(只取 `object_id`)。
5. `ItemService.list` 增过滤参数:`scope: ListScope = ALL`(ALL / BACKLOG / NON_BACKLOG)与 `onlyIds: Set<UUID>? = null`;`visible` 为空时早退(不发明细批量查询)。
6. 只读事务:`@Transactional(readOnly = true)` 加在本票触及的 7 个读方法(`ItemService.list/get`;`ItemGroupService.items/backlog/board/boardItemObjectIds/groupMemberItemObjectIds`)。
7. 缓存**不做**(归 574)。

**前端(`web/`)**

8. `useBoardData.load`:`project` / `board` / `sprints` 三请求改 `Promise.all`;`seqRef` 请求序号丢弃过期响应;轮询 `setInterval` 依赖改 `[load]`(修 stale closure);`document.hidden` 时跳过轮询。
9. `layout.tsx`:去掉重复的 `GET /group-types` 请求,复用 `listGroupTree` 结果(`GroupTree` 增 `leafTypeName` 字段,口径与旧 `l1` 完全一致)。
10. `members` 拉取确认:看板 `page.tsx:54-64` 已是独立 `useEffect` 并行,不改。

### 1.3 非目标(明确留给后续票)

- 不碰 `get()` 单票化、写后返回体精简(572)。
- 不做响应压缩、Hikari、调度线程池、索引迁移(573)。
- 不做缓存基础设施、同请求 member 复用、`hasProjectRole` 改 exists(574)。
- 不做 `time_entry`/`item_status_history` 聚合下推、`/items` 轻量投影(575)。
- 不做通知列表排序/SQL 下推、搜索可见性下推(566/576)。
- 不做 `visibilitychange` 回前台补刷、`fetchWithRetry` 降级、`React.memo`、图表懒加载、图标深层导入(577);**571 只做 `document.hidden` 跳过**。
- 不改 `boardItemObjectIds(key)` 的「先建完整 DTO 再取 id」;不改 `groupMemberItemObjectIds` 的逐组查询(报告 §1.2 提到,但不在本票范围)。
- 不改 `listGroupTree` 内部 `group-types → groups` 的串行(仅 layout 去重)。
- 不改任何 API 形状、前端可见文案、交互与排序。

## 2. 现状实锤(改前,main `a17a0cf0`)

### 2.1 代码定位与问题

| # | 位置 | 现状 | 本票动作 |
|---|---|---|---|
| 1 | `ItemService.kt:1590,1596` → `:1527` | `buildCtx` 的 `currentSprint`/`latestSprint` 两个 lambda 对**每条** membership 调 `level1Key`(每次 `groupTypes.findByProjectObjectIdAndLevel(pid, 1)`);实测 `/board` 单次 `item_group_type` 775 次扫描 | `val l1 = level1Key(projectObjectId)` 算一次;两 map 单遍历 |
| 2 | `ItemService.kt:1563-1564` → `DependencyService.kt:112-128,154-168` | `blockedItemObjectIds` 与 `blockedByMap` 各自:`projects.findByObjectId` + `items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber` + `statuses.findByProjectObjectIdOrderByPosition` + `dependencies.findByItemObjectIdIn`;而 `list()` 在 `:492` 已加载同一份 projectItems、`buildCtx` 在 `:1562` 已加载 statusById | 新增 `blockedSnapshot`,list 路径传 `blockedSourceItems = projectItems` 零重查;旧两方法委托 |
| 3 | `ItemService.kt:1631,1646,1656`(toDto) | `reqs.filter { it.itemObjectId == item.objectId }` 每条扫全量 reqs(O(N×M));`LocalDateTime.now(clock)` 每条调两次 | `reqsByItem` 索引;`ItemCtx.now` 一次 |
| 4 | `ItemGroupService.kt:1072-1086`(board) | `project(key)` 调 2 次;无 active 分支 `itemService.list(key, backlogOnly=true)` + `itemService.list(key)` **两遍全量**;active 分支 `itemService.list(key).filter{...}` 全量算完丢弃 | `val p = project(key)`;无 active 单次 `list(scope = NON_BACKLOG)`;active 传 `onlyIds` |
| 5 | `ItemGroupService.kt:989-999`(items) | `itemRepo.findAllByObjectIdIn(...)` 拉整行 item 只为过滤未删;`itemService.list(key).filter{...}` 全量 | `findActiveObjectIdsIn` 投影 + `list(key, onlyIds = ...)` |
| 6 | `ItemService.kt:487,538` 等读方法 | 无 `@Transactional`,一次 `list()` 内 ~20 次 repo 调用 = 20 次独立连接借还/提交(全仓 `readOnly = true` 仅 4 处) | 7 个读入口加 `@Transactional(readOnly = true)` |
| 7 | `useBoardData.ts:30-66` | `project → board → listSprints` **串行 await**;无请求序号;失败/旧响应可覆盖新数据 | `Promise.all` + `seqRef` |
| 8 | `useBoardData.ts:73-79` | `setInterval(() => load(), 30000)` 依赖 `[]`(key 变化后仍打旧项目);不看 `document.hidden` | 依赖 `[load]`;hidden 跳过 |
| 9 | `layout.tsx:156-188` | `listGroupTree(key)` 内部已拉 `group-types`(2 请求串行),`:185` 又单独 `api('/group-types')` 拉一次只为了 `l1.name` | 删重复请求,`GroupTree` 增 `leafTypeName` |

### 2.2 `currentSprint` / `latestSprint` 语义(必须逐字保留)

原实现(`ItemService.kt:1584-1599`):

- `currentSprint`:遍历 `ms`(membership 行序),取 `g = groupById[m.groupObjectId]`;条件 `g.status != "completed" && g.type == l1`;产出 `m.itemObjectId to g` 后 `.toMap()` → **同 item 多行时后者覆盖前者**。
- `latestSprint`:同一遍历条件仅 `g.type == l1`;`groupBy(itemObjectId)` 后每个 item:`gs.firstOrNull { it.status != "completed" } ?: gs.maxBy { it.createdAt }`。
  - 「首个非 completed」= 按 `ms` 行序第一个非 completed 组;
  - 全是 completed 时 `maxBy` = `createdAt` 最大者,**并列取先遇到者**(Kotlin `maxByOrNull` 仅严格更大才替换)。

单遍历等价实现:

```kotlin
val l1 = level1Key(projectObjectId)
val currentSprint = LinkedHashMap<UUID, ItemGroup>()
val firstNonCompleted = HashMap<UUID, ItemGroup>()
val maxCompleted = HashMap<UUID, ItemGroup>()
for (m in ms) {
    val g = groupById[m.groupObjectId] ?: continue
    if (g.type != l1) continue
    if (g.status != "completed") {
        currentSprint[m.itemObjectId] = g                       // 后者覆盖:与原 .toMap() 一致
        firstNonCompleted.putIfAbsent(m.itemObjectId, g)        // 首个非 completed
    } else {
        val prev = maxCompleted[m.itemObjectId]
        if (prev == null || prev.createdAt < g.createdAt) maxCompleted[m.itemObjectId] = g // 并列取先到
    }
}
val latestSprint = LinkedHashMap<UUID, ItemGroup>()
for ((id, g) in firstNonCompleted) latestSprint[id] = g
for ((id, g) in maxCompleted) if (id !in firstNonCompleted) latestSprint[id] = g
```

边界:`l1 == null`(项目无 level-1 类型)→ `g.type != l1` 恒真 → 两 map 均空(与原 `it.type == level1Key(...)` 恒假一致)。

### 2.3 现状确认(不改的点)

- `page.tsx:54-64` 的 `GET /api/projects/{key}/members` 已是独立 `useEffect`(与 `useBoardData.load` 并行),「members 拉取并行」现状已满足。
- `useBoardData.ts:20-28` `PUT /members/me/last-project` 只在 `[key]` 变化时发(看板重挂会发 1 次),属既有语义,保留;返回看板流程请求数 = 3(project/board/sprints 并行)+ members + last-project = **5 ≤ 6**。
- `GroupTree` 在 `web/lib/sprints.ts:42-57`;`listGroupTree` `:127-190` 已算 `l1`(level-1 typeKey)与 `typeByKey`。

## 3. 详细设计

### 3.1 后端

#### 3.1.1 `backend/api/src/main/kotlin/yangzhou/api/business/dependency/DependencyService.kt`

新增(放在 `blockedByMap` 前,带注释):

```kotlin
/** YPJ-571(spec 0336):一次遍历同时产出 blocked 集合与 blockedBy 映射(口径 = 原两方法,单一口径)。 */
data class BlockedSnapshot(
    val blockedIds: Set<UUID>,
    val blockedBy: Map<UUID, List<String>>,
)

fun blockedSnapshot(
    projectKey: String,
    projectItems: List<yangzhou.persistence.Item>,
    statusById: Map<UUID, yangzhou.persistence.Status>,
): BlockedSnapshot {
    val itemById = projectItems.associateBy { it.objectId }
    val blockedIds = mutableSetOf<UUID>()
    val blockedBy = mutableMapOf<UUID, MutableList<String>>()
    for (row in dependencies.findByItemObjectIdIn(projectItems.mapNotNull { it.objectId })) {
        val target = itemById[row.dependsOnItemObjectId] ?: continue
        if (statusById[target.statusObjectId]?.statusType == yangzhou.persistence.StatusType.FINAL) continue
        blockedIds += row.itemObjectId
        blockedBy.getOrPut(row.itemObjectId) { mutableListOf() } += "$projectKey-${target.number}"
    }
    return BlockedSnapshot(blockedIds, blockedBy)
}
```

旧两方法改为委托(保持公开签名与语义,调用方 `ProjectService.gantt:360` / `StandupService:62` 不动):

```kotlin
fun blockedByMap(projectObjectId: UUID): Map<UUID, List<String>> {
    val projectKey = projects.findByObjectId(projectObjectId)?.key ?: return emptyMap()
    val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
    val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
    return blockedSnapshot(projectKey, projectItems, statusById).blockedBy
}

fun blockedItemObjectIds(projectObjectId: UUID): Set<UUID> {
    val projectKey = projects.findByObjectId(projectObjectId)?.key ?: return emptySet()
    val projectItems = items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId)
    val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
    return blockedSnapshot(projectKey, projectItems, statusById).blockedIds
}
```

- 谓词等价核对:原两方法均为「`target` 在未删项目票内 且 `statusById[target.statusObjectId].statusType != FINAL`」;`blockedIds` 取 `row.itemObjectId` 去重成 Set;`blockedBy` 按行序分组(列表内顺序 = 依赖行序,与原 `groupBy` 一致)。
- 差异备注:旧 `blockedItemObjectIds` 不查 project;委托后多 1 次 `projects.findByObjectId`,项目不存在时返回空集(现实不存在此态;`DependencyServiceUnitTest` setup 已 stub `projects.findByObjectId(any())`)。

#### 3.1.2 `backend/api/src/main/kotlin/yangzhou/api/business/item/ItemService.kt`

**a) `ListScope` 枚举(类内,`ItemService` 顶部 companion 附近)**

```kotlin
/** YPJ-571(spec 0336):list() 过滤范围。NON_BACKLOG = BACKLOG 谓词的补集(看板无 active 分支单次调用)。 */
enum class ListScope { ALL, BACKLOG, NON_BACKLOG }
```

**b) `list()`(原 `:487-535`)**

```kotlin
@Transactional(readOnly = true)
fun list(
    projectKey: String,
    scope: ListScope = ListScope.ALL,
    onlyIds: Set<UUID>? = null,
): List<ItemDto> {
    val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
    val projectItems = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!)
    val ctx = buildCtx(project, projectItems)
    val scoped =
        when (scope) {
            ListScope.ALL -> projectItems
            ListScope.BACKLOG -> projectItems.filter { it.statusObjectId !in ctx.finalIds && it.objectId !in ctx.currentSprint && !it.onBoard }
            ListScope.NON_BACKLOG -> projectItems.filter { it.statusObjectId in ctx.finalIds || it.objectId in ctx.currentSprint || it.onBoard }
        }
    val visible = if (onlyIds == null) scoped else scoped.filter { it.objectId in onlyIds }
    if (visible.isEmpty()) return emptyList()
    // ↓ 以下与原实现相同(numberById 仍用 projectItems;attrs/time/histories/boardOrders 只查 visible)
}
```

- 调用方:`ItemController.list` → `service.list(key)`(默认参数不变);`ItemGroupService.backlog` / `board` / `items` 改传新参数;`formerMembers` `list(key)` 不变。
- 早退:原实现在 `visible` 空时也会发 `IN ()` 批量查询,结果相同;早退省 4 次往返。

**c) `get()`(原 `:538-557`)**

- 方法加 `@Transactional(readOnly = true)`。
- 调用改 `buildCtx(project, listOf(item), blockedSourceItems = itemRepo.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(project.objectId!!))`(保持「blocked 按全项目口径」不变;单票化归 572)。

**d) `buildCtx`(原 `:1557-1600`)**

```kotlin
private fun buildCtx(
    project: yangzhou.persistence.Project,
    projectItems: List<Item>,
    blockedSourceItems: List<Item> = projectItems, // 571:list() 默认复用;get() 显式传全项目(572 再收窄)
): ItemCtx {
    val projectObjectId = project.objectId!!
    val statusById = statuses.findByProjectObjectIdOrderByPosition(projectObjectId).associateBy { it.objectId }
    val snapshot = dependencyService.blockedSnapshot(project.key, blockedSourceItems, statusById)
    val blockedIds = snapshot.blockedIds
    val blockedBy = snapshot.blockedBy
    // ...attrNames / memberMap / containerIds / reqs / labelsByItem / ms / groupById 不变...
    val l1 = level1Key(projectObjectId) // 571:提到循环外,只查一次
    // ...§2.2 单遍历产出 currentSprint / latestSprint...
    return ItemCtx(project, statusById, blockedIds, attrNames, memberMap, reqs, currentSprint, latestSprint, labelsByItem, containerIds, blockedBy)
}
```

**e) `ItemCtx` / `toDto`(原 `:1602-1665`)**

```kotlin
private inner class ItemCtx(...) {
    private val reqsByItem = reqs.groupBy { it.itemObjectId } // 571:O(N×M) filter → O(N)
    private val now = LocalDateTime.now(clock)                // 571:每条两次 now → 每次构建一次
    ...
    // toDto 内:
    overdue = isOverdue(item.dueDate, now, statusById[item.statusObjectId]?.statusType == StatusType.FINAL),
    dueSoon = isDueSoon(item.dueDate, now),
    requirements = reqsByItem[item.objectId].orEmpty().map { RequirementDto(attrNames[it.attributeDefinitionObjectId] ?: "?", it.minLevel) },
}
```

- `now` 作用域 = 一次 `buildCtx`(一次请求/一次 list),与「同请求同 now」一致;`list()` 原每条取 now 的微差(跨秒边界)不构成契约。

#### 3.1.3 `backend/api/src/main/kotlin/yangzhou/api/business/itemgroup/ItemGroupService.kt`

```kotlin
@Transactional(readOnly = true)
fun items(key: String, groupId: UUID): List<ItemService.ItemDto> {
    val g = findGroup(key, groupId)
    val rows = memberships.findByGroupObjectId(g.objectId!!)
    if (rows.isEmpty()) return emptyList()
    val objectIds = itemRepo.findActiveObjectIdsIn(rows.map { it.itemObjectId }).toSet()
    if (objectIds.isEmpty()) return emptyList()
    return itemService.list(key, onlyIds = objectIds)
}

@Transactional(readOnly = true)
fun backlog(key: String): List<ItemService.ItemDto> = itemService.list(key, scope = ItemService.ListScope.BACKLOG)

@Transactional(readOnly = true)
fun board(key: String): BoardDto {
    val p = project(key)
    val l1 = level1Key(p.objectId!!)
    val active = groups.findByProjectObjectIdOrderByCreatedAt(p.objectId!!).filter { it.type == l1 && it.status == "active" }
    val activeDto = active.map { it.toDto() }
    if (active.isEmpty()) {
        // 571:原 backlogOnly=true + 全量 list 两遍 → 单次 NON_BACKLOG(谓词为 backlog 补集)
        return BoardDto(emptyList(), itemService.list(key, scope = ItemService.ListScope.NON_BACKLOG))
    }
    val rows = active.flatMap { memberships.findByGroupObjectId(it.objectId!!) }
    if (rows.isEmpty()) return BoardDto(activeDto, emptyList())
    val objectIds = itemRepo.findActiveObjectIdsIn(rows.map { it.itemObjectId }.toSet()).toSet()
    if (objectIds.isEmpty()) return BoardDto(activeDto, emptyList())
    return BoardDto(activeDto, itemService.list(key, onlyIds = objectIds))
}

@Transactional(readOnly = true)
fun boardItemObjectIds(key: String): Set<UUID> = board(key).items.map { it.itemId }.toSet()

@Transactional(readOnly = true)
fun groupMemberItemObjectIds(key: String, groupIds: List<UUID>): Set<UUID> { /* 原实现不变 */ }
```

#### 3.1.4 `backend/persistence/src/main/kotlin/yangzhou/persistence/repository/Repositories.kt`

`ItemRepository`(原 `:239-285`)新增:

```kotlin
/** YPJ-571(spec 0336):board/items 过滤未删票只取 object_id(替代 findAllByObjectIdIn 拉整行实体)。 */
@Query("select i.object_id from item i where i.object_id in (:ids) and i.deleted_at is null")
fun findActiveObjectIdsIn(ids: Collection<UUID>): List<UUID>
```

- 抄 `findParentObjectIdsIn`(`:276`)同型;`in (:ids)` 集合绑定已有先例;无 migration。

#### 3.1.5 事务注解清单(本票新增,其余读方法不动)

| 类 | 方法 |
|---|---|
| `ItemService` | `list`、`get` |
| `ItemGroupService` | `items`、`backlog`、`board`、`boardItemObjectIds`、`groupMemberItemObjectIds` |

- `get()` 被写方法内部调用(`return get(...)`)属自调用不经代理 → 写事务语义不变;`board()` 调 `itemService.list` 为跨 bean 加入同一只读事务。

#### 3.1.6 否决的备选

| 备选 | 否决理由 |
|---|---|
| 保留 `backlogOnly: Boolean` 再新增 `nonBacklog()` 方法 | `board` 无 active 分支需第三种模式;枚举单入口,`board()` 一次调用即得补集,不留两套过滤代码 |
| 把 blocked 计算塞进 `ItemService` 私有函数 | 依赖谓词真相源在 `DependencyService`;放回原类并让旧方法委托,单一口径可单测 |
| 在 `board()` 里把 list 结果按 `itemId in objectIds` 内存过滤(只去掉重复调用) | active 分支仍全量构建 DTO;`onlyIds` 在 `visible` 裁剪后批量表只查命中票,才是本票收益主体 |
| 给 `board()` 加进程内缓存 | 缓存基础设施归 574(Spring Cache + Caffeine,可换 Redis),本票不引缓存 |

### 3.2 前端

#### 3.2.1 `web/app/p/[key]/hooks/useBoardData.ts`

```ts
import { useCallback, useEffect, useRef, useState } from "react";
...
const seqRef = useRef(0); // 571:请求序号——过期响应丢弃

const load = useCallback(async () => {
  const seq = ++seqRef.current;
  try {
    const [project, board, sprintList] = await Promise.all([
      api<{ statuses: Status[]; estimateScales: EstimateScale[]; estimateRequired: boolean }>(`/api/projects/${key}`),
      api<{ activeGroups: { groupId: string; name: string; status: string; parentGroupId: string | null }[]; items: Item[] }>(`/api/projects/${key}/board`),
      listSprints(key),
    ]);
    if (seq !== seqRef.current) return; // 已被更新的 load 取代
    setStatuses(project.statuses);
    setEstScales(project.estimateScales ?? []);
    setEstRequired(project.estimateRequired ?? false);
    setActiveSprints((board.activeGroups ?? []).map((g) => ({ ...g, sprintId: g.groupId })));
    setItems(board.items);
    setSprints(sprintList);
  } catch (e) {
    if (seq !== seqRef.current) return;
    setError(e instanceof Error ? e.message : "加载失败");
  } finally {
    if (seq === seqRef.current) setLoading(false);
  }
}, [key]);

// 571:依赖 [load](key 变化后 interval 用新闭包,修 stale closure);标签页隐藏时跳过轮询
useEffect(() => {
  const t = setInterval(() => {
    if (document.hidden) return;
    load();
  }, 30000);
  return () => clearInterval(t);
}, [load]);
```

- `yz:project-changed` 监听与 `load()` 暴露面不变;`last-project` effect 不变。
- 错误语义:只保留最新一次 load 的 error;过期失败静默丢弃。

#### 3.2.2 `web/lib/sprints.ts` + `web/app/p/[key]/layout.tsx`

- `web/lib/sprints.ts`:
  - `GroupTree` 增字段:`/** spec 0336(YPJ-571):level-1 类型显示名(无 level-1 类型为 null);layout 复用它,免二次拉 group-types */ leafTypeName: string | null;`
  - `listGroupTree` 返回对象增 `leafTypeName: l1 ? (typeByKey.get(l1)?.name ?? null) : null`。
- `web/app/p/[key]/layout.tsx`:
  - 删 `type GroupTypeLite`(原 `:65`)与 `loadSprints` 里 `api<GroupTypeLite[]>('/api/projects/${key}/group-types')`(原 `:185-187`)。
  - `apply(t: GroupTree)` 开头加 `setL1(t.leafTypeName ? { name: t.leafTypeName } : null);`;`listGroupTree` 失败 catch 里补 `setL1(null)`。
  - `topName = tree?.topTypeName ?? l1?.name ?? ""` 与 `{l1 && (...)}` 段头渲染不变——`l1` 语义仍为「存在 level-1 类型及其名」(与旧单独 `/group-types` 查 `level === 1` 逐字等价)。

#### 3.2.3 操作流程(状态 × 动作真值表)

| 状态 | 动作 | 改后行为 |
|---|---|---|
| 看板页可见 · 空闲 | 30s 定时 tick | `load()`:并行发 `project` / `board` / `groups?level=1` 三请求;全部返回后一次写入 state |
| 看板页可见 · 空闲 | 点刷新按钮 / `yz:project-changed` 广播 | `load()`;`seq+1` |
| 看板页可见 · 请求 A 在飞 | 再次触发 `load()`(刷新/广播) | A 的响应或失败到达时 `seq` 过期 → 全部丢弃(不写 items/error/loading) |
| 看板页隐藏(`document.hidden=true`) | 30s 定时 tick | **不发任何请求**(旧:照发 3 串行请求) |
| 看板页隐藏 → 回前台 | 无 30s tick 时 | 不主动补刷(归 577 `visibilitychange`);下一个 30s tick 正常发 |
| 项目 key 变化(组件未卸载) | 30s 定时 tick | interval 随 `[load]` 重建 → 打新 key(旧:仍打旧 key 并把旧项目数据写进新页) |
| 任意 | `load()` 失败且 `seq` 最新 | 写 `error`, `loading=false`(同现状) |
| 任意 | 过期 `load()` 失败 | 静默丢弃,不覆盖现有 error/loading |
| 项目 layout 挂载/切项目 | — | `listGroupTree` 1 次(内部 `group-types → groups`),**不再单独请求 `group-types`**;`l1` 取自 `leafTypeName` |
| 进入 item 详情再返回看板 | BoardPage 重挂 | 请求 = `project` + `board` + `groups?level=1`(并行)+ `members`(独立 effect 并行)+ `PUT last-project` = **5 个** |

#### 3.2.4 页面示意图(ASCII,贴合实况)

```
┌─────────────────────┬──────────────────────────────────────────────────────────────┐
│ 侧栏(layout)        │  [项目名]  YPJ  [看板]                         [🔁 手动刷新] │
│ 看板                │  ┌─────────────┬─────────────┬───────────┬──────────────┐    │
│ ─ V40 性能·通知·Log │  │ To Do       │ In Progress │ QA        │ Done         │    │
│   (active 展开)      │  │ ┌─────────┐ │ ┌─────────┐ │           │              │    │
│ ─ Backlog           │  │ │ 卡片     │ │ │ 卡片     │ │           │              │    │
│ 甘特 / 日历 / 表格   │  │ └─────────┘ │ └─────────┘ │           │              │    │
│ (layout 数据:        │  └─────────────┴─────────────┴───────────┴──────────────┘    │
│  groups/items/      │                                                              │
│  milestones/releases│  看板页数据(useBoardData):                                       │
│  /favorites)        │   改前  project ──▶ board ──▶ groups?level=1   (串行 3 RTT)   │
└─────────────────────┴──── 改后  project ┐ board ├─ Promise.all(并行 1 RTT)         │
                             sprints ┘        │                                        │
                                              └ 30s tick: hidden 时跳过;回前台下次 tick 刷 │
```

```
返回看板(从 item 详情)请求编排:
  layout 已挂载(不重发)
  BoardPage 重挂 ─┬─ GET /api/projects/YPJ            (project)
                  ├─ GET /api/projects/YPJ/board       (board)
                  ├─ GET /api/projects/YPJ/groups?level=1 (sprints)
                  ├─ GET /api/projects/YPJ/members     (page.tsx 独立 effect)
                  └─ PUT /api/members/me/last-project  (useBoardData [key] effect)
                 = 5 个请求(目标 ≤6),前三并行
```

## 4. 验收标准 / 测试用例

### 4.1 后端单测(必须带;`gradle build` 绿)

- `DependencyServiceUnitTest`:现有 `BlockedItemObjectIds` / `BlockedByMap` 用例保持绿(委托后同断言);新增 `BlockedSnapshot` 嵌套类:
  - 一次调用同时得到 `blockedIds` 与 `blockedBy`(混合:未终态前置、终态前置、缺失目标、多条前置保持行序);
  - 与旧 `blockedItemObjectIds` / `blockedByMap` 结果逐项相等(口径锁死)。
- `ItemServiceUnitTest`(`ListGetExtras` / `List` 附近):
  - 构造内联的 `dependencyService = mockk(relaxed = true)` 提为字段并 stub `blockedSnapshot(any(), any(), any())` 返回 `BlockedSnapshot(emptySet(), emptyMap())`(防 relaxed mock 对 data class 属性返回不可控值);
  - 新增 `list——level1Key 只查一次`:1 条以上 membership 行时 `verify(exactly = 1) { groupTypes.findByProjectObjectIdAndLevel(projectObjectId, 1) }`;
  - 新增 `list——scope=BACKLOG / NON_BACKLOG 过滤正确且互补`(构造 final/非 final、在 currentSprint、onBoard 组合);
  - 新增 `list——onlyIds 命中子集;onlyIds 无命中时早退且不查 timeEntries/statusHistory/boardOrders`;
  - 新增 `list——requirements 按 item 归组不串票`(两条 item 各有 reqs,断言只出各自)。
- `ItemGroupServiceQueryUnitTest`(mock 更新 + 新用例):
  - `itemsAndBacklogFollowMembership` / `boardUnionsActiveGroupMembers` / `boardFallsBackToBacklogComplementWithoutGroups`:把 `itemRepo.findAllByObjectIdIn(...)` stub 改 `itemRepo.findActiveObjectIdsIn(...)`;`itemService.list("CHE", true)` 改 `itemService.list("CHE", scope = ItemService.ListScope.BACKLOG)`;active/items 断言 `itemService.list("CHE", onlyIds = setOf(a))`;
  - 新增 `board 无 active 只调一次 list(NON_BACKLOG)`:verify `itemService.list("CHE", scope = ItemService.ListScope.NON_BACKLOG)` 恰好 1 次,且不出现 `list("CHE")`/`list("CHE", scope = BACKLOG)`;
  - 新增 `items 全部已删(投影空)→ 直接空,不调 list`;
  - 新增 `board active 成员全部已删 → 返回 activeGroups + 空 items,不调 list`。

### 4.2 后端集成测试(`gradle integrationTest` 绿)

- 既有全量绿(重点回归:`ItemsApiTest`、`DependencyApiTest`、`BoardMembershipApiTest`、`BoardOrderApiTest`、`BoardOrderApplyApiTest`、`ItemSprintPullScheduleApiTest`、`GroupFormerMembersApiTest`、`GanttApiTest`、`StandupApiTest`)。
- 新增 `backend/api/src/integrationTest/kotlin/yangzhou/api/business/item/BoardReadPathApiTest.kt`(只读黑盒,锁住重构不变量):
  1. 有 active sprint:`GET /board` 只含 active 组成员(不含 backlog/planned 成员),`GET /backlog` 与 board 交集为空,软删票两边都不出现;
  2. 无 active 组:`GET /board` = 非 backlog 补集(终态 / planned 组成员 / onBoard),`GET /board` 与 `GET /backlog` 并集 = 全部未删票;
  3. `GET /projects/{key}/groups/{gid}/items` 含 completed 组成员历史行,排除软删票;
  4. 依赖阻塞:A 依赖未终态 B → `GET /board` 与 `GET /items` 中 A `blocked=true`、`blockedBy=["KEY-<B号>"]`,B `blocked=false`;B 终态后 A `blocked=false`、`blockedBy=[]`;`GET /api/items/{A}` 的 `blocked/blockedBy` 与列表口径一致;
  5. `GET /items` 与 `GET /board` 返回字段完整(抽验 `requirements/labels/attributes/parentNumber/sprintId/boardOrder/startedAt` 非缺字段)。

### 4.3 前端单测(`pnpm test` + `pnpm run format` 绿)

- `web/app/p/[key]/hooks/useBoardData.test.ts`(既有 8 例保持绿 + 新增):
  - 三请求并行:deferred mock 下,`project`/`board`/`groups?level=1` 在任一 promise resolve 前均已发出;
  - 过期响应丢弃:第 1 次 load 的 board 慢返回旧数据,期间第 2 次 load 返回新数据 → 最终 items 为新数据;第 1 次 late reject 不覆盖 error;
  - `document.hidden=true` 时 30s tick 不发请求;恢复可见后下一 tick 正常发;
  - 切换 key 后 30s tick 打新 key(interval 依赖 `[load]`)。
- `web/lib/sprints.test.ts`:`tree()` 夹具补 `leafTypeName`;`listGroupTree` 断言两级项目 `leafTypeName="Sprint"`、平面项目 `leafTypeName="Sprint"`、无类型项目 `leafTypeName=null`。
- `layout` 无独立单测(e2e `group-tree-sidebar.spec.ts` / `group-types.spec.ts` 回归)。

### 4.4 e2e(票面已有,QA Runner 跑,开发不跑)

- `web/e2e/board.spec.ts`
- `web/e2e/board-order.spec.ts`

## 5. 开放决策清单(需用户拍板)

| # | 问题 | 建议 |
|---|---|---|
| **D1** | `@Transactional(readOnly = true)` 范围:只加本票触及的 7 个读方法,还是全仓所有读方法一次补齐? | **只加本票触及 7 个**(外科手术;其余读方法随 572/575 各自路径补,避免一次性大 diff) |
| **D2** | `list()` 过滤 API:`ListScope` 枚举 + `onlyIds`(建议)vs 保留 `backlogOnly: Boolean` 另加 `nonBacklog()` 方法 | **枚举 + onlyIds**——`board()` 无 active 分支一次调用得补集,单入口无重复谓词 |
| **D3** | 旧 `blockedItemObjectIds` / `blockedByMap` 是否改为委托 `blockedSnapshot`(统一谓词;`blockedItemObjectIds` 会多 1 次 project 查询) | **是**——单一口径,单测锁等价;project 点查在 gantt/standup 上下文可忽略 |
| **D4** | `GroupTree` 增 `leafTypeName` 字段替代 layout 重复拉 `group-types` | **是**——字段语义 = 旧 `l1`(level-1 类型显示名),零额外请求 |
| **D5** | 571 只做 `document.hidden` 跳过轮询,`visibilitychange` 回前台补刷留给 577 | **是**——按票面分工,避免两票重复改同一 effect |

> 另:前端 `Promise.all` 后三请求同时发出,`PUT last-project` 仍在 `[key]` effect 中(看板重挂发 1 次);若你希望返回看板流程把该 PUT 也去掉(需改为仅在 key 真正变化时发,要跨组件记上次 key),可纳入 D6 一并做——默认**不做**(5 请求已 ≤ 6,且该行为属 V11-S1 既有语义)。

## 6. 手工测试用例(供 QA/manual;落档 `docs/testing/manual-cases/2026-12-18-YPJ-571.md`)

见该文件;核心条目与票面验证清单一致:
- 复测 `/api/projects/YPJ/board`、`/api/projects/YPJ/items` 的 p50/p95 与单次表扫描数,对比报告 §8 基线(2026/1965ms、834/706 次扫描),结果回填 §8;
- prod 看板点开一张票再返回看板,DevTools Network 记录请求数 ≤6、首屏可交互 p95 ≤1s;
- 看板页标签页切后台 ≥1 分钟后 Network 无新增轮询请求,切回后下一个 30s tick 正常刷新;
- 项目 layout 打开时 `group-types` 只请求 1 次;
- 看板/backlog/sprint 页/侧栏/详情显示与改造前一致(阻塞 chip、等 XX、容器标记、sprint 归属、排序)。

## 7. As-built(2026-12-18 编码完成)

- 实现 = §3 设计,零偏离;五个开放决策全按建议项落地(用户 2026-12-18 批)。
- 新增文件:`BoardReadPathApiTest.kt`(5 例,黑盒锁 board/backlog 互补、组页历史行、blocked 口径、字段完整)。
- 单测增补:DependencyServiceUnitTest(BlockedSnapshot 等价 2 例)、ItemServiceUnitTest(level1Key 单查 / scope 互补 / onlyIds 早退 / reqs 归组)、ItemGroupServiceQueryUnitTest(无 active 单次 NON_BACKLOG / 投影空早退)。
- 测试名规约修正:一条用例名含全角「;」编译红,改无标点(非行为变更)。
- 票面验证清单:两条 e2e 行合并为 `e2e:web/e2e/board`(解析器单槽 last-wins 会丢第一条;playwright 路径过滤命中 board*.spec.ts 全 family)。
- 验证:gradle test 绿、integrationTest 全量 584 例 0 失败、gradle build 绿、ktlintFormat 后零 diff;web pnpm test 1166 例绿、pnpm run format 零 diff。
- 基线复测未由开发执行(清单 manual 条目,转人工/QA);口径见 §6 与报告 §8.5。
