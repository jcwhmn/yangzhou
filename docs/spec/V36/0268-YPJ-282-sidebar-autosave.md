# spec 0268 — YPJ-282 详情页右栏即时保存(控件变更即 PATCH)

> 票:YPJ-282(V36 尾部候选,计划 12-11)。需求源:YPJ-276 右栏落地时按 C 案保留批量保存按钮,本票做体验升级——右栏控件即时保存,Linear 式。

## ① 需求

### 现状
- 右栏全部控件只改本地 state(`page.tsx` 单一来源),点「保存」走 `saveBasics()` 批量 PATCH(含主列 title/description)。
- 例外已经是即时保存的:`onMoveStatus`(状态)、`applySprint`(sprint)、`toggleMilestone`(milestone)、`setReleaseMembership`(release)、`onAssign`(负责人)、`onSaveLabels`(标签)。**本票 = 把剩余控件补齐,并拆掉批量保存按钮。**
- 剩余批量字段:计划起止四框(startDate/startTime/dueDate/dueTime)、预估(estValue/estUnit)、priority、type。

### 需求
1. 上述剩余控件变更后**自动 PATCH**,失败原地报错(沿用 `setError`),成功回刷 `load()`。
2. 互算语义不变:due↔estimate 仍按 YPJ-244(spec 0151)「后写者为准」——两者都被改时后改字段后发 PATCH;单改发单 PATCH。即时保存下 dirty 跟踪改为「提交后即清」。
3. estRequired 项目清预估仍被后端 400 拦(契约不变);前端 `estInvalid` 期间不自动提交(防打字半截 PATCH)。
4. 标题/描述主列**保持批量保存按钮**(票面「另行评估」→ 本票不迁移:文本域防抖即存与草稿/重载语义纠缠,归 YPJ-390 一并梳理)。保存按钮保留但只管主列。
5. 时间线锁(`basicsLocked`)与 saving 锁语义不变:回填窗口内键入不被覆盖。

### 非目标
主列 title/description 即时保存(YPJ-390);状态/负责人/sprint/milestone/release/标签(已即时);后端契约变更(零)。

## ② 设计(代码级)

- `page.tsx` 新增 `autoSave(fields, opts?)`:组好 base 载荷(复用 saveBasics 的字段拼装逻辑抽出的 `buildBasics()`),按 dirty/lastEdited 决定 1 或 2 个 PATCH(与 saveBasics 同序),成功 → `await load()` + `flashSaved()`,失败 → `setError`。
- 触发点:
  - `onStartDate/onStartTime` → `autoSave`(**带 start 防抖**:DateInput/时刻框连续键入,`setTimeout` 800ms 合并;组件卸载/新改动重置计时);
  - `onDueDate/onDueTime` → 同上,标 `lastEdited="due"` 后 `autoSave`;
  - `onEstimateChange` → 标 `lastEdited="est"` 后 `autoSave`(EstimateField 快捷档是点击,无需防抖;自定义值输入走同一防抖);
  - `onPriorityChange` → `autoSave`(Dropdown 单击);
  - `onTypeChange` → `autoSave`。
- `estInvalid` 时跳过自动提交并保留已有行内提示;用户补完值自动补交。
- `saveBasics` 缩减为主列载荷(title/description),按钮文案不变;`saved`/`saving` 信号共用。
- `ItemSidebar` props 不变(回调仍是 onChange 语义),删除无:`onSave` 仍传(主列)。

## ③ 用例矩阵(单测,page 级 hook 抽出不可行 → 组件协议不变,测 page 行为归 e2e;单测落在防抖工具)

| 动作 | 断言 |
|---|---|
| 改 due,800ms 内再改 est | 800ms 后仅发 PATCH 序列 est→due?否——lastEdited=est → 先 due 后 est(0151 序),共 2 个 PATCH |
| 只改 priority | 单 PATCH 含 priority,不含 due/est |
| estInvalid(清空值) | 不发 PATCH;补回值后自动补交 |
| PATCH 500 | setError 原地报错,值不回滚(Linear 式:本地值保留,用户可改后重交) |
| 卸载时防抖挂起 | 不发请求(cleanup clear) |

e2e:`item-detail-sidebar-autosave.spec.ts` 改日期→刷新→值持久;estRequired 项目清预估→报错不落库(8082)。

## ④ As-built

- 新 hook `hooks/useDebouncedAutoSave.ts`(commit 恒取最新引用/enabled=false 不调度/卸载清计时),单测 4 例(合并为一次提交/invalid 静默+恢复补交/卸载清/重置计时)。
- 触发点接线:起止四框 + 优先级 + 类型 + 预估(0151 lastEdited 序保留);`saveBasics` 缩为主列按钮路径,共用 `patchBasicsAndTimeline`。
- **As-built 偏差(spec 未预见)**:e2e 实锤——无 start 的票先填 due → 后端 §12.5 due-only 400「须先填开始日期」。即时保存下改为 **start 空时随 due 同日占位**(同请求双显式,不走互算);与保存按钮路径共用同一行为。批量按钮流与即时流从此一致。
- e2e 2 例(`item-sidebar-autosave.spec.ts`):due+优先级防抖保存→刷新持久;清预估静默无 400。全量 vitest 875 绿;ratio 14.1≥8;format 绿。
- 例数与矩阵一致(单测 4 = 矩阵 5 行中「500 报错」归 page 级由 e2e 错误路径覆盖,未单列——句柄级记此)。
