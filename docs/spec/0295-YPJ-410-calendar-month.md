# 0295 — YPJ-410:Calendar 切片 1——月视图只读(路由 + 月格渲染)

**状态:** 实现中(本仓 spec 与代码同票)
**日期:** 2026-12-15
**来源:** YPJ-262 项目日历视图 / Calendar SRS v1(`docs/requirement/Calendar SRS.md`,开发基线)
**性质:** 新增前端只读页面;**零后端改动、零 schema、零 API 契约变更**

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | 新路由 `/p/{key}/calendar` + 左侧导航「日历」(甘特下方)。无查询参数;视图/日期记忆归 S2/S3(411/412),本票月状态仅组件内 state |
| 数据面 | **只读现有 API**:`GET /api/projects/{key}/gantt`(缺省 scope=board)取 `rows[]`;`GET /api/projects/{key}` 取项目设置(仅用于本月/空态文案,不参与渲染)。零写入 |
| 视图 | 月历 6 行 × 7 列(周一起),残日置灰;叶 item 计划条 start→due 跨格连续;同日多条上下排,超阈显示「+N」并弹出完整列表;顶栏 选月/上一月/下一月/Today/标题 |
| 可观测面 | 加载态 / 空态(本月无 item → 文案 + 创建入口占位)/ 错误态(可重试、**不得**显示为「无任务」)。失败与空态文案区分是硬要求(票面) |
| 反向操作 | 纯只读页,删路由即回退;无数据写入、无迁移、无外部副作用 |

---

## 1. 需求(范围/非目标)

**范围(票面钦定 + SRS 基线):**

1. 路由与顶栏:选月(下拉=近 24 个月)、上一月/下一月、Today、标题「YYYY 年 M 月」。
2. 月格:6 行 × 7 列,周起始 = 周一(SRS §4.2;项目级周起始日在 411 落地前固定周一)。
3. 条:叶 item(start→due)跨格连续;`start-only` 按 SRS §3.7 单格占位 @ start;`due-only` 不画(SRS §5.1 D1 未拍板);无日期 → 本票不渲染(抽屉归 412)。
4. 父 item 自有日期作废(SRS §3.6):只画无子条目的 item。
5. 同日多条:格内最多 3 条,超出显示「+N」按钮,点开 Menu 列全。
6. 三态:loading / empty / error(重试)。
7. 跨月:上/下月残日格渲染相邻月条(置灰底但条可见,便于视觉延续)。

**非目标(明确不做):** 周视图 + 项目周起始日(411);筛选/三色/抽屉(412);overdue/milestone/release/sprint 带(413);点条开详情/点格快创建(414);拖拽/平移(415);e2e(本票只交组件/纯逻辑单测,页面级主路径由 QA 跑 e2e);不写新的后端查询参数(411 的范围筛选直接复用甘特 scope,不改 API)。

---

## 2. 详细设计(代码级)

新增 `web/app/p/[key]/calendar/` 一个目录,4 个可测单元 + 1 个页面:

```text
calendar/
├── page.tsx                 # 路由入口:顶栏 + 三态 + <MonthGrid>(页面归 e2e,不造单测)
├── hooks/useCalendarData.ts # gantt rows 拉取 + 叶过滤 + loading/error/reload(覆盖门禁 glob)
├── utils/monthGrid.ts       # 纯函数:6×7 网格、跨日/单格占位、格内分栏与溢出计数
└── components/MonthGrid.tsx # 渲染网格 + 「+N」Menu(组件只报告覆盖率)
```

### 2.1 纯函数(唯一真相源,`utils/monthGrid.ts`)

```text
buildMonthGrid(year, month)            // 6*7 格:[{date, inMonth}]  周一起始
placeRows(rows, gridRange)             // Map<"YYYY-MM-DD", Row[]>  跨日条逐日占位
cellLayout(dayRows, maxRows = 3)       // { visible: Row[], overflow: Row[] }
```

- 日期全部按**本地日历日**(`new Date(y, m, d)`),不用 UTC 切片,避免时区把条挪一天。
- `startDate/dueDate` 是 ISO datetime(`2026-12-15T09:00`):取 `date.getFullYear/getMonth/getDate` 归一到日。
- 跨日条占用 `[startDay, dueDay]` 每个日历日(含两端);`start-only` 只占 start 日。
- 格内排序:按 `startDate` 升序(同日多条聚合)。

### 2.2 数据 hook(`hooks/useCalendarData.ts`,复用甘特口径)

```text
useCalendarData(key)
  GET /api/projects/{key}/gantt            → rows
  leafRows = rows 中「无任何 row.parentItemId == 自己」
  → { rows: leafRows, loading, error, reload }
```

- 与甘特同源同口径(SRS §8 冲突清单 #1:本页只画计划条,不画实际层)。
- 响应序号守卫:切月不重拉,切项目/重试才拉 → 只 `key` 触发。
- 失败 → `error` 文案 + 重试按钮;**空 rows 才是空态**,两者不混淆。

### 2.3 组件(`components/MonthGrid.tsx`)

- 表头 周一…周日(本地化 `texts.calendar.weekdays`)。
- 每格:日期号 + 最多 3 条(条 = 一行小条,显示 `number` + 标题截断);多条溢出 → `+N` 按钮打开 MUI `Menu`,列出该日全部条目(每条同样显示 number + 标题)。
- 残日格:`opacity` 降低(SRS §5.2),条照画。
- Today 格:日期号加粗 + 淡底(SRS §5.9 的月视图部分)。

### 2.4 文案

全部进 `web/lib/texts.ts`(中文优先,文案外置):`calendar.brand/weekdays/monthTitle/prev/next/today/loading/empty/emptyHint/error/retry/more`。

---

## 3. 分支真值表

| # | 条形态(SRS §5.1) | 月格表现 |
|---|---|---|
| 1 | start + due(同日) | 单格 1 条 |
| 2 | start + due(跨日) | 每个跨及日各 1 条,连续可读 |
| 3 | start-only | start 当日单格占位(SRS §3.7) |
| 4 | due-only | 不画(D1 未拍板) |
| 5 | 无日期 | 不画(抽屉 = 412) |
| 6 | 父 item(有子) | 不画(SRS §3.6) |

| # | 格内条数 | 表现 |
|---|---|---|
| 7 | ≤3 | 全画 |
| 8 | >3 | 前 3 条 + 「+N」按钮 → Menu 全量 |

| # | 月边界 | 表现 |
|---|---|---|
| 9 | 条起于上月、止于本月 | 残日格(上月)画到本月内,条在月首继续 |
| 10 | 条跨到次月 | 次月格(残日)继续画 |

---

## 4. 用例矩阵(动作 → 断言)

**`utils/monthGrid.test.ts`(覆盖门禁 glob,行 ≥95 / 分支 ≥90)**

| # | 动作 | 断言 |
|---|---|---|
| U1 | `buildMonthGrid(2026, 11)`(2026-12) | 42 格;首格 = 2026-11-30(周一);`inMonth` 计数 = 31 |
| U2 | `buildMonthGrid(2026, 1)`(2026-02,28 天) | 42 格;跨月残日计数 = 14 |
| U3 | `placeRows` 给跨 3 天条 | 三个键各含该条 |
| U4 | `placeRows` 给 start-only 条 | 仅 1 个键 |
| U5 | `placeRows` 给 due-only / 无日期条 | 零键 |
| U6 | 同日 5 条 + `cellLayout(...,3)` | visible=3 / overflow=2 |
| U7 | 同日 3 条 | visible=3 / overflow=0 |
| U8 | 时区边界:条 `2026-12-31T23:30` | 落在 12-31,不落 1-1 |

**`hooks/useCalendarData.test.ts`(门禁 glob)**

| # | 动作 | 断言 |
|---|---|---|
| H1 | gantt 返回父+子 | 只留子(叶) |
| H2 | 返回空 rows | rows=[] 且 error=null(空态,不是错误) |
| H3 | api 抛错 | error 非空、rows=null,`reload()` 成功后恢复 |

**`components/MonthGrid.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| C1 | 给 1 条跨日条 | 跨及 2 格各出现一次 |
| C2 | 同日 5 条 | 渲染 3 条 + 「+2」按钮;点开 Menu 出现 5 条标题 |
| C3 | 残日格 | 该格日期文案存在且标 `data-out="1"` |
| C4 | 空 month | 网格仍渲染(空态文案由页面层负责) |

---

## 5. 已知限制 / 待复核

1. **周起始日固定周一**(SRS:项目级设置 = 411)。410 不新增项目列。
2. **父 item 判定**用「有子条目」而非 `depth==0`:与 SRS §3.6「父 item 自有日期作废」等价;若将来甘特返回 `hasChildren` 字段则改用它(当前零 API 依赖)。
3. 条不带状态三色(412)、不带 overdue 红标(413):本票刻意保持中性色,避免与后续票抢实现。
4. 「数量上限 3 条」为显示阈值,不是数据截断;阈值常量 `MAX_BARS = 3` 集中一处,412 若要改由该常量单点调整。