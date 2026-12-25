# 0423 — 工时三口径:阶段历时与人时补录

> status: draft(待用户过目拍板) · item: YPJ-661(伞票 YPJ-655) · date: 2026-12-27 · 老二
> 决策来源:`docs/spec/0422-YPJ-656-nomination-and-roles.md` §4.4/§6.7;`docs/planning/2026-12-24-待拍板决策登记簿.md` §E(D33/D35/D38)
> 先例:spec 0254/0255/0257/0258(工时引擎与修正)、spec 0124(项目工时报表)、spec 0032/0037(status_history 与 Flow Metrics)

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 票详情「工时」页签(三口径 + 补录人时)/ 项目工时页 `/p/[key]/time`(分列 + 阶段历时)/ `api.http` 手测脚本 / CLI 无 |
| 数据面 | **只读派生** `item_status_history` + `time_entry` + `status` + `item`;**不新增表、不新增列、不写迁移**;不改 auto 引擎数据;`totalMinutes` 保留兼容语义(总合计),新增口径拆分字段 |
| 视图 | 票详情「工时」页签:三口径并排卡片、移除单一合计;票详情侧栏工时摘要改双值;项目工时页:按人/按天/按类型拆成人时与分支跨度、新增按状态阶段历时表;看板/甘特/表格**不变**(`totalMinutes` 仍作覆盖进度兼容值) |
| 可观测面 | 无新增 activity kind、无新通知、无组时间线事件;读端点无副作用;补录沿用既有 `time_logged` 留痕 |
| 反向操作 | 修正/确认/删除工时条目只影响对应口径;删除 auto 写墓碑后分支跨度减少;删除/软删票从项目阶段聚合排除;票重开/回退产生新阶段段(旧段保留);状态重入按次累加;无历史行的老票按当前状态回落;进行中计时按既有 `minutesOf(now)` 折算 |

**架构破坏标注**:无。纯读侧派生 + 契约加法;不改 `WorkTimeEngine` auto 口径(120min 单段封顶保留),不做 D34 非活跃截断(独立票),不落库阶段历时(避免第二真相源)。

## 1. 目的与范围

### 1.1 现状实锤

| 事实 | 出处 |
|---|---|
| `item_status_history` 已记录每次状态迁移:`from_status_id`/`to_status_id`/`created_at`/`source`(created/manual/github),索引 `(item_id, created_at)`;同状态 no-op 不写行 | V31,`ItemStatusHistoryApiTest` |
| 状态史**无 HTTP 接口**;现只被 `LifecycleTimes`/Metrics/甘特派生内部读取,仓库已有 `findByItemObjectIdInOrderByCreatedAtAscIdAsc` 与 `forProject(projectId)`(自动排除软删 item) | `Repositories.kt`,`LifecycleTimes.kt` |
| `Status` 有 `statusType ∈ {START, ACTIVE, FINAL}` 与 `position`,可按项目取序 | `Entities.kt`,`StatusRepository` |
| `time_entry.source` 仅 `manual`/`auto`;`source_key` 是 auto 段稳定锚,**确认/修正冻结为 manual 时保留 source_key** | V86/V87,spec 0254/0255 |
| 现有「工时」合计 = auto + manual 混算:`ItemTimeLog.totalMinutes`、`MemberSummary.totalMinutes`、`TimeReportDto` 三桶、`ItemDto.totalMinutes` | `TimeEntryService.kt`,`ItemService.kt` |
| 票详情「工时」页签已有:开始/停止计时、**补录(分钟+备注)**、建议落账、修正/删除、明细行 source 标记;补录默认归当前登录成员(`memberObjectId = me`),**不是**当前 assignee | `TimeLogTab.tsx`,`useItemTime.ts`,`TimeEntryService.kt:127-145` |
| 项目工时页 `/p/[key]/time` 只消费 `/time-report`,展示混合合计/按人/按类型/按天 | `web/app/p/[key]/time/page.tsx` |
| 表格/甘特 `totalMinutes` 参与覆盖进度兜底与悬停显示,不可直接改语义 | spec 0159,`GanttChart.tsx` |
| Flow Metrics 已有 `flow-times`(仅已完成票的 cycle/lead 天数)与 `aging`(仅当前状态) | `MetricsService.kt` |

**推论**:阶段历时的原始数据完整但零暴露;「工时」在各视图都把自动分支跨度与真人劳动混成一个数,导致 QA/手测人时和分支跨度互相污染。本票把三者分开算、分开呈现。

### 1.2 范围内

1. **阶段历时派生**:由 `status_history` 相邻迁移时刻差 + 当前开放段构成;按状态重入累加;项目级按状态聚合。
2. **两口径拆分**:分支跨度 = 分支区间派生段(含冻结副本);人时 = 真人手动计时/补录;既有合计字段保留兼容。
3. **呈现**:票详情「工时」页签三口径并排、项目工时页分列 + 阶段历时表,**不显示合成单一工时数**。
4. **补录入口**:沿用既有 `POST /items/{id}/time-entries`(manual、归记录人);在「人时」列显式挂「补录人时」表单(分钟+备注),不新增成员选择/日期字段。
5. 新增 `GET /items/{id}/phase-durations`、`GET /projects/{key}/phase-durations`。

### 1.3 非目标

- 不改 auto 口径与 `WorkTimeEngine`(120min 封顶保留);不做非活跃截断(D34,独立票);不重算历史 auto(D39,独立决策)。
- 不做 Runner/CI 机器时间单列(D38 的独立落点,不在本票);不把机器时间混进人时。
- 不做阶段历时的工作日历截断(墙钟口径,D35);不按 `from/to` 过滤阶段聚合(全量截至 `asOf`)。
- 不改 `item_status_history`/`time_entry` schema;不建阶段历时缓存表;不改甘特/表格/看板的 `totalMinutes` 兼容列。
- 不做阶段历时图表、导出、通知、activity 事件;不改 Flow Metrics 既有端点。

## 2. 术语

| 术语 | 定义 |
|---|---|
| **阶段段(phase segment)** | 票进入某状态到离开(或截至 `asOf` 未离开)的墙钟区间;由相邻 status_history 行构成 |
| **开放段(open/ongoing)** | 最后一条 status_history 的 `to` 状态,`exitedAt = null`,时长算到 `asOf` |
| **阶段历时(phase duration)** | 阶段段时长之和;墙钟时间,不扣周末/午休/非活跃 |
| **分支跨度(branch span)** | auto 引擎派生段及其冻结副本(`source='auto' OR source_key IS NOT NULL`)的分钟合计;单段封顶 120min 引擎口径不变 |
| **人时(human time)** | 真人显式登记的手动计时/补录(`source='manual' AND source_key IS NULL`)的分钟合计;归 `time_entry.member_object_id` |
| **asOf** | 本次读请求的服务器时钟快照(`Clock.instant()`),开放段折算到它 |

## 3. 数据语义

### 3.1 阶段段派生(纯函数,单点)

输入:按 `created_at ASC, id ASC` 排序的 status_history 行;`status` 词表;item 当前状态与 `createdAt`;`now`。

```text
若 history 为空(历史脏数据/迁移前无活动留痕):
  segments = [ 开放段 { status = item.statusObjectId, enteredAt = item.createdAt, exitedAt = null } ]
否则:
  对每行 h[i](i = 0..n-1):
    statusId  = h[i].to_status_object_id
    enteredAt = h[i].created_at
    exitedAt  = h[i+1]?.created_at            // 最后一行 = null(开放段)
    duration  = max(0秒, (exitedAt ?: now) - enteredAt)
```

- 归属只看每行 `to` 状态:**离开某状态的时刻 = 下一条迁移行的时刻**,与下行的 `from` 是否缺失无关(旧数据 `from=null` 不破坏时长)。
- 状态重入(如 ACTIVE → QA → ACTIVE → QA):每个阶段段独立保留;`byStatus` 累加 `totalSeconds`、`visitCount`。
- 反向时间戳(脏数据导致 `exitedAt < enteredAt`)按 0 秒,不报错。
- 状态被删(理论上 FK 阻止,防御兜底):`statusName = "未知状态"`,`statusType = "ACTIVE"`,仍按状态 id 聚合。
- 软删票:单票端点仍可读(与 `GET /items/{id}` 一致);项目聚合排除软删票(`forProject` 既有语义)。
- `totalSeconds`(单票)= 所有阶段段之和;连续历史下等于 `asOf - 首段 enteredAt`;有缺口时以段和为准。

### 3.2 聚合字段

- `StatusDurationDto`: `statusId`, `statusName`, `statusType`, `totalSeconds`(闭段+开放段截至 asOf 之和), `visitCount`(段数), `openCount`(其中开放段数), `avgSeconds = visitCount>0 ? totalSeconds/visitCount : 0`(整除去尾)。
- 单票 `byStatus` 与项目 `statuses` 同一结构、同一排序:**按状态 `position` 升序**;项目只输出 `visitCount > 0` 的状态。
- 同一 `asOf` 下,单票 `phases` 的段和 = 单票 `byStatus` 的值(可按状态 id 对账)。

### 3.3 两支口径拆分(人时 vs 分支跨度)

`time_entry` 行按 **source_key 是否为空的二划分**落到恰好一个口径:

```text
分支跨度行: source = 'auto'  OR  source_key IS NOT NULL
人时行:      source = 'manual' AND source_key IS NULL
```

- 「确认/修正 auto 段」会把 `source` 改成 `manual` 但**保留 `source_key`**(spec 0255),因此冻结后的段仍归**分支跨度**,不会把 auto 段混进人时。
- 手动计时(计时结束行)、补录分钟、GitHub 建议落账(`startedAt/endedAt` 直填)均 `source='manual', source_key IS NULL` → 人时,归记录成员。
- 不变量:两口径分钟之和 = 既有 `totalMinutes`(未改口径);每条 time_entry 只进一个口径。

### 3.4 既有字段兼容

- `ItemTimeLog`、`MemberSummary`、`TypeMinutesDto`、`DayMinutesDto` **保留** `totalMinutes`/`minutes` 原义(= 两口径之和);新增 `humanMinutes` 与 `branchSpanMinutes`。
- `ItemDto.totalMinutes`(列表/表格/甘特覆盖兜底)不改;目标呈现面不再展示混合合计。

## 4. 接口契约

全部读端点走 `ProjectGuard.requireMember`;非成员 403,不存在 404。

```http
GET /api/items/{itemId}/phase-durations
GET /api/projects/{key}/phase-durations
```

响应(单票):

```jsonc
{
  "itemId": "uuid",
  "asOf": "2026-12-27T10:00:00Z",
  "totalSeconds": 276900,
  "phases": [
    { "statusId": "uuid", "statusName": "To Do", "statusType": "START",
      "enteredAt": "2026-12-20T09:00:00Z", "exitedAt": "2026-12-20T10:00:00Z",
      "durationSeconds": 3600, "ongoing": false },
    { "statusId": "uuid", "statusName": "QA", "statusType": "ACTIVE",
      "enteredAt": "2026-12-27T08:00:00Z", "exitedAt": null,
      "durationSeconds": 7200, "ongoing": true }
  ],
  "byStatus": [
    { "statusId": "uuid", "statusName": "QA", "statusType": "ACTIVE",
      "totalSeconds": 7200, "visitCount": 1, "openCount": 1, "avgSeconds": 7200 }
  ]
}
```

响应(项目):

```jsonc
{
  "projectKey": "YPJ",
  "asOf": "2026-12-27T10:00:00Z",
  "statuses": [
    { "statusId": "uuid", "statusName": "QA", "statusType": "ACTIVE",
      "totalSeconds": 86400, "visitCount": 5, "openCount": 1, "avgSeconds": 17280 }
  ]
}
```

工时既有端点响应**加法字段**(不删不改旧字段):

```jsonc
// GET /api/items/{itemId}/time-entries
{ "entries": [ /* 原样,含 source */ ],
  "totalMinutes": 210, "humanMinutes": 90, "branchSpanMinutes": 120 }

// GET /api/projects/{key}/time-summary、GET /api/projects/{key}/time-report 的 byMember
{ "memberId": "uuid", "displayName": "老二",
  "totalMinutes": 210, "humanMinutes": 90, "branchSpanMinutes": 120, "entryCount": 3 }

// GET /api/projects/{key}/time-report 的 byType / byDay 条目
{ "typeKey": "task", "typeName": "任务",
  "minutes": 210, "humanMinutes": 90, "branchSpanMinutes": 120, "entryCount": 3 }
{ "date": "2026-12-27", "minutes": 210, "humanMinutes": 90, "branchSpanMinutes": 120 }
```

错误:沿用统一错误形状;`404 ITEM_NOT_FOUND`/`PROJECT_NOT_FOUND`,无新增业务错误码;`include`/`from/to` 等既有参数不扩展到阶段端点。

## 5. 前端设计

### 5.1 票详情「工时」页签

- 顶部三列并排卡片,各自独立数值、**没有合计**:
  - **人时**:`humanMinutes`;副文案「手动计时/补录 · 归记录人」。计时开始/停止、**补录人时(分钟+备注)** 表单挂在人时列下(复用既有 POST);按钮文案 `补录人时`。
  - **分支跨度**:`branchSpanMinutes`;副文案「GitHub 分支自动段 · 单段封顶 120min」。
  - **阶段历时**:`phase-durations.totalSeconds`;副文案显示当前状态与时长(开放段 `ongoing=true`,如「当前 QA 2h 15m」),下方可展开/直列按状态小表(状态 / 时长 / 次数)。
- 明细列表保留原样:成员、起止、分钟、`source` chip(手动/自动)、修正/删除、争议提示。
- 阶段端点失败不影响另外两口径加载:阶段卡片就地显示「阶段历时加载失败」,不弹全局错误覆盖工时数据。
- 侧栏工时摘要由单一合计改为并列双值:`人时 X · 分支跨度 Y`。

### 5.2 项目工时页 `/p/[key]/time`

- 页头**移除**混合「项目合计」,改为两个并列值:`人时合计` 与 `分支跨度合计`。
- 按人卡片:每人显示 `人时 X · 分支跨度 Y`;进度条按人时口径画(不再拿混合合计)。
- 图表:
  - 按人:两组柱(人时 / 分支跨度);
  - 按类型:每组两柱(人时 / 分支跨度);
  - 按天:两条线(人时 / 分支跨度)。
- 新增「按状态阶段历时」表格(数据来自 `GET /projects/{key}/phase-durations`):列 = 状态 / 累计 / 次数 / 平均 / 进行中;空数据文案「暂无阶段历时」。
- 任一区块失败局部提示,不阻断其余区块。

### 5.3 操作流程(状态×动作→行为真值表)

| 当前状态/动作 | 结果 | 留痕/刷新 |
|---|---|---|
| 打开工时页签 | 拉 time-entries + phase-durations;三口径分别显示;无记录时人时/分支跨度显示 0,阶段仍按状态史显示 | 只读 |
| 补录人时(分钟>0+备注) | `POST` 落 `source=manual, source_key=null, member=当前成员`;人时增加,**分支跨度不变**,即使当时 assignee 是别人 | 既有 `time_logged`;重拉 time-entries |
| 补录分钟空/≤0 | 按钮禁用(前端)/后端 400;不产生记录 | 无 |
| 开始计时(ACTIVE 票) | 人时新增计时中条目,按 now 折算;分支跨度不变 | 既有 `time_started` |
| 开始计时(非 ACTIVE 票) | 保持现有确认弹窗,确认迁 ACTIVE 后计时(YPJ-396 不变) | 状态迁移留 status_history |
| 修正 auto 段分钟/备注或确认 | `source` 变 manual 但保留 `source_key` → **仍归分支跨度**,数值变化落在分支跨度;人时不变 | 既有审计/修正留痕 |
| 修正 manual 段分钟/备注 | `source=manual, source_key=null` → 人时变化;分支跨度不变 | 既有留痕 |
| 删除 auto 段 | 写墓碑抑制重建;分支跨度减少;人时不变 | 既有 delete 留痕 |
| 删除 manual 段 | 硬删;人时减少;分支跨度不变 | 既有 delete 留痕 |
| 票状态迁移(含 GitHub 自动) | 旧阶段段闭合、新段开启;下次加载阶段历时刷新(当前状态变化即重拉) | status_history 既有 |
| 票重开/回退 | 新增阶段段,历史段保留;同状态重入累加 `visitCount/totalSeconds` | status_history 既有 |
| 老票无 status_history | 单开放段:当前状态、`enteredAt=item.createdAt` | 纯派生 |
| 删除/软删票 | 单票端点仍可读(与详情一致);项目阶段聚合排除该票 | 既有软删 |
| 阶段端点加载失败 | 人时/分支跨度正常显示;阶段卡片显示加载失败 | 局部错误 |
| 无权限访问任一端点 | 403;不泄露数据 | 统一错误 |

### 5.4 页面示意图(ASCII)

票详情「工时」页签:

```text
┌ 工时 ─────────────────────────────────────────────────────────────┐
│ ┌ 人时(手动) ─────┐ ┌ 分支跨度(自动) ─┐ ┌ 阶段历时(墙钟) ─────────┐ │
│ │ 1h 30m          │ │ 2h 00m          │ │ 3d 4h                    │ │
│ │ 手动计时/补录   │ │ 单段封顶 120min │ │ 当前 QA 2h 15m           │ │
│ │                 │ │                 │ │ To Do 1h · 开发 2d · QA… │ │
│ └─────────────────┘ └─────────────────┘ └──────────────────────────┘ │
│ [开始计时/停止]  补录人时:[分钟] [备注] [补录人时]                  │
│ 明细: 成员 · 区间 · 时长 · [手动|自动] · [修正] [删除]             │
└───────────────────────────────────────────────────────────────────┘
```

项目工时页:

```text
CHE · 工时与阶段
人时合计 5h 20m  ·  分支跨度合计 7h 10m
┌ 按人 ──────────────────────────────┐ ┌ 按状态阶段历时 ────────────────┐
│ 成员A  人时 1h  · 分支跨度 2h      │ │ 状态  累计  次数  平均  进行中  │
│ 成员B  人时 4h20m · 分支跨度 5h10m │ │ QA    6h    3     2h    1       │
└────────────────────────────────────┘ └─────────────────────────────────┘
[按人柱图(人时/分支跨度)] [按类型柱图(人时/分支跨度)] [按天线图(人时/分支跨度)]
```

## 6. 详细设计

### 6.1 后端文件与改动

```text
新增 backend/api/src/main/kotlin/yangzhou/api/business/time/PhaseDurationService.kt
  - object PhaseDurationMath(纯函数,可单测):
      segments(histories, fallbackStatusId, fallbackEnteredAt, now) -> List<RawSegment>
      aggregate(segments, statuses) -> List<StatusDurationDto>
      (源:item_status_history ordered by createdAt,id; 不依赖 Spring)
  - Service(注入 ItemRepository/ItemStatusHistoryRepository/StatusRepository/
            ProjectRepository/ProjectGuard/Clock):
      itemDurations(itemId): guard.requireMember(item.projectObjectId); 取 item(含软删可读);
        historyRepo.findByItemObjectIdInOrderByCreatedAtAscIdAsc(listOf(itemId)); 状态词表 map; now=clock.instant()
      projectDurations(key): project; items=未删列表; historyRepo.forProject(project.objectId);
        对有 history 的按项算段,无 history 的按回落开放段;聚合全部;按 status.position 排序
新增 backend/api/src/main/kotlin/yangzhou/api/business/time/PhaseDurationController.kt
  - GET /api/items/{itemId}/phase-durations
  - GET /api/projects/{key}/phase-durations(controller 先 projectGuard.requireMember(key))
改   backend/api/src/main/kotlin/yangzhou/api/business/time/TimeEntryService.kt
  - DTO 加法字段 ItemTimeLog/MemberSummary/TypeMinutesDto/DayMinutesDto(humanMinutes/branchSpanMinutes)
  - companion 加 isBranchSpan/isHuman(按 §3.3);listForItem/summary/report 分组求和时同时产出两口径
  - dayBuckets/typeBuckets 扩展承载两口径(保留原 minutes/totalMinutes)
改   backend/api/src/test/... TimeDtoTest/TimeEntryServiceUnitTest 覆盖拆分与冻结 auto 不跨口径
改   backend/script/api.http 增两个 phase-durations 样例 + 校验 time-report 新字段
```

不新增 repository 查询(复用既有方法),不新增 migration,不改 `WorkTimeEngine`。

### 6.2 前端文件与改动

```text
改 web/app/p/[key]/i/[itemId]/types.ts        PhaseDurations/PhaseSegment/StatusDuration 类型
改 web/app/p/[key]/i/[itemId]/hooks/useItemTime.ts
   - 并取 /items/{id}/phase-durations;暴露 phaseDurations、phaseError、reloadPhaseDurations
   - 传 statusObjectId 依赖:票状态变化时自动重拉阶段(不额外轮询)
改 web/app/p/[key]/i/[itemId]/components/TimeLogTab.tsx
   - 顶部三列卡片;移除单一 totalMinutes 展示;补录表单挂人时列(文案「补录人时」)
   - 阶段卡片含当前开放段与 byStatus 小表;失败局部提示
改 web/app/p/[key]/i/[itemId]/components/ItemSidebar.tsx
   - 工时摘要显示「人时 X · 分支跨度 Y」
改 web/app/p/[key]/time/page.tsx
   - 页头双合计;按人卡片/三图按两口径拆分;新增阶段历时表(独立拉 /phase-durations)
改 web/lib/texts.ts
   - 新增中文键:human/branchSpan/phaseDuration/phaseCurrent/phaseFailure/phaseEmpty/
     phaseStatusCol/phaseTotalCol/phaseCountCol/phaseAvgCol/phaseOpenCol/backfillHuman/
     humanHint/branchSpanHint/totals 等;文案外置,不写死
测试
  - TimeLogTab.test.tsx:三口径显示、补录只增人时、阶段失败局部提示、冻结 auto 仍在分支跨度
  - time 页面单测(或 ProjectTimePanel 同级):按人/图拆分、阶段表、空态
  - e2e/time.spec.ts 回归不受影响(原「手动/修正/删除」路径仍绿)
```

### 6.3 否决的备选

| 备选 | 否决理由 |
|---|---|
| 复用 `metrics/flow-times` 或 `aging` | flow-times 只算已完成票 cycle/lead(天),aging 只算当前状态;拿不到每票每状态历史段与项目状态聚合 |
| 新建阶段历时表/物化列 | 第二真相源,需迁移与回填且要处理状态史修正;现状 append-only 纯派生即够 |
| 用工作日历扣午休/周末算阶段历时 | D35 明确墙钟口径;会让「QA 阶段等待」失真,且与 D34 独立票边界混淆 |
| 人时按 `source='manual'` 划分 | 冻结 auto 段也变成 manual(保留 source_key),会把分支跨度错算到人时;必须按 source_key 二划分 |
| 把 `totalMinutes` 改成只算人时 | 破坏表格/甘特覆盖进度兼容;改用加法字段,目标呈现面弃用混合数 |
| 新增补录专用端点/成员选择/日期字段 | 现有 `POST /time-entries` 已支持 manual 补录且归当前成员;新增契约属不同需求(见 §9 开放决策) |

## 7. 垂直切片(按端到端价值)

| 切片 | 内容 | 验证绿 |
|---|---|---|
| S1 票详情三口径 | `PhaseDurationMath/Service/Controller`(单票端点)+ `TimeEntryService` 拆分字段 + 票详情三列/补录人时/侧栏 + 单测/集成/组件测试 | 构造已知进出票,接口段和与 status_history 对账;补录 30m → 人时 +30、分支跨度不变;阶段 UI 显示当前 QA 段 |
| S2 项目工时页 | 项目阶段聚合端点 + `time-report/summary` 拆分字段 + 项目工时页分列/阶段表 + 测试 | 项目页无混合合计;按人拆分正确;阶段表按状态聚合且排除软删票 |

(两切片可分别 commit 绿点;合计 1d,不拆更多层。)

## 8. 验收与测试

- 单测 `PhaseDurationMathTest`:创建→三次迁移→开放段;状态重入累加;同秒迁移;反向时间戳归 0;无 history 回落;聚合 avg/排序。
- 集成 `PhaseDurationApiTest`(构造票:create 进 To Do → 迁开发 → 迁 QA → 迁 Done,SQL 回读 status_history 时刻与端点段逐段相等;非成员 403;项目聚合含两票一软删;legacy 无历史票回落)。Clock 用固定注入或宽松边界断言。
- 集成工时拆分:`TimeEntryApiTest`/新用例断言 manual 补录/计时只增 humanMinutes、auto 灌入只增 branchSpanMinutes、确认冻结 auto 仍不计人时;两口径和 = totalMinutes。
- 前端组件测试按 5.3 真值表覆盖三口径显示与补录/冻结归属;`pnpm run format` + `pnpm run build`;后端 `gradle build` + `integrationTest`。
- 手测落档 `docs/testing/manual-cases/<落档日>-YPJ-661.md`,清单进票面 `## 验证清单`:
  1. 建票→迁开发(等几分钟)→迁 QA(等几分钟)→看工时页:三口径并排,阶段历时显示 To Do/开发/QA 各段且当前 QA 为开放段;与 activity 时间戳对账。
  2. 在 QA 票上以非 assignee 登录补录 30 分钟:人时 +30,分支跨度不变,记录人=登录人;明细标注「手动」。
  3. 跑 auto 引擎(或有 auto 段)后看:分支跨度含 auto;确认其中一段后该分钟数仍在分支跨度、人时不变。
  4. 删除一条 manual、删除一条 auto:分别只减人时 / 分支跨度。
  5. 打开 `/p/[key]/time`:页头双合计、按人分列、阶段表按状态聚合;不出现混合「项目合计」。
  6. 票重开经同状态再迁:阶段次数与累计按次增加;软删票不出现在项目阶段表。

## 9. 开放决策(请人复核)

1. **补录入口语义(按现状读法,请确认)**:仓库现状 `TimeLogTab` 已有「分钟+备注」补录,归当前登录成员,正是 U7 所需;本 spec 只把它挪到「人时」列并命名「补录人时」,不新增日期/成员字段(补录时刻由服务端记为 now-分钟~now)。若需要补录指定日期或代他人登记,属契约变更,单独立票。
2. **冻结 auto 段归属**:确认/修正 auto 段保留 `source_key`,spec 归分支跨度(不混入人时);若产品希望人工确认后算人时,请拍板(只需改一个判定谓词)。
3. **项目阶段聚合口径**:全量截至 `asOf`、支持当前开放段、`avgSeconds` 含开放段、不提供 `from/to` 窗口;若要看 sprint/时间窗聚合,后续按 Flow Metrics 的 from/to 范式加参数。
4. **兼容面**:表格/甘特仍显示 `totalMinutes` 兼容列(覆盖进度依赖);本票只保证票详情与项目工时页不出现混合单一数,是否同步改表格/甘特列另议。
