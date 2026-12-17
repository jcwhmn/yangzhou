# Spec 0223 — YPJ-353 前端组件单测第三批(详情 16 组件 + table/gantt 组件)

> 票:YPJ-353(task,1.5d,V33,父 YPJ-318 / spec 0205 §测试策略)。承接 0221/0222。
> **零生产代码改动**(§① 非目标);本文件先于任何测试代码提交(spec 门)。

## ① 需求(范围/非目标)

### 现状(2026-12-04 实测)

详情页 16 个组件、表格 3 个组件、甘特 13 个组件此前**零文件中测**(仅 `ViewNameDialog`、甘特 hooks/纯函数、7 个详情 hooks 有测)。它们的故障形态是「点了没反应 / 回显错列 / 甘特条画错口」,hooks 层测不出的东西全在组件层:条件渲染、回调参数、下拉选项映射、预填与禁用矩阵。

| 组件(按目录) | 行 | 重点行为 |
|---|---|---|
| `i/[itemId]/components/ItemSidebar.tsx` | 499 | 状态/理由 chip/负责人/四时间框/预估/优先级/sprint/release/type/里程碑/信号/标签/工时汇总 的 20+ 条件段 |
| `TimeLogTab.tsx` | 213 | 运行中条目派生、停止/开始互斥、补录按钮门、建议+落账 |
| `GithubTab.tsx` | 231 | gitRefs 三态 chip、commits 加载态/错误/空、分支 Dialog 开关 |
| `DependenciesTab.tsx` | 204 | 清单计数 chip、勾选取反、加依赖表单开关、依赖行阻塞 chip |
| `CreateBranchDialog.tsx` | 190 | repos 拉取、分支名预填(type/票号[,依赖]+ASCII slug)、POST 体、错误 |
| `LabelsSection.tsx` | 148 | 编辑/保存/取消、pending 文本并入、失败保留编辑态 |
| `SubitemsBlock.tsx` | 142 | 子条目行、添加门、YPJ-218 策略弹窗三出口 |
| `RequirementsDialog.tsx` | 138 | rows 增删、minLevel null/数字、保存过滤空属性 |
| `AttrEditor.tsx` | 115 | 行增删改、保存门(每行属性+值)、onSave 过滤 |
| `CommentsTab.tsx` | 108 | 卡片/删除、空白禁发、Enter 发送与 Shift+Enter 换行 |
| `ItemHeader.tsx` | 94 | 返回链接、父票链、nav 仅在 total>1 时 |
| `DependencyAddForm.tsx` | 67 | 拉项目 items、过滤自己、选中前禁用 |
| `RequirementsTab.tsx` / `FeasibilityTab.tsx` / `AttributesTab.tsx` / `ActivityTab.tsx` | 38–49 | 空态文案、presence vs ≥n、custom 过滤、actor 兜底 |
| `table/components/ItemsTable.tsx` | 263 | 表头排序回调(shift)、13 列单元格分发、分页 |
| `TableFilterBar.tsx` | 161 | 搜索/三下拉/标签多选(条件出)/列配置 disabled(!loaded)/dirty |
| `TableToolbar.tsx` | 79 | 视图下拉、保存 dirty 态、删视图仅在选中时 |
| `gantt/components/TitleColumn.tsx` | 261 | 表头占位对齐、折叠按钮、estimate/blocked chip、已完成组 |
| `MilestoneLines.tsx` | 256 | marker 构造(取消/空日期跳过、released 用 releasedDate)、3 层碰撞、`markerDatesOf` |
| `PlanBar.tsx` / `ActualBar.tsx` / `SummaryBar.tsx` | 59–84 | 三段分支(testid 随 case/anchor 变)、fillW、完成点、折叠聚合徽标 |
| `HoverCard.tsx` / `LegendPopover.tsx` / `UnscheduledGroup.tsx` / `TimelineHeader.tsx` / `GridLines.tsx` / `TodayLine.tsx` / `ProgressOverlay.tsx` / `OffsetBadge.tsx` | 30–89 | 文案段/开合/条件渲染 |

### 目标

1. 补 **约 115 例**行为测试(矩阵 §②),按目录分 4 组、**每组一个绿点 commit**(详情小件 → 详情大件 → table → gantt)。
2. `vitest.config.mts`:`coverage.include` 纳入本批被测文件。
3. `npm test` / `npx tsc --noEmit` / `npm run format:check` / `node scripts/unit-ratio.mjs` 绿;无新增死码。

### 非目标(逐条理由)

- **不动生产代码**(票面):发现的口径怪相只记 As-built「断言到的现状」。
- **不测样式/MUI 渲染/快照**(票面):不断言颜色值、字重、opacity、px 位置;条件渲染只用「有无 + testid + 文案」。甘特不出像素断言。
- **不重复已测层**:7 个详情 hooks、甘特 hooks/纯函数、`shared.ts` 排序/搜索、`DateInput`/`Dropdown`/`AssignPopover` 自身交互不重测;组件测试只钉「组件把 props 翻成什么」。
- **不测弹层关闭动画后的卸载**:以 onClose/状态复位代理(沿 0222)。
- **不测嵌套二级 Dialog 内容表单**(CreateBranchDialog 是一级入口,在范围内)。
- **不补 `it.each` 拼数量**:一例只钉一条主路径。

## ② 详细设计

### 测试文件与例数

| 文件 | 例数 | 覆盖 |
|---|---|---|
| `i/[itemId]/components/DetailSmall.test.tsx` | 8 | ItemHeader / ActivityTab / RequirementsTab / FeasibilityTab / AttributesTab |
| `i/[itemId]/components/ItemSidebar.test.tsx` | 10 | 右栏全段条件渲染 |
| `i/[itemId]/components/TimeLogTab.test.tsx` | 6 | 计时/补录/建议 |
| `i/[itemId]/components/GithubTab.test.tsx` | 6 | gitRefs + commits 加载 |
| `i/[itemId]/components/CreateBranchDialog.test.tsx` | 6 | 预填/POST/错误 |
| `i/[itemId]/components/DependenciesTab.test.tsx` | 6 | 清单 + 依赖行 + 表单开关 |
| `i/[itemId]/components/DependencyAddForm.test.tsx` | 3 | items 拉取/过滤/选中 |
| `i/[itemId]/components/SubitemsBlock.test.tsx` | 6 | 子条目 + 策略弹窗 |
| `i/[itemId]/components/LabelsSection.test.tsx` | 6 | 编辑态生命周期 |
| `i/[itemId]/components/RequirementsDialog.test.tsx` | 5 | 行增删/保存过滤 |
| `i/[itemId]/components/AttrEditor.test.tsx` | 4 | 行编辑/保存门 |
| `i/[itemId]/components/CommentsTab.test.tsx` | 5 | 列表/发送/Enter |
| `table/components/ItemsTable.test.tsx` | 7 | 排序/列分发/分页 |
| `table/components/TableFilterBar.test.tsx` | 5 | 搜索/筛选/标签条件/列配置 |
| `table/components/TableToolbar.test.tsx` | 5 | 视图/保存态/删除 |
| `gantt/components/TitleColumn.test.tsx` | 6 | 占位/折叠/已完成组 |
| `gantt/components/MilestoneLines.test.tsx` | 8 | marker 规则/分层 |
| `gantt/components/GanttBars.test.tsx` | 12 | Plan/Actual/Summary/Overlay/Offset/Today/Grid |
| `gantt/components/HoverCardLegend.test.tsx` | 8 | HoverCard/Legend/Unscheduled/TimelineHeader |

合计 **8+10+6+6+6+6+3+6+6+5+4+5+7+5+5+6+8+12+8 = 122**。若个别例与实现耦合过深,允许减例并记 As-built(不凑数)。

### 测试脚手架(沿 0221/0222)

- `vi.mock("@/lib/api", () => ({ api: vi.fn() }))`;**重置放 `afterEach`**(0222 实锤:放 `beforeEach` 会让 rejected mock 记为当前测试错误)。
- 文案引 `t.*`;生产代码里的裸文案按源码字面量断言(并注明)
- 下拉(Dropdown):点触发器 `role=combobox` → 点 `role=option`(e2e 契约同款)。
- 下拉(MUI `TextField select`):`fireEvent.mouseDown(combobox)` → 点 `role="option"`(0222 G20 已实锤)。
- 详情 fixture:工厂 `item(over)` 返回全字段(types.ts 形状);不关心的字段给稳定默认值。
- 甘特 fixture:`row(over)`、`ms(over)`、`rel(over)` 同法;`xOf = (d) => d ? +(d.split("-")[2] ?? 0) * 10 : null` 之类的确定性映射(不依赖真实轴)。
- 断言 DOM 用 `within()` 限定段,避免同名按钮(详情页大量「保存/添加」)串段。

### 勘察发现(断言到的现状,不是缺陷;需人知悉)

1. `ItemSidebar` 的 `basicsLocked = timelineLocked || saving` **同时锁**时间四框与（经 EstimateField disabled）预估;但 `onSave` 按钮只看 `estInvalid || saving`,不锁 `timelineLocked`。
2. `ItemSidebar` 的 sprint 下拉只列「非 completed」或「当前票所在」的 sprint;`completed` 项 `disabled`,但当前票的 completed sprint 仍选中。
3. `CreateBranchDialog` 分支名预填异步、依赖请求失败静默降级;`open=false` 时 **不拉 repos**,但 rows 状态保留(重开不重置 name 为初始值,后续 effect 重算覆盖)。
4. `DependenciesTab` 的勾选框是**原生 `<input type=checkbox>`**,onChange 传 `!done`;依赖行 key 用 `dependencyItemId`(同一票重复依赖不可分辨)。
5. `DependencyAddForm` 加载失败 → 空 options(不报错);`aria-label="被依赖 item"` 与「确认添加依赖」是裸中文。
6. `LabelsSection` 保存时把输入框 pending 文本一起收进(`trim`+去空);失败停留编辑态并**保留** pending/draft。
7. `ItemsTable` 的状态列只在 `closeReason && closeReason !== "done"` 时出理由 chip;`assignee` 列未指派时仍挂 `AssignPopover`(点 chip 可指派)。
8. `TableFilterBar` 标签控件仅在 `labelOptions.length > 0` 时出现;列配置 popover `disabled={!loaded}`。
9. `TitleCell` 在 `r.depth` 上做缩进(`pl: 1 + depth*2`),父行由 `hasKid(r)` 决定是否出折叠按钮与 600 字重;`estimateValue !== null` 才出预估 chip。
10. `MilestoneLines` 全部分层超限时**整组返回 null**(旗标与竖线都不渲染,不只是旗标牺牲);`xOf` 为 null 时按 x=0 落位。
11. `PlanBar` 的 case1 圆点 testid 为 `gantt-grouppoint-N`;case3 且 `anchorDate && !startDate` 为 `gantt-anchor-N`,否则 `gantt-plandot-N`。
12. `HoverCard` 在 `actualEnd && statusType !== "FINAL"` 时额外出「上次完成」行(返工);`estimateHoursOf` 的 `wd` 为空时用 0/1440。

### 用例矩阵(动作 → 断言)

**DS. `DetailSmall.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| DS1 | ItemHeader(有父票,无 nav) | 返回链接 label+href;票号 chip;父票链 `父号 ›` href |
| DS2 | ItemHeader(nav total=2,prev/next 各一) | `1 / 2`;`previous item`/`next item` 按钮 href;total=1 时不渲染 nav 段 |
| DS3 | ActivityTab(actor=null / actor 未知 UUID / old→new) | 行含 `GitHub` / `未知成员` / `: 旧 → 新`;kind 映射中文 |
| DS4 | ActivityTab 空 | 只有标题,无行 |
| DS5 | RequirementsTab 空 / 有 presence+≥2 | `(无需求——判定聚合在上方)`;`在场即可` 与 `≥2`;编辑回调 |
| DS6 | FeasibilityTab 无 verdict | `(无需求)` + `缺门 0 · 总差距 0 级` |
| DS7 | FeasibilityTab 有 verdict | VerdictLine 文案出现(用 `verdicts[0].attribute` 定位);编辑需求回调 |
| DS8 | AttributesTab(custom+leveled 混) | 只把 `kind=custom` 传给 AttrEditor 下拉;initial 回填;onSave 透传 |

**SB. `ItemSidebar.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| SB1 | 非终态 + 已指派 | 状态下拉显示当前状态名;选项=全部 statuses;切换 → `onMoveStatus(目标名)`;负责人 chip `👤 名` |
| SB2 | 终态(`statusType=FINAL`) | 理由 chip 显示 `t.closeReason.done`;点击 → `onEditCloseReason`;非终态无 chip |
| SB3 | 已指派 | 删除(×)→ `onAssign(null)`;`assigneeDisabled` → 「负责人已停用」chip;未指派 → `t.assign.open` |
| SB4 | timelineLocked=true | 四时间框 disabled;文案「已有子项,时间线由子项汇总」;`onStartDate` 不被调用 |
| SB5 | saving=true | 保存按钮 disabled、预估 disabled;`saved=true` → `已保存`;`estInvalid` → 保存 disabled |
| SB6 | `startEmptyHint` + startDate 空 / 非空 | 提示只在空时渲染 |
| SB7 | priority/sprint/release/type 下拉 | 选项值与文案映射;`completed` sprint 项 disabled;release 档位兜底 `已发布`;type 历史值兜底 |
| SB8 | milestones 空 / 非空 + 已选 | 空不出段;有出 chips;已选档位按 `milestoneIds`(点击 → `onToggleMilestone(id)`) |
| SB9 | 信号区 | feasibility → SignalChip;`overdue`/`dueSoon`(且非 overdue)/`blocked` 各出对应 chip;全 false 无 |
| SB10 | 工时汇总 + 标签段 | totalMinutes 0 → `—`;running entry → 计时中 chip;`onGoTimelog`;`onSaveLabels` 透传 |

**TL. `TimeLogTab.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| TL1 | timeLog=null | 无合计、无列表;出「开始计时」;补录 disabled、建议按钮可用 |
| TL2 | 2 条已结束 + totalMinutes=75 | 合计 `1h 15m`;行含成员/备注/时长;结束时刻格式化;无运行中 chip |
| TL3 | 1 条 endedAt=null | 计时中 chip(含当前分钟数);顶部与行内「停止」→ `onStopTimer(id)`;无开始按钮 |
| TL4 | 补录输入 | 分钟空 → disabled;填 `45` → 点击 `onAddManual`;两输入 onChange 透传 |
| TL5 | suggestions=[] / busy | 空提示文案;busy → 建议与落账按钮 disabled |
| TL6 | suggestions 非空 | 行含 ref/commitCount;点「落账」→ `onLogSuggestion(s)`;点建议 → `onLoadSuggestions` |

**GH. `GithubTab.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| GH1 | gitRefs 空 | `暂无关联分支/PR。`;「创建分支」按钮存在 |
| GH2 | 分支 + PR(merged,有 url)+ PR(open,无 url) | 分支 chip=`分支`,PR chip=`PR`+`已合并`/`open`;有 url → `a[href]`,无 url → 纯文本;repo 文案 |
| GH3 | 点「加载提交历史」→ 成功(2 block) | 请求一次;loading 期按钮 disabled;block 渲染 `repo · ref`、`viaPr #n`、7 位 sha、author;空 commits → `(无提交——分支可能已删)` |
| GH4 | 加载 → reject | 错误文案=原始 message;hint 不渲染 |
| GH5 | 未加载 | `点「加载提交历史」…` 提示;无错误段 |
| GH6 | 点「创建分支」 | 挂载 CreateBranchDialog(标题);onClose 关闭即卸载 |

**CB. `CreateBranchDialog.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| CB1 | open=false | 不发 `/repos`、不发 `/dependencies`;无 dialog |
| CB2 | open=true(ASCII 标题,有依赖) | 两请求;默认选 `repos[0]`;分支名=`task/YPJ-7,YPJ-5-题名 slug` |
| CB3 | 非 ASCII 标题 / 依赖请求 reject | 无 slug;降级只用主票号(仍预填) |
| CB4 | repos=[] | `未挂载仓库…`;创建 disabled |
| CB5 | 填名+创建 | POST body `{repoId, baseBranch.trim(), name.trim()}`;成功 → onClose+onCreated |
| CB6 | 创建失败 | 错误原文;不调 onClose/onCreated;按钮恢复可用 |

**DP. `DependenciesTab.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| DP1 | checklist 3 项 1 done | 计数 chip `1/3`;行文本;勾选 → `onToggleCheck(id,true)`(已 done 的传 false) |
| DP2 | 删除检查项 / 添加 | 删除 → `onRemoveCheck(id)`;输入空 → 添加 disabled;填 → `onAddCheck` |
| DP3 | 无依赖 + depBlocked | `(无依赖)`;被阻塞 chip;点「加依赖」→ 表单出现,再点消失 |
| DP4 | 2 条依赖(final / 非 final) | number chip/title/statusName;非 final 出「阻塞中」;移除 → `onRemoveDep(dependencyItemId)` |
| DP5 | 清单 totalCount=0 | 不出计数 chip |
| DP6 | checklist=null | 无行、无计数;其余段正常 |

**DA. `DependencyAddForm.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| DA1 | 挂载 | GET `items` 一次;自身 itemId 被过滤;选项文案 `number title` |
| DA2 | 未选 / 选中 | 添加 disabled;选中后 → `onAdd(选中的 itemId)` |
| DA3 | 请求 reject | 只剩占位 option,不抛 |

**SU. `SubitemsBlock.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| SU1 | 无子条目 | `(无子条目)` |
| SU2 | 1 子条目(overdue) | number chip、标题链接(`/p/KEY/i/N`)、状态 chip |
| SU3 | 添加 | 空输入 disabled;填 `新子项` → `onAdd`;onSubTitleChange 透传 |
| SU4 | policyOpen=false / true | 无 dialog;有标题 + 三个出口按钮 |
| SU5 | 点「忽略原时间线」/「迁移为新子项」 | `onPolicyIgnore` / `onPolicyMigrate` |
| SU6 | 点「取消」 | `onPolicyClose`;点关闭(背景)同 |

**LB. `LabelsSection.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| LB1 | 只读 + 2 标签 / 0 标签 | chips;0 → `—`;按钮 `编辑` |
| LB2 | 点编辑 | 出现输入(aria-label=标签);保存/取消按钮;原标签值为 chips |
| LB3 | 输入并选词表项 → 保存 | `onSave(["A","B"].sort?按组件顺序)`(顺序=值顺序) |
| LB4 | pending 文本未回车 → 保存 | 被并入结果(trim、空串剔除) |
| LB5 | 保存 reject | 错误原文;仍在编辑态(保存按钮仍在) |
| LB6 | 取消 / saving | 取消不调 onSave;`saving` 期间两按钮 disabled(用 pending promise 制造) |

**RQ. `RequirementsDialog.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| RQ1 | open=true | 标题;初始 1 行;属性下拉含全部 attributes;等级下拉含「不分级」与 ≥1..4 |
| RQ2 | 点「加一条需求」/ 行删 | 行数 2;删后回 1 |
| RQ3 | 选属性 + ≥2 → 保存 | `onSave([{attribute,minLevel:2}])` |
| RQ4 | 选「不分级」 | `minLevel:null` |
| RQ5 | 保存时存在未选属性的空行 | 空行被过滤;取消 → onClose |

**AE. `AttrEditor.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| AE1 | 空 rows | `暂无自定义属性`;点「加一行」→ 1 空行,保存 disabled |
| AE2 | 选属性+填值 | 保存 enabled;onSave 收到该行 |
| AE3 | 2 行,1 行不完整 | 保存仍 disabled;删除不完整行 → enabled |
| AE4 | customAttrs 非空 | 下拉选项=全部 custom 名 |

**CM. `CommentsTab.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| CM1 | 2 评论 | author/时间/正文;删除 → `onRemove(id)` |
| CM2 | 空评论 | 无卡片,输入框仍在 |
| CM3 | 输入空白 / 有内容 | 发送 disabled / enabled;onCommentChange 透传 |
| CM4 | 有内容按 Enter(非 shift) | 发送 `onAdd` 一次;Shift+Enter 不调(仅换行) |
| CM5 | 输入为空按 Enter | 不调 onAdd(守卫) |

**IT. `ItemsTable.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| IT1 | 表头点标题(普通/shift) | `onToggleSort("title",false/true)`;active 列 `aria-sort`/排序方向;多列时显示序号 `1` |
| IT2 | number/title 列 | 父号前缀 `父 › 子`;两处链接 href `?from=table` |
| IT3 | status 列 closeReason=`cancelled` / `done` | 前者出理由 chip 文案;后者纯文本 |
| IT4 | estimate/timesheet/overdue/feasSignal/sprint/blocked/labels | `3天`/`1h 15m`/`—`/`是`/`✔ 全满足`/`backlog`/`⛔`/标签 chips |
| IT5 | assignee 列(指派+停用 / 未指派) | `👤 名` + 停用 chip;`未指派`;chip 点击挂 AssignPopover |
| IT6 | startedAt/completedAt/dueDate | 本地化时间;空值空串;dueDate 原样 |
| IT7 | 分页 | `3-5 / 20` 文案;翻页 → `onPageChange`;改每页 → `onRowsPerPageChange` |

**FB. `TableFilterBar.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| FB1 | 搜索输入 | `onQueryChange("abc")` |
| FB2 | 状态下拉选 `Doing` | `onFilterChange({status:"Doing"})`;选项=statuses 名 |
| FB3 | 负责人下拉 | 选项=assignees + `__none__`(文案 `未指派`);优先级选项 P0–P3 |
| FB4 | labelOptions 空 / 非空 | 空无标签控件;非空选两项 → `onLabelsChange` |
| FB5 | loaded=false/true + dirty | 列配置触发器 disabled 跟随;dirty → `有未保存改动` |

**TB. `TableToolbar.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| TB1 | 渲染 | 标题 `KEY · 表格` |
| TB2 | 视图下拉 | 选项=默认视图+views;选择 → `onViewChange(id)` |
| TB3 | dirty / loaded | dirty → 保存按钮 `contained` 且文案带 ` ·`;loaded=false → 保存/另存 disabled |
| TB4 | selectedView=null / 有 | 无删除按钮 / 有 → `onDelete` |
| TB5 | 点保存 / 另存为 | `onSave` / `onSaveAs` |

**TC. `TitleColumn.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| TC1 | headerRows 2 行 + mainRows 2 | 标题面板存在;占位行数=2(用主行数对齐断言:主行都在) |
| TC2 | 有子(hasKid=true,collapsed 含) | 折叠按钮 `▶`;点击 → `toggle(itemId)`;不含 → `▼` |
| TC3 | 无子 | 无折叠按钮;标题链接 `?from=gantt` |
| TC4 | estimateValue=null / 3/`day` + blocked | 无预估 chip / `3d`;`🔗 blocked` chip |
| TC5 | completedRows=[] / 2 + showCompleted=false→true | 无组标题;有 `▶ 已完成(2)` 且点击 → onToggleCompleted;展开后行渲染 |
| TC6 | tintOf 返回值 | 行背景跟随(不测色值:断言 `tintOf` 被调用且行存在;样式断言不做) |

**ML. `MilestoneLines.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| ML1 | ms/rel 全空 | 组件不渲染任何节点(`container` 空) |
| ML2 | ms planned(有 gate)+ cancelled + targetDate=null | 只出 1 条旗标与线;cancelled/空日期跳过;旗标含 `gate` 文案 |
| ML3 | ms in_progress | 旗标存在;线为 dashed(testid 存在) |
| ML4 | rel released(有 releasedDate)+ 无 releasedDate | 前者出线+旗(用 releasedDate);后者跳过 |
| ML5 | rel planned(overdue / 非 overdue) | 均出线;overdue 只影响色值(不断言) |
| ML6 | 同 x 2 个旗标 | 两层(旗标均渲染) |
| ML7 | 4 个同 x 旗标 | 第 4 个只出线不出旗(层上限 3) |
| ML8 | `markerDatesOf` | cancelled 不进;released 用 releasedDate;null 不进;全 null → [] |

**GB. `GanttBars.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| GB1 | PlanBar planIsBar + fillW=0 | `gantt-bar-N` 存在;无 fill |
| GB2 | PlanBar planIsBar + fillW>0 | `gantt-fill-N` 存在 |
| GB3 | PlanBar dueOnly | 菱形分支(无 `gantt-*dot` testid);`gantt-bar-N` 存在 |
| GB4 | PlanBar 非 bar/非 dueOnly(anchorDate + startDate=null) | `gantt-anchor-N` |
| GB5 | PlanBar case1 | `gantt-grouppoint-N`;isFinal → `data-final` |
| GB6 | ActualBar visible + actPct=50 | `gantt-actual-N` 存在;进度覆盖存在(用 style width 断言,允许) |
| GB7 | ActualBar completeDot | `gantt-complete-N`;visible=false 时无 actual |
| GB8 | SummaryBar summary=null | 汇总条 `display:none`;无折叠徽标 |
| GB9 | SummaryBar summary + collapsed | `gantt-collapsed-N` 文案 `+2 子任务` |
| GB10 | ProgressOverlay | `gantt-fill-N` 存在且 width=fillW |
| GB11 | OffsetBadge badge=null / 非 null | 无节点 / `gantt-offset-N` 文案 |
| GB12 | TodayLine 界内/界外 + GridLines(无 day 行 / 有) | 界内出线、界外不出;无 day/hour 行 → 不渲染 |

**HL. `HoverCardLegend.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| HL1 | HoverCard 全空日期 | 计划 `? → ?`;无实际行;无清单行 |
| HL2 | HoverCard 实际+终态 | `实际:… → …· 工时 Nh`;不出现「上次完成」 |
| HL3 | HoverCard 返工(statusType 非 FINAL 且 actualEnd) | 「上次完成」行;清单 `2/5`;锚点行 |
| HL4 | LegendPopover 未点 | 无浮层内容;图标按钮 aria-label `图例` |
| HL5 | 点图标 | 浮层出现:行底色/条色标题、今日线文案、swatch 数 = 3+5+5(不断言色值) |
| HL6 | UnscheduledGroup 空 / 2 条,收起→展开 | 空不渲染;按钮 `▶ 未排期(2)`;展开后行链接;点击 onToggle |
| HL7 | UnscheduledGroup 展开态 | `▼ 未排期(2)`;行缩进不测(depth 只影响样式) → 只断行存在 |
| HL8 | TimelineHeader 2 行 | 每行 `gantt-row-{gran}` + tick label 文本 |

### 否决的备选

- **一组件一文件到底**:16+3+13=32 文件,小件(30–49 行)单文件开销大于收益 → 小件合 2 个文件(DetailSmall / HoverCardLegend),大件仍一组件一文件。
- **mock MUI 组件**:绕开真实交互,测不到回调 → 否决(沿 0222)。
- **甘特出像素/坐标断言**:票面禁止;坐标只作「相对关系」断言(如 `left` 数值等),不测像素对齐。
- **重测 hooks/shared 纯函数**:已有 0218/0219/0216 覆盖 → 否决。

### 风险与缺口(交用户知悉)

- jsdom 下 MUI `Autocomplete`(LabelsSection/TableFilterBar)的开合、输入法行为不如 e2e;标签用例以「值/回调」为主,下拉展开只做 1 例。
- 甘特组件的 `sx` 大量样式在 jsdom 不落 CSS;凡「颜色/字重/opacity」断言一律不做,只断条件渲染与文案。
- 部分组件用裸中文(testid/按钮),断言照源码字面量,后续外置文案时这些用例需同步(记录在案)。
- `ItemSidebar` 体量大(499 行),10 例覆盖不到全部组合(组合交叉留 page 级 e2e)。

## 手工测试用例(供用户 build/debug 阶段执行)

**免手工用例落档**:本票纯测试代码 + vitest 配置,**零 UI/行为变化**(`development.md` 例外条款)。人工验证 = `cd web && npm test` 全绿 + 3001 抽查一处详情右栏保存/一处表格排序。

## 验收标准(票面)

- [ ] 80–120 例全绿(本 spec 约 122,允许 ±例并记 As-built);只测行为不测样式;`tsc`/`format:check`/`ratio` 绿
- [ ] 反向验证:改错 2–3 处组件行为 → 红;还原 → 绿
- [ ] `coverage.include` 与 spec As-built 同步

## As-built(2026-12-04,agent 侧验证完成,待用户环境复验)

- **例数**:共 **122 例** / **19 文件**——详情 **71**(DetailSmall 8 · ItemSidebar 10 · TimeLogTab 6 · GithubTab 6 · CreateBranchDialog 6 · DependenciesTab 6 · DependencyAddForm 3 · SubitemsBlock 6 · LabelsSection 6 · RequirementsDialog 5 · AttrEditor 4 · CommentsTab 5)· table **17**(ItemsTable 7 · TableFilterBar 5 · TableToolbar 5)· gantt **34**(TitleColumn 6 · MilestoneLines 8 · GanttBars 12 · HoverCardLegend 8)。全仓 **642 → 764 例 / 39 → 58 文件**全绿。
- **配置**:`coverage.include` += 32 项(详情 16 + table 3 + gantt 13);helper `testUtils.ts` 不计覆盖。
- **覆盖率(全仓)**:语句 96.04 · 行 96.54 · 分支 89.27 · 函数 94.36。新纳入文件行覆盖:**26/32 文件 100%**(全部小件与 TitleColumn/ItemsTable/MilestoneLines 等);偏低:`ItemSidebar` 88 · `LegendPopover` 88.88 · `TimeLogTab` 90.9 · `GithubTab` 93.75 · `CreateBranchDialog` 94.44 · `LabelsSection` 96.42。
- **反向探针**:3 处**生产行为**改错(PlanBar `caseNo` 分支、ItemsTable 理由 chip 判据、TimeLogTab 补录禁用门)→ **5 红**(GB4/GB5/TL1/TL4/IT3);还原 → 25 passed。
- **验证命令**:`npm test`(764 例绿)· `npx tsc --noEmit`(0 错误)· `npm run format:check`(绿)· `node scripts/unit-ratio.mjs`(**1937/156 = 12.42 ≥ 8.0 PASS**)。
- **需求面变化**:无(纯测试 + vitest 配置 + 文档)。

### 脚手架结论(可回填后续批次)

1. **本仓 `Dropdown`** 用 `fireEvent.click(input)` 开;MUI `Autocomplete`:有 `openOnFocus` 的 `fireEvent.focus` 即可,无则需 `mouseDown`。菜单开启时 MUI 将其余 UI 置 `aria-hidden` → 必须点选选项关菜单后再查按钮(否则 `getByRole` 报找不到)。
2. **`TextField` 的 `aria-label` 不落在 input 上** → 查行内值输入用「非 readonly textbox」过滤(`queryAllByRole("textbox").filter(!readonly)`)。
3. **`useState(initial)` 固化 props 的组件**(`AttrEditor`)rerender 不重置状态 → 需改值的用例必须首渲染就给完整初值。
4. **Chip disabled** 可断言 `aria-disabled="true"`,但 `fireEvent.click` 仍能触发其 onClick 打开浮层(MUI Chip 未拦此路径)。

### 断言到的现状(YJP-365 于 2026-12-09 修前三条;余三条留档)

1. ~~保存按钮不锁 `timelineLocked`~~ → **已修**(YPJ-365):统一为 `estInvalid || basicsLocked`;SB5b 红→绿实锤。
2. ~~`AttrEditor` rows 由 `useState(initial)` 固化~~ → **已修**(YPJ-365):`useEffect([initial])` 跟随,AttributesTab `useMemo` 保引用稳定;AE5 红→绿实锤。零行保存可用仍保留(现状 2 前半句未改,提交空属性集语义未变)。
3. ~~列配置 chip `aria-disabled` 假锁~~ → **已修**(YPJ-365):onClick 真拦 `!disabled`;CC2 红→绿实锤。另顺手:单跑(带文件过滤)不再产出/覆盖 `vitest-report.json`,ratio 单跑假红消除(argv 剥子命令后判位置参数;实跑取证:单跑后 mtime 不变 + ratio 13.93 PASS)。
4. `MilestoneLines` 全部分层超限时**整组返回 null**(旗标与竖线都不渲染);`xOf` 返回 null 时按 x=0 落位。**留档未修**。
5. `ItemsTable` 未指派行也挂 `AssignPopover`(点「未指派」chip 可直接指派)。**留档未修**。
6. `HoverCard` 返工行同时出现「实际:… → 进行中」与「上次完成:…(返工中)」两段。**留档未修**。

### 未覆盖的缺口(句柄级说明,未造假用例凑数)

- `GithubTab` 的 PR `closed` 状态文案(与 open/merged 同构,同段代码未单列);`CreateBranchDialog` 提交瞬间 busy 按钮态(已由 `disabled` 表达式覆盖,未单列用例)。
- `LegendPopover` 的 12 个 swatch 色值(只断文案与数量口径,不测颜色)。
- `ItemSidebar` 的段与段交叉组合(如 `estRequired` + `estEmptyHint` 同显)留 page 级 e2e。
