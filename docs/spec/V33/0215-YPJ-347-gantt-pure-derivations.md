# Spec 0215 — YPJ-347 前端单测:甘特纯派生(时间计算/包络/状态色)

> 票:YPJ-347(task,1d,V33,父 YPJ-318)。来源:spec 0205 §测试策略;承接 0212(runner)/0213(hooks S7a)。
> 本票是甘特切片的**纯派生**部分(S7b-1):零生产改动,只补测试 + 把三个模块纳入覆盖率统计。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

- 三个模块共 **273 行零覆盖**:
  - `web/app/p/[key]/gantt/utils/timeCalculations.ts`(91 行):`hmToMin` / `dueFromJs` / `estimateHoursOf` / `offsetBadge`。
  - `web/app/p/[key]/gantt/hooks/useEnvelope.ts`(148 行):虽名为 `use*`,实为**纯函数**(内部零 React hook),返回包络/折叠/分组派生结果。
  - `web/app/p/[key]/gantt/statusTint.ts`(34 行):状态色映射 + ACTIVE 档位。
- 三者是甘特图全部「时间真值」的唯一计算入口(轴锚定、包络并集、条位、底色),目前只有 Playwright e2e 与肉眼间接保护;它们一旦算错,错误形态是「图看着有点怪」而非报错,单测是唯一可回归的守卫。
- 现有前端单测 **129 例 / 15 文件**,`npm test` 5s 级。

### 目标

1. 补 **≥120 例**覆盖上列四个时间函数、包络/折叠/分组全分支、状态色全枚举与兜底。
2. 断言口径直接对接 **甘特图 SRS v4**:§3.2(底色档位)、§5.4(计划层+实际层均无可渲染元素才入未排期)、§6.4(直建 FINAL 完成点)、§7.2(父行包络 = 可见子孙叶行渲染元素并集)、§10.6(FINAL 摘入已完成组)、§11.1(偏移徽标)。
3. `web/vitest.config.mts` 的 `coverage.include` 追加三个文件;三模块行覆盖 **≥95%**。
4. `npm test` / `npm run format:check` / `npx tsc --noEmit` 全绿。

### 非目标(逐条理由)

- **不动生产代码**:纯测试。测试中若发现缺陷 → 记 `docs/planning/问题处理记录.md` 台账 + 另立票,不在本分支顺手改(票面明示)。
- **甘特另 3 个 hook**(`useTimelineScale` / `useGanttData` / `useGanttInteraction`,713 行):坐标/缩放/滚动/视口交互,需 ResizeObserver/scrollRef/视口宽度桩,与包络数学是两类夹具 → 归 **YPJ-350**。
- **不测 MUI 渲染结果/样式/快照**:底色值断言是对 `statusTint()` 返回的色串做断言,不渲染组件。
- **不追求 100%**:`useEnvelope` 中「`actualEnd` 有而 `actualStart` 无」的完成点形态在现后端不可达(台账 A169:直建 FINAL 时 actualStart=actualEnd=迁移时刻,run 实测),其 `summaryOf` 分支仍测(直接构造),但 `scheduled`/`unscheduled` 过滤缺口不写用例锁死(见 §② 观察项)。

## ② 详细设计

### 改动文件

| 文件 | 动作 |
|---|---|
| `web/app/p/[key]/gantt/utils/timeCalculations.test.ts` | 新增(约 60 例) |
| `web/app/p/[key]/gantt/hooks/useEnvelope.test.ts` | 新增(约 50 例) |
| `web/app/p/[key]/gantt/statusTint.test.ts` | 新增(约 18 例) |
| `web/vitest.config.mts` | `coverage.include` 追加 3 项 |

无依赖新增(纯 vitest;`useEnvelope` 无 React hook,直接调用,不需 `renderHook`)。

### 跨时区/跨机器可复现纪律(关键)

`dueFromJs` 用本地墙钟、`parseLocal` 把 date-only 补本地零点。CI 跑 UTC、本地跑 Asia/Shanghai,直接写绝对 epoch 断言会两地不一致。故:

- 时刻一律用**本地构造** `new Date(2026, 0, 5, 9, 0)`(1 月内,**避开任何 DST 切换**)。
- 断言一律比对**本地墙钟字符串**(测试内 helper `hm(ms)` → `"2026-01-05 09:00"`),不比 epoch。
- 日历日/星期一律用本地 getter(`getDay()`),不写字面量推算。
- `dueFromJs`/`summaryOf` 内用到 `Date.now()` 的分支用 `vi.setSystemTime` 固定。

### 用例矩阵

**A. `timeCalculations`**

| 函数 | 断言点 |
|---|---|
| `hmToMin` | `"09:00"`→540、`"00:00"`→0、`"23:59"`→1439、`"9:05"`→545(缺零也认);不校验越界(纯拆分) |
| `dueFromJs` | `hours<=0` → 原样返回 startT(0/-3 两例);窗内正常推进;起点早于 ws → 夹到当日 ws;起点晚于 we → 顺延次日 ws;**恰好用完当日剩余** → 返回当日 we(边界 `remain === avail`);跨多日累加;跨月/跨年;`skipWeekends` 从周六起 → 落周一;`skipWeekends` 落到周六日 → 跳;`skipWeekends=false` 周六照算;`hours` 非整分钟(0.5h)按 `Math.round`;窗等宽一天(ws=0,we=1440)等价自然日推进 |
| `estimateHoursOf` | `v=null` → null(unit 任意);`hour` → 原值;`day` → `v×(we-ws)/60`;`week` → `v×7×窗长`;unit `null` → 按 hour;未知 unit(如 `"month"`)→ 按 hour 兜底;窗 9h 与 8h 两组 |
| `offsetBadge` | 非 FINAL → null(ACTIVE/START/null);缺 dueDate 或缺 actualEnd → null;等于 → `On time`/secondary;±0.99h → On time;+1h → `+1h`/error;−1h → `-1h`/success;+23.5h → `+24h`(round 半进);−23.9h → `-24h`;+4日历日 → `+4d`/error;−4日历日 → `-4d`/success;跨月 +3d;`+1d` 前导正号、负值自带负号(无 `--`) |

**B. `useEnvelope`**

| 派生 | 断言点 |
|---|---|
| `summaryOf` | `rows=null`/空数组 → null;无任何元素的叶 → null;仅 start → 零宽点 `[a,a]`;start+date-only due → `[a, due+1天零点]`;start+datetime due → `[a, due]`;start+Estimate(hour/day/week) → `[a, dueFromJs]`;due 优先:`dueEnd` 存在即取 dueEnd,Estimate 只在无 due 时兜底(SRS §7.2,实码 `max(a, dueEnd ?? estEnd)`);start 优先于 anchorDate/groupStartOf;anchorDate 优先于 groupStartOf;仅 anchorDate → 零宽点;仅 groupStartOf → 零宽点;仅 dueDate(历史菱形)→ 零宽点 at due;`wd=null` → 全天窗(0–1440);`wd[2]=true` → Estimate 跳周末;仅 actualStart(无 actualEnd)→ `[s, now]`(`vi.setSystemTime`);actualStart+actualEnd → `[s,e]`;仅 actualEnd → 零宽点 at e;父行两叶 → 并集 `[min,max]`;父行两叶间隔跨越 → 包络覆盖间隙;中间父自有日期被忽略(只下探);多级(祖→父→孙)只取最深叶;非叶兄弟(有子)自身元素不计入;返回值为 ISO 串(`Z` 结尾) |
| `descendantsOf` | 叶 → 0;两子 → 2;两级(子+孙)→ 3;孙不重复计;`rows=null` → 0;非同父不计 |
| `visible`(折叠) | 无折叠 → 全量且顺序不变;折叠父 → 其全部后代隐藏、父保留;折叠中间父 → 其子隐藏、祖父保留;折叠深处叶子(无后代)→ 无影响;`collapsed` 含不存在 id → 无影响 |
| `hasKid` | 叶 false;有一子 true |
| `unscheduled` / `scheduled` | 全空叶 → unscheduled;仅 groupStartOf → scheduled;仅 anchorDate → scheduled;仅 actualStart → scheduled;仅 dueDate → scheduled;仅 actualEnd → **不在 unscheduled**(SRS §5.4 P0-2 修订);有子父子无日期 → scheduled(hasKid)、不在 unscheduled;折叠隐藏的后代不出现在任一列表;`scheduled`+`unscheduled` ⊆ `visible` |
| `isCompletedRow` / `completedRows` / `mainRows` | 叶 FINAL → completed;叶 ACTIVE → main;父 FINAL + 子全 FINAL → completed;父 FINAL + 一子 ACTIVE → main(防孤儿断树);父 ACTIVE + 子全 FINAL → main;两级全 FINAL → completed;无日期 FINAL 行(不在 scheduled)→ 既不在 completed 也不在 main |

**C. `statusTint`**

| 函数 | 断言点 |
|---|---|
| `activeTierMap` | 按 position 升序(乱序输入);空数组 → 空 Map;名字→0..n-1 连续档 |
| `statusTint` | `START` → `#EEF2F6`;`FINAL` → `#E7F5EC`;`ACTIVE` + n=1 → 档 0;n=2 → 档 0/2;n=5 → 0..4 一档一色;n=8 → 尾部全压到档 4(封顶);tier null → null;n=0 → null;未知 `statusType`(`"UNKNOWN"`)→ null;null → null |

### 观察项(不动代码,只落台账)

- `useEnvelope` 的 `scheduled` 过滤条件是 `startDate || dueDate || hasKid || anchorDate || actualStart || groupStartOf`,**不含 `actualEnd`**,而 `unscheduled` 已排除 `actualEnd`;故「仅 actualEnd」行两列表皆落空。台账 A169 已实锤该形态在现后端不可达(直建 FINAL 时 actualStart 同刻存在),故本票只断言 `unscheduled` 侧(SRS 明文),`scheduled` 侧不写用例锁死;若日后出现直建 actualEnd 的数据来源,另立票补 `scheduled` 条件。
- 结论落 `docs/planning/问题处理记录.md` 新条目(与票面「发现缺陷记台账」一致),不改生产代码。

### 手工测试用例(供用户 build/debug 阶段)

无 UI 变更,免状态×动作真值表。

1. `cd web && npm test` → 新增 3 文件全绿,总例数 129 + 新增;覆盖率摘要三模块行 ≥95%。
2. `npm test -- app/p` → 只跑甘特三文件,应绿(可单跑)。
3. `npx tsc --noEmit` → 0 错误。
4. `npm run format:check` → 绿。
5. 反向探针:任选三条断言各改错一处(如 `dueFromJs` 期望小时 +1、包络 `max` 改 `min`、`statusTint` 档 4 改 3)→ 对应文件红;还原即绿。

## 验收标准(票面)

- [ ] 120–160 例全绿;`npx tsc --noEmit`、`npm run format:check` 绿
- [ ] 三个模块进入 coverage include,行 ≥95%
- [ ] 反向探针:改错任一断言 → 红
- [ ] 非目标:零生产代码改动

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **用例数**:新增 **131 例**(timeCalculations 61 / useEnvelope 56 / statusTint 14;`it.each` 每行计 1 例);全仓 `npm test` = **129 + 131 = 260 例 / 18 文件**全绿,5.3s。
- **覆盖率**(`npm test` 摘要,三模块已纳入 include):
  - `gantt/utils/timeCalculations.ts`:行/语句/分支/函数 **100%**
  - `gantt/hooks/useEnvelope.ts`:行/语句/函数 **100%**,分支 93.9%(未覆盖分支即台账 A78 的 `scheduled`/`actualEnd` 缺口)
  - `gantt/statusTint.ts`:**100% / 100% / 100% / 100%**
  - 全仓汇总:语句 99.3%、行 99.18%、分支 96.27%、函数 95.62%。
- **反向探针**(三文件各改错一处 → 各自红,还原即绿):`offsetBadge` 期望 `+18h`→`+19h`、包络末值 `2026-01-09 10:00`→`11:00`、`statusTint` 封顶档 `ACTIVE[4]`→`ACTIVE[3]`;实跑 `3 failed | 128 passed`,还原后 `131 passed`。
- **验证命令**:`npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
- **与 spec 草案的差异**:
  1. 原写「dueEnd 与 estEnd 并存取 max」有误 —— 实码是 `Math.max(a, dueEnd ?? estEnd)`,**due 优先**,Estimate 只在无 due 时兜底(与 SRS §7.2 文案一致);用例已按实况改写。属 spec 措辞错误,非代码缺陷。
  2. 新增 `web/app/p/[key]/gantt/fixtures.ts`(单测夹具 `ganttRow()`;GanttRow 22 字段逐个手写太吵),`timeCalculations.test.ts` 与 `useEnvelope.test.ts` 共用。
  3. 时钟相关分支用 `vi.useFakeTimers` + `vi.setSystemTime(2026-01-06 09:00)` 固定(原计划只写「固定」)。
- **发现(台账 A78,未改代码)**:`scheduled` 谓词漏 `actualEnd`,`scheduled`/`unscheduled` 不再互补,「仅 actualEnd」行两分组皆落空;现后端不可达(A169),未立票(建票归人,已在交付说明中提请)。
- **未覆盖**:`useEnvelope` 的 6.1% 分支余量即 A78 缺口(`scheduled` 的 `actualEnd` 侧),按「不把缺口固化成契约」有意不写;其余两模块 100%。
### 补记(2026-12-21,YPJ-355 / spec 0371)

- §64/§84 的「`scheduled` 侧不写用例锁死」已**撤销**:`scheduled` 谓词补 `|| r.actualEnd`,`useEnvelope.test.ts` 新增「仅 actualEnd → 入 scheduled(两谓词互补)」。红绿实证:回退该行则新用例 FAIL,恢复则 57/57 绿。
- §109 的分支数字按实测更新为 **93.97%(78/83,行/语句/函数 100%)**;未覆盖分支分布在 `summaryOf` 的短路比较、`wd?.[0] ?? 0`、`byId.get(cursor)?.parentItemId ?? null`、分组过滤回调等处,**不再是 A78 缺口**。
