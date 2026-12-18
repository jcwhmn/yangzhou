# 0338 — YPJ-572:get() 单票化 + 写后精简返回体

> 前置语境:spec 0336(YPJ-571)§3.1.2 c)/d)——571 已把 get() 的 blocked 快照改为显式传全项目,并把单票化显式留给本票。

## 1. 目的与范围

- **现状**:`ItemService.get()`(ItemService.kt:548)走 `buildCtx(project, listOf(item), blockedSourceItems = 全项目未删票)`,每条 GET /api/items/{id} 伴随全项目 item+dependency 扫描;实测 261ms / 30 次表扫描(报告 §8.2)。写路径 12 处 `return get(...)`(ItemService.kt:301/931/954/977/1003/1062/1069/1100/1110/1123/1139/1149 附近,方法 = create/update/replaceRequirements/replaceAttributes/replaceLabels/setReporter×2/assign×5,含幂等早返)使每次写再多扫一遍全项目;`ItemGroupService.kt:1173/1208/1275`(replaceMembership 幂等早返与末尾、boardMembership 末尾)同口径。
- **目标**:①get() 全部数据按单票口径取,不再触发全项目扫描;②写路径与 ItemGroupService 三处返回体精简(字段名不变,昂贵派生段不再填);③基线复测:GET /api/items/{id} 对比 261ms/30 次。
- **不在范围**:缓存(574)、board 聚合下推(575)、前端轮询 memo(577)。

## 2. 语义断言(实现前请人复核)

1. **blocked 口径**:现有 get()(经 0336)= `blockedSnapshot` 口径——前置目标须在**未删**项目票内,未终态才算阻塞,`blockedBy` 按依赖行序。`DependencyService.unfinishedBlockerNumbers(item)`(DependencyService.kt:153)为现成单票版,但 `ItemRepository.findAllByObjectIdIn`(Repositories.kt:242)**不过滤软删**——软删且非终态的前置会混入 `blockedBy`。
   **处理**:单票路径取与现有实现一致的读法——复用 `unfinishedBlockerNumbers` 但过滤软删目标(在 DependencyService 内加 `deletedAt == null` 过滤,或单票路径自查未删目标)。**⚠️ 附带效应**:这会同步修正 `assertNotBlocked`(开工闸)的口径(现状软删前置会 409 误拦),属 bug 修复方向;如认为开工闸口径应另立票,此处改为 get() 私有单票版不动 DependencyService。**请拍板**。
2. `blockedBy` 排序:`unfinishedBlockerNumbers` 为字典序 sorted;`blockedSnapshot` 为依赖行序。get() 现走 blockedSnapshot(行序)→ 单票化后改字典序。web 端 blockedBy 仅展示「等 YPJ-XX」chip,无顺序依赖。**取字典序,断言在此**。
3. 其余字段(status/member/attr/labels/requirements/sprint/container/hist/gitRefs/milestone)单票取值与现 buildCtx+copy 逐字段等价:`container` 用 `findParentObjectIdsIn(listOf(item.objectId))`(零新 repository 方法);sprint 归属用 `memberships.findByItemObjectId` + `groups.findAllByObjectIdIn`(同一 LinkedHashMap 遍历口径,可直接复用现循环逻辑抽出的私有函数)。

## 3. 设计

### 3.1 get() 单票化(ItemService.kt:548)

- 新增私有 `singleCtx(item, project)`(仅装配单票所需:statusById 按项目取一次、attrNames 按 workspace 取一次、memberMap 收窄为 assignee/reporter 两个 objectId 的 `findAllByObjectIdIn`、blocked/blockedBy 走 §2.1 拍板后的单票口径、requirements/labels/attributes/sprint 归属单票查询),返回复用现有 `toDto` 所需的最小上下文。
- `get()` 改走 `singleCtx`;`buildCtx` 及其 `blockedSourceItems` 参数不再被 get() 使用(list()/board 路径不动)。
- 基础查询数预期:~10 条索引单查(原 30 次扫描)。

### 3.2 写路径精简(12 处 + ItemGroupService 3 处)

**web 端证据(全量 grep,2026-12-20)**:写端点响应体被消费的字段仅——

| 端点 | web 消费字段 | 证据 |
|---|---|---|
| PATCH /api/items/{id}(update) | `warnings`、`autoAssignedSprintName`、`dueDate`、`estimateValue` | `web/app/p/[key]/i/[itemId]/page.tsx:617`、`web/app/p/[key]/page.tsx:373`;api.http `client.log`/断言(3584/3600/3610/3625 行附近) |
| POST /api/projects/{key}/items(create) | `itemId` | `web/app/p/[key]/page.tsx:269`、`useSubitems.ts:225` |
| PUT assignee / reporter / requirements / attributes / labels、group-membership、board-membership | **响应体全部丢弃**(await 后重拉 GET/board) | 各调用点逐个核对,见 §3.2.1 |

claim:web 无调用方(仅 api.http)。CLI 打印原始 JSON,不读具体字段。

**方案 A(推荐)**:写路径返回仍为 `ItemDto` 全形状(契约形状不变,不算破坏性变更),但**不再填**昂贵派生段:`requirements/attributes/labels/gitRefs/blockedBy = emptyList()`、`startedAt/completedAt/milestoneIds = null/空`、`blocked = false`;**保真字段** = `toDto` 核心字段 + `warnings/autoAssignedSprintName/dueDate/estimateValue`(update 特有 copy 保留)+ `itemId/number/status`(api.http 潜在断言与人类可读性)。核心字段本身由 singleCtx 单票装配,`hist/gitRefs/attributes/milestone` 四条单票查询在写路径跳过。
**方案 B(保守)**:只做 3.1 单票化,写路径继续 `return get(...)`(开销已大降),返回体不动,574 后观察再议。

**⚠️ 品味型决策,请拍板**:A 省 ~4 条单票查询/写,代价是「写响应里派生段恒空」成为新契约语义(字段名/类型不变,值从真值变空值);B 零契约语义变化。票面写的是「只返回需要的」,倾向 A;但若在意 api.http/第三方对空列表的误读,选 B。

### 3.2.1 落点

- `ItemService` 12 处 `return get(...)` → `return getSlim(...)`(方案 A)或原样(方案 B);幂等早返(1062/1110 等)同步。
- `ItemGroupService` :1173/:1208/:1275 三处 `itemService.get` 同口径(响应 web 亦丢弃;group-membership/board-membership PUT)。

### 3.3 契约同步

- `backend/script/api.http`:方案 A 时在写端点段追加注释注明「派生段写后恒空」,核对既有断言只涉保真字段(现状 grep:warnings/dueDate/estimateValue/autoAssignedSprintName,均保真,无断言需改)。
- OpenAPI 注解如逐字段描述响应,同步;web `Item` 类型不动(前端写后统一重拉,不读这些段)。

## 4. 验证

- 单测:existing `BoardReadPathApiTest`/item 单测回归;新增 get() 单票化语义测试(软删前置不算阻塞、blockedBy 字典序、slim 写响应保真字段非空)。
- 集成:`gradle build` + `integrationTest` 绿。
- 基线复测(manual):GET /api/items/{id} 耗时与表扫描数 vs 261ms/30 次;看板改一张票标题/指派后返回看板响应时间。环境:dev 或 test 容器 rebuild。
- e2e:票面清单 `e2e:web/e2e/board.spec.ts` + `e2e:web/e2e/item-assign.spec.ts`(归 QA)。

## 5. 开放决策清单

| # | 决策 | 建议 |
|---|---|---|
| D1 | blocked 单票口径落在 DependencyService(顺带修 assertNotBlocked 软删误拦)还是 get() 私有版 | ✅ 已拍板:落 DependencyService,过滤软删;顺带修误拦(2026-12-20 用户「全部同意」) |
| D2 | 写返回体方案 A(恒空派生段)vs B(不动) | ✅ 已拍板:A(⚠️ 实现微调:sprintId/sprintName 恒真值——PATCH 响应读 sprintName,ItemsAutoSprintApiTest/api.http 断言,属保真字段) |
| D3 | blockedBy 排序改字典序(§2.2) | ✅ 已拍板:接受字典序(2026-12-20) |
