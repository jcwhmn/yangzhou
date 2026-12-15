# 0300 — YPJ-507:Calendar S2b 周视图网格(工作制纵轴/压缩格/小时格占位/重叠分列)

> 父票 YPJ-411(S2),SRS 真相源 = `docs/requirement/Calendar SRS.md` §4.3 §4.5 §5.3 §5.4 §5.9(§13 映射表 411 行)。
> 依赖:YPJ-410 S1(路由/hook/MonthGrid 范式)Done #456;YPJ-506 S2a(`week_start_day`,票面「411a」)Done #457。两依赖均已合入,直接开工。

## 影响面清单(五列,spec 前置硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | 单一入口 `/p/{key}/calendar` 顶栏「月/周」切换;无 CLI/API 入口(**零后端改动**,SRS §10);无导出(同 506 实查口径) |
| 数据面 | 只读:消费既有 `GET /api/projects/{key}` 响应中已存在的 `workdayStart/workdayEnd/workdayBreakStart/workdayBreakEnd/weekStartDay` 字段(gantt hook 同款取法);**零写路径、零迁移** |
| 视图 | 仅日历页:新增周视图与月/周切换;月视图渲染零语义变化(仅 cursor 状态改由 anchorDate 派生,行为不变);看板/甘特/详情不受影响 |
| 可观测面 | 无新事件/日志/通知(纯前端只读视图);item activity 照旧由既有写路径记录 |
| 反向操作 | 无写操作即无回滚面;视图/日期记忆清 localStorage 即回缺省;月↔周切换互逆(anchorDate 共享,§4.5 保留选中日期) |

## ① 需求(范围/非目标)

**范围**(SRS §4.3 §5.3 §5.4 §5.9 + §4.5 位置记忆 + §6.1 周导航):

1. **纵轴 = 工作制窗口**:`workdayStart–workdayEnd` 窗内整点小时格;窗外(窗前/窗后)与午休 break 各压缩为一个小格;24h 项目(00:00–24:00)整 24 格无压缩。行数公式 = SRS §5.4:窗内整点数 + 压缩格数(09:00–18:00 → 窗内 9 行 + 前后压缩格;票面「18 行」系笔误已订正)。
2. **小时格占位**(SRS §5.3.1,向外取整半开区间):条占用格 = [floor(start 整点), ceil(due 整点));恰在整点时该整点为开区间端点不占下一格(10:00–12:00 占 10、11 两格,右缘在 12:00 线)。
3. **跨日条按日拆段**(§5.3.3):每段按同一规则占格,段间视觉连续。
4. **重叠并排分列**(§5.3.4):同一日簇内等宽;簇序按最早 start,同值按 number。
5. **今日列高亮 + 当前时刻线**(§5.9):仅今日列;进视图渲染 + 每 5min 刷新(D5 拍板)。
6. **周导航**(§6.1):选周直接跳 / 上一周 / 下一周 / Today;标题「M月D日–D日」,跨月跨年正确。
7. **周起始日**:横轴按项目 `weekStartDay`(506,1=周一…7=周日,缺省 1);验收例:周二起始 → 横轴二~一。
8. **位置记忆**(§4.5):月/周切换保留选中日期;视图模式 + 当前日期存 localStorage。
9. **start-only**(§3.7):start 整点格单格条。

**非目标**(归后续票,本票不做):点格快创建/详情入口(414)、拖入/平移(415)、旗标线/sprint 带/overdue 红标(413)、压缩格快创建/拖入落点(SRS §5.4.4 明文不参与)、跨项目我的日历、Event 实体。

## ② 详细设计

### 2.0 可抄范式(动工前勘察实锤)

- 纯函数层:抄 `utils/monthGrid.ts`(零 React、日期本地日历日归一、`row()` fixture 工厂、测试同目录)。
- 条渲染:抄 `components/MonthGrid.tsx`(`statusTint` 三色 + `initialOf` 首字母 + `tokens.font.xs` + noWrap + title)。
- project 字段:抄 `gantt/hooks/useGanttData.ts`(`api<{workdayStart...}>(/api/projects/${key})`)与 `hmToMin` 口径;`useCalendarData` 已拉 proj 响应,**只扩类型声明透出字段,零新请求**。
- 顶栏控件:抄 page.tsx 现有 Select/Button 结构;视图切换用 MUI `ToggleButtonGroup`(exclusive,)size small。

### 2.1 `utils/weekGrid.ts`(新增,纯函数零 React)

```ts
export type WeekAxisRow =
  | { kind: "compress"; id: "before" | "break" | "after"; from: number; to: number } // 分钟区间
  | { kind: "hour"; hour: number };                                                  // 行 = [hour, hour+1)
```

- `buildWeekAxis(wsMin, weMin, bsMin|null, beMin|null): WeekAxisRow[]` — 时间序:窗前压缩 → 窗内整点行(break 处断开)→ 窗后压缩。窗行存在 iff [h,h+1) 与窗相交(ws=09:30 亦产生行 9);break 仅当 wsMin≤bs≤be≤weMin 时成行,否则忽略(防御坏数据)。wsMin=0 且 weMin=1440 → 无压缩行。
- `weekDays(anchor: Date, weekStartDay: number): Date[]` — 7 列;JS `getDay()`(0=日)换 ISO(1=一…7=日):列 0 = anchor − ((getDay(anchor)+7−weekStartDay) % 7) 天,顺推 7 天。
- `weekTitleText(s: Date, e: Date): string` — 「M月D日–D日」;跨月含两月月名;跨年含年号(spec 0300 §1.6 断言)。
- `placeWeekRows(rows, days, axis): SegPlacement[]` —
  - 无 start 的行跳过(due-only 归抽屉,月视图同款防御)。
  - 按日拆段:段 = [max(start, d00:00), min(due, d24:00)) 钟表分钟;due 恰 24:00 视为当日末(开区间端点)。
  - 占格:[floor(s/60), ceil(e/60)) 内每个与段相交的整点格映射到 axis hour 行;**连续 hour 行合并为一个 span**;夹压缩行时 span 断开成多段。
  - 压缩占位(§5.4.4):段与压缩区间相交 → 该压缩行放占位段(rowSpan=1,**满格宽不参与分列**——「占位」语义,spec 0300 断言 A7)。
  - start-only:floor(start 整点) 单格段。
  - 分列:按日分组,日内段按 (段真实 start 分钟, number) 排序贪心 lane;判交用**取整后的格区间**(与视觉一致);簇 = 相邻段格区间相交的连通分量;簇内每段 `laneCount = 簇内 lane 总数`,渲染宽度 = 1/laneCount(§5.3.4「簇内等宽」,spec 0300 断言 A6)。

```ts
export type SegPlacement = {
  row: CalendarRow; dayIndex: number;      // 0..6 周列
  startRowIdx: number; rowSpan: number;    // 轴行序号与跨行数(1 格条 = span 1)
  compress: boolean;                       // 压缩行占位段
  lane: number; laneCount: number;
};
```

### 2.2 `components/WeekGrid.tsx`(新增)

CSS grid:`gridTemplateColumns: 44px repeat(7,1fr)`;首行表头(星期+日号,今日列高亮 bg `action.hover` + 加粗,同月视图口径);`gridTemplateRows` 逐轴行(小时格 44px、压缩格 22px)。时间标签列:hour 行「9:00」;压缩行小字区间 + title(「窗外 0:00–9:00」/「午休 12:00–13:00」)。条 = 格容器 Box(gridArea 定位)内条 div(`width: 100/laneCount%`,`marginLeft: lane*100/laneCount%`),色/字/首字母抄 MonthGrid。今日时刻线:今日列上覆盖层(gridRow 1/-1,position relative)内 1px 线,`top` = 逐行累计 px + 行内比例偏移;`now` useState + `setInterval` 300_000ms(进视图即渲染,D5);仅今日列挂线。

### 2.3 `page.tsx` 改造(视图状态)

- `cursor {y,m}` → `anchor: Date`(选中日期);月视图 y/m 从 anchor 派生,月 shift = anchor ±1 月(Date 自动滚动,溢出滚入邻月,spec 0300 断言 A9),选月 = anchor→该月同日;周 shift = anchor ±7 天;Today = 当天。
- `view: "month"|"week"`;ToggleButtonGroup 切换,anchor 共享不动(§4.5 保留选中日期)。
- localStorage `yz.calendar.view.{key}` 存 `{view, anchorISO}`,挂载回读(SSR 安全 try/catch,412 筛选同款);筛选键不变。
- 顶栏:标题按视图(月 `monthTitle`/周 `weekTitleText`);prev/next 文案按视图(上一月/下一月 vs 上一周/下一周);选月/选周下拉按视图显一(窗口 ±12,同 `MONTH_WINDOW` 惯例)。
- 数据:从 `useCalendarData` 新透出的 `project` 取 workday/weekStartDay(缺省 00:00–24:00、周一,SRS §3.2;未加载完先渲染空轴,加载完即出)。

### 2.4 `hooks/useCalendarData.ts` 与 `lib/texts.ts`

- hook:proj api 泛型扩 `workdayStart/workdayEnd/workdayBreakStart/workdayBreakEnd/weekStartDay`(响应本就含,gantt hook 实锤),返回值增 `project: CalendarProject | null`。
- texts.calendar 增:`viewMonth/viewWeek/prevWeek/nextWeek/weekTitle(s,e)/compressOutside/compressBreak`(文案外置硬约束)。

### 2.5 否决备选

- 第三方日历库 → SRS §0 拍板手写,否。
- 分列按每条自身重叠邻居数定宽 → SRS 字面「簇内等宽」按簇统一,否。
- 压缩占位段参与 lane 分列 → §5.4.4「占位」无分列语义,满格宽,否。
- 时刻线 CSS animation 滚动 → 5min interval 可测可断言,否。
- cursor 保留 {y,m} 加独立周状态 → 两份日期状态违背 §4.5 保留选中日期,统一 anchorDate,否。

### 2.6 操作流程(状态×动作真值表)+ 页面示意图

状态:V=视图(month/week),A=anchorDate,M=localStorage 记忆。

| 当前状态 | 动作 | 结果行为 |
| --- | --- | --- |
| month | 点「周」 | V=week;A 不变 → 周视图显示 A 所在周(§4.5) |
| week | 点「月」 | V=month;A 不变 → 月视图显示 A 所在月 |
| month | 上一月/下一月 | A ±1 月(日不变,溢出滚入邻月);标题/月历随之 |
| week | 上一周/下一周 | A ±7 天;标题/周列随之 |
| any | Today | A=今天;V 不变 |
| month | 选月下拉 | A → 所选月同日;V 不变 |
| week | 选周下拉 | A → 所选周列 0 日;V 不变 |
| any | 刷新/重进 | 从 localStorage 回读 V+A(坏值回缺省 month+今天) |
| week | 跨月/跨年周 | 标题两段含月名/年号(12月28日–1月3日 / 2026年12月28日–2027年1月3日) |

筛选/抽屉与视图无耦合(412 既有行为,不在本票状态表内)。

```
┌────────────────────────────────────────────────────────────────────────────┐
│ [月|周] 上一周 下一周 今天 [2026-12-14 的周 ▾]   12月14日–20日               │
├───────┬─────────┬─────────┬─────────┬─────────┬─────────┬─────────┬────────┤
│       │ 周一 14 │ 周二 15 │ 周三 16 │ 周四 17 │ 周五 18 │ 周六 19 │ 周日 20│
├───────┼─────────┼─────────┼─────────┼─────────┼─────────┼─────────┼────────┤
│ 0–9   │(窗外压缩小格,跨窗条段在此占位)                                        │
│ 9:00  │         │ ████████│         │         │         │         │        │
│ 10:00 │         │ █YPJ-7██│ ▓▓▓▓▓▓▓ │         │         │         │        │
│ 11:00 │         │(右缘12线)│ ▓▓▓▓▓▓▓ │         │         │         │        │
│ 12–13 │(午休压缩小格)                                                          │
│ 13:00 │         │         │ ░░░░░░░ │         │         │         │        │
│ …     │         │         │(重叠→簇内分列,各 1/2 宽)                    │
│ 17:00 │         │         │         │         │         │         │        │
│ 18–24 │(窗外压缩小格)                                                          │
└───────┴─────────┴─────────┴─────────┴─────────┴─────────┴─────────┴────────┘
今日列(周二 15)整列高亮 + 该列当前时刻横向红线;重叠条并排各占半宽。
```

## 用例矩阵(单测,frontend-testing skill;As-built 允许 ± 并记)

| # | 动作/输入 | 断言 |
| --- | --- | --- |
| U1 | axis 00:00–24:00 无 break | 24 个 hour 行,零压缩行 |
| U2 | axis 09:00–18:00 | before + hour 9..17 + after;窗内 9 行 |
| U3 | axis 09:00–18:00 break 12:00–13:00 | before + 9,10,11 + break + 13..17 + after |
| U4 | 条 10:00–12:00 | 占格 10、11;格 12 不占 |
| U5 | 条 10:30–11:15 | 占格 10、11 |
| U6 | 跨日条 15T10:00→17T11:00 | 三段:15 日 10..23、16 日 0..23、17 日 0..10 |
| U7 | start-only 15T14:30 | 单格段 @ 格 14 |
| U8 | 同日 10–12 与 11–13 重叠 | 同簇 2 lane,各 1/2 宽,lane 按排序 |
| U9 | 同日 10–11 与 11–12(格区间不相交) | 各自全宽 |
| U10 | 10–12 / 11–13 / 10:30–11:30 三条 | 簇 3 lane 各 1/3;lane 序 = start 排序贪心 |
| U11 | 段越窗(08:30–10:00) | before 压缩占位 + 格 9 |
| U12 | weekStartDay=2,锚周三 | 列 = 二,三,四,五,六,日,一 |
| U13 | 周标题跨月/跨年 | 「12月28日–1月3日」/「2026年12月28日–2027年1月3日」 |
| U14 | 24:00 收尾条 10:00–24:00 | 占格 10..23,不占「24 行」;after 占位 |
| W1 | WeekGrid 24h 项目 | 渲染 24 小时行 |
| W2 | 条 10:00–12:00 渲染 | 条元素 gridRowSpan=2、列=当日 |
| W3 | 今日列 | data-today 高亮;时刻线仅今日列存在 |
| W4 | mock 时刻 09:30 窗内 | 线 top 在 9 行内比例位;advance 5min 重渲染 |
| W5 | 压缩格渲染 | 压缩行高度小格;跨窗条占位存在 |

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-16-YPJ-507.md`(M1–M7:24 行项目/压缩格项目/占位右缘/重叠分列/周起始日周二/跨月跨年标题/刷新记忆),环境 dev 3001,镜像需含本票代码。e2e:本票不写(组件测试覆盖核心逻辑,页面级月/周切换与记忆随 S5/S6 票 e2e;QA 清单按 manual test 分流,509 教训不列命令行条目)。

## 验收对照(票面)

- [ ] 00:00–24:00 → 24 行;09:00–18:00 → 窗内 9 行 + 前后压缩格(U1/U2)
- [ ] 10:00–12:00 条右缘在 12:00 线,不占第三格(U4)
- [ ] 周起始日=周二时横轴为二~一(U12)
- [ ] 重叠并排分列;跨日条跨列连续(U8–U10/U6)
- [ ] 组件测试覆盖行数公式/占位/分列;e2e 只打 8082(本票无 e2e,纪律随票)
