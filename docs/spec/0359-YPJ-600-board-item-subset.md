# 0359 — YPJ-600 看板读路径只装配看板 item 集 + 返回体字段复核(110.9 KB)

> 编号说明:`script/spec-next.mjs` 回 **0359**(扫 git 全分支历史,0357/0358 已被 YPJ-596/598 占用)。

## 0. 影响面清单

| # | 文件 | 改动 |
|---|---|---|
| 1 | `backend/api/.../item/ItemService.kt` | 拆出 `assemble()` 装配尾段;新增 `listBoardItems(projectKey, ids)`——按下推 id 取行 + 定向取阻塞前置/父票 + 只对看板集建 ctx |
| 2 | `backend/api/.../itemgroup/ItemGroupService.kt` | `board()` 改调 `listBoardItems`(无 active 组退化分支不变);`BoardDto.items` 降型为 `ItemCardDto` |
| 2b | `backend/api/.../item/ItemService.kt` | 新增 `ItemCardDto`(看板卡片投影,字段白名单单点 `of(ItemDto)`) |
| 2c | `backend/api/.../item/ItemDetailService.kt` | 详情 `nav` 桶复用同一投影(`NavDto.items: List<ItemCardDto>`;backlog/组桶降型保持一致) |
| 3 | `backend/api/src/integrationTest/.../BoardReadPathApiTest.kt` | 追加「board 与 items 逐项字段/派生值一致」锁;**P2 落地后**「字段完整」断言改按新契约 |
| 4 | `backend/api/src/integrationTest/.../ItemServiceQueryApiTest`(或就近) | 若拆 `assemble` 触达单元测试则同步 |
| 5 | `backend/script/api.http` | board 段补一条断言说明(响应字段集) |
| — | **P2(字段裁剪)= 契约变更,待用户拍板,未拍板不做** | 见 §6 |

## 1. 目的与范围

`GET /api/projects/{key}/board` 当前把**整项目 item**(prod YPJ 581 行)全部装配成完整 `ItemDto`(含 requirements/attributes/labels/gitRefs/blockedBy/时间派生),再按 36–38 个看板 id 在内存裁剪。本票把读路径收窄到看板集本身,并复核返回体字段。

**范围内**:board 读路径的 item 行加载与 DTO 装配;返回体字段取舍(需拍板)。
**不做**:前端卡片渲染/排序;571/586/588/590 已下推的 key;干涉及其他端点的 `ItemDto` 形状。

## 2. 现状(证据,2026-12-20 05:5xZ prod 8080,`main @ 2ef007e1`)

| 证据 | 数值 |
|---|---|
| `board` p50 / p95 | 235 / 325 ms(596 复测;目标 p95 ≤300) |
| 单请求 SQL / 表扫描 | 24 条 / 55 次;逐条 `EXPLAIN` ≤2.1 ms,**DB 合计 ≈4.6 ms** |
| 规模曲线 | GAO 7 行 86 ms → YPJ 581 行 229 ms ≈ **+0.26 ms/item**,board 只出 38 卡 |
| 响应体 | **116,496 B**(38 卡;596 时点 36 卡 110.9 KB) |

**字段字节占比(同一响应,UTF-8 字节,占总长)**

| 字段 | 字节 | 占比 | 看板前端是否读 |
|---|---|---|---|
| `description` | 76,564 | 65.7% | **否**(详情页单票 `GET /items/{id}` 另有) |
| `title` | 3,325 | 2.9% | 是 |
| `itemId` | 1,444 | 1.2% | 是 |
| `sprintId` / `createdAt` / `sprintName` / `startedAt` / `completedAt` / `startDate` | 各 982–1,444 | ~1% 各 | 仅 `sprintName` 读 |
| `attributes` / `totalMinutes` / `gitRefs` / `warnings` / `milestoneIds` / `onBoard` / `priority` / `externalRef` / `reporter*` / `type` / `container` | 合计 ≈ 1.7 KB | 1.5% | 否 |

> 数据是实时在动的(38 卡;same payload 两次 GET 字节数可差几百字节),字节占比结论不受影响。

## 3. P1(必做,无契约变更):把「全项目行」换成「看板集行 + 定向补查」

`ItemService.list()` 现在做的是:

```text
projectItems = findByProjectObjectId…   # 581 行全项目
ctx = buildCtx(project, projectItems)   # 状态/阻塞/需求/标签/组员/父票派生 全在 581 行上
visible = projectItems.filter { id in onlyIds }   # → 38
map { ctx.toDto(it) … }
```

**收窄后**

```text
rows     = items.findAllByObjectIdIn(boardIds)                 # 38 行
targets  = items.findAllByObjectIdIn(deps(rows).dependsOn)     # 阻塞前置(可能不在看板)
ctx      = buildCtx(project, rows, blockedSourceItems = rows+targets)
numbers  = rows + parents(rows.parentObjectId)                 # parentNumber 用
assemble(project, ctx, rows, numbersByItem)                    # 与原尾段同一份代码
```

## 4. 语义保持清单(票面「做什么 2」:全项目行还被谁用到)

| 用途 | 现状来源 | 收窄后 | 是否等价 |
|---|---|---|---|
| `blocked` / `blockedBy` | `blockedSnapshot(全项目 rows, deps(581))` | `blockedSnapshot(rows+前置 targets, deps(rows+targets))`;targets 由一次按 id 的前置查询补齐 | ✔ 等同(前置不在看板也照常判定;多加载的 targets 自身依赖行不进返回集) |
| `parentNumber` | `全项目 number 表` | `rows + parents(rows.parentObjectId)` 定向查 | ✔ 等同(父票不在看板也照样解析;软删父仍不计,同原 `deletedAtIsNull`) |
| `container` | `findParentObjectIdsIn(全项目 ids)` | `findParentObjectIdsIn(rows ids)` | ✔ 等同(该查询本身扫全项目找「谁的父在这些 id 里」,不受入参集合大小影响) |
| `requirements` / `labels` | `findByItemObjectIdIn(全项目 ids)` | 同函数,入参 38 | ✔ 等同 |
| `sprintId` / `sprintName` | `memberships(全项目 ids)` + `level-1 组` | `memberships(38)` + `groups.findAllByObjectIdIn` | ✔ 等同 |
| `attributes` / `totalMinutes` / `boardOrder` / `startedAt` / `completedAt` | 已按 `visible` 下推(571/586 已有) | 不变 | ✔ |
| `status` 名 / `overdue` / 成员名与色 | `statusById`(项目状态,34 行)、`memberMap`(工作区) | 不变(仍是项目/工作区级,不走 item 行) | ✔ |

**同一断言写进集成测试**:同项目同数据下,`board.items` 每行与 `/items` 同 id 行的上述派生字段逐项相等(除服务端时间派生字段)。

## 5. 验收标准(票面验证清单 + 本 spec 追加)

1. `api.http`:board 200;items 条数、顺序(编号升序)与**卡片 23 字段集**符合投影;卡片每个字段与 `GET /items` 同 id 行**逐字段相等**(响应体 diff 仅允许服务端时间派生字段差)。
2. `BoardReadPathApiTest` 全绿 + 追加的「卡片字段集恰 23」与「卡片逐字段与 items 同 id 行一致」用例绿。
3. 复测(596 口径:20 预热 + 8 次,p50/p95 + 表扫描):p95 ≤ 300 ms,p50 明显下降,语句数与扫描数不增加。
4. `web/e2e/board-order.spec.ts` 归 QA。

## 6. P2(契约变更,**2026-12-20 用户拍板选 A**)

board 的 `items` 元素类型从 `ItemDto` 收成 `ItemCardDto`(字段集 = 看板前端 `web/app/p/[key]/types.ts` 的 `Item` 实际消费字段)。

| 档 | 字段集 | 响应体 | 变化 |
|---|---|---|---|
| **A ✓ 已拍板** | 23 字段:`itemId, parentItemId, parentNumber, number, title, status, assignee, assigneeColor, assigneeDisabled, requirements, labels, feasSignal, dueDate, overdue, dueSoon, estimateValue, estimateUnit, boardOrder, blocked, blockedBy, sprintName, closeReason, closeNote` | **22,445 B(−80.7%)**(同 38 卡 prod 载荷逐字段投影实测) | 去掉 `description`(65.7%)与 17 个看板不读字段 |
| B 未选 | A + `sprintId, startedAt, completedAt, createdAt, onBoard` | 39,292 B(−66%) | — |
| C 未选 | 维持 `ItemDto` | 116,496 B | 只做 §3 |

- 影响:`web` 侧 `types.ts` 已是窄类型,前端无需改动;其他消费方只有 e2e/api.http 断言与 `BoardReadPathApiTest`「字段完整」用例需按新契约改写。
- 风险:若有第三方/脚本依赖 `board.items[].description`,会变 null → 需 user 确认(代码内未发现)。

## 7. 开放决策

1. ~~P2 选 A / B / C~~ → **用户 2026-12-20 拍板 A**,已实现。
2. 同型反模式「组页 `items()` 也是先 `findActiveObjectIdsIn` 再 `list(onlyIds)`(全项目 ctx)」——票外,建议另立票(本票不动,防顺手重构)。

## 7b. P2-A 实现要点(改前已过目)

- 投影单点:`ItemService.ItemCardDto.of(ItemDto)`,看板与详情 `nav` 桶共用(前端 `types.ts` 同型)。
- 副作用声明:详情 `nav` 的 backlog/组桶随之降型(59 项全量 → 23 字段)。仓内消费方只有 `useItemNav`(读 `boardOrder/number/status/assignee/labels/blocked` 等,均在内),`api.http` 只断 `nav.source`;未发现第三方依赖 `nav.items[].description`。
- 被改断言:`BoardReadPathApiTest` 字段集用例(board 恰 23 字段 / items 仍全量)、`ItemGroupApiTest`/搜索结果不涉、`api.http` board 段断言。

## 8. As-built(2026-12-20 06:5x)

**实现**

- `ItemService.list()` 尾段抽为 `assemble(ctx, visible, numberById)`(逐字搬移,无行为变更),`list()` 与新增 `listBoardItems()` 共用。
- 新增 `ItemService.listBoardItems(projectKey, itemObjectIds)`:按 id 取行(滤软删/他项目)→ 编号升序 → `buildCtx(rows, blockedSourceItems = rows + blockerTargets)` → `assemble`;父票按 `parentObjectId` 定向补查供 `parentNumber`。
- 新增 `DependencyService.blockerTargets(ids)`:前置票按依赖行定向取回(滤软删)。
- `ItemGroupService.board()` 改调 `listBoardItems`(无 active 组退化分支不变)。

**测试**

- 单测 1611 例全绿(新增 `ItemServiceUnitTest$ListBoardItems` 5 例 / `DependencyServiceUnitTest$BlockerTargets` 3 例,覆盖空集/无命中/项目不存在/无父票/软删前置)。
- 集成 620 例全绿(新增 `BoardReadPathApiTest$board` 1 例:board 行与 `/items` 同 id 行**整行 JSON 相等**,前置票与父票均不在看板集时 `blocked`/`blockedBy`/`parentNumber`/`container` 照常解析)。
- 覆盖门禁:BRANCH 0.848→通过(`blockerTargets` 由单测补齐,补齐前 0.84 红)。
- `api.http`:board 段增字段集断言(防 P1 漏字段);P2 若拍板需同步改。

**复测**:本票的 p50/p95 只能在 prod 取(prod 部署 = main,见 spec 0357 §3),**留到 QA/manual 阶段**(596 同路)。静态预估:`+0.26 ms/item`(596 规模曲线)× (581−38) ≈ **−141 ms**;DB 侧本就 ≈4.6 ms,收益主要在应用侧装配,与 596 结论「瓶颈是往返条数,不是单条查询」一致。