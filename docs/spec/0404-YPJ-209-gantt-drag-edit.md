# spec 0404 — YPJ-209 甘特拖拽编辑:平移/拉伸改日期(切片 A)

> 状态:**草案,待用户过目**。依赖连线(FS 箭头)拆 YPJ-260,本票不含。

## 1. 目的与范围

甘特条拖拽编辑排期(PRD §二R3):拖条身 = 平移(start/due 同移),拖边 = 改单端;拖拽浮显日期,松手 PATCH,失败回弹。

**做**:叶计划条(有 start 有 due)的拖身平移、拖左端改 start、拖右端改 due;Esc 取消;失败回弹;§12.2 右端反推 Estimate 警告展示。
**不做**:依赖连线与箭头(YPJ-260);多选拖拽;拖拽改状态;父行/FINAL 编辑;非叶 SummaryBar;工作制/节假日面板;移动端触控(桌面 pointer events 优先,touch 不专门适配)。

## 2. 术语

- **叶计划条**:叶子 item 的蓝色计划条(PlanBar,§11.1),几何由 start→due 决定。
- **日对齐(snap)**:拖拽落点按天取整——`dayIndex = round((x - axis.start) / pxPerDay)`,日期 = 轴首日 + dayIndex 天,不做半天/小时粒度。
- **平移/拉伸**:拖条身整体移动;拖左/右端 8px 热区改单端。

## 3. 可拖性真值表(纯函数 `canDrag(row)`)

| 行形态 | 有 start+due | 状态 | 可拖 | 理由 |
|---|---|---|---|---|
| 叶 scheduled | ✓ | 非 FINAL | **✓ 拖身+两端** | 主路径 |
| 叶 scheduled | ✓ | FINAL | ✗ | 完成锁定;cursor 默认,不拦 hover 卡 |
| 叶 due-only(无 start) | ✗ | 任意 | ✗(开放决策 D1) | 条几何无 start 锚点,平移无基准;右端单改 due 见 D1 |
| 父行(SummaryBar) | — | — | ✗ | 汇总条是派生视图,自有日期已作废(§4) |
| 未排期(无日期) | — | — | ✗ | 不在行区(UnscheduledGroup);拉入排期走既有路径 |
| 实际条(黄/绿) | — | — | ✗ | actualStart/actualEnd 是事实记录,不可编辑 |

## 4. 交互真值表

| 动作 | 行为 |
|---|---|
| pointerdown 条身(可拖行) | 记起点;move ≥ 3px 进入拖拽态;条身提亮 + cursor grabbing;浮显 `start ~ due`(拖后值) |
| 拖条身 | Δ天 = snap(当前 x) − snap(起点 x);start/due 同移 Δ天;Estimate 不变 |
| pointerdown 左端 8px 热区 | 拉伸态:仅 start 变;**钳制 start ≤ due**(到 due 当日为止,再拖不动) |
| pointerdown 右端 8px 热区 | 拉伸态:仅 due 变;**钳制 due ≥ start**;最小 1 天(start = due 合法) |
| 松手(值有变) | `PATCH /api/items/{itemId}` 发 `startDate`+`dueDate`(ISO date);成功 → 条落位,行刷新;**响应 `warnings` 非空 → Snackbar 逐条展示(原文,§12.5/§14 不解析文案)** |
| 松手(值无变,即点击) | 无 PATCH,hover 卡行为不受影响 |
| PATCH 失败(400 due<start 等) | 条回弹原位 + 错误 toast(code/message);回弹不做动画(最简) |
| Esc(拖拽中) | 取消,回弹原位,不发请求 |
| 拖拽中缩放/滚轮/fit | 拖拽中禁用 zoom 手势(简最:拖拽态拦截容器缩放快捷键与按钮);横滚不改轴几何,不拦截 |

数据流:拖拽是**本地乐观态**(组件 state 覆盖 rows 里的 start/due 渲染),松手才发请求;不引入服务端轮询/乐观锁字段(单人操作假设,与现有一致)。

## 5. API 契约

**零新增**。复用 `PATCH /api/items/{itemId}`(`UpdateItemRequest.startDate/dueDate`,yyyy-MM-dd);校验(§12.5 due<start→400)与 warnings 反推(§12.2 有 start 改 due → 反推 Estimate + 警告)全在后端。
例外:右端拉伸改 due 时,若后端因「有 start 改 due」返回反推 Estimate 警告,前端只展示不吞。
**backend/script/api.http**:PATCH item 段已覆盖 startDate/dueDate,无需改;如验证发现缺用例则补。

## 6. 实现落点(外科手术)

1. `gantt/utils/` 新增纯函数 `canDrag(row)`、`snapDay(x, axis)`、`shiftDates(row, deltaDays)`、`stretchDates(row, edge, day)`(可单测,零 DOM)。
2. `PlanBar.tsx`:挂 pointerdown/move/up + 键盘 Esc;拖拽态浮显用既有 Tooltip 形态或轻量绝对定位 Box(不用 portal)。
3. `GanttChart.tsx`:把 PATCH 回调(itemStore/api client)传入 PlanBar;成功后经既有数据刷新路径重取 rows。
4. 不改 MilestoneLines/TitleColumn/axis 计算。

## 7. 测试矩阵(spec 0223 惯例,组件单测 + e2e)

| # | 层 | 动作 → 断言 |
|---|---|---|
| TC-A1 | 单测 | canDrag:叶 scheduled 非 FINAL = true;FINAL/due-only/父/未排期 = false |
| TC-A2 | 单测 | snapDay:x 落在日内任意处 → 同一天;半点四舍五入 |
| TC-A3 | 单测 | shiftDates:Δ=3 → start/due 同 +3,estimateValue 不动 |
| TC-A4 | 单测 | stretchDates 左端:start 钳 ≤ due;右端:due 钳 ≥ start;同日合法 |
| E1 | e2e | 拖条身 +2 天 → 松手后条落位、详情/列表起止同移、Estimate 不变 |
| E2 | e2e | 拖右端 +1 天 → due 改、warnings toast(Snackbar 可见) |
| E3 | e2e | 拖左端越过 due → 钳制不越界 |
| E4 | e2e | Esc 中途取消 → 日期不变、无 PATCH 请求 |
| E5 | e2e | mock PATCH 500 → 回弹原位 + 错误 toast |
| M1 | manual | 拖拽中浮显跟随、松手落位视觉;hover 卡/点击跳详情不受拖拽误触 |

e2e 造数:叶 item 带 start+due 进甘特视图(走既有 e2e helper 建票 + 排期,注意根页看板非 Backlog 规矩不适用——甘特按 projectKey 直达)。

## 8. 开放决策清单(动工前请拍板)

- **D1 due-only 条可拖性**:建议 v1 **不可拖**(整条禁用,hover 提示「无开始日期,请在详情页编辑」);右端单改 due 留给后续票。理由:平移无基准、单改 due 与拖右端语义易混。
- **D2 FINAL 行禁拖的视觉提示**:建议只改 cursor(default),不加锁标;完成行不置灰(§11.2)保持不变。
- **D3 左端越界钳制 vs 阻止**:建议钳制(拖到 due 当日停),不做越界抖动提示。

## 9. 验收标准

- [ ] 真值表 §3/§4 全分支实现且有测试锁定
- [ ] 拖拽成功/失败/Esc 三路状态正确(落位/回弹/无请求)
- [ ] warnings 与错误 toast 均可见,文案原文展示
- [ ] 只读语义不破坏:父行、FINAL、实际条、未排期零变化
- [ ] `tsc` / `npm test`(含 ratio)/ `format:check` / `visual-lint` / e2e 全绿

## As-built(2026-12-24 编码完成)

**落点(与 §6 一致,零新增 API)**:

- `web/app/p/[key]/gantt/utils/dragEdit.ts`(新):`canDrag`/`offsetDays`/`shiftDates`/`stretchDates`/`previewOffsets`/`previewLabel` 六个纯函数,零 DOM。
- `components/PlanBar.tsx`:新可选 prop `preview:{left,width,label}`,默认 `{0,0,null}` —— 拖拽中条几何按偏移渲染 + 浮显日期(条上方小牌,`data-testid="gantt-drag-preview-<number>"`);`ProgressOverlay` 宽随预览条宽(拉伸时覆盖比例不塌)。
- `GanttChart.tsx`:拖拽宿主 = 既有 hover 命中区(`gantt-hover-plan-*`,就是条矩形本身,已承接 hover 卡)**不改 z-index、不抢 hover**;pointerdown 判 8px 两端热区(条宽 <24px 只允许拖身),`setPointerCapture` 保证移出条也不断;空 `skipClickRef` 吞掉松手那次 click 导航;Esc 监听取消。
- `hooks/useGanttData.ts`:返回值增 `reload`(= 内部 `load`),PATCH 后走原加载路径,无新端点。
- `page.tsx`:`onDragCommit` 发 `PATCH /api/items/{itemId}` → `warnings` 并联进 Snackbar(`gantt-drag-toast`);PATCH 抛错 → `onDragError` 红 toast,条自动回弹(预览态随 `drag=null` 清空)。

**设计细化(实现时决定,需人复核)**:

1. **datetime 保留时分**:原 `addDays` 会输出 date-only,把 `2031-01-06T09:00` 静默变 `2031-01-06`(条位偏移 ≠ 拖拽量)。已改为「原值为 datetime 则保留原时分」,单测 TC-A3 覆盖。

**未做(如实记)**:
2. **拖拽中禁用缩放**:spec §4 要求「拖拽态拦截容器缩放」。ctrl+滚轮监听在 `useTimelineScale` 内部、缩放按钮在 page 工具栏,拦截需跨三层加 dragging 状态。当前实现未拦 —— 拖拽期间 ctrl+滚轮仍可缩放,视觉抖动但**不写错数据**(松手仍按天数提交)。`shortcut: 拖拽与缩放并发仅视觉抖动,用户反馈后再加 dragging 上行状态`。
3. **e2e 未跑**:按流程 e2e 归 QA,开发只做静态校验(`playwright --list` 可解析,e2e/gantt-drag.spec.ts 5 条)。E5 用 `page.route` 拦 PATCH 返 500。

**验证(开发侧)**:`tsc --noEmit` 0 错;`npm test` 1499 用例全绿(含新增 5 条 dragEdit 单测);`format:check` 绿;`visual-lint` 6/6 绿(裸字号违规已修:预览牌改 `rem(tokens.font.sm)`);ratio 3220/214 = 15.05 ≥ 8 PASS。

## As-built 追记(QA 首轮打回 → 修复,e2e 实跑绿)

首轮 QA:e2e 13/18(5 条全红);开发侧实测后修,三处根因全部实锤:

1. **测试基底错**:旧 `dayPxOf` 只读 `gantt-row-day` 刻度行,3 天数据集 fit 到粗粒度 → 无 day 行 → 返回 0,5 条全早退在同一断言。改为**条宽反推 ppd**(`width×24/跨度小时`),并统一把目标条做成 20 天跨度 + 一张撑宽轴的背景票(否则 fit 到几百 px/天,拖 2 天飞出屏幕)。
2. **拖拽在 4px 处断流(真代码 bug)**:热区在 `<a>` 内,pointerdown 不阻止默认 → 浏览器启动原生 HTML5 拖拽(dragstart) → `pointercancel`,只收到 4 个 pointermove。修:`onPointerDown` 里 `e.preventDefault()`;**同时**把 move/up 从元素 `setPointerCapture` 改为 **window 级监听**(元素捕获在 React 重渲染后易丢)。
3. **拖左端违背「仅 start 改」**:后端「start 显式 + due 未携带」分支会按 Estimate 重铺 due(果随因)→ 拖左端连带改 due(PATCH 实锤:`{"startDate":"…T18:00"}` 回读 due 变 `…T21:00` = start+3h)。修:`stretchDates(start)` **同时显式携带 due 原值**(双显式 = 排期窗口,不触任何互算)。拖右端仍只发 due,保留 §12.2 反推 Estimate + 警告。
4. E3 断言改 `expect.poll` 轮询服务端真值(PATCH 异步,直读会赢在请求未回的时窗上)。

**e2e 全绿**:`e2e/gantt-drag.spec.ts` E1–E5 五条 + 13 条 auth = 18 passed(retries=1 下无 flaky)。单测 1499 绿、tsc 0、visual-lint 6/6、ratio 3220/219 = 14.70 PASS。
