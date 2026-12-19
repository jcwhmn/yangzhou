# 0353 — YPJ-590 批量 N+1 一组(5 处)

> 2026-12-19 立项(V40 性能二轮 P1,剧本 `docs/planning/2026-12-19-V40-性能二轮-排期.md`;来源 `docs/planning/2026-12-19-数据库读取审计.md` §1-#2/#3/#7/#9、§2-#5、§6-P0/P1 与 `docs/planning/2026-12-19-性能优化review.md` §4-P1 9)。
> 拆法:本票是 5 处**互不重叠**的读放大,**同分支 5 个纵向切片**,每切片自带「查询次数不回退」的断言。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | 5 个读/写入口:`GET /projects/{key}/members`、`GET /projects/{key}/milestones`、`GET /items/{id}/dependencies`、`groupMemberItemObjectIds`(sprint/主题/里程碑的组员聚合)、`POST /notifications/read-all` |
| **数据面** | 无迁移、无 schema 变更。`readAll` 由「N 条 update」改「1 条 update」,**结果态与现状逐行等价**(`read_at` 同值 `now`) |
| **视图/DTO** | 无字段变化、无顺序变化(见各切片的顺序守卫) |
| **可观测面** | 无新事件。效果 = 查询数由 O(N) 降为 O(1) |
| **反向操作** | revert 本票 commit 即回退(纯代码,无状态残留) |
| **架构** | 仅新增 repository 派生查询/`@Modifying @Query`(ADR-0004 唯一授权扩展点),不引 JDBC client |

## 1. 目的与范围

**做**(5 切片,各自独立可验证):

| # | 位置 | 现状 | 修法 |
|---|---|---|---|
| 1 | `ProjectMemberService.list:77-82` + `poolRoleOf:153` | 每成员 1 次 `members.findByObjectId` + 1 次 `memberRoles.findByMemberIdAndProjectId` → **2N+1** | `members.findAllByObjectIdIn`(已有)+ 新增 `memberRoles.findByMemberIdInAndProjectId` |
| 2 | `MilestoneService.list:137-153` → `gateRows:277-290` | 每里程碑 `milestoneItems.findByMilestoneObjectId` + `items.findAllByObjectIdIn` + `statuses.findAllByObjectIdIn` → **3N** | `milestoneItems.findByMilestoneObjectIdIn`(已有)+ items/statuses 各一次,按 milestone 分组算 gate |
| 3 | `DependencyService.list:51-63` | 每条依赖 `items.findByObjectId` → **N+1** | `items.findAllByObjectIdIn(deps.map { dependsOnItemObjectId })` |
| 4 | `ItemGroupService.groupMemberItemObjectIds:1112-1117` | 每叶组 `memberships.findByGroupObjectId` | `memberships.findByGroupObjectIdIn(leafIds)` |
| 5 | `NotificationService.readAll:261-268` | 拉全量通知后逐条 `save` → **N 条 UPDATE** | 新增 `@Modifying @Query` 一次批量 UPDATE |

**非目标**:
- 不动 `ItemService` / `ProjectGuard` / `ProjectService.gantt`(其它票各自负责)。
- 不为 `readAll` 加事件/通知副作用(现状无事件,保持无)。
- 不改任何现有的**顺序**语义(见 §5 各切片的顺序断言)。
- 不合并 3 处「同形状但不同用途」的查询(每处只改必需那一条)。

## 2. 术语

- **读放大 / N+1**:一次列表查询之后,按行再逐条查库。
- **批量派生查询**:Spring Data JDBC 的 `...In(Collection)` 形态,一次 SQL 取回整批。

## 3. 现状实锤(2026-12-19 21:3x,main tip `76120774` 读码)

四处批量方法**已存在**,本票主要是接线与「按 milestone 分组」的重写:

| repository | 现役方法 | 备注 |
|---|---|---|
| `MemberRepository` | `findAllByObjectIdIn` ✓ | 已存在 |
| `MilestoneItemRepository` | `findByMilestoneObjectIdIn` ✓ | 已存在 |
| `ItemDependencyRepository` | `findByItemObjectIdIn` ✓ | 已存在 |
| `ItemGroupMemberRepository` | `findByGroupObjectIdIn` ✓ | 已存在 |
| `MemberRoleRepository` | — | **缺** `findByMemberIdInAndProjectId`,需新增派生查询 |
| `NotificationRepository` | — | **缺** 批量已读,需 `@Modifying @Query`(范式见 `Repositories.kt:295-297` `clearOnBoard`) |

## 4. 修法(逐切片)

1. **members**:`list()` 先取池行 → `members.findAllByObjectIdIn(池行.map{memberObjectId})` → `memberRoles.findByMemberIdInAndProjectId(members.map{id}, project.id)` → 按 `lead` 行建 `memberId -> role` 映射;`poolRoleOf` 保留(单成员场景 `remove`/`add` 仍用)。
2. **milestones**:`list()` 一次 `findByMilestoneObjectIdIn(milestones.map{objectId})`,把 `gateRows` 拆成「批量取 → 按 milestone 分组 → 同一份渲染」;`gateDone/gateTotal` 的 `null when 空`语义**必须保留**(前端按 null 判定「无门禁」)。
3. **dependency**:`list()` 把 `deps.map{it.dependsOnItemObjectId}` 一次取回,`associateBy { objectId }` 后按现有 fallback(`UUID(0,0)` / `"?"` / `""`)渲染。
4. **itemgroup**:叶子组集合先收集,再一次 `findByGroupObjectIdIn`;`out` 仍是 `mutableSetOf`(去重语义不变)。
5. **notifications**:`NotificationRepository` 增
   ```kotlin
   @Modifying
   @Query("update notification set read_at = :now where recipient_member_object_id = :me and read_at is null")
   fun markAllRead(me: UUID, now: Instant): Int
   ```
   `readAll()` 改调它(同一事务内,`Instant.now()` 一次取)。

## 5. 验证用例与顺序守卫

| 切片 | 断言(单测,`verify(exactly = ...)`) | 语义/顺序守卫 |
|---|---|---|
| 1 members | `members.findAllByObjectIdIn` 1 次;`memberRoles.findByMemberIdInAndProjectId` 1 次;`members.findByObjectId` **0 次** | 返回顺序仍 = 池行 `id` 升序;`role` 仍「有 lead 行 = lead,否则 member」 |
| 2 milestones | `milestoneItems.findByMilestoneObjectIdIn` 1 次;`items.findAllByObjectIdIn` 1 次;`statuses.findAllByObjectIdIn` 1 次;`findByMilestoneObjectId` **0 次** | 列表排序 (= in_progress → planned → completed/cancelled,targetDate asc nulls last,再 objectId)不变;空门禁 → `gateDone/gateTotal = null`;软删 item 仍滤除;`gateTotal` 仍只计门禁行 |
| 3 dependency | `items.findAllByObjectIdIn` 1 次;`items.findByObjectId` **0 次** | 依赖序不变(仍按 `findByItemObjectId` 的行序);目标缺失 fallback 不变;`blocked = any(!final)` 不变 |
| 4 itemgroup | `memberships.findByGroupObjectIdIn` 1 次;`findByGroupObjectId` **0 次** | 返回仍是去重集合;`group 不存在` 仍抛 404;叶子判定(有子取子、无子取自身)不变 |
| 5 notifications | `markAllRead` 1 次;`notifications.save` **0 次** | 已读集合不变(未读才置 `read_at`);`unread-count` 归零 |

**集成/票面**:
- `api.http`:通知全部已读后 `unread-count` 归零。
- `e2e`:成员页、里程碑页、依赖新增(按票面清单;解析器 e2e 单值,见 §6)。
- 手工:成员页人数/门禁标记与改前一致;点「全部已读」后红点消失。

## 6. 开放决策与已知限制

1. **票面两条 e2e 的解析限制**:`checklist.mjs` 的 `parseChecklist` 对 `e2e` 只保留**最后一条**(单值字段)。本票按解析器行为落地:保留 `item-dependency-add.spec.ts`(三处写路径里唯一会走读列表的 UI 流程),其余按手工/API 覆盖;若需多条 e2e 同时跑,须改解析器(票外范围,已在 handoff 记为 A140 候选)。
2. **`gateRows` 保留单里程碑版本**:`detail`/单里程碑渲染仍走它(单次调用无 N+1),只是 `list()` 不再复用它 —— 避免为「批量」把单条路径也改成空集合分组。
3. **`poolRoleOf` 保留**:`add`/`remove` 是单成员写路径,改批量无收益。
