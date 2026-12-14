# spec 0290 — YPJ-472 依赖阻塞:卡片标记前置 + 拉取/状态迁移门禁

> 来源:2026-12-13 双人(实为多人)协作排序分析 `D:\obsidian\projects\yangzhou\看板取票排序-双人协作分析.md` §4/§5 之 S3 口径。
> 父票:YPJ-472(2h,2026-12-13 用户拍板调整为窄口径 + 卡片标记 + 写时门禁)。
> 状态:已拍板(2026-12-13,窄口径;「可开工」筛选方案否决)。

---

## 1. 目的与范围

### 1.1 目的

依赖的正确位置是**入口闸门**,不是序列约束(S3 口径):

1. 被阻塞的看板卡片要能看见「等谁」——不是只有 ⛔ 图标,取票者不用自己翻依赖;
2. 被阻塞的票**不许被拉入看板/不许迁入非终态**——门禁在写路径,不靠看板筛选习惯;
3. 前置完成 → blocked 派生值自动消失 → 解锁零手工(现状已成立,本票不动排序)。

### 1.2 范围

| 层 | 内容 |
|---|---|
| 后端读 | `GET /api/projects/{key}/items` 每行新增 `blockedBy: List<String>`(前置票编号,仅未完成前置) |
| 后端写 | 拉入看板(`PUT /items/{id}/board-membership` onBoard=true)与状态迁移(`PATCH /items/{id}` 带 statusItemId)各加 blocked 门禁 → 409 |
| 前端读 | 看板卡片 ⛔ chip 后追加「等 YPJ-XX」 |
| 前端写 | 拉入/状态迁移 409 消息浮出(既有 error 通道) |

### 1.3 不在范围

- 「可开工」看板筛选(否决:门禁后无存在意义);
- 排序算法(零改动;S3 = ready 集合内既有排序不变);
- 认领原子性/并发冲突 409(**YPJ-473,正交场景,defer**);
- 依赖管理 UI(详情页 DependenciesTab 已有,不动);
- blocked 对 assign/评论/编辑元数据的影响(不拦,见 §2.3 窄口径)。

---

## 2. 术语与数据语义

### 2.1 blocked(现状,不动)

`DependencyService.blockedItemObjectIds(projectObjectId)`:项目内「存在未终态前置」的 item id 集。派生值,无存储。

### 2.2 blockedBy(新增,读路径)

每张 item 的**未完成前置编号列表**:

- 来源 = `item_dependency` 表该 item 的全部 `dependsOnItemObjectId`,过滤掉 `statusType == FINAL` 的前置;
- 编号 = `${project.key}-${target.number}`(与 DependencyDto.number 同构);
- 无未完成前置 → 空列表(不 null);
- 只在 `GET /api/projects/{key}/items` 批量端点返回(单票 `GET /items/{id}` 不加——详情页走 `/dependencies` 已有完整明细)。

### 2.3 门禁口径(2026-12-13 用户拍板:窄口径)

| 操作 | blocked 时行为 |
|---|---|
| 拉入看板(onBoard=true) | **409** |
| 状态迁移到非终态(statusItemId 指向非 FINAL) | **409** |
| 状态迁移到终态 | **放行**(决定不做/放弃的票应允许关闭,不被依赖绑架) |
| 退回 Backlog(onBoard=false) | 放行 |
| assign/编辑元数据/评论/加删依赖本身 | 放行 |
| 起点(START)状态间迁移 | 放行(未开工的整理动作) |

边界语义:**「开工闸」只拦「进入执行面」的动作**;整理与放弃不受限。旧状态也是非终态时仍拦(从执行列挪到另一执行列也是开工动作的延续)。

错误形状:统一 `ConflictException`(409),message 带前置编号列表,复用既有「父 item 下有未完成子条目:$numbers;确认升为顶层后重试」的句式风格:`"存在未完成前置:$numbers;完成后自动解锁"`。

### 2.4 分支真值表

| # | 前置状态 | onBoard=true | PATCH status→非终态 | PATCH status→终态 |
|---|---|---|---|---|
| 1 | 无依赖 | 200 | 200 | 200 |
| 2 | 有前置,全部 FINAL | 200 | 200 | 200 |
| 3 | 有前置,存在非 FINAL | **409** | **409** | **200** |
| 4 | 前置完成后重试 #3 | 200 | 200 | — |
| 5 | 依赖被删除后重试 #3 | 200 | 200 | — |

---

## 3. 实现契约

### 3.1 后端读:`blockedBy` 批量吐出

- `DependencyService` 新增 `blockedByMap(projectObjectId): Map<UUID, List<String>>`:
  复用 `blockedItemObjectIds` 的扫描逻辑,但保留 (itemObjectId → 前置编号列表) 而非仅 id 集;
  一次查询 `findByItemObjectIdIn`(已有),组装 Map,不在循环里逐票查库。
- `ItemService.buildCtx` 把 `blockedIds` 换成/并存该 Map;`toDto` 多吐一个字段 `blockedBy`。
- `ItemDto` 加 `val blockedBy: List<String> = emptyList()`(缺省值保兼容:反序列化方不炸)。

### 3.2 后端写:两处门禁

**拉入**(`ItemGroupService.boardMembershipInternal`,`request.onBoard == true` 分支顶部):

```kotlin
if (request.onBoard) {
    dependencyService.assertNotBlocked(item)   // 新增,见下
    ...
}
```

**状态迁移**(`ItemService.update`,`statusItemId != null && status.statusType != StatusType.FINAL` 时):

- 位置:紧邻「开工须有主」校验之前(同为进入执行面的守卫);
- 已是终态的 oldStatus 不豁免(reopen 到执行面也是开工)——按 §2.4 #3。

**DependencyService 新增共用方法**:

```kotlin
/** YPJ-472(spec 0290):窄口径开工闸——blocked 票禁拉入/禁迁非终态;终态与整理动作豁免。 */
fun assertNotBlocked(item: Item) {
    val blockers = unfinishedBlockerNumbers(item.projectObjectId, item.objectId!!)
    if (blockers.isNotEmpty()) throw ConflictException("存在未完成前置:${blockers.joinToString("、")};完成后自动解锁")
}
```

- `unfinishedBlockerNumbers` = 单票版查询(`findByItemObjectId` 已有),返回编号列表;
- ItemGroupService 需注入 `DependencyService`(检查循环依赖:DependencyService 依赖 repository + projectGuard,不依赖 ItemGroupService,安全)。

### 3.3 前端

- `web/app/p/[key]/types.ts`:`Item` 加 `blockedBy?: string[]`;
- `BoardCard.tsx`:`it.blocked && <BlockedChip/>` 旁,`blockedBy?.length` 时渲染 `等 ${blockedBy.join("、")}`(小号文字,与 chip 同行);
- `texts.ts` 补词条(中文优先):`board.waitingFor: "等"` 之类,按仓内文案外置惯例;
- 拉入/状态迁移的 409:既有 error 浮出通道已覆盖(PullDialog 已守卫 409 浮出;状态迁移走 `setError`),无需新 UI;
- 「可开工」筛选:**不做**。

---

## 4. 测试矩阵

### 4.1 后端集成(AbstractApiTest;依赖场景走 REST seam 建 dependency)

| 用例 | 动作 | 断言 |
|---|---|---|
| 无依赖拉入 | PUT board-membership onBoard=true | 200 |
| 有未完成前置,拉入 | 同上 | 409,message 含前置编号 |
| 有未完成前置,迁非终态 | PATCH statusItemId | 409 |
| 有未完成前置,迁终态 | PATCH statusItemId(终态) | 200(窄口径豁免) |
| 前置完成后重试拉入 | 先把前置 PATCH 到终态 | 200 |
| 删依赖后重试 | DELETE /api/dependencies/{rowId} | 200 |
| blockedBy 批量返回 | GET /projects/{key}/items | blocked 行 `blockedBy` 含前置编号;无阻塞行 = `[]` |
| assign 不受门禁 | PUT assignee | 200(窄口径) |

位置:`DependencyApiTest`(已存在,追加 `@Nested inner class blockedGate`)。

### 4.2 前端单测

- `filter.test.ts` 不动(applyFilter 未改);
- `BoardCard` 渲染:`blockedBy` 非空 → 文案含「等 YPJ-1」;空/缺省 → 不渲染该段(缺省字段向后兼容);
- texts 词条存在性(既有 texts 断言惯例,若有)。

### 4.3 e2e

- 主路径:建 A、B 两票 → B 依赖 A → 拉入 B → 409 消息可见 → 完成 A → 拉入 B 成功 → 卡片不再显示「等」。
- 既有「全部/未指派/被阻塞」筛选回归由现有 e2e 覆盖,不新增。

### 4.4 覆盖率与比例

- 后端新分支全落 `DependencyService`/`ItemService`(均在 coverageGateClasses 白名单内,阈值 0.85 不变);
- 前端新增单测≥新增 e2e 的 8 倍不现实(本票 e2e 仅 1 例),单测 2–3 例即可维持分子;跑 `npm run ratio` 确认。

---

## 5. 验收标准

- [ ] 前置未完成 → 依赖票拉入/迁非终态 409,message 含前置编号
- [ ] 前置完成或依赖删除后,同操作 200,零手工解锁
- [ ] 迁终态不被拦(窄口径)
- [ ] 看板卡片 blocked 行显示「等 YPJ-XX」,无阻塞行不显示
- [ ] 既有筛选/拉入/排序无回归(全量 e2e + api.http 绿)
- [ ] 后端 `gradle build` + 相关 integrationTest 绿;前端 `npm test` + `tsc` + `format:check` 绿

---

## 6. 开放决策清单(已拍板)

| # | 决策 | 拍板 |
|---|---|---|
| 6.1 | 「可开工」筛选默认态 | **否决该功能**(门禁替代),2026-12-13 |
| 6.2 | 「等谁」数据来源 | 批量端点 `blockedBy`(2A),2026-12-13 |
| 6.3 | 门禁口径 | **窄口径**(只拦拉入 + 迁非终态;终态/整理豁免),2026-12-13 |
| 6.4 | 473 认领原子性 | 正交场景,defer(不在本票) |

---

## 7. As-built(实现后回填)

- (待回填:实际 PR 号、偏差、句柄级缺口)
