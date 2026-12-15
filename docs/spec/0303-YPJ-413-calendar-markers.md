# spec 0303 — YPJ-413 日历标记层:overdue 红标 + milestone/release 旗标 + sprint 背景带

> item:YPJ-413(标记层,Calendar 第四片)· 状态:In Progress · V37 Calendar视图
> 日期:2026-12-16 · 分支:`feat/YPJ-413-calendar-markers`(yz 建,基于 main `6e5802dc`)
> 来源:票面 + obsidian Calendar_View_需求规格说明书.md(§17 澄清、§10.8 旗标、§3.5 overdue)

## 0. 影响面清单(五列,development.md 硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | 日历页月/周两视图渲染层(纯前端);数据复用既有端点:`/gantt`(rows 已含后端算好的 `overdue`)、`/milestones`、`/releases`(甘特同款)、groups(sprint 起止);零新端点;CLI/api.http 不涉及(无 REST 改动) |
| 数据面 | 零 schema 零迁移。读:`GanttRow.overdue`(后端 isOverdue:now>due 且非 FINAL,FINAL 已排除=验收①天然满足)、`milestone.targetDate`(虚线)、`release.releasedDate`(实线,non-null 才画);cancelled 不画(既有 Marker 口径) |
| 视图 | **只动日历月/周视图**;甘特(已有 MilestoneLines)/看板/backlog/表格零变化。顶栏筛选(范围/负责人/状态)作用于条;旗标与 sprint 带是项目级时点,不受筛选(与甘特 MilestoneLines 不随 scope 联动同语义,==请用户复核==) |
| 可观测面 | 无新 activity/通知/指标 |
| 反向操作 | milestone/release cancelled → 不画(过滤);旗标点击跳管理页(不改数据);带/线纯展示无副作用;条的红标不覆盖三色语义、不拦截既有点击 |

## 1. 需求与范围

票面三件:

1. **overdue 红标**:条(月视图 cell 内条、周视图绝对定位条)加红色边框 + ⚠ 前缀(同看板 BoardCard 口径),不覆盖状态三色底色;
2. **milestone/release 旗标线**:月视图落日 cell(左边框虚/实线 + 旗标 chip),周视图落列(列内全天区旗标 chip);tooltip 全信息,点击跳管理页(`/n`、`/releases`);cancelled 不画;同日 >3 个只画线不画旗(票面「超 3 层只画线」);
3. **选中 Sprint 背景带**:被选中 sprint 的 start–end 区间,月视图 cell / 周视图列加淡色底(多选取并集,同色不叠加)。

**非目标**:点日期格快创建(414 落地,届时自行 respect「带内日期不触发创建」约束);甘特标记层(已有);旗标拖拽/编辑。

## 2. 详细设计(代码级)

| 文件 | 改动 |
| --- | --- |
| `calendar/hooks/useCalendarData.ts` | ①`toRow` 补映射 `overdue`(GanttRow 已有);②sprintOpts 拉取从 `groups?type=sprint`(仅 id/name)改 `listSprints(key)`(web/lib/sprints.ts,含 startDate/endDate/status/typeKey),映射出 `sprintOpts {groupId,name,start,end}`;CalendarProj/其余零变化 |
| `calendar/utils/markers.ts`(新,纯函数) | Marker 归并:`ms[]+rel[] → DayMarker[]`(按 date 分组;字段 kind/dashed/name/tooltipLines/href,口径抄 MilestoneLines 的 STATUS_ZH/daysText/cancelled 过滤/tooltip 行);导出 `markersByDay(map)`;`>3 同日 → 标记 lineOnly` |
| `calendar/components/CalendarFlags.tsx`(新) | 旗标 chip(旗名+色点,Tooltip 全信息,Link 跳管理页);供两视图复用 |
| `calendar/components/MonthGrid.tsx` | ①cell:日期 ∈ 带 → bgcolor 淡色;②cell 日期有 marker → 左边框 2px(虚线样式 dashed 用 borderStyle)+ 顶部旗标 chip 行(≤3);③条:`row.overdue` → `border:1px solid error.main` + 标题前缀「⚠ 」 |
| `calendar/components/WeekGrid.tsx` | ①列:列日期 ∈ 带 → 列淡色底;②列头下旗标行(≤3,lineOnly 同月视图);③条 overdue 红边框同月视图 |
| `calendar/page.tsx` | 拉 `/milestones` `/releases`(useCalendarData 内聚,暴露 `ms`/`rel`/`markers`);装配 |
| 测试 | `markers.test.ts`(纯函数:归并/cancelled 过滤/lineOnly 阈值/tooltip 行)、MonthGrid/WeekGrid 扩用例(带底色/红标/旗标渲染);e2e 归 QA |

否决备选:①直接复用 `MilestoneLines` 组件(按 xOf 绝对定位,月视图是 grid cell 模型,不匹配;只抽逻辑不抽组件);②后端新聚合端点(三路数据前端已有端点可拉,零后端改动胜);③旗标受顶栏筛选(时点标记非 item,取不受筛选读法,已标注请复核)。

带底色 token:`action.hover` 淡色叠加(与既有 410 中性色/三色不撞);线色:ms=`primary.main`(虚)/rel=`success.main`(实),同 MilestoneLines MS_COLOR。

### 2.3 状态×动作真值表(标记 × 视图 × 条件)

| 标记 | 条件 | 月视图 | 周视图 |
| --- | --- | --- | --- |
| overdue 红标 | `row.overdue=true`(后端已排 FINAL) | 条红边框+⚠ 前缀 | 同左 |
| overdue | FINAL 或无 due | 无标记(后端已滤) | 同左 |
| ms 旗标 | `status!=cancelled && targetDate!=null` | cell 左虚线边框+旗 chip | 列旗标行 chip |
| rel 旗标 | `releasedDate!=null && stage!=cancelled` | cell 左实线边框+旗 chip | 同左 |
| rel | releasedDate null(未发布) | 不画 | 不画 |
| 同日旗标 ≤3 | — | chip 逐个渲染 | 同左 |
| 同日旗标 >3 | — | 只画线,chip 位显示「+N」 | 同左 |
| sprint 带 | 选中 sprint `start≤日期≤end` | cell 淡色底 | 列淡色底 |
| sprint 带 | 多选重叠 | 并集,同色不叠加 | 同左 |
| sprint 带 | 组无 start/end(null) | 不画 | 不画 |
| 筛选联动 | 负责人/状态筛选变化 | 条变,旗标/带不变 | 同左 |

### 2.5 示意图(ASCII)

```text
月视图(标记层后)
┌───── 2026年12月 ──────────────────────────────────┐
│ 一    二    三    四    五    六    日              │
│ [15]  ┃[16]  [17]  [18]  [19]  [20]  [21]         │
│  ·    ┃ ▲R1.0        ▒▒▒▒  ▒▒▒▒▒▒▒▒  ▒▒▒▒       │
│ 条条  ┃ 条   条     ▒条条▒ ▒(V37 带淡色)▒        │
│       ┃ ↑                                            │
│       ┃ 16 日:release 旗(实线左边框+chip「R1.0」),│
│       ┃    tooltip:阶段/版本/发布于,点击→/releases │
│ 条[红框⚠]= overdue(底色仍三色)                    │
└──────────────────────────────────────────────────┘

周视图(标记层后)
┌──────────────────────────────────────────────────┐
│      一     二     三     四     五     六     日  │
│ 旗行        ▣R1.0                                  │
│ 00──┬──────┸──────┬──────┬──                    │
│     │      │▓▓▓▓▓▓│▓▓▓▓▓▓│   ← 三/四列 ∈ V37 带 │
│ 条  │ 条   │▓条▓▓▓│▓条▓▓▓│   (列淡色底)         │
└──────────────────────────────────────────────────┘
```

## 3. 手工测试用例(交付时落 `docs/testing/manual-cases/2026-12-17-YPJ-413.md`)

1. 有 overdue 未完成 item 的项目:月/周视图该条红框+⚠,底色仍三色;
2. 同 item 完成后:红标消失(需 completed 时间在 due 后,或改 due 到未来);
3. 有 targetDate 里程碑:月视图对应 cell 虚线+旗 chip,tooltip 全信息,点击跳里程碑管理页;
4. 已发布 release:月/周实线+旗;未发布 release:不画;
5. cancelled 里程碑/发布:不画;
6. 单个日期 4 个旗标:只画线+「+1」;
7. 选中 sprint:月/周对应区间淡色带,多选叠加取并集;
8. 顶栏筛选切负责人:条变少,旗标与带不变;
9. 月/周切换标记位置一致(同日期都有标记)。

## 4. 开放决策(需用户拍板/已知两可)

- **旗标与带不受顶栏筛选**:取「与甘特 MilestoneLines 同语义」读法(==请复核==);
- rel 未发布(releasedDate null)不画——票面只写 releasedDate 实线;若要「planned 发布也画虚线」需另行拍板(现按不画)。

## As-built(2026-12-17 回填)

- **偏差(显要标注)**:实现取甘特 MilestoneLines 既有口径——**未发布 release 画 targetDate 虚线**,与 §2.4 原写「不画」不符。语义判例:取既有实现读法,票面验证清单已标注,用户 QA 走查实锤接受(已发布 = releasedDate 实线 / 里程碑 = targetDate 虚线均验证过)。后续要改回「不画」属行为变更,另立票拍板。
- **sprint 背景带现状**:组级 start/end 为空 → 不画(真值表既有分支)。现行 sprint 起止随成员 item 推导、组级无独立日期,故带在现数据下不可见;用户拍板「先不报 bug,后面发现不行再报」。将来 sprint 组级日期落地后本分支天然生效,零改动。
- 用户 QA 走查(2026-12-15 截图实锤):overdue 红框⚠ / Release 1.1 已发布实线落 12-15 / 里程碑 test 虚线落 12-17,三类全过。PR #465。
- 遗留(非本票):周视图跨天条分段 y 错位(DEMO1107-14),归 S2b/507,另票处理。
