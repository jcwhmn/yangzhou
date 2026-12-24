# 0370 — YPJ-378:甘特 milestone/release 标线不参与轴坐标,范围外不渲染

> 票:YPJ-378(V42 插队缓冲区,预估 2h)。2026-12-05 用户拍板,2026-12-21 复验再确认。
> 反向修订:spec 0147 **CP2b**(YPJ-221)「轴纳入 marker 日期」+ `甘特图 SRS.md:244` 同句。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `gantt/hooks/useTimelineScale.ts` | 删 `markerDates` 入轴(轴 = rows 日期并集;空 rows 回退今天) |
| `gantt/components/MilestoneLines.tsx` | 删 `markerDatesOf`;新增 `range` 入参,落在轴外的 marker **整条不渲染**(线+旗都不画,不钳边) |
| `gantt/GanttChart.tsx` | `axis` 结构子型补 `start`/`endT`,传 `range` 给 MilestoneLines |
| `gantt/page.tsx` | 删 `markerDates` 传参与 `markerDatesOf` import |
| `docs/requirement/甘特图 SRS.md` §244 | 「轴纳入 marker 日期」→ 「标线不参与轴坐标,范围外不渲染」 |
| `docs/spec/V31/0158-YPJ-221-gantt-swimlane.md` | As-built 补 CP2b 反向修订记录 |
| 测试 | `useTimelineScale.test.ts` A8 反转;`MilestoneLines.test.tsx` ML8 替换为范围内/外两例 |

## 1. 设计

- **轴范围** = 现有 rows 派生日期集合(item 的 start/due/actual/anchor/group 锚/estimate 末端,父行取子孙包络)∪ ∅;**不再并入** milestone targetDate / release targetDate|releasedDate。空数据照旧回退今天(spanDays ≥ 1)。
- **标线渲染**:marker 日期落在 `[axis.start, axis.endT)` 才建线+旗;落在窗外的 marker 既不画线也不画旗(不做钳边假位移,YPJ-378 原文口径)。分层/碰撞逻辑不变。
- 副作用(显要):范围外 marker 无任何视觉提示(与「范围外不渲染」一致);要看该里程碑请到里程碑页或用缩放把轴拉开。

## 2. 现状实锤(2026-12-21)

- YPJ 项目 2 个里程碑:`first` targetDate **2026-10-18**(completed)、`甘特图功能落地` 2026-12-01;13 张 item 全在 12-20~12-28。轴被 `first` 拉到 10-18,跨度 73 天,item 只占 9 天 → 全览下条挤在右侧约 12% 宽度(用户截图 2026-12-21 02:24)。
- 代码:`useTimelineScale.ts:90` 把 `markerDates` 并入 `allT` 再取 min/max;`xOf` 把窗外坐标钳到 `[0, timelineW]`(:415-418)。

## 3. 用例矩阵(前端单测)

| # | 用例 | 断言 |
|---|---|---|
| 1 | rows 区间 01-02~01-08 + marker 02-01 | 轴 endT = 01-09(不再被 marker 拉到 02-02) |
| 2 | rows 区间 01-02~01-08 + marker 12-20 | 轴 start = 01-02(不被拉回 12-20) |
| 3 | marker 在轴内 | 线 + 旗正常渲染 |
| 4 | marker 在轴外(早于 start / 晚于 end) | 无 line testid、无 flag testid(整条不渲染) |
| 5 | rows 为空 + marker 存在 | 轴回退今天(与既有一致) |

## 4. 验收标准

1. `pnpm test`(gantt 目录)+ `pnpm run ratio` 门禁绿;e2e `gantt.spec.ts` 归 QA。
2. SRS §244 与 spec 0158 As-built 均已完成反向修订。
3. 现有 marker 渲染用例(分层/上限 3 层/点击跳转)不回归。

## 5. 开放决策

1. 范围外 marker 是否要给「窗外还有 N 个里程碑」的提示?**本轮不做**(用户口径 = 范围外不渲染;要提示另立票)。
2. 已 completed 的里程碑是否保留历史标线?**保留**(只要落在轴内就画),仅在轴外不渲染。