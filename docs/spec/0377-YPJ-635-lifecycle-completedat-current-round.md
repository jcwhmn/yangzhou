# 0377 — YPJ-635:completedAt 收敛为当前轮口径(重开票不再「实际完成早于实际开始」)

> 票:YPJ-635(V42 插队缓冲区,预估 2h)。2026-12-21 用户截图发现。
> 方案 = 票面 **A(派生口径收敛)**:与 `startedAt`(0262/YPJ-377)对称——当前状态非 FINAL → `completedAt = null`,历史轮完成时刻由 `prevSegments` 供给。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `LifecycleTimes.completedAt` | 加「当前轮未闭合(最后一条 history 的 to ∉ finalIds)→ null」守卫;**仍取最近迁入 FINAL**,只是要求它属于当前轮 |
| `api/src/test/.../LifecycleTimesTest.kt` | `completedAt` 用例反转:重开未再完成 → null(原用例「reopen 保留上次」删除);新增「重开后再完成 = 新时刻」 |
| `itemgroup/GroupLifecycleTimes` + 同名测试 | **同型同改**(组侧 0377 语义一致;测试同句式反转) |
| `ProjectService.gantt()` `actualEnd` | 公式不变(LifecycleTimes 内部已收敛);SRS §6.6 的 `rework` 判定失效面见下 |
| `web/.../GanttChart.tsx:113-114,255`、`HoverCard.tsx:49-57` | **删 rework 分支**:`actualEnd` 非空 ⟺ 当前轮已完成(状态必 FINAL),「返工中」行不再存在;`actRight` 的 `isFinal && r.actualEnd` 收敛为 `r.actualEnd`;HoverCard「上次完成(返工中)」块删 |
| `web/.../GanttChart.test` / fixtures | `rework` 用例改写/删除;fixture `actualEnd` 语义不变(仅 FINAL 行非空) |
| `backend/script/api.http` | 既有 completedAt 断言核对:重开场景断言改 null |
| `docs/requirement/甘特图 SRS.md` §6.6 | 反向修订:「FINAL 后返工按进行中渲染」整段删(该形态不再可达);`spec/V31/0150`、`spec 0171` As-built 补记 |
| `ItemsApiTest` / 集成 | 重开场景断言核对(见用例矩阵) |

**消费方核对(全项目 grep `LifecycleTimes.completedAt`)**:`ItemService` 详情/列表、`ItemGroupService`(组自身 + `perItem` 聚合)、`ProjectService.gantt`、`MetricsService` **不经过它**(自带 `completionTs`),零改动。

## 1. 设计

```text
completedAt(hist, finalIds) =
  hist 最后一条的 to ∈ finalIds ? 那条 createdAt : null
```

- 实现比守卫更简:直接把 `lastOrNull { to in finalIds }` 换成 `last().takeIf { it.toStatusObjectId in finalIds }?.createdAt`(`hist` 空 → null,原有行为)。**不需要**知道当前状态对象,history 末条即真相。
- `prevSegments` 不变:已闭合轮次(含历次完成时刻段)继续供 Hover/未来报表。
- 甘特 `rework` 语义随之自然消亡:`actualEnd` 非空 ⟺ 当前轮迁入过 FINAL ⟺ `statusType == FINAL`(同一 history 链两侧一致);黄条「延伸今天」的返工行不再存在,`doing` 判定退化为 `actualStart != null && actualEnd == null`。
- 不动 `MetricsService`(flow/cfd 自带口径,做的是历史统计,「末次完成」语义在那里仍正确)。
- `ItemGroupService.perItem` 聚合(`lastItemCompletedAt = max(completedAt)`)自动收敛:非 FINAL 票不再贡献完成时刻,组的「末次完成」不再被重开票的历史轮拉低/虚高。

## 2. 现状实锤(票面已证)

- `LifecycleTimes.startedAt` = 当前轮;`completedAt` = 历史最后一次迁入 FINAL → 重开后倒挂。
- 甘特已用 rework 规则打补丁(SRS §6.6),导出/报表无保护 → 方案 A 收敛后补丁整体删除。

## 3. 用例矩阵

| # | 层 | 用例 | 断言 |
|---|---|---|---|
| 1 | 单测 LifecycleTimes | `rows(s1,s2)`(未完成) | null |
| 2 | 单测 LifecycleTimes | `rows(s1,s2,s3)`(完成) | at(30) |
| 3 | 单测 LifecycleTimes | `rows(s1,s2,s3,s2)`(重开未再完成) | **null**(原 at(30),反转) |
| 4 | 单测 LifecycleTimes | `rows(s1,s2,s3,s2,s3)`(重开后再完成) | **at(50)**(新一轮完成时刻) |
| 5 | 单测 GroupLifecycleTimes | 同 3/4 句式 | 同 3/4 |
| 6 | 单测 GanttChart | fixture:actualEnd 非空 + statusType 非 FINAL | **该 fixture 删除**(不可达);`rework` 相关断言删 |
| 7 | 单测 GanttChart | FINAL 行完整实际条 | 几何不变(actRight 收敛后等价) |
| 8 | 集成 ItemsApiTest | 重开场景(若既有) | completedAt=null;无既有则补一例:Done→重开 → `GET /items/{id}` `completedAt=null,startedAt=null/新值` |
| 9 | api.http | 既有 completedAt 断言 | 核对无「重开保留」假设;有则改 null |

## 4. 验收标准

1. 反向探针:还原 `completedAt` 旧公式 → 用例 3 红(报 at(30));还原 rework 判定 → 编译错(分支已删)或用例红,取证记 As-built。
2. `gradle build` + `:api:integrationTest` 全量绿;`pnpm test` / `tsc --noEmit` / `format:check` / `ratio` / `visual-lint` 全绿。
3. 重开票详情页右栏不再出现「实际完成 < 实际开始」(manual,归 QA);甘特无回归(FINAL 行几何不变、返工黄条形态消亡)。
4. SRS §6.6 与 spec 0150/0171 As-built 修订随本票落。

## 4.1 As-built(2026-12-21,老二)

- 生产改动面:`LifecycleTimes.completedAt`(1 行公式)+ `GroupLifecycleTimes.completedAt`(同型)+ `Repositories.completedAtByItemIn`(SQL 下推同步收敛:由「DISTINCT ON 末条迁入 FINAL」改为「末条迁移就是迁入 FINAL」,与内存公式逐字等价)+ 前端 GanttChart 删 `rework` 分支(3 处)/HoverCard 删「上次完成」块。
- **YPJ-575 下推口径遗漏预判**:首跑 integrationTest 红了 `ItemsApiTest`(list vs detail 双算不一致)与 `LifecycleTimeApiTest`(B3B5 旧断言)——前者正是 SQL 下推没跟公式同步;补 SQL 后全量绿 13m02s。
- 反向探针(未提交):`completedAt` 换回旧公式 `lastOrNull { to in finalIds }` → 单测红(重开用例期望 null 得旧值);还原后绿。
- 验证:`gradle build` 1m43s;`:api:integrationTest` 全量 13m02s;`npm test` 1220/1220(107 files,净减 5 个 rework 用例行);`tsc --noEmit` 0;`format:check` 干净;`ratio` 16.43 PASS;`visual-lint` 0 fail。
- SRS §6.6、§3 表、验收项、§13.2 已反向修订;spec 0171/0150 各补 As-built。
- api.http 补「项目状态 id 存变量」+「完成→重开→completedAt=null」用例;ItemsApiTest 重开票补 null 断言;LifecycleTimeApiTest B3B5 反转。

## 5. 开放决策

1. `HoverCard` 的「历史轮」列表已在(prevSegments),本票不再加「历史完成时刻」单列(段信息已含)。
2. 已发布语义解释变更(⚠️ 显要):`ItemDto.completedAt`、`GanttRow.actualEnd` 对「重开未再完成」的票从「末次完成时刻」变 **null**——这正是本票目的(消除倒挂),前端唯一消费方(详情右栏 + 甘特)同步改;若有外部脚本依赖旧值需自行改用 `prevSegments`。
3. `GroupLifecycleTimes.completedAt`(组重开)同型反转:组回退后组「实际完成」也置 null —— 与票面「重开票」同类,一并收敛。