# spec 0262 — YPJ-377 回退 To Do:startedAt 改「当前轮起点」+ 甘特 Hover 前导轮明细

> 票:YPJ-377(4h,V35)。来源:回退残留把 V35「首 item 开始」污染到 11-01。
> 2026-12-09 用户拍板(四轮设计讨论后的结论):
> ① startedAt 口径改为**当前轮起点**——甘特实际条不再被上几轮拉宽;
> ② 工时**总计**口径不变(历史轮 + 补时全算),账务不因回退丢失;
> ③ 前导轮 / 补时**不进甘特几何**(不画特殊色条、不参与排序锚与包络),只在 Hover 卡列明;
> ④ 补时明细(逐条 time_entry)**本票不做**,另立票(见 §非目标)。

## §0 影响面清单(development.md 前置硬门)

| 面 | 本票答案 |
|---|---|
| 入口 | 无 REST 契约形状变化。语义变更落在派生值:所有读 `ItemDto.startedAt` / `GanttRow.actualStart` / 组 `startedAt` 的出口(表格视图、详情页、甘特、聚合面板 `firstItemStartedAt`)。写入口不新增:回退仍是既有 `items move` / groups `action`。 |
| 数据面 | **零 schema、零迁移、零存量修数据**。库中既有 3 条脏数据(YPJ-98/130/209,均已回退待办)改口径后派生值自动变 null,污染自然消失——票面「走 API 清残留」在纯派生架构下无对象可清(0171 C 案)。 |
| 视图 | item DTO `startedAt`、甘特 `actualStart`/条左端/行序/父包络/未排期判定、聚合 `firstItemStartedAt`、甘特 Hover 卡(新增前导轮与工时合计)。**工时总计 `totalMinutes` 不变**。 |
| 可观测面 | 无变化(不新增日志与事件)。 |
| 反向操作 | 无。回退后再开始会重新打戳(公式天然如此),人工无需操作。 |

## ① 需求

### 目标

1. `LifecycleTimes.startedAt` 语义由「首次迁出 START」改为「**当前轮起点** = history 尾部连续非 START 段的首条 createdAt」;当前停在 START(待办)时为 `null`。
2. `GroupLifecycleTimes.startedAt` 同构修改(0174 要求两侧逐字锚定)。
3. 甘特行新增 `prevSegments`(已闭合的非 START 段列表,供 Hover 展示前导轮),前端 Hover 卡显示前导轮与工时合计。
4. 文档同步:甘特 SRS §3.4/§3.6 口径注记、0171 spec 追加「被 0262 修订」指注。

### 非目标

- 不改 `totalMinutes`(工时总计)口径,工时仍是历史全量 + 补时。
- 不在甘特上画前导轮/补时特殊色条(P2/P3 均否决,2026-12-09 拍板)。
- 不展示补时逐条明细(GanttRow 不新增 time_entry 明细;未与手工计时可区分,另票)。
- 不改 `completedAt`(最近迁入 FINAL)口径。
- 不改 `group_status_history`/`item_status_history` 写入侧。
- 不改聚合查询代码(公式改后 `mapNotNull` 自动剔除停待办成员)。

### 真值表(item;A=START 型如 To Do,B=ACTIVE 如 In Progress,C=FINAL 如 Done)

| # | history 序列(createdAt 升序) | 当前状态 | startedAt 新 | startedAt 旧(0171) | completedAt | 甘特实际条(新) |
|---|---|---|---|---|---|---|
| 1 | [A] | 待办 | null | null | null | 无 |
| 2 | [A,B] | 进行中 | B | B | null | B → 今天 |
| 3 | [A,B,C] | 完成 | B | B | C | B → C(绿) |
| 4 | [A,B,A] | **回退待办** | **null** | B ← 污染源 | null | **无**(见开放决策 D1) |
| 5 | [A,B,A,B] | 重新进行中 | 第二次 B | 首次 B | null | 第二次 B → 今天 |
| 6 | [A,B,A,B,C] | 完成 | 第二次 B | 首次 B | C | 第二次 B → C |
| 7 | [A,B,C,B] | 完成后重开 | 重开 B | 首次 B | C(保留) | 重开 B → 今天(黄,返工) |
| 8 | [A,B,C,A] | 完成后回退待办 | **null** | 首次 B | C(保留) | 无条 + 无点(见 D1) |
| 9 | [A,C] | 直建完成 | null | null | C | 完成点(零宽,H5) |
| 10 | [B] | 直建进行中 | B | B | null | B → 今天 |
| 11 | [A,B,A,B,A] | 二次回退待办 | **null** | 首次 B | null | 无 |

组侧(GroupLifecycleTimes)与上表 #1–#11 逐行同构,以组状态史代入。

`prevSegments`(Hover 用):#4/#5/#6 → `[(B,A)]`;#7 → `[(B,C)]`;#11 → `[(B,A),(B,A)]`;其余空。

## ② 详细设计(代码级)

### 1. `backend/api/src/main/kotlin/yangzhou/api/business/item/LifecycleTimes.kt`

```kotlin
/** 当前轮起点:尾部连续非 START 段的首条 createdAt;当前停在 START(回退)则 null。 */
fun startedAt(histories, startIds) =
    histories.takeLastWhile { it.toStatusObjectId !in startIds }.firstOrNull()?.createdAt

/** 已闭合轮次:每次「迁出 START → 迁回 START」记一段,当前未闭合轮不计。Hover 前导轮用。 */
fun prevSegments(histories, startIds): List<Pair<Instant, Instant>> {
    val out = mutableListOf<Pair<Instant, Instant>>()
    var open: Instant? = null
    for (h in histories) {
        val inStart = h.toStatusObjectId in startIds
        if (open == null && !inStart) open = h.createdAt
        else if (open != null && inStart) { out += open to h.createdAt; open = null }
    }
    return out
}
```

`completedAt` 不变。

### 2. `backend/api/src/main/kotlin/yangzhou/api/business/itemgroup/GroupLifecycleTimes.kt`

`startedAt` 同构改 `takeLastWhile { it.toGroupStatusObjectId !in startIds }`;注释锚点改指 0262。组侧不加 prevSegments(组甘特 Hover 无此需求,不投机)。

### 3. `backend/api/src/main/kotlin/yangzhou/api/business/project/ProjectService.kt`

- `GanttRow` 新增 `val prevSegments: List<GanttPrevSegment> = emptyList()`;
  `data class GanttPrevSegment(val startedAt: String, val endedAt: String)`。
- 行生成处(`:458` 附近)填 `prevSegments = LifecycleTimes.prevSegments(hist, startIds).map { ... }`。
- **排序锚 / 包络 / 未排期判定代码零改动**——`actualStart` 语义变化自动传导(前导轮不参与)。

### 4. 前端

- `web/app/p/[key]/gantt/types.ts`:`GanttRow` 加 `prevSegments: GanttPrevSegment[]`(容错 `?? []` 标注可空)。
- `web/app/p/[key]/gantt/components/HoverCard.tsx`:在「实际:…」行后加:
  - `工时合计:{fmtH(totalMinutes/60)}`(totalMinutes > 0 时);
  - 每段前导轮:`上一轮:{fmtDateTime(s)} → {fmtDateTime(e)}`。
- 不新增条、不改 `ActualBar`/`GanttChart` 几何。

### 5. 文档

- `docs/requirement/甘特图 SRS.md` §3.4/§3.6:actualStart 口径补「当前轮(0262/YPJ-377)」,并写明「前导轮与补时不进几何,走 Hover」。
- `docs/spec/0171-…md` 顶部加一行「> 0262(YPJ-377)修订 startedAt 为当前轮起点;completedAt 不变」。

### 否决的备选

| 备选 | 否决理由 |
|---|---|
| 保持首次口径,只改聚合过滤(方案 B) | 甘特实际条仍被拉宽,只治了面板一处;污染点在选择口径而非聚合。 |
| 甘特实际条改由 time_entry 并集派生(方案 C2) | 补时可落未来 → 出现「未来已完成」条;且需多段几何(排序锚/包络/未排期全链改),成本 1.5–2d。 |
| 前导轮画特殊色条(P2) | 同上几何链;收益仅是可见性,与 Hover 重复。 |
| 装饰性前导短带(P3) | 违反 SRS「同刻度」铁律:条不与刻度对齐即成为装饰。 |
| 回退清工时(C3) | 违背「工时=已发生事实」,丢账务历史。 |

## ③ 测试与手工验收

### 集成测试(`backend/api/bin/integrationTest`)

1. `LifecycleTimeApiTest` 既有 `B4_打回待办_startedAt保留首次` **反转**为 `打回待办_startedAt为null`。
2. 新增:B5 回退后再开始 → startedAt = 第二次开始时刻;B6 完成后重开 → startedAt = 重开时刻、completedAt 保留;B7 prevSegments 段数与端点。
3. `ItemGroupApiTest` 组侧 #4/#5 同构断言更新。
4. DTO↔甘特同值不变式(`LifecycleTimeApiTest:155`)继续绿。
5. `ItemGroupApiTest:577`(firstItemStartedAt = item startedAt)在回退后再开始场景下仍绿。

### 前端测试(vitest)

- `HoverCard` 新增行:HoverCardLegend.test.tsx 补 `prevSegments` 与 totalMinutes 渲染断言。
- `GanttBars.test.tsx`:回退待办行(actualStart=null、actualEnd=null)不画条。

### 手工验收(dev 3001 / api 8081;落 `docs/testing/manual-cases/2026-12-09-YPJ-377.md`)

- [ ] 待办 item → In Progress → 甘特条从开始时刻画到今天。
- [ ] 回退 To Do → 甘特条消失;详情页 startedAt 为空。
- [ ] 再进 In Progress → 条从新时刻起;Hover 显示「上一轮 …」。
- [ ] 完成 → 条 = 当前轮起点 → 完成时刻;Hover 工时合计 = 全部轮次。
- [ ] V35 聚合「首 item 开始」不再显示 11-01。
- [ ] `gradle build` + 全量 `integrationTest` 绿;`pnpm vitest` 绿;`api.http` 无需改(形状未变)。

## 开放决策

- **D1(需用户复验观感)**:回退待办后 `actualStart=null`、`actualEnd=null`(#4),而 `[A,B,C,A]`(#8)残留 `actualEnd=C`。前端 `unscheduled` 判定含 `!actualEnd`,故 #8 仍在「已排期」区但无条无点(`completeDot` 要求 `isFinal`),呈一行空白。#4 无 actualEnd → 落入未排期组。若复验觉得 #8 空白行碍眼,再议「FINAL 史在但当前非终态」是否降级入未排期(属独立小改)。
- **D2**:补时逐条明细(与手工计时不可区分)是否要 source 标记——另立票,本票不做。

## As-built

实现与 spec 的差异(均已在码内留注):

1. **公式补一轮次边界**:spec 初稿写「尾部连续非 START 段首条」,实测发现 FINAL 不是 START——`[ToDo, IP, Done, IP]` 尾部连续段会回溯到首次 start,重开不生效。实装改为「迁出 START 或从 FINAL 迁出 → 新一轮起点」,以 `fromStatusObjectId` 判;`from` 缺失(老数据/测试桩)按前一条 `to` 推断(`LifecycleTimes.startedAt`)。
2. **聚合代码零改动**:公式改后 `ItemGroupService:396` 的 `mapNotNull` 自动剔除停待办成员;`ItemGroupApiTest:577` 同值不变式仍绿。
3. **`prevSegments` 只进 DTO/Hover**:甘特几何(`GanttChart`/`useEnvelope`/排序锚/未排期)零改动,符合拍板「几何归几何、账务归账务」。
4. **补时明细不做**:`time_entry` 无 source 之外的标记可区分补时/手工计时,`GanttRow` 不新增明细字段;Hover 只显工时合计,补时逐条另票。
5. **D1 空白行待用户复验**:`[ToDo, IP, Done, ToDo]` 残留 `actualEnd`,前端 `unscheduled` 判定含 `!actualEnd`,故不入未排期组,呈空白行;未改判定(避免动已完成点落位)。

验证:
- 单测 `LifecycleTimesTest` 4 例、`GroupLifecycleTimesTest` 2 例绿。
- 全量 `gradle build` 绿;全量 `:api:integrationTest` 绿(440+;首轮 `AccessLogFilterTest` 一次 flaky 并发日志截获,单跑与全量复跑均绿)。
- 前端 66 文件 857 测试绿;`tsc --noEmit` 绿;prettier 绿;`npm run ratio` 13.99 PASS。
- 手工验收见 `docs/testing/manual-cases/2026-12-09-YPJ-377.md`(待用户复验)。
- `api.http` 无需改:无请求/响应字段删除,仅 `GanttRow` 新增 `prevSegments`(向后兼容)。