# 0300 — YPJ-507:Calendar S2b 周视图(工作制纵轴/压缩格/小时格占位/重叠分列/位置记忆)

> **票务注记(2026-12-16)**:本 spec 原 = YPJ-411(编号 0299-YPJ-411-calendar-week-view,老二 2026-12-15 立)。411 拆分后本 scope = 子票 YPJ-507,改派老大;原编号与 main 已占用的 0299(YPJ-509)撞号,改号 0300 接续并挂 507 票。实现由老二分支 `feat/YPJ-411-calendar-week-view` 全链交付(含月视图消费周起始日,SRS §4.2),老大并入 507 分支收尾(merge a70921d6),spec 内容除本注记与标题外未改,As-built 归老二。
>
> **两处语义断言待用户复核**(老二 spec §1 原标注):① `workMode != "work"` → 整 24 行无压缩;② break 非整点时「压缩不打断未覆盖整点」读法。
>
> SRS 真相源:`docs/requirement/Calendar SRS.md` §4.3 / §5.3 / §5.4 / §5.9 / §3.7 / §4.5(冲突以该 SRS 为准)。
> 契约变更注记:SRS §10 原定 S2 含 `week_start_day` 后端全链,**已由 YPJ-506(V100 迁移)+ YPJ-508(设置控件)交付完毕**,本票收敛为**纯前端,零后端改动**。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | 仅 `/p/{key}/calendar` 页(顶栏新增月/周切换);无 CLI/API 入口;直链打开按 localStorage 恢复视图模式与日期 |
| 数据面 | **不写库**。只读既有端点:`GET /api/projects/{key}`(消费 `weekStartDay`(506)/`workdayStart`/`workdayEnd`/`workdayBreakStart`/`workdayBreakEnd`/`workMode`)+ `GET /api/projects/{key}/gantt`(与 410 同源)。无迁移 |
| 视图 | 日历页:新增周视图;月视图零变化;顶栏新增视图切换控件。看板/甘特/表格/详情零变化 |
| 可观测面 | 无新增活动日志/通知/埋点(纯渲染);取数失败复用 410 页内 error 态 + 重试 |
| 反向操作 | 只读视图无写操作,无反向问题。localStorage 键缺失/坏值 → 静默回缺省(月视图 + 今天),不阻塞;`weekStartDay` 契约层 CHECK(1–7)已挡非法,前端仍防御:非法值按 1(周一)渲染 |

## 1. 需求(范围)

- **横轴**:7 列 = 选中日期所在周,列序按 `project.weekStartDay`(1=周一…7=周日,ISO;缺省 1)。周二 → 二三四五六日一。
- **纵轴**(SRS §5.4,行序自上而下):
  1. `workMode == "work"` 时:窗外前压缩行(窗起 > 00:00)→ 窗内整点行(每小时一行;**被 break 完整覆盖 `[h,h+1)` 的整点行由 break 行顶替**)→ break 压缩行(配置了 break 时)→ 窗外后压缩行(窗终 < 24:00)。
  2. `workMode != "work"`(或窗 = 00:00–24:00):整 24 行,无压缩。
  3. 行数公式:窗内整点数 + 压缩格数。例:09:00–18:00 无 break = 9+2 = 11 行;09:00–18:00 + break 12:00–13:00 = 8 小时行 + 3 压缩 = 11 行(break 顶替 12 点行);00:00–24:00 = 24 行。
  4. 破窗防御:窗起 ≥ 窗终(非 24h 语义)→ 按 24h 渲染,不炸。
  > ⚠️ 语义断言(请复核):break 非 hour 对齐(如 12:00–12:30)时,12 点行**保留**(未被完整覆盖),break 行按时间序插在 11 点与 12 点行之间,12:30–13:00 段并入 12 点行。SRS 未定义此 case,取「压缩不打断未覆盖整点」读法。
- **小时格占位**(SRS §5.3,向外取整):条占行区间 = `[floor(start), ceil(due))`;10:00–12:00 占 10、11 两格,右缘在 12:00 线,不占 12 格;10:30–11:15 占 10、11 两格;跨日条按日拆段(横轴逐列),段间视觉连续。
- **压缩格占位**(SRS §5.4.4):触及窗外/break 的条段画进对应压缩行,占位高度 = 小格。
- **重叠分列**(SRS §5.3.4):同列内行区间相交的条构成簇,簇内等宽并排;簇序按最早 start,同值按 number。
- **start-only**(SRS §3.7):start 所在整点格内短条。
- **今日标记**(SRS §5.9):今日列高亮;当前时刻线仅画在今日列,按分钟在行内比例定位(压缩行按其代表的原区间比例,保持单调);刷新粒度(§12 D5 实现定)= **进视图时 + 每 5 分钟**。
- **顶栏**(SRS §4.1 周模式子集):视图切换(月/周)| 选周下拉(锚点周 ±12 周,同月视图 ±12 月窗口)| 上一周/下一周 | Today | 标题。
- **标题**(SRS §6.1 跨月跨年):同月 `M月D日–D日`;跨月 `M月D日–M月D日`;跨年 `YYYY年M月D日–M月D日`。
- **位置记忆**(SRS §4.5):月/周切换保留选中日期;视图模式 + 当前日期存 localStorage(全局键,坏值静默回缺省)。

**非目标**(归后续票):快创建/拖拽/抽屉(415/412)、状态三色与负责人头像(412)、overdue/旗标/sprint 带(413)、详情返回 back param(414)、周起始日设置控件(508 已交付)。

## 2. 详细设计(代码级)

### 2.1 文件与改动

| 文件 | 动作 | 内容 |
|---|---|---|
| `web/app/p/[key]/calendar/utils/weekGrid.ts` | 新 | 纯函数(零 React/IO,同 monthGrid 风格):`buildWeekColumns(anchor, weekStartDay)`、`buildWeekRows(workMode, ws, we, bs, be)`、`placeWeekBars(rows, columns, weekRows)`、`weekTitleFormat(a, b)`。`hmToMin` 复用 `gantt/utils/timeCalculations.ts` 已导出函数 |
| `web/app/p/[key]/calendar/components/WeekGrid.tsx` | 新 | 7 列 CSS grid + 左侧时间轴标签列;条绝对定位,簇内按 lane 等宽;今日列高亮 + 时刻线;压缩格标签文案 |
| `web/app/p/[key]/calendar/page.tsx` | 改 | `cursor {y,m}` 泛化为 `anchor: Date`;视图模式 state;项目设置取数(与 gantt rows 并行 Promise.all);顶栏按模式渲染导航;localStorage 读写 |
| `web/lib/texts.ts` | 改 | `t.calendar` 增:视图切换、上一周/下一周、周标题、压缩格标签(窗前/休息/窗后)——中文文案外置 |
| `web/app/p/[key]/calendar/utils/weekGrid.test.ts` | 新 | 行数公式 / 取整 / 拆段 / 分列 / 周起始日列序 / 标题 |
| `web/app/p/[key]/calendar/components/WeekGrid.test.tsx` | 新 | 今日列高亮 / 压缩格标签 / 占位渲染 / start-only |

### 2.2 否决的备选

- **复用甘特时间轴/行组件**:SRS §8 冲突清单 #6 — 日历是固定网格,甘特是连续缩放,机制不同,不共用。
- **周起始日自算(不读项目)**:SRS §4.2 明确落地后读 `project.week_start_day`,506 已交付,直接消费。
- **时刻线用秒级刷新**:D5 允许实现定,5min 足够,避免无谓 re-render。

### 2.3 状态×动作真值表(顶栏/记忆)

| 当前模式 | 动作 | 结果 |
|---|---|---|
| 月 | 切「周」 | anchor 不变,渲染 anchor 所在周,标题更新 |
| 周 | 切「月」 | anchor 不变,渲染 anchor 所在月 |
| 月 | 上一月/下一月/选月/Today | 同 410 现行为(anchor 步进月) |
| 周 | 上一周/下一周/选周/Today | anchor 步进 ±7 天 / 直跳 / 今天 |
| 任意 | 刷新或重进 | localStorage 恢复视图 + anchor;无值/坏值 → 月 + 今天(静默) |
| 任意 | 数据加载失败 | error 态 + 重试(不显「无任务」,同 410) |

### 2.4 页面示意图(ASCII,09:00–18:00 + break 12:00–13:00,周二起始示例)

```text
| 视图:[月|周]  [上一周][下一周][Today] [12月8日–12月14日 ▾]        |
+----------+----------+----------+----------+----------+ ...
|          | 周二 9   | 周三 10  | 周四 11  | 周五 12  |  ...(今日列高亮)
+----------+----------+----------+----------+----------+
| 窗前      | (压缩小格,跨窗条段占位)                          |
| 09:00     |         |          |          |          |
| 10:00     | ████A   |          |          |          |
| 11:00     | ████A██B| (A/B 重叠并排分列)                  |
| 休息      | (压缩小格)                                     |
| 13:00     |         |          |          |          |
| ...       |         |          |  ← 时刻线(仅今日列)      |
| 17:00     |         |          |          |          |
| 窗后      | (压缩小格)                                     |
+----------+----------+----------+----------+----------+
```

## 3. 手工测试用例

落档 `docs/testing/manual-cases/2026-12-16-YPJ-507.md`(dev 3001,对照 SRS §11.2):

1. 工作制 09:00–18:00(无 break)项目:纵轴 11 行(9 整点 + 窗前/窗后);00:00–24:00 项目:整 24 行。
2. 10:00–12:00 条:占 10、11 两格,右缘贴 12:00 线,不占 12 格。
3. 10:30–11:15 条:占 10、11 两格。
4. 重叠两条:并排分列,等宽。
5. 周起始日 = 周二:列序二~一。
6. 今日列高亮 + 时刻线仅今日列;切上/下周后无时刻线。
7. 跨月/跨年周标题正确。
8. 月↔周切换保留选中日期;刷新后 localStorage 恢复视图与日期;坏值回缺省。
9. start-only 条:start 整点格短条。
10. 跨窗条(如 08:00–10:00):窗前压缩格 + 09:00 格各占位,视觉连续。


## 4. As-built(2026-12-15,随实现落地)

- **交付面**:`utils/weekGrid.ts`(周列/行模型/占位/分列,单测 21)+ `components/WeekGrid.tsx`(渲染:三色条同月视图 statusTint、负责人首字母、压缩格标签、今日列高亮、时刻线进视图+每 5min)+ `page.tsx`(月/周 ToggleButtonGroup、锚点日期泛化、月导航钳日、周 ±7 天、选周 ±12 周、位置记忆 `yz.calendar.view` / `yz.calendar.anchor`)+ `useCalendarData.ts`(proj 取数扩展:weekStartDay/workMode/workday 五字段,与 statuses 同批)+ `texts.ts`(周标题/切换/压缩格文案)+ `MonthGrid`/`monthGrid` 增 `weekStartDay` 参数(月视图横轴消费项目周起始日,SRS §4.2 落地后条款)。
- **语义落点**:break 顶替读法按 §1 断言实现(单测覆盖对齐/非对齐/跨两小时);时线 y = 行内分钟比例(压缩行按原区间比例,单调);月视图空态文案区分「本月/本周」。
- **localStorage 键定案**:`yz.calendar.view` 与 `yz.calendar.anchor`(全局,gantt ppd 同款;筛选键仍为 412 的 per-key 模式)。
- **验证**:calendar 目录 75/75;全量 vitest 1010/1010;`tsc --noEmit` 0 错;`format:check` 绿(next-env.d.ts 为退跟踪生成文件,不入 CI);ratio 14.69 ≥ 8;visual-lint 0 违规。
- **e2e**:未新增(与 410/412 同口径,手工用例 U1–U13 落档 `docs/testing/manual-cases/2026-12-16-YPJ-507.md`)。
- **后续修复(2026-12-16,老大,merge 后收尾):行线 `height: 1` → `"1px"`** —— MUI sx dimension 数字 ≤1 输出百分比(`height: 1` → `100%`),24 条行线各成 672px divider 色块盖满整列并溢出容器,dev 走查「整个网格一片灰、条块不可见」(commit 249a795a;三重取证:dev 截图像素分析 + 8082 e2e 探针 + CSS 规则文本)。**MUI sx 天坑全仓仅此一处实锤;写 absolute 细线/占位元素时 dimension 数字必须写字符串单位。**
