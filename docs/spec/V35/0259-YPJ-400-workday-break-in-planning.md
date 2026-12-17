# spec 0259 — YPJ-400 排期换算计入项目午休:WorkdayCalculator 跳过休息窗

> 状态:**口径已拍板(2026-12-08 用户口述)**——休息窗是不可做事时间,排期铺算一律跳过;`hoursBetween` 反向同样不计,保 `dueFrom`⇄`hoursBetween` 往返自洽。
> 票:YPJ-400(SRS 格式;spec 编号顺 0258 取 0259)。
> 关系:0258 只把午休用在**工时台账**(commit 间隔,「全包才减」);本 spec 把同一份项目配置接到**排期换算**,消除「同一项目两套一天几小时」。

## 一、目的与范围

**目的**:0258/V88 起项目可配 `workdayBreakStart/End`(如 12:00–13:00),工时列按净工时算;但排期换算 `WorkdayCalculator` 只吃 `workdayStart/End`,把一天当连续窗 → 同一项目「工时说 8h、排期说 9h」。本 spec 让排期侧跳过休息窗。

**范围**:`WorkdayCalculator`(`backend/api/src/main/kotlin/yangzhou/api/business/workday/WorkdayCalculator.kt`)增休息窗参数与其 `dueFrom`/`hoursBetween` 语义;`ItemService` 两处调用点(预估⇄截止互算 `:735`、拉入组铺算 `:943`)从 project 传参;配套单测/集成测试/`api.http`。

**非目标**:
- 工时台账侧(`WorkTimeEngine`/`WorkIntervalMath`)**零改动**——「全包才减」是 0258 已拍板语义,与排期不是同一计算,不互相借规则;工时侧的 2h 封顶不进排期。
- 前端不改:甘特条宽仍按钟表跨度画,日期由服务端给。
- 全天窗禁配午休的校验 **已于 0258 落地**(`ProjectService.kt:252`),本 spec 只把它写进真值表并澄清 0258 §二 的过时句(见 §六)。
- 时区口径(workday 窗按 UTC 语义偏 8h)不属本 spec,另票。

## 二、术语

- **休息窗**:项目 `workdayBreakStart→workdayBreakEnd`,可空 = 无休息。校验已于 0258:成对、起点早于终点、落在工作窗内、全天窗禁配。
- **可用段**:一天内可铺工作的时段。无休息窗 = `[开工, 收工]` 一段;有休息窗 = `[开工, 午休起]` + `[午休止, 收工]` 两段。全天窗无休息 = 钟表整日一段(02:00 → 次日 02:00)。
- **往返自洽**:`hoursBetween(start, dueFrom(start, h)) == h`(误差 < 1 分钟,分钟取整)。

## 三、数据语义

1. `dueFrom(start, hours)`:逐日、逐**可用段**铺 hours;跨段/次日顺延;恰好铺满段末时返回段末时刻(与现状「恰好铺满当日报收工时刻」一致);`hours ≤ 0` 返回 start。
2. `hoursBetween(start, due)`:逐日逐可用段累加 `[max(start, 段始), min(due, 段末)]` 的正长度;`due ≤ start` 返回 0。
3. 起点落在休息窗内 → 从休息窗终点起算(不吞休息);起点落在收工后 → 顺延次日开工(现状)。
4. `skipWeekends`(workMode=`work`)与休息窗正交:周末整日跳过,不参与铺算/累加。
5. 未配休息窗 → 行为与现状逐条一致(零回归)。

## 四、分支真值表(工作窗 09:00–18:00,午休 12:00–13:00 → 每日净 8h)

| # | 输入 | 结果 | 依据 |
|---|---|---|---|
| T1 | `dueFrom(09:00, 3h)` | `12:00` | 铺满上午段 |
| T2 | `dueFrom(09:00, 5h)` | `15:00` | 3h 上午 + 2h 下午,午休不铺 |
| T3 | `dueFrom(09:00, 8h)` | `18:00` | 一天净 8h |
| T4 | `dueFrom(09:00, 9h)` | 次日 `10:00` | 当日 8h 铺满 + 次日 1h |
| T5 | `dueFrom(11:30, 0.5h)` | `12:00` | 上午尾段 |
| T6 | `dueFrom(11:30, 2h)` | `14:30` | 0.5h + 1.5h |
| T7 | `dueFrom(12:30, 1h)` | `14:00` | 起点在休息内 → 13:00 起算(②) |
| T8 | `dueFrom(18:00, 1h)` | 次日 `10:00` | 收工后顺延 |
| T9 | `hoursBetween(11:00, 14:00)` | `2h` | 扣午休(③) |
| T10 | `hoursBetween(12:30, 14:00)` | `1h` | 12:30–13:00 在休息内不计 |
| T11 | `hoursBetween(09:00, 19:00)` | `8h` | 尾段裁到 18:00 |
| T12 | `dueFrom(09:00, 8h)` 后 `hoursBetween(09:00, 结果)` | `8h` | 往返自洽 |
| T13 | 周五 `17:00` + 2h,`workMode=work` | 周一 `10:00` | 周末跳过,跨 1 工作日 |
| T14 | 未配午休,`dueFrom(09:00, 9h)` | `18:00` | 现状守恒(9h 全窗) |
| T15 | 未配午休,`hoursBetween(09:00, 19:00)` | `9h` | 现状守恒 |
| T16 | 全天窗(`00:00`–`24:00`)配午休 → PATCH settings | `400 全天窗(00:00-24:00)不可配置午休` | 已落地(0258),本表冻结 |

## 五、实现落点

- `WorkdayCalculator(workdayStart, workdayEnd, skipWeekends, breakStart: LocalTime? = null, breakEnd: LocalTime? = null)`;`init require`:休息窗成对、起止有序、落在工作窗内、全天窗禁配(类级兜底,服务端校验是第一道)。
- 私有 `segmentsOf(day)` 产出当日可用段列表;`dueFrom`/`hoursBetween` 改走段表。
- `ItemService`:两处调用点改由私有工厂按 project 构造(解析午休字段)。
- 迁移/实体/schema:无。`docs/architecture/*.puml`:无。

## 六、契约与文档同步

- `backend/script/api.http`:增「配午休 + 改预估」正例(截止比不配午休晚 1h)与「全天窗配午休 400」负例(后者已存在则不重复)。
- 澄清 0258 §二 的过时句「全天窗(两端 00:00)…只有周末与午休(若配)」——与同日落地的 `ProjectService.kt:252` 全天窗禁配午休相反,以代码为准;本 spec 不改 0258 正文,只在台账/spec 引用时按 400 禁配理解。

## 七、验收标准

- [ ] T1–T16 全部落单测(`WorkdayCalculatorUnitTest` 新分支 + 未配休息窗的旧断言零改动)
- [ ] 集成测试:项目配午休后,PATCH 预估得到的 `dueDate` 比不配午休晚 1h(同一工作窗)
- [ ] `api.http` 正例/负例
- [ ] 全量 `test --rerun-tasks` 覆盖率门禁绿(改动类属门禁范围,余量极薄,须同步补分支)
- [ ] 全量 `integrationTest` 绿;`gradle build` 绿
- [ ] 手工验收:配午休项目里 ①PATCH 改预估 ②拉入组铺算 ③甘特读到的日期三处一致

## 八、开放决策清单

1. **spec 编号** = 0259(已定)。
2. **工时侧是否同步**「起点落在休息窗内 → 从休息后起算」?否——工时侧 0258「全包才减」(只擦到部分=加班照算)已拍板,不因本票改动。
3. **排期是否也做 2h 封顶**?否——封顶属工时实做语义(0258 §三),排期是计划时长。
4. **全天窗项目是否保留午休字段**?保留但禁配(400);若将来要「个人工作室也设午休」,另票改校验与 §三。