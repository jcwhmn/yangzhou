# 0365 — YPJ-604 后端收尾:gitDirty 判定 / listBoardItems 复用 depRows / formerMembers 窄投影 / boardItemObjectIds 退化分支

> 2026-12-20 立项(「最后一轮」性能,二轮 review §2;同票四小项打包,均为小改、行为保持)。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | `/api/version`(gitDirty);`GET board`/`listBoardItems`;formerMembers 端点;甘特范围端点(boardItemObjectIds) |
| **数据面** | 无迁移、无 schema 改写;纯代码 |
| **契约** | **不变**:四个端点响应形状与语义逐字段保持;仅 SQL 条数减少 |
| **反向操作** | revert 本票 commit 即完全回退 |

## 1. 四小项设计(现状实锤 2026-12-20,main tip `2eefa655`)

### 1. gitDirty 判定(`backend/api/build.gradle.kts:55`)

`git status --porcelain` → `git status --porcelain --untracked-files=no`。untracked 杂物(`.workbuddy-ai/` 等)不再使 `/api/version` 的 dirty 恒 true(YPJ-601 已实测踩坑)。**tracked 文件的未提交改动仍算 dirty**(语义只收窄 untracked,不动其余)。

### 2. listBoardItems 复用 depRows(`ItemService.kt:589`)

现状:`blockerTargets` 查一次 `item_dependency`,`buildCtx → blockedSnapshot(key, items, statusById)` 又查一次同集行。
改:`DependencyService` 新增 `dependencyRows(itemObjectIds)` 公开行查询;`listBoardItems` 一次取行 → 自行算 blockerTargets(同谓词:`findAllByObjectIdIn(dependsOn 集)` 滤已删)→ `buildCtx` 新增可选 `depRows` 参数走 591 的 `blockedSnapshot(key, rows, statusById, depRows)` 重载。board 每请求省 1 条 SQL。其余 buildCtx 调用方不传 depRows,行为不变。

### 3. formerMembers 窄投影(`ItemGroupService.kt:1053`)

现状:全量 `itemService.list(key)`(全项目装配)再内存 `it.itemId in episodes` 过滤。
改:`itemService.listBoardItems(key, episodes)` 按 id 集直取(仿 YPJ-600),再滤 `status !in itemFinalNames`。`FormerMemberDto` 所需字段(itemId/number/title/status/assignee/estimateValue/estimateUnit)`ItemCardDto` 全有;未删过滤两侧同源。终态语义注释(YPJ-341)保持。

### 4. boardItemObjectIds 退化分支(`ItemGroupService.kt:1106`)

现状:无 active sprint 时回退 `board(key)` **全装配**只为 `.items.map { it.itemId }`。
改:`ItemService` 新增 `nonBacklogObjectIds(projectKey)` 窄投影——加载项目未删票 + `lookupCache.statusesByProject` 的 finalIds + `sprintMembership(...).first`(currentSprint,含 planned 成员的既有口径)+ 实体 `onBoard`,按 NON_BACKLOG 谓词(`finalIds ∨ currentSprint ∨ onBoard`,与 `list()` :563-565 逐字同)取 objectId 集。**谓词不复用 buildCtx**(ctx 携带 blocked/labels/reqs 等装配面,正是要省的部分);谓词一致性以同句式 + 集成测试(甘特退化分支)守住。

## 2. 非目标

- 不动 ConditionalGet(606 另票);不动前端;不做中途重构;不改任何响应形状。

## 3. 验收标准

1. `gradle build` + `integrationTest` 绿(口径见票面 manual test;A143 假红按台账处置)。
2. api.http:board / items / 冒烟 200;`/api/version` 在干净 checkout 显示 dirty=false。
3. e2e `gantt.spec.ts`(退化分支语义)由 QA 跑。

## 4. 开放决策清单

- 无。四项均由二轮 review 预定路径,无品味型两可。
