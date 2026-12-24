# spec 0418 — YPJ-268 甘特 header 刻度区间感:月行覆盖轴首月 + 各行交替灰度底纹

> 状态:待用户过目(用户 2026-11-26 prod 复验已拍板两点需求,见票面)。

## 1. 目的与范围

用户 2026-11-26 在 prod 复验甘特页拍板两点:
1. **月行只出整月首刻度**:轴起始于月中时(如轴从 2026-10-15 开始),月行只看得到 `2026-11`,看不到轴首所在月 `2026-10` → 月行须覆盖轴首所在月。
2. **header 各行(月/周/日/时)用交替灰度间隔底纹区分区间**,提升刻度区间感。

**做**:月行首月刻度锚在轴首(x=0)显轴首所在月;月行标签防叠字(相邻标签间距不足则后续标签省略,分界保留);TimelineHeader 每行按自身刻度边界分段铺交替灰度底纹;SRS §9.3.1 修订;单测 + e2e + 手工用例。

**不做**:不改轴范围/缩放/视口内存档;不改 tick 生成阈值与层序(§9.3.1 真值表其余行不动);不改 TitleColumn(标题列)表头占位;不改 week/day/hour/year tick 的标签规则;不引入新颜色令牌(复用 MUI `action.hover`)。

### 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 甘特页(`/p/[key]/gantt`)时间轴表头;缩放/切换范围后仍生效;所有显示甘特页的路径同源(仅 TimelineHeader + useTimelineScale) |
| 数据面 | 无写库、无 API、无 schema 变更;纯前端渲染 |
| 视图 | 甘特时间轴 header(月/周/日/时各行)变化;标题列表头占位高度不变,行对齐不变;其它页面(看板/表格/详情/日历等)零变化 |
| 可观测面 | 无活动日志/通知/指标;DOM 新增 `data-testid="gantt-band-<gran>"`(底纹段,供 e2e) |
| 反向操作 | 纯展示层;缩放/恢复视图/切换范围/工作制切换均重算 headerRows 与底纹,无持久化状态可撤销或残留 |

## 2. 术语与语义

- **轴首所在月**:轴 `start` 日期所在的自然月(轴 start 为数据最早时刻的日界 00:00,可能落在月中)。
- **行刻度边界**:某 header 行 `ticks` 的 `x` 坐标(轴内像素,负数视为 0;重复去重)加上轴左端 0。
- **交替灰度底纹**:按行自身的刻度边界把整行从 x=0 到轴右端切成连续区间,区间序号从 0 起;**偶数段(0/2/4…)铺浅灰底,奇数段保持默认底色**;标签在底纹上层、底纹不拦事件。

## 3. 月行覆盖轴首月(真值表)

| 轴首情形 | 月行首刻度 | 后续整月刻度 |
|---|---|---|
| 轴首 = 月首 00:00(wall)/ 月首工作日窗起点(work) | x=0,标签 `YYYY-MM`(原行为) | 每整月首出刻度(原规则:wall 1 号 00:00;work 月首个工作日窗起点) |
| 轴首在月中(自然月首边界 < 轴首) | 轴首月刻度 x 钳为 0,标签 `YYYY-MM`(**本票修复点**) | 同上,月首边界落在轴内才出刻(原规则) |
| work 模式:月首工作日探针早于轴首 | 钳为 x=0,标签轴首月(原本 tToX 已钳 0,统一显式钳 ≥0) | 同上;探针越过轴末的月份不出刻(原 C11 规则不变) |
| 相邻月刻度间距 < 44px(`MIN_LABEL_PX`,如轴首在月末且密度低) | 轴首月标签**必出**(不被省略) | 与前一**已出标签**距离 < 44px 的整月刻度:`label` 置空(保留边界参与底纹分段,不出文案防叠字) |

> 说明:首月刻度 `x=0` 同时是首段底纹的左边界;分界保留但标签省略时 Tick 仍留在 ticks 内(底纹边界不断)。

## 4. 交替灰度底纹(真值表)

| 行 | 有 N 个有效刻度边界(x>0 去重,外加 0) | 底纹段 |
|---|---|---|
| year / month / week / day / hour | N+1 个区间(含首段 [0,b1),末段 [bN, 轴右端]) | 段号偶数铺 `action.hover`(灰),奇数透明;仅渲染灰段(`data-testid="gantt-band-<gran>"`) |
| 任一行 | 无 x>0 边界(0 个或仅 x=0 刻度) | 单段 [0, 轴右端] 为段 0 → 整行铺灰 |
| 任一行 | 无任何刻度 | 不渲染底纹(行保持默认底色) |

> 行为纯函数 `headerBands(ticks)` 决定;`right=null` 表示延伸到轴右端(渲染用 `right: 0`,不依赖时间轴宽度 prop)。

### 操作流程(状态×动作真值表)

| 状态 / 动作 | 行为 |
|---|---|
| 初始加载甘特(任意缩放档) | 按轴 start 生成 headerRows → 月行首刻度若轴首在月中则 x=0 显轴首月;每行按边界铺交替底纹 |
| 缩放(+/−/fit/滚轮,任意档) | headerRows 重算 → 月行/底纹随新边界重绘;轴首月标签仍在 x=0(若月行在) |
| 切换范围(全部/分组/里程碑/负责人模式) | 轴范围重算 → 同上;底纹与刻度同源不脱节 |
| 切换工作制(wall ↔ work) | work 月首按工作日窗起点;轴首月仍钳 0;周末零宽段不产生 tick 边界 |
| 横向滚动 | header 随内容滚动;底纹是行内绝对定位,与刻度同层滚动,不漂移 |
| 悬停/点击 header(无交互) | 底纹 `pointerEvents: none`,不改变既有 hover/点击行为 |

### 页面示意图(ASCII,贴合实况)

```
甘特时间轴 header(TimelineHeader;标题列只保高度占位,不铺底纹)
┌────────────┬──────────────────────────────────────────────────────────┐
│ 标题列     │ 月  [灰 2026-10        ][透          ][灰 2026-11  ]     │ ← 轴首 2026-10-15:首月标签在 x=0
│ 表头占位   │ 周  [灰 W42 ][透 W43 ][灰 W44 ][透 W45 ][灰 W46 ] ...   │
│ 24px×行数  │ 日  [灰 15][透 16][灰 17][透 18][灰 19][透 20] ...       │
│            │ 时  [灰 00:00][透 03:00][灰 06:00] ...(仅 pxPerDay≥200)  │
├────────────┼──────────────────────────────────────────────────────────┤
│ 行 1       │  计划条 / 实际条 ...(不变)                                │
└────────────┴──────────────────────────────────────────────────────────┘
```

## 5. 实现落点(外科手术)

1. `web/app/p/[key]/gantt/hooks/useTimelineScale.ts`:
   - `genMonthTicks`:月边界按自然月 1 号 00:00 起算(显式 `setHours(0,0,0,0)`);`x: Math.max(0, tToX(tickT))` 显式钳 ≥0(月行覆盖轴首月);
   - 月行 ticks 生成后做标签防叠字:保留首标签,后续 x 与上一已出标签 x 间距 < `MIN_LABEL_PX` 时 `label = ""`(边界仍保留)。
2. `web/app/p/[key]/gantt/utils/headerBands.ts`(新):纯函数 `headerBands(ticks: Tick[])` → `{key,left,right|null,shaded}[]`,规则见 §4。
3. `web/app/p/[key]/gantt/components/TimelineHeader.tsx`:每行先渲染灰段底纹(绝对定位、`action.hover`、`pointerEvents:none`、`data-testid="gantt-band-<gran>"`),再渲染非空 label 的 Typography(位于底纹上层);行高/边框/`gantt-row-<gran>` testid 不变。
4. `web/app/p/[key]/gantt/components/GridLines.tsx`/TitleColumn/GanttChart:零改动。
5. `docs/requirement/甘特图 SRS.md` §9.3.1:补「轴首月覆盖」与「行交替底纹」两条规则;测试矩阵与手工用例落档。

**否决的备选**:底纹改由 GanttChart 传 timelineW 再算宽度 → 需新增 prop 且与行数据耦合,否;底纹每 tick 画独立小格 → 段的语义是「相邻边界之间」,边界段更直观且末段延伸到轴尾;新增设计令牌色 → `action.hover` 已全站用于灰底,避免多余令牌。

## 6. 测试矩阵

| # | 层 | 动作 → 断言 |
|---|---|---|
| T1 | 单测(useTimelineScale) | 轴首在月中(wall,如 2026-01-05 起)→ 月行首 tick `label=2026-01` 且 `x=0`;后续整月 tick x >0 |
| T2 | 单测(useTimelineScale) | 轴首月月末 + 低密度 → 首月标签保留,紧随整月 tick 标签为空(边界仍在 ticks) |
| T3 | 单测(useTimelineScale) | work 模式轴首月中 → 首月 tick x=0;其余月份月首工作日窗起点规则不变(C9/C11 回归) |
| T4 | 单测(headerBands) | 无刻度 → 空;单 x=0 刻度 → 1 段 shaded;ticks x=10,20 → 3 段 [0,10]灰/[10,20]透/[20,末]灰;负 x 钳 0 且去重;乱序排序 |
| T5 | 组件单测(TimelineHeader) | 渲染 WEEK_ROW+DAY_ROW → 灰段 `gantt-band-week`/`gantt-band-day` 存在且数量=偶段数;label 为空 tick 不出文案 |
| T6 | e2e(gantt.spec) | 建票 start=2031-03-15/due=2031-04-20 → 月行可见 `2031-03`,且 `gantt-band-month`/`gantt-band-day` 灰段存在(数量≥2) |
| M1 | manual | dev 3001 两档缩放 + 切换范围/工作制按 `docs/testing/manual-cases/2026-12-24-YPJ-268.md` 逐条验 |

## 7. 开放决策(按票面拍板取读法,请复核)

- **D1 底纹颜色/层数**:复用 MUI `action.hover`(浅灰透明底),偶数段灰、奇数段默认底;不新增令牌、不做逐月/逐时强对比色。
- **D2 首段从 x=0 起**:刻度边界把行切段,0 是轴左端;首月钳到 0 的 tick 与 0 重合 → 轴首月段即第 0 灰段。
- **D3 标签防叠字**:仅对月行启用「后标签与前一已出标签 <44px 则省略文案、保留边界」,轴首月标签永不省略;避免轴首在月末低密度时 `2026-10` 与 `2026-11` 叠成一串。
- **D4 底纹范围**:只铺甘特时间轴 header 行,标题列表头占位不铺(它不表示时间区间)。

## 8. 验收标准

- [ ] 轴首月中时月行可见轴首所在月标签(壁钟 + 工作制)
- [ ] 月行标签无叠字(月末低密度边界)
- [ ] 月/周/日/时每行区间交替灰度底纹,标签在底纹上层
- [ ] 既有刻度层序/阈值/标签规则零回归(useTimelineScale 既有 C1–C11 更新 C8 后全绿)
- [ ] SRS §9.3.1 与手工用例落档;tsc / npm test / format:check / visual-lint 绿;e2e 交 QA

## As-built(2026-12-24 编码完成)

**落点(与 §5 一致)**:

- `useTimelineScale.ts`:`genMonthTicks` 月边界改 `setHours(0,0,0,0)`;月 tick `x = Math.max(0, tToX(tickT))`(轴首月中钳 0);月行 ticks 后处理:首标签保留,后续距上一已出标签 < `MIN_LABEL_PX`(44)的 tick `label=""`(边界保留)。
- `utils/headerBands.ts`(新):`headerBands(ticks)` 纯函数;无刻度 → `[]`;边界 = 0 + 正 x 去重排序;偶数段 `shaded=true`,末段 `right=null`。
- `components/TimelineHeader.tsx`:每行先渲染 `shaded` 段的绝对定位 Box(`data-testid="gantt-band-<gran>"`,`action.hover`,`pointerEvents:none`,末段 `right:0`),再渲染 `label` 非空的 Typography;行高/边框/`gantt-row-<gran>` 不变。
- `docs/requirement/甘特图 SRS.md` §9.3.1 增补两条规则;`docs/testing/manual-cases/2026-12-24-YPJ-268.md` 落档 C1–C6。

**实现期细节**:

1. `headerBands([])` 返回空(否则 `bounds=[0]` 会多出一段整行灰带);组件单测锁定空 list 情形。
2. 防叠字仅作用于月行;空白 label tick 保留在 `ticks` 内,所以底纹分段边界不断。
3. e2e 断言月标签左边界落在行内 [0,8px)(旧 bug 为负坐标被裁);造数跨度 3 个月以上保证月/日行各有 ≥2 段灰带。

**验证(开发侧)**:`npx tsc --noEmit` 0;`npm test` **1568/1568 绿**(135 files,新增 headerBands 5 + HL9 1 + useTimelineScale C8 改/C8b/C9b);`format:check` 通过;`node --test scripts/visual-lint.test.mjs` 6/6(含真实代码库 0 违规)。e2e(gantt.spec 新用例)交 QA。
