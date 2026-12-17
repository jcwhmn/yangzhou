# 0302 — YPJ-415:Calendar S6 拖拽写操作(抽屉拖入 + 整条平移,乐观回滚)

> SRS 真相源:`docs/requirement/Calendar SRS.md` §6.4 / §6.5 / §6.6 / §6.7 / §3.9 / §11.6 / §12-D1(冲突以 SRS 为准)。
> 契约:SRS §10 — **S6 零后端改动**,全走既有 item PATCH;前端不解析 warnings 文案(甘特 SRS §12.5)。
> **一处语义断言请用户复核**(§1.3 ③):due-only 异常尾条不参与拖入。
> 拆分判断(2026-12-16 用户拍板,**三子票垂直切**,本 spec 为唯一设计真相源,子票引用节号不另立 spec):
> ① **YPJ-516 S6a 整条平移**(8h):§2.1 基建 + §2.2 编排 + 平移/回滚/toast + e2e 平移一例;
> ② **YPJ-517 S6b 抽屉拖入(有预估)+ D1 尾条**(6h):拖入链路 + due-only 尾部,依赖 ① 落点基建;
> ③ **YPJ-518 S6c 无预估弹窗(Q-D)**(4h):弹窗 + 后写者载荷,依赖 ②。每子票一分支一 PR;父票 415 随三子票全 Done 而 Done。休止点 = 每子票验证绿(tsc/单测/e2e/format)收口。

## 0. 影响面清单(五列硬门)

| 面 | 回答 |
|---|---|
| 入口 | 仅日历页:抽屉行拖入月格/小时格;网格条(月/周)拖到月格/小时格。详情表单改日期为既有路径(§6.7),本票零改 |
| 数据面 | `item.start_date`/`due_date`(PATCH);无预估拖入另写 `estimate_value`/`estimate_unit`。零删改、零级联;PATCH 走既有校验(due<start→400 等) |
| 视图 | 日历自身(月/周/抽屉,乐观即时);其余视图靠 reload 同源一致(§9)。看板/甘特/详情不受影响 |
| 可观测面 | 活动日志/组时间线 = 后端 PATCH 既有设施,前端零新增;`docs/architecture/events-*.md` 不同步(无新事件) |
| 反向操作 | PATCH 失败 → reload 回原位 + toast 后端 message;成功但带 `warnings` → 原文 toast。无新增不可逆操作;「撤销」非目标(拖回原位即天然反向) |

## 1. 需求

### 1.1 范围(SRS §6.4–6.7)

- **抽屉拖入**:未排期条目拖进月格/小时格设 start;有 Estimate → PATCH `{startDate}`,后端果随因铺 due;无 Estimate → 弹窗收预估,**拒绝则不落位**,条目留抽屉。
- **整条平移**:网格条拖到目标格;月按天、周按小时(整点吸附);start/due 同移保持时长;start-only 只移 start;不改 Estimate/负责人/状态;不做拉伸(YPJ-416 backlog)。
- **乐观更新 + 回滚**:PATCH 失败恢复原位 + toast 后端 message;成功带 `warnings` → 原文展示,不解析文案。
- **D1 落实(2026-12-15 拍板)**:due-only(有 due 无 start)入抽屉尾部,标「缺开始日期」异常样式;**N 计数不变**(仍 = `unscheduledOf`,与甘特一致)。

### 1.2 非目标

- 拉伸条尾改 due(YPJ-416);键盘/无障碍拖拽(沿用甘特口径 = 非本期另票);触摸端;撤销栈;跨视图拖拽(看板↔日历);压缩格/残日以外的新落点类型(§5.4 注 4:压缩格本就不参与落点)。

### 1.3 语义断言(实现读法,请复核)

1. **拖入时刻**:月格 = 当天 `workdayStart`(proj.workdayStart,wall 项目 = 00:00 即整 0 点行);小时格 = 所点整点 `HH:00:00`。载荷显式带时刻 `YYYY-MM-DDTHH:mm`(**不信后端 date-only 静默补 workdayStart**,507 实锤教训)。
2. **平移载荷 = start/due 同发**:两值都生效不互算(0151 §12.3);Δ 同加,`start<=due` 不变量天然保持,无 400 面。start-only 只发 `{startDate}`。**拖入载荷不带 due**(果随因/后写者铺算;恒发 due 会撞双显式 400,507 实锤)。
3. **due-only 尾条不参与拖入**(⚠ 请复核):脏数据痛在 due 不在缺 start,拖入要么 400(start>due)要么保留脏 due;用户走详情页修正。样式 = 抽屉尾部分组,灰字 + 「缺开始日期」标签。
4. **残日格(月视图 out-of-month)可作落点**:真实日期,拖入/平移合法;压缩格不可落点(SRS §5.4 注 4 已定)。
5. **拖拽无 dateTransfer 载荷**:拖拽源身份经 React 状态传递(page 持 state),HTML5 DnD 只承担事件——jsdom 无完整 DataTransfer、e2e dispatch 友好、键盘扩展留口。
6. **平移不改 Estimate,但不重算 due 对齐 Estimate**:时长保持优先(SRS §6.5 明文),est 与窗口自此脱钩,详情页再动 est 时按 0151 果随因重铺。

## 2. 详细设计

### 2.1 拖拽基建(原生 HTML5 DnD,零新依赖)

- 源(抽屉行/网格条)`draggable` + `onDragStart` → 上报 page:`setDrag({ itemId, kind: "unscheduled" | "move", row })`。
- 落点(月格 `data-day` / 周小时格 `data-day`+`data-hour`)`onDragOver(e.preventDefault)`(许可 drop)+ `onDrop` → 上报 page:`onDropCell({ day, hour? })`。
- 落点高亮:page 传 `dragActive`,落点 cell `onDragEnter/Leave` 计数置 `data-drop-hover`,CSS `outline` 提示(视觉最小,不挡格交互)。
- `onDragEnd`(源)清 state——Esc/丢出格外面均复位,无需专门取消逻辑。

### 2.2 数据流(page.tsx 集中编排)

```text
onDropCell(day, hour?)
  drag = null? → 忽略
  kind = unscheduled 且无 est → 开 EstimatePromptDialog(暂存 dropTarget)
       ├─ 取消 → 清 drag,零 PATCH(条留抽屉)
       └─ 确认 → patch({ startDate, estimateValue, estimateUnit })   # 后写者铺 due
  kind = unscheduled 有 est   → patch({ startDate })                  # 果随因铺 due
  kind = move                 → Δ = dropDatetime - row.start
        patch({ startDate: start+Δ, dueDate: due+Δ })                 # 同发,两值都生效
              (start-only: 只发 startDate)
  流程:mutateRowLocal(乐观)→ PATCH → 成功:collect warnings→toast + reload()
                                      失败:reload()(回原位)+ toast e.message
```

- `mutateRowLocal(itemId, {startDate?, dueDate?})`:useCalendarData 暴露,就地改 `allRows`(叶/父同源派生,抽屉 N/网格随之);`reload()` 兜底取服务端真值(铺算后的 due/warnings 后果一并刷新)。
- PATCH 复用 `api<{warnings?: string[]}>`(0150 通道);错误 toast = `ApiError.message`(后端 message 原文)。
- **日期串口径** = 详情页同款 `YYYY-MM-DDTHH:mm` 本地串(`workdayStart`/`HH:00` 拼 T);不 `toISOString`(UTC 骗人,507 探针实锤)。

### 2.3 操作流程真值表(状态 × 动作 → 行为)

| 源状态 \ 动作 | 拖到月格 D | 拖到周格 D+H | 松手格外面/Esc | PATCH 成功(warnings=[w]) | PATCH 失败(msg) |
|---|---|---|---|---|---|
| 抽屉条·有 est | start=D T workdayStart,铺 due,离抽屉 | start=D T H:00,铺 due,离抽屉 | 无事发生 | 条落位 + w 原文 toast | 留抽屉 + msg toast |
| 抽屉条·无 est | 弹窗(est 必填) | 弹窗(est 必填) | 无事发生(若弹窗已开:取消=留抽屉) | 落位 + est 落库 + w toast | 留抽屉 + msg toast |
| 抽屉异常尾条(due-only) | 不可拖(无 draggable) | 不可拖 | — | — | — |
| 网格条·双日期 | start′=D+原时刻,due′=due+Δ天,同发 | start′=D+H:00,due′=start′+原时长,同发 | 无事发生 | 即时移位 + w toast | reload 回原位 + msg toast |
| 网格条·start-only | start′=D+原时刻,只发 start | start′=D+H:00,只发 start | 无事发生 | 即时移位 + w toast | reload 回原位 + msg toast |
| 压缩格/窗前格落点 | 不响应(无 drop handler) | 同左 | — | — | — |

### 2.4 页面示意图(ASCII,贴合实况)

```text
月视图 + 抽屉拖入(抽屉在右,格落点高亮):
┌────────── 日历顶栏(月/周|导航|筛选|未排期(2))──────────┐
│ ┌───────────────┐ ┌──────────────────────────┐ ┌────────┐ │
│ │一月格 14  ⋯   │ │拖到这格 → 高亮 outline   │ │未排期(2)│ │
│ │YPJ-501 xxx   ←┼─┤(drop target)             │ │▓51 a… ←╂─┼─┘ 可拖
│ │YPJ-502 yyy    │ │                          │ │░52 缺开始日期│ 不可拖(灰)
│ └───────────────┘ └──────────────────────────┘ └────────┘ │
└────────────────────────────────────────────────────────┘
周视图平移(条段拖动,目标小时格高亮):
│11:00│      │      │      │        拖「DEMO1107-11」段
│12:00│▓条段←╂──────┼──▶ 落 15:00 格 → start=15:00,due+3h
│13:00│      │      │
```

### 2.5 文件级修改计划

| 文件 | 改动 |
|---|---|
| `app/p/[key]/calendar/utils/drag.ts` **新建** | 纯函数:`dropDateTime(day, hour?, workdayStart)`、`shiftPair(row, dropDt, granularity)`、`buildMovePatch(row, dropDt)`(返回 `{startDate,dueDate?}`);零 React |
| `page.tsx` | drag 状态 + `onDropCell` 编排(§2.2)+ Snackbar(错误/警告两枚,详情页同款)+ `EstimatePromptDialog`(Dialog+EstimateField,确认钮 est 空禁用)+ 落点回调下发 |
| `MonthGrid.tsx` | 条 `draggable`/`onDragStart`;格 `onDragOver`/`onDrop`/高亮 props |
| `WeekGrid.tsx` | 同上(小时格;跨格条任一段可拖,取行数据非段) |
| `UnscheduledDrawer.tsx` | 行 `draggable`/`onDragStart`;追加 due-only 尾部(异常样式,不可拖);props 加 `onDragStartRow` |
| `hooks/useCalendarData.ts` | 暴露 `mutateRowLocal(itemId, dates)`(就地改 allRows) |
| `components/EstimateField.tsx` | 零改(弹窗直接复用,customMode 既有) |
| `lib/texts.ts` | calendar 命名空间补:弹窗标题/确认/取消/缺开始日期/拖拽失败 toast 前缀 |
| 测试 | `utils/drag.test.ts` 新建;MonthGrid/WeekGrid drop 用例;UnscheduledDrawer 尾条用例;EstimatePromptDialog 用例 |
| e2e | `web/e2e/calendar-drag.spec.ts` 新建:抽屉拖入(有 est)与平移各一(验收 §11.6);打 8082 |

**否决备选**:react-dnd/@dnd-kit(加依赖,原生 DnD 足够);dataTransfer 传载荷(jsdom/e2e 不友好);自研 pointer 事件拖拽(成本高于收益);失败后手动还原旧值(reload 取真值,防 warnings 铺算类偏差)。

### 2.6 测试计划

- 单测(纯函数):dropDateTime 三口径(workdayStart/整点/wall 00:00)、shiftPair 天/时 Δ、buildMovePatch 双日期 vs start-only、非法格(压缩格)。
- 组件:格 drop 触发 onDropCell 载荷;抽屉行 dragStart 上报;尾条无 draggable;弹窗取消/确认载荷。
- e2e 2 例:抽屉拖入落月格(落位+离抽屉+due 铺算)、3 天条月视图平移(时长保持)。HTML5 DnD 用 `dispatchEvent('dragstart'/'drop')` 同页派发(载荷走 React state,不依赖 dataTransfer)。

## 3. 手工测试用例(交付时落 `docs/testing/manual-cases/`,dev 3001)

- [ ] U1 抽屉有预估条拖月格 → 落位当 workdayStart、due 铺算、条离抽屉、N 减一
- [ ] U2 抽屉条拖周视图 14:00 格 → start=14:00
- [ ] U3 无预估条拖入 → 弹窗;取消 → 条留抽屉零变化;输入档位确认 → 落位且 est 落库
- [ ] U4 月视图 3 天条平移 2 天 → 时长仍 3 天,Estimate/负责人/状态不变
- [ ] U5 周视图条平移 → 整点吸附(start 落所点小时),时长保持
- [ ] U6 start-only 条平移 → 只移 start,due 仍无
- [ ] U7 断后端(dev 停 8081)拖动 → 条回原位 + 错误 toast;恢复后刷新一致
- [ ] U8 详情表单改日期 → 返回日历已刷新(§6.7 非唯一途径)
- [ ] U9 due-only 条在抽屉尾部灰显、不可拖;N 计数不含它

## 4. As-built(完工后补)

### 4.1 S6a/S6b(YPJ-516 / YPJ-517,已合并 #470 / #473)

- 落点真值表与 §2.1/§2.2 一致;`utils/drag.ts` 三纯函数(`localStamp`/`dropDateTime`/`buildMovePatch`)落地。
- 抽屉因 MUI `temporary` Drawer 全屏拦事件,改 `variant="persistent"`(守卫 `UnscheduledDrawer.test.tsx D9`)。

### 4.2 S6c(YPJ-518,2026-12-18)

- **决策抽成纯函数** `planDrop(source,row,day,hour,workdayStart)` → `{kind:"patch",patch} | {kind:"prompt",startDate} | null`:page 只做分支分发(§2.2 真值表逐行可测),弹窗/平移共用 `applyPatch`(乐观 + warnings/失败 toast)。
- **弹窗** `components/EstimatePromptDialog.tsx`:`Dialog + EstimateField`,确认钮在 est 空/非法时禁用;每次打开重置(防上一张残值);取消 = `onCancel` → page 清暂存落点,**零 PATCH**(条留抽屉)。
- **载荷**:确认笔 = `{startDate, estimateValue, estimateUnit}` 同一 PATCH(后写者铺 due);§2.3 真值表「落位 + est 落库」由此一行覆盖。
- **抽屉放开**:`UnscheduledDrawer` 原「仅有效预估行可拖」门撤除(518 起无预估行也可拖,由弹窗补 est);抓手标识随之全行显示。连带 `filters.hasEstimate` 变成死代码 → 删除(含 F14 用例)。
- 测试:新增 `EstimatePromptDialog.test.tsx` E1–E4;`drag.test.ts` 补 planDrop 4 例(有预估/无预估 prompt/平移双日期/平移 start 缺失);`UnscheduledDrawer.test.tsx` D5/D11 改为「全行可拖」口径。
- **未做**:e2e 未新增(§2.5 e2e 两例仍由 516/517 的 `calendar-drag.spec.ts` 覆盖;518 的分支由纯函数 + 组件测试兜住,页面级编排走同文件既有例)。
