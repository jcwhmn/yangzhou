# 0406 —— YPJ-323 甘特缺省锚改「当前时间(+偏移)」(SRS)

> 票:YPJ-323(V43 甘特图2)· 作者:老大 · 2026-12-25
> 修订对象:**spec 0164 §4.4**(YPJ-216 甘特缺省画图)与**甘特图 SRS v4 §5.2–5.4**(未开始票锚点)
> 前置拍板:2026-11-30 日记 → 2026-12-01 用户读 spec 0198 后拍板「改为当前决策」

## 1. 目的与范围

甘特对**未开始且无计划开始**的票,缺省锚由「组(sprint)开始 + 偏移」改为「**当前时间 + 偏移**」。

- **做**:绘制层缺省锚取值改为 now(+`defaultStartOffsetMinutes`);0164 §4.4 与甘特 SRS 相应真值表同步;既有排期/有锚票零影响;刷新随时间走(now 每次渲染重算)。
- **不做**:不写回票数据(仍纯绘制);不改 §4.4 的「缺省预估」规则;不改拉入时 `start` **写入**占位语义(拉入落库仍 = 组开始,那是数据写入,与本票绘制缺省是两条路径——见 §6 D1)。

## 2. 术语

- **缺省锚**:票无 `startDate`/依赖锚时,甘特为它选定的绘制起点(仅绘制,不落库)。
- **组锚(旧)**:sprint 的 startDate(旧缺省锚来源)。
- **现在锚(新)**:渲染时刻 `now + defaultStartOffsetMinutes`。

## 3. 数据语义

零 schema 变更。`defaultStartOffsetMinutes` 为既有项目设置(复用,不新增)。

## 4. 分支真值表(替换 0164 §4.4 第 3 行与甘特 SRS §5.2–5.4 未开始分支)

| # | 输入(参见 GanttChart `case` 分型) | 旧绘制 | 新绘制 |
|---|---|---|---|
| 1 | case1:无 start、无预估、无 actualStart、未开始 | 组开始画点 | **now+offMin 画点** |
| 2 | case2:无 start、有预估(含项目缺省预估)、未开始 | 组开始+offMin 起,铺算 estH | **now+offMin 起**,铺算 estH |
| 3 | case2 但有 actualStart(进行中/已完成) | actualStart 起 | **不变**(借实际锚) |
| 4 | case3/4:有 `startDate` 或依赖锚 | 原值 | **不变** |
| 5 | due-only(有 due 无 start) | due 处画菱形点 | **不变** |
| 6 | 有爷/父项锚(`anchorDate` 非空) | 父锚 | **不变**(父锚优先于缺省) |
| 7 | 已排期、刷新页面 | 固定组开始 | **不变**(不随时间走) |
| 8 | 未开始无锚,跨过一段时间后刷新 | 恒组开始 | **now 移动 → 点/条随之右移**(预期行为) |

## 5. 切片

单切片(绘制取值改动 + 文档同步 + 测试):

| 内容 | 文件 |
|---|---|
| 缺省锚 now 化(`groupStartOf` 在缺省分支不再使用;新增 `nowOf` 注入便于测试) | `web/app/p/[key]/gantt/GanttChart.tsx` |
| 单测:case1/case2 用 now;actualStart/start/anchorDate/due-only 不受影响 | `GanttBars.test.tsx` 或同目录既有测试 |
| 文档:0164 §4.4 修订注 + 甘特 SRS §5.2–5.4 条目 | `docs/spec/V31/0164-YPJ-216-srs.md`、`docs/requirement/甘特图 SRS.md` |

## 6. 开放决策(请人复核)

1. **拉入写入的 start 占位保持「组开始」**:本票只改**绘制**缺省(票面原文「缺省画图」)。若连写入也改 now,则票一拉进组就带 now 的 startDate,「未开始票」概念消失、且与 §4.1–4.3 的铺算规则冲突。**建议保持写入不变**,与 spec 0198 详情页「缺省:当前时间±N」的**展示口径**一致(那里也是不写库的占位)。
2. **now 的重算时机**:采用「每次渲染取 `Date.now()`」还是「页面加载时取一次」？建议**页面加载取一次**(滚动/缩放不产生锚跳变),刷新或定时轮询后更新——若你要「分钟级实时右移」请明示(需 timer,代价是每秒重渲染)。

## 7. 验收标准

- [ ] 未开始无锚票画在 now+偏移(单测断言 + dev 手测)
- [ ] 已排期/有依赖锚/有 actualStart/due-only 四类票绘制零变化(单测)
- [ ] 0164 §4.4 修订注 + 甘特 SRS 条目已同步
- [ ] `tsc` / `vitest` / `ratio` / visual-lint 绿;e2e 归 QA

## 8. 影响面

```
web/app/p/[key]/gantt/GanttChart.tsx       缺省锚 now 化(仅绘制)
web/app/p/[key]/gantt/GanttBars.test.tsx   用例增补
docs/spec/V31/0164-YPJ-216-srs.md          §4.4 修订注
docs/requirement/甘特图 SRS.md              §5.2–5.4 条目同步
(后端零改动)
```