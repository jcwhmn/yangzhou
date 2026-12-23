# 0366 — YPJ-605 前端轮询收口:board 304 真零 setState + 轮询只打 /board + overview 收口

> 2026-12-20 立项(V40「最后一轮」性能,来源二轮 review `docs/planning/2026-12-20-二轮review与DB优化方案.md` §2-P0-3 / §2-P1)。
> 前序:YPJ-593(spec 0362)/board+items 弱 ETag;YPJ-589 逐字段复用;本票把轮询路径的消费端收敛做完。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | 纯前端两文件:`web/app/p/[key]/hooks/useBoardData.ts`、`web/app/p/[key]/overview/page.tsx`;零后端、零契约变更 |
| **数据面** | 无 |
| **可观测面** | board 页常规轮询每 30s 从 3 条请求(project+board+sprints)降为 1 条(`/board`,多数 304);overview 从每 tick 全量 `/items`(≈1MB)降为 ETag 304 |
| **反向操作** | revert 本票 commit 即完全回退 |
| **语义变化** | 见 §4 口径声明(轮询数据的**新鲜度窗口**放宽到 5 分钟,共三处) |

## 1. 目的与范围

**做**(对应票面三小项):

1. **board 304 真零 setState**(`useBoardData.ts`):304 早退前仍 `setStatuses/setEstScales/setEstRequired/setSprints`(新数组引用)→ 触发整页重渲染。改后:**非 deep tick 且 board 304 → 全程零 setState**。
2. **轮询只打 `/board`**:project(`/api/projects/{key}`)与 sprints(`/groups?level=1`)改**低频**(每 10 个 tick ≈ 5 分钟一次,命名 deep tick);手动刷新/挂载/`yz:project-changed` 广播仍全量拉。
3. **overview 收口**(`/items` 每tick 全量 ItemDto ≈1MB → `apiEtag` 条件 GET;statuses/group-types 改 deep tick;sprint 概况的 `/groups/{id}/items` 保持每 tick——它已是 sprint 范围小集合,保 30s 新鲜度)。

**非目标**:不改卡片渲染与排序(600 边界);不动 `/items` 分页;不动 ConditionalGet 契约;不加新端点。

## 2. 术语

- **deep tick**:轮询 tick 计数器 `% 10 === 0` 的 tick(30s × 10 ≈ 5 分钟),全量拉 project + sprints;其余 tick 只打 `/board`(带 If-None-Match)。
- **真零 setState**:一次 React 渲染都不触发(304 路径无任何 `setState` 调用,与「setState 同值不渲染」区分)。

## 3. 现状实锤

| 位置 | 现状 |
|---|---|
| `useBoardData.ts:84-104` | `Promise.all` 每个轮询 tick 拉三条;`setStatuses/setEstScales/setEstRequired/setSprints` 在 `boardRes.notModified` 早退**之前**执行 → 304 也整页重渲染 |
| `overview/page.tsx:69-90` | 每 tick 全量 `/items`(完整 ItemDto,581 规模 ≈1MB)+ 串行 `/group-types` + `/groups/{activeId}/items`;全部不吃 593 的 ETag |

## 4. 设计与口径声明(请人复核)

```
useBoardData.load(polling):
  deep = !polling || (++tickRef.current % 10 === 0)
  并行:board(apiEtag, polling ? etagRef : null) + deep ? (project, listSprints) : 无
  seq 丢弃过期响应(0336 机制不动)
  304 且 !deep → return(真零 setState)
  200 → 走现装配路径(不变,含 reuseItems)
  304 且 deep → project/sprints 与上次引用同内容则沿用旧引用,变了才 setState
```

- **口径变化(3 处,均为新鲜度窗口放宽)**:board 页 statuses/估算刻度/sprint 列表的轮询延迟从 30s → ≤5min;overview 的 statuses/group-types 同。**语义不变项**:手动刷新、广播 `yz:project-changed`、页面重挂载都即时全量;board/items 数据本身仍 30s(ETag 保护)。
- 项目/工作流/成员面板改动既有广播机制覆盖,不受影响。
- overview 的 sprint 概况(成员完成度)保持 30s 新鲜(数据量 = active sprint 内 items,规模小)。
- 与现行为一致读法:statuses 等参考数据在工作流变更时已有显式刷新入口(面板广播),5 分钟窗口只是轮询兜底的放宽——如 PM 认为不可接受,把 10 改小即可(常量一处)。

## 5. 用例矩阵(单测;页面归 e2e)

| 动作 | 断言 |
|---|---|
| 轮询 tick 1-9(非 deep),board 304 | project/sprints **0 次**调用;所有 setter **0 次** |
| 轮询 tick 10(deep),board 304 | project/sprints 各 1 次;数据未变 → setter 0 次 |
| deep tick,board 304,project 变了 | statuses 更新;items 引用不变 |
| 手动刷新(非轮询) | 三端点全拉、全应用(现状不回归) |
| 轮询 tick,board 200 | 走现装配路径(reuseItems / etagRef 更新,现状不回归) |

overview 页面归 e2e(board.spec / overview.spec 既有用例守住主路径),页面本身不造单测(skill 规矩)。

## 6. 验收标准

1. `npm test` 全绿(含新用例);`npx tsc --noEmit` 0 错;`npm run format:check` 绿;`node --test scripts/visual-lint.test.mjs` 绿(改前端必跑)。
2. `npm run ratio` ≥8:1(分子未减、分母未增)。
3. 手测(归 QA/人工):看板挂后台 30s×3,Network 每轮仅 1 条 `/board`(多数 304);304 轮无 React 重渲染(Profiler/组件计数)。

## 7. 开放决策清单

- deep tick 间隔(10 tick ≈5min)取票面建议值;若 PM 要别的窗口只改常量,不另立票。
