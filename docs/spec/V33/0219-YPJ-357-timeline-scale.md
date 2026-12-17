# Spec 0219 — YPJ-357 前端单测:甘特时间轴 hook(useTimelineScale)

> 票:YPJ-357(task,0.5d,V33,父 YPJ-350 伞票 / 祖父 YPJ-318)。来源:spec 0205 §测试策略;承接 0218。
> **零生产代码改动**(「折叠几何是否抽纯函数」按默认不抽,见 §① 非目标 —— 如需抽取请否决本读法)。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

`web/app/p/[key]/gantt/hooks/useTimelineScale.ts` **446 行 / 零覆盖**,是本仓前端最密的纯派生 + 副作用混合体:

| 区块 | 行 | 内容 |
|---|---|---|
| `axis` useMemo | 19–316 | 轴范围(wall 钟表线性 / work 折叠几何)、`fit`/`pxPerDay` 钳界、`tToX` 唯一坐标函数、五层刻度(时/日/周/月/年)+ 抽稀 + 四行裁剪 |
| effect ×4 | 318–402 | ppd 跨会话落盘、Ctrl+滚轮缩放、视点日居中、今日线自动入视口(只一次) |
| 回调 ×6 | 328–433 | `zoomTo`(锚点保位)、`shiftCenter`、`centerOnToday`、`xOf`/`xOfT`/`xEndOf`(钳边) |

它决定「图的横轴从哪天到哪天、一天多宽、刻度标什么、缩放点哪不动、打开时停在哪」——错了不报错,只表现成「条不在画面上」「周末莫名占一片空白」「缩放后跳走」。

### 目标

1. 补 **50–58 例**:轴范围与密度、work 折叠几何、五层刻度真值、4 个 effect、6 个回调。
2. 进 `coverage.include`;行覆盖 ≥95%(目标 100%)。
3. `npm test` / `tsc --noEmit` / `npm run format:check` 绿。

### 非目标(逐条理由)

- **不抽 `segs`/`cum` 折叠几何为纯函数**(票面允许「最小抽取」、且我上次提请过):抽取会让 `useTimelineScale.ts` 少 ~120 行、测试少一半心智负担,但要动生产结构 + 改 `tToX` 调用点,评审面变大,且本票零改动口径更干净。**如需抽取请明确否决本条,我改走抽取路线。**
- 不测 MUI 渲染/刻度绘制/拖拽手感(归 YPJ-353)。
- 不测 `tToX` 与 `timeCalculations` 的数值口径一致性(后者已由 0215 覆盖;本票只断言 hook 输出)。

## ② 详细设计

### 勘察发现(断言到的现状,不是缺陷;需人知悉)

1. `axis` 的 `useMemo` 依赖数组**不含 `summaryOf`**(`[rows, zoom, containerW, wd, groupStartOf, markerDates]`)。入口每次渲染传新的 `summaryOf` 时,轴不会重算 → 父行包络变更可能不刷新。本票测试传**稳定引用**,不测该缺陷。
2. **三处不可达死代码**(推断依据见下,As-built 复述):
   - `rowsOut.length > 4` 裁剪:五层互斥——`hour` 需 `pxPerDay>=200`,`year` 需 `pxPerDay<=44/365≈0.12`,同帧不可能共存;最多 4 行。
   - `if (rowsOut.length === 0)` 月行兜底:日行**无条件** push,该条件恒假。
   - 年行 `ticks.length > 1` 判据:因 `pxPerDay >= fit = containerW/spanDays`,能压到 `pxPerDay*365 <= 44` 的跨度必 ≥18 年 → 年刻度恒 >1。
   - `genMonthTicks` 的 `tickT = null` 侧:任意月份 7 天内必逢工作日,探针必落在同月内。
3. `useFakeTimers({ toFake: ["Date"] })` 只冻结 `new Date()`,保留真实定时器(React 调度不被冻结);今日相关断言因此确定。

### 改动文件

| 文件 | 动作 |
|---|---|
| `web/app/p/[key]/gantt/hooks/useTimelineScale.test.ts` | 新增(约 54 例) |
| `web/vitest.config.mts` | `coverage.include` +1 项 |

夹具:`gantt/fixtures.ts` 的 `ganttRow`;`scrollRef` 用裸对象 + `defineProperty` 造 `clientWidth`。harness = `useState(zoom/center)` 包装,使 `zoomTo`/`shiftCenter` 的重渲染可断言。

### 用例矩阵

**A. 轴范围与密度(axis)**

| # | 断言点 |
|---|---|
| A1 | 单行 `2026-01-05~01-09`、容器 800、wall → `start`=05 日界、`endT`=10 日界、`spanDays` 5、`fit`=160、`pxPerDay` 160、`timelineW` 800 |
| A2 | `rows=[]` → 轴退化为今日单日(`spanDays` 1、`pxPerDay`=容器宽) |
| A3 | 父行取 `summaryOf` 包络,**忽略**父行自有日期;子行取自有日期 |
| A4 | 父行 `summaryOf` 返回 null → 不计入(父行自有日期也不泄轴) |
| A5 | 非父行无任何日期但 `anchorDate`+`estimateValue` → 借锚点 + 铺算末端入轴 |
| A6 | 非父行有 `startDate` + estimate → 末端 `start+estimate` 入轴(范围被拉长) |
| A7 | `actualStart`/`actualEnd` 入轴(实际条超计划不被裁) |
| A8 | `markerDates` 入轴(ms/rel 竖线) |
| A9 | 同一行仅一个日期 → `spanDays` 至少 1 |
| A10 | `containerW=0` → `fit`=20;`zoom` null → `pxPerDay`=`max(fit, GANTT_MIN_PPD)` |
| A11 | `zoom` 低于 `fit` → 夹到 `fit` |
| A12 | `zoom` 超 `MAX_PPD` → 夹到 4800 |
| A13 | `todayX` 与 `tToX(+today)` 同值(今日线走同一坐标函数) |

**B. work 折叠几何**

| # | 断言点 |
|---|---|
| B1 | 工作日 5 天 → `spanDays` 5(非 7);`timelineW`=容器宽 |
| B2 | 周末时刻折叠到末段(`Sat 00:00` → `timelineW`) |
| B3 | 首段起点 `Mon 09:00` → `x=0`;`Mon 12:00` → 3h 比例(≈53.33) |
| B4 | 早于首段(`Jan 1`)→ `x=0`(钳到首段) |
| B5 | 窗长 0(`wem===wsm`)→ `winMs` 兜底 DAY、`spanDays` 至少 1 |

**C. 刻度五层**

| # | 断言点 |
|---|---|
| C1 | `pxPerDay=200` → 行序 `[month, week, day, hour]`;hour 步长 180min、41 个刻度、首标 `00:00` |
| C2 | `pxPerDay=4800` + work → hour 步长 5min、每段 108 个、首 `09:00` 末 `17:55`、总计 540 |
| C3 | 日行恒在;`monthVisible=true` → 纯日号标签 |
| C4 | `monthVisible=false` + 10 年跨度 → 只剩日行、标签 `MM-DD`、抽稀步长 28 天(27 个) |
| C5 | 日行抽稀:`pxPerDay=20` → 步长 2 天(40 天跨度 → 20 个刻度) |
| C6 | 周行阈值:`pxPerDay*7 >= 90` 才出;`pxPerDay=12` → 无周行 |
| C7 | 周标签 `Wnn` 按周一,跨年重置(`W51/W52/W01`) |
| C8 | 月行 wall:标签 `YYYY-MM`,月首取 1 号(可早于轴起,`x` 为负 —— 现状) |
| C9 | 月行 work:月首遇周末后移到工作日 + `wsm` 偏移 |
| C10 | 年行:`pxPerDay≈0.073`(30 年跨度)→ 出年行、**30** 个刻度(末年首日 = `endT` 不算)、标签 `2000…` |
| C10b | 年行 work 模式:元旦逢周末后移 + `wsm` 偏移 |
| C11 | 月行 work:末月首日遇周末且探针越过轴末 → 该月**不**出刻度(`tickT=null` 侧) |

**D. effect:ppd 落盘 / Ctrl+滚轮**

| # | 断言点 |
|---|---|
| D1 | `containerW>0` → `localStorage[PPD_LS]` = `pxPerDay` |
| D2 | `containerW=0` → 不写(首测宽前的 fit 不落盘) |
| D3 | `setItem` 抛错(隐私模式)→ 静默不抛 |
| D4 | 非 Ctrl 滚轮 → 不 `preventDefault`、不缩放 |
| D5 | Ctrl+上滚 → `pxPerDay*ZOOM_STEP` 且锚点处数据点不动(`scrollLeft` 按公式) |
| D6 | Ctrl+下滚 → `/ZOOM_STEP`(夹界后仍 ≥ fit) |
| D7 | `scrollRef.current=null` → `zoomTo` 无操作(不 setZoom) |
| D8 | `zoomTo` 无锚点参数 → 以视口中心为锚 |

**E. effect:视点居中**

| # | 断言点 |
|---|---|
| E1 | 普通视点日 → `scrollLeft = max(0, x - clientWidth/2)` |
| E2 | 视点日=今日 → 用 `todayX` 而非 00:00 |
| E3 | `center=""` → 不动 |
| E4 | 同视点日 + 同轴起点 → 不重放(手动滚动不被拍回) |
| E5 | 轴起点变化(数据到达/切范围)→ 同视点日重放 |

**F. effect:今日线自动入视口(只一次)**

| # | 断言点 |
|---|---|
| F1 | 无视点日 + 今日线在视口外 → 滚到中部 + `saveView`(超时后) |
| F2 | 有视点日 → 不抢(不自动居中) |
| F3 | 今日线本来在视口内 → 不滚 |
| F4 | 每次挂载至多一次(`rows` 变化不重跑) |
| F5 | `rows=null` 或 `containerW=0` → 不触发 |
| F6 | 今日线在轴内但 `scrollRef=null` → 不抛、不滚 |

**G. 回调**

| # | 断言点 |
|---|---|
| G1 | `shiftCenter(7)` 从视点日算;无视点日 → 从今日算 |
| G2 | `centerOnToday` → 设今日串并清 `lastCenter` refs(同值也重放居中) |
| G3 | `xOf(null)`→null;`xOf` 越界钳到 `[0, timelineW]` |
| G4 | `xOfT` 同上(时间戳版) |
| G5 | `xEndOf(null)`→null;**date-only** 末端 +1 天;**datetime** 末端精确 |
| G6 | `xEndOf` 越界钳到 `timelineW` |

### 手工测试用例(供用户 build/debug 阶段执行)

无 UI/行为变更,免真值表(development.md 例外条款)。

1. `cd web && npm test` → 新增文件全绿,总例数在 437 基础上增加 50–58。
2. 单跑:`npx vitest run "app/p/[key]/gantt/hooks/useTimelineScale.test.ts"`。
3. `npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
4. 反向探针:改错三条断言(work 周末折叠方向、hour 步长、视点居中同值重放)→ 对应红;还原即绿。

## 验收标准(票面)

- [ ] 45–55 例全绿(renderHook + 假定时器);`tsc`/`format` 绿;进入 coverage include
- [ ] 反向探针绿点
- [ ] 零生产代码改动

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **用例数**:新增 **56 例**;全仓 `npm test` **437 → 493 例 / 29 文件**全绿。
- **覆盖率**:`useTimelineScale.ts` 行 **99.03%**(206/208)、语句 98.7%(229/232)、分支 **96.34%**(158/164)、函数 **100%**(25/25)。全仓:语句 99.29% · 行 99.39% · 分支 96.86% · 函数 97.46%。
  - 未覆盖 = **3 条死码行 + 6 个不可达分支**,全部有结构性理由(spec §② 勘察发现 2 已列):`rowsOut.length>4` 裁剪(五层互斥,同帧最多 4 行)、`rowsOut.length===0` 月行兜底(日行无条件 push,条件恒假)、`genMonthTicks(every>1)` 只在死兜底里传参、`segs[i]` 空值兜底(前半段 `segs.length===0` 已改走 wall)、`inSeg` 的 `tc<g.s` 侧(二分必有 `segs[lo].s<=tc`)、年行 `ticks.length>1` 守卫(能压到该 ppd 的跨度必 ≥18 年)。**未造假用例凑数。**
  - 补测两轮:Lock 首版漏「年行 work 模式(元旦逢周末)」「月探针越轴末 → null」「zoomTo 无锚」「自动居中但 ref 空」四处,各补 1 例。
- **反向探针**:改错三处断言(work 周末折叠期望 `800`→`400`、hour 刻度数 `41`→`40`、G2b 重放期望 `1266.67`→`0`)→ `3 failed | 53 passed`;还原后 `56 passed`。
- **验证命令**:`npx tsc --noEmit` 0 错误;`npm run format:check` 绿;`npm test` 493 例绿。
- **零生产代码改动**:只新增 1 个测试文件 + `vitest.config.mts` 一项 include;**未抽取** `segs`/`cum` 折叠几何(理由见 §① 非目标)。
- **免手工用例落档**:零 UI/行为变化(`development.md` 例外条款)。
- **断言到的现状(不是缺陷,未修)**
  1. ~~`tToX` 只有**整体两端**钳位:日内窗外时刻(18:00 之后)不钳到当日段末,会溢进累计坐标(`Wed 23:00` → 568.89 而非段末);周末等轴外时刻钳到末段(x=timelineW)。~~ **已被 YPJ-358 / spec 0220 修正**(段内偏移钳到当日窗),本文件 B2 断言随之更新为「周末/轴外折叠到轴端」,并新增 B6–B9。
  2. 月首刻度取 1 号,可早于轴起点 → `x` 为负(C8 断言)。
  3. `axis` 的 `useMemo` 依赖不含 `summaryOf`(入口传新引用不会重算轴)——测试用稳定引用,未断言该缺陷。
  4. `centerOnToday` 同值重设时不会立即重放居中(无重渲染),要等下一次 effect 运行(如 `rows` 变化);已按现状断言(G2b)。
  5. `zoom` 下界恒为 `fit`,故显式传低于 `fit` 的 zoom 会被抬回(与 `GANTT_MIN_PPD` 只约束缺省态一致)。
  6. 时间桩:`vi.useFakeTimers({ toFake: ["Date"] })` 只冻 `Date`,React 调度与 `setTimeout(saveView)` 走真实时钟。