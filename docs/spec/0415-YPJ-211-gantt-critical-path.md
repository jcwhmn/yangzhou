# 0415 —— YPJ-211 甘特关键路径:依赖图最长路 + 路径条高亮

> 票:YPJ-211(V43 甘特图2)· 作者:老大 · 2026-12-24
> 依赖:YPJ-260 依赖连线(spec 0408,已合入 main)、工作日历(WorkdayCalculator,已存在)。

## 1. 目的与范围

在甘特可见行内,按依赖图(FS 边)与节点时长算**最长路(关键路径)**,把路径上的行条高亮(描红 + 标记)。

- **做**:后端 `GanttDto` 增 `criticalPathItemIds`(唯一 REST 契约变更);纯函数最长路 + 单测真值表;`GanttApiTest` 契约断言;`api.http` 段;前端计划条红色描边 + 小标记;vitest 纯函数/组件测;e2e。
- **不做**:关键路径开关(见 §6 开放决策 3);关键路径边(箭头)单独高亮;浮动/时差(slack)数值;联动重排(YPJ-212);FF/SS/SF 类型;工作日历配置 UI(已有)。
- 零 schema 变更。

## 2. 术语

- **节点**:本次 `GET /api/projects/{key}/gantt` 返回的 `rows` 中每一行(父行/汇总行同样参与,行在 rows 内即节点)。
- **边**:同响应的 `dependencies`(两端都在 rows 内,`fromItemId` = 前置,`toItemId` = 后继,隐式 FS)。
- **节点时长(小时 `dur`)**:见 §3。
- **关键路径**:有向无环图上 `dist(v) = dur(v) + max(dist(前置))`(无前置则 `dur(v)`)取最大值的链;链上节点即关键路径项。

## 3. 数据语义(唯一契约变更)

`GET /api/projects/{key}/gantt` 响应新增:

```json
{ "rows": [...], "dependencies": [...], "criticalPathItemIds": ["<uuid>", "..."] }
```

- `criticalPathItemIds`:按路径顺序(首节点 → 末节点)的 itemId 数组;**空数组** = 无关键路径。
- 计算输入 = 本次同一 scope 过滤后的 `rows` + `dependencies` + 项目工作日历(`workdayStart/workdayEnd/workdayBreakStart/workdayBreakEnd/workMode`)。
- **节点时长口径(小时)**:
  1. 有 `estimateValue` → `estimateHours(estimateValue, estimateUnit, workdayStart, workdayEnd)`(仓库既有换算:day/week 按工作窗分钟折算;hour 原值)。
  2. 无 estimate 且 `startDate`、`dueDate` 双有 → `WorkdayCalculator.hoursBetween(start, due)`(work 制只计工作窗/跳过周末/扣午休;wall 制墙钟差)。
  3. 否则 `0`。
- **最长路**:`dist(v) = dur(v) + max_{u→v}(dist(u))`(无前驱 `= dur(v)`);取最大 `dist` 的节点为终点,回溯前驱得路径。
- **并列 tie-break**:先取**链更长**(节点数多,零时长尾不丢),再按 `rows` 行序取**先出现**者(终点取最大 dist 的首行;回溯时取满足等式的首个前置),保证确定性。
- **防空**:无依赖边、或最大 `dist ≤ 0` → 空数组。
- **环防御**:Kahn 拓扑排序;不在拓扑序内的节点(环上节点)与入环边不参与计算(依赖 API 现无环校验,防御不报错)。
- **自环**(from == to)忽略。
- FINAL 行不排除(只做图论最长路,不做剩余工作语义筛选)。
- **契约同步强制**:`backend/script/api.http` 增 Gantt 段断言;`GanttApiTest` 断言字段存在(防白名单式静默丢字段,A114 同型教训)。

## 4. 分支真值表(纯函数单测)

| # | 输入(节点时长单位 h) | 期望路径 |
|---|---|---|
| 1 | A(8)→B(16)→C(4),无其他 | A,B,C |
| 2 | A(8)→B(16)→C(4) 且 A→D(24) | A,D(8+24=32 > 8+16+4=28) |
| 3 | 无边(仅孤立节点,时长各异) | `[]` |
| 4 | 有边但全部节点时长 0 | `[]` |
| 5 | 两条链同长(tie):A(8)→B(8) 与 C(8)→D(8) | A,B(行序先后者) |
| 6 | 环 A→B→A,另无环 X(5) | `[]`(A/B 不参与,X 被环隔断也为孤立点 → 图内无有效链;若另有无环链 E(3)→F(2) 则取 E,F) |
| 7 | 自环 A→A,另 B(5) | `[]`(无有效边) |
| 8 | 无 estimate、start/due 双有 | 时长 = 起止工时;参与最长路 |
| 9 | 无 estimate 无日期 | 时长 0;仅在链上其他节点有正时长时可随链出现 |
| 10 | estimate unit=day(5d)、工作窗 9h | 折算 45h(工作日历) |

## 5. 切片

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 后端纯函数 + 契约 | `CriticalPath.kt`(纯函数,输入节点 id/时长/行序 + 边 → 有序路径);`ProjectService.gantt` 组装时长(复用 `workdayBounds`/`workdayCalculator`/`estimateHours`)+ `GanttDto` 增字段;单测真值表 1–10;`GanttApiTest` 契约断言;`api.http` 段 | `gradle test` / `GanttApiTest` / api.http |
| S2 前端 | `types.ts` 增字段;`useGanttData` 带回 `criticalPath`;`GanttChart`→`PlanBar` 传 `critical` 渲染红色描边 + 「关键」标记(文案外置 texts.ts) | vitest + tsc + format + visual-lint |
| S3 e2e | 造 A→B 依赖 + 估算 → 甘特页 A/B 条带 `data-critical` 且标记可见;C 无标记 | `e2e:web/e2e/gantt-critical-path.spec.ts` |

## 6. 开放决策(请人复核)

1. **时长口径**:取票面字面「需时长+依赖+工作日历」「时长到小时」→ estimate 小时(经工作窗折算)+ 无 estimate 回落起止 `hoursBetween`。注意:与甘特条长既有拍板「24h 钟表线性轴」不同轴——**只影响关键路径识别,不改变条长/日期**.若要求关键路径也走 24h 钟表,请明示,改 §3 口径 1/2 一处即可。
2. **高亮形态**:「描红」= 计划条 2px `error.main` 描边(outline,不占布局);「加图标」= 条左上小标签「关键」(用文本不用 emoji)。父行汇总条不画该标记(汇总条是包络,不是节点条)。
3. **不做开关**:关键路径存在时常显高亮;若需工具栏「关键路径」开关(如基线 210 的做法),请明示,补一个 session 态按钮即可。
4. **FINAL 行参与**:不排除已完成行(纯图论);若需「只算未完成」请明示。
