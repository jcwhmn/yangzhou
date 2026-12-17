# spec 0258 — YPJ-399 工时引擎休息语义 v3:全包休息才减 + 项目午休字段

> 状态:**口径已拍板(2026-12-08 用户口述)**——休息窗只有**完全含于** commit 间隔才减;只擦到部分休息 = 加班工作,照原时长算。
> 票:YPJ-399(父 YPJ-259;修 0257 上线后的 prod 回归 + 改 0254/v2 的 workday 裁剪口径)。
> SRS 格式;本 spec **取代 0254 §工作窗裁剪(v2-3 / trimToWorkday)与 0257 §三下游中 trimToWorkday 相关行**;其余(切段边界/收口锚/起点冻结/手工减除/墓碑/幂等)全部沿用。

## 一、目的与范围

**目的**:
1. 根治 prod 回归:切段 v2 上线后,与当日工作窗不重叠的段(如深夜 commit 起的段)被 `trimToWorkday` 构造成 end<start 倒挂区间,`WorkInterval` 构造器 require 抛出——定时重算每天约 4000 条失败,含深夜 commit 的票 FINAL 迁移直接 500(事务 rollback-only)。
2. 落实休息语义:休息时间只有被 commit 间隔**全包**时才扣减;部分重叠视为加班,照算。

**范围**:`WorkTimeEngine.reconcileItem` 的 workday 裁剪步骤(换成全包休息减法)+ 每段封顶的先后顺序 + Project 新增午休字段(schema 迁移 + REST 契约 + api.http)。手工减除、墓碑挖除、幂等全删重建、sourceKey、前端不动。

**非目标**:休息窗不落 work_time_dismissal 墓碑;不做午休跨多段拆分展示;甘特/排期的 `WorkdayCalculator.dueFrom/hoursBetween` 口径不动(仍按整窗,另票才改)。

## 二、术语

- **休息窗(rest window)**:按项目工作制派生的非工作区间,逐日生成:
  - 非全天窗:每日 `[00:00, workdayStart)` 与 `[workdayEnd, 次日 00:00)`(夜间);
  - 午休(新):每日 `[workdayBreakStart, workdayBreakEnd)`,可空 = 无午休;
  - 周末(`workMode=work`,skipWeekends):周六/周日全日。
  - 全天窗(两端 00:00)无每日夜间窗,只有周末与午休(若配)。
- **全包**:休息窗满足 `segment.start ≤ window.start 且 window.end ≤ segment.end`。
- **加班重叠**:休息窗与段相交但非全包 → **不减**,该部分照原时长计(用户拍板:默认在加班干活)。

## 三、数据语义(取代 trimToWorkday 步骤)

对每段(切段 v2 边界序列产出,不变):

1. **休息减法**:收集与段相交的休息窗,保留其中**全包**者,`subtractIntervals(段, 全包休息窗)` 得调整后片段(有序、不重叠、无空段)。部分重叠的窗既不减也不截——段端点原样保留。
2. **封顶**:对调整后片段**按总时长**封顶 cap(2h / 0=关):依序累加,超出 cap 的部分截断丢弃。封顶在休息减法**之后**(用户例 1:11:00→14:10 全包午休 12–14,减后 1h10,不触 cap)。
3. 下游不变:手工减除 → 墓碑挖除 → `minutes>0` 过滤 → 落库。

**真值表**(工作制 8–12 / 14–18,午休 12:00–14:00,cap=2h;用户拍板三例加回归例):

| 场景 | 结果 |
|---|---|
| 段 11:00→14:10(全包午休) | 减 12:00–14:00 → **1h10**(用户例 1) |
| 段 11:00→13:30(午休部分重叠) | 不减 → 2h30 → 封顶 **2h**(用户例 2) |
| 段 11:00→12:30(擦到午休开始) | 不减 → **1h30**(用户例 3) |
| 段 17:00→次日 08:30(全包夜间 18–08) | 减 14h → 3h → 封顶 **2h** |
| 段周五 17:00→周一 09:30(work 跳周末) | 全包夜间×2 + 周末全日 → 减后 1h30 |
| 段 23:00→次日 01:00(与次日窗不相交,旧码倒挂点) | 无全包窗 → 原样 **2h**;不再抛 end<start |
| 午休未配置(null) | 只减夜间/周末 |
| 全天窗 + 墙钟制 | 无休息窗可全包 → 段原样 → 封顶 |
| 手工/墓碑与段重叠 | 沿 0255/0257 逐段减除,不变 |
| 重算二次执行 | 幂等不变(同输入同段同 key) |

## 四、schema 与契约

- 迁移 **V88**:`ALTER TABLE project ADD COLUMN workday_break_start VARCHAR(5) NULL, ADD COLUMN workday_break_end VARCHAR(5) NULL;`(命名规范:无约束新增,可空=未配置)。
- `Project` 实体 + API 线型(`ProjectRequest`/`ProjectResponse`)加 `workdayBreakStart`/`workdayBreakEnd`(HH:mm,可空)。
- 校验(PATCH/PUT project):配置其一必须配其二;`breakStart < breakEnd`;须落在 `[workdayStart, workdayEnd]` 窗内(全天窗禁配午休 400)。
- `entities.puml` 同步(领域字段)。

## 五、实现落点

- `WorkIntervalMath`:删 `trimToWorkday`(仅引擎一处调用),新增纯函数 `subtractFullyContainedRest(segment, restWindows): List<WorkInterval>`(全包过滤 + 复用 subtractIntervals)与 `capPieces(pieces, cap): List<WorkInterval>`(按序总时长封顶)。
- `WorkTimeEngine`:休息窗派生(逐日展开,同 UTC 口径;展开范围 = 段首尾所在日及之间)替换 `calendar`/`trimToWorkday`;封顶移到休息减法后。
- 倒挂根治:全包窗按构造 `window.start ≥ segment.start 且 window.end ≤ segment.end`,减法产出不可能倒挂;`WorkInterval` require 保留兜底。

## 六、验收标准

- [ ] 单测:§三真值表全绿(WorkIntervalMath/WorkTimeEngine 单元测试)+ 旧 trimToWorkday 用例迁移/删除;
- [ ] 集成回归:手工减除/墓碑/FINAL 收口/幂等(WorkTimeEngineApiTest)绿;FINAL 不再 500(含深夜 commit 的票可正常 move Done);
- [ ] project 午休字段校验(格式/成对/窗内/全天窗禁配)集成或单测绿;
- [ ] `api.http` 同步 project PATCH 午休字段示例;
- [ ] `gradle build` + 全量 integrationTest 绿;
- [ ] spec 0254 §v2-3 与 0257 §三加「已被 0258 取代」指针。

## 七、开放决策清单

| # | 决策 | 状态 |
|---|---|---|
| 1 | 部分重叠休息 = 加班照算不减 | ✅ 2026-12-08 拍板 |
| 2 | 封顶在休息减法之后(总时长口径) | ✅ 由用户例 1/2 推定,已随 spec 复核 |
| 3 | 午休做项目级可配字段(可空) | ✅ 2026-12-08 拍板 |
| 4 | 甘特/排期 WorkdayCalculator 是否同口径引入午休 | ⏳ 未拍板,另票 |
