# 0351 — YPJ-586 ItemService 读路径小修(重复查询 / 循环内查询 / 缓存接线)

> 2026-12-19。来源:`docs/planning/2026-12-19-性能优化review.md` §4-P0 1/4、`docs/planning/2026-12-19-数据库读取审计.md` §1-#1/#11/#12、§2-#6。
> 性质:**纯内部读路径优化,零行为变更、零契约变更**。不新增端点、不改 DTO、不动前端。

## 1. 目的与范围

把 574 建的 `LookupCache` 与 571/572 的「一次装配」真正接到 `ItemService` 主读路径,并删掉四处确定的浪费。范围仅 `ItemService.kt` + 其单测。

## 2. 现状(证据,main `52bf53d2`)

| # | 位置 | 问题 |
|---|---|---|
| 1 | `buildCtx`(原 `:1722-1733` 与 `:1739-1746`) | 同一份 `groups.findAllByObjectIdIn(...)` **查两次**,前一次结果完全未使用 |
| 2 | `update()`(原 `:770,773`) | `level1Key(projectObjectId)` 在 `rows.any{}` / `firstOrNull{}` lambda 内,每行查一次 `groupTypes.findByProjectObjectIdAndLevel` |
| 3 | `buildCtx`(原 `:1709`) | `statuses.findByProjectObjectIdOrderByPosition` 直查,绕过 574 的 `LookupCache.statusesByProject` |
| 4 | `level1Key`(原 `:1573`) | 直查 `groupTypes.findByProjectObjectIdAndLevel`,绕过 `LookupCache.groupTypeAtLevel` |
| 5 | `list()`(原 `:524-525`) | `boardOrders.findByProjectObjectId(pid)` 拉全项目排序行,而 `visible` 已算出 |
| 6 | `applyBoardOrder`(原 `:370-400`) | 三处逐条 `itemRepo.findByObjectId`:去重报告、有效项解析、忽略报告 — 同一批 id 最多查 3N 次 |

## 3. 设计(逐条)

1. `groupById` 只算一次(移出 `else` 分支),`sprintMembership` 复用。
2. `level1Key` 提到 lambda 外,只算一次。
3. `statusById` 改 `lookupCache.statusesByProject(projectObjectId)`。
4. `level1Key` 改 `lookupCache.groupTypeAtLevel(projectObjectId, 1)?.typeKey`。
5. `list()` 改 `boardOrders.findByItemObjectIdIn(visible.mapNotNull { it.objectId })`。
6. `applyBoardOrder` 先 `itemRepo.findAllByObjectIdIn(rawIds.toSet())` 一次取回,三处都从该 map 取;未命中 = 视为不存在(与现状同语义)。

**缓存失效面**:`WorkflowService` 写后已 `evictStatuses`(3 处)、`ItemGroupService` 写后已 `evictGroupTypes`(2 处),故接线不引入新的脏读窗口;TTL(30/60s)仍是遗漏兜底。

**不变量**:`list()` 对同一项目返回的 DTO 字段、条数、顺序与改前完全一致;`applyBoardOrder` 的报告(`applied`/`ignored`/`deduped`)与位次写入同改前。

## 4. 验收标准

- [ ] 上述 6 处逐条落地(以 `LookupCache` 与 `findAllByObjectIdIn` 的调用为准)。
- [ ] **反向探针**:把 `verify(exactly = 1)` 的单测改回 2 → 单测必红(实锤守卫有效)。
- [ ] `ItemServiceUnitTest` 全绿(存量 215 例 + 新增 4 例)。
- [ ] `gradle build`(含 jacoco)与 `gradle integrationTest` 全绿。
- [ ] 行为零回归:看板/列表/详情/拖拽重排的 e2e 与 api.http 断言不变。

## 5. 开放决策

1. `applyBoardOrder` 各列的 `buildCtx` 复用(审计提起)本票**不做**:列间可见性依赖 `ctx.currentSprint`,复用会把复杂度换进正确性;票面记明,留待「读路径二期」票(YPJ-591)。
2. 审计 §2-#6「`list()` 先裁剪后装配」不动,属 YPJ-591。
