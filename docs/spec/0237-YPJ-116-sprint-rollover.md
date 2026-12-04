# 0237 — YPJ-116 sprint 一键开始并收尾(rollover)

> 票:YPJ-116(吸收 YPJ-104)。2026-10-29 拍板「改代码就 A,关键一键直达」;不变量 = 确认制 + 留痕(对齐 YPJ-105 护栏原则)。分支 `feat/YPJ-116-sprint-rollover`。

## 1. 需求

**现状**:组动作 `POST /actions/{fn}` 只做状态迁移(planned→active);存在其他 active 同型 sprint 时,后端静默并存(两个 active),前端仅轻提示;收尾靠人工四步(完成旧 sprint 走 0110 处置流逐票定去向 → yangzhou skill 手工迁移纪律)。

**目标**:开始 planned sprint 时若有其他 active 同型 sprint,**一次调用、单事务**完成:新 sprint 激活 + 旧 sprint 收尾 completed + 旧未完成成员按策略迁移;web 弹窗预览确认(旧 sprint 名 + 未完成数 + 去向)。

**范围**:后端 actions/start 请求扩展与 rollover 编排 / web sprint 详情页 RolloverDialog / 文案外置 / `api.http` / yangzhou skill 纪律节替换(落地后删除,D2 命令保留)。

**非目标**:迁移不重算排期(沿用 replaceMembership 既有行为);milestone/release 组正交不动;level-2 父组不开放手动动作(现有守卫不动);默认工作流是否去 QA 另票(A87 待拍板项)。

## 2. 详细设计

### 2.1 后端(`ItemGroupService` / `ItemGroupController`)

**请求扩展**(向后兼容,字段可选):

```kotlin
data class GroupActionRequest(
    val dispositions: List<DispositionLine> = emptyList(),
    val closeActive: Boolean? = null,  // YPJ-116:存在其他 active 同型组时必填
    val carryOver: String? = null,     // to-new | to-backlog | keep
)
```

**`action()` 分支**:目标态为 ACTIVE 的动作(start 及自定义工作流同语义出边)且存在其他 active 同型组时:

| 输入 | 行为 |
|---|---|
| 无 body 或 `closeActive == null` | **409**(确认制:必须显式决策,不默认) |
| `closeActive=true` + `carryOver` ∈ 三值 | rollover 编排(下) |
| `carryOver` 缺失或非法值 | 400 |
| `closeActive=false` + `carryOver != null` | 400(并行开新 = 显式并存,不迁移) |
| 无其他 active 同型组 | body 新字段忽略,走既有路径(现有调用零破坏;板拉入内部 `startGroup` 不经此分支,不受影响) |

**rollover 编排**(全部在既有 `@Transactional action()` 内):

1. 新 sprint 按出边迁 ACTIVE + `recordTransition`(现状不变);
2. 逐个旧 active 组(同 typeKey、status=active、id≠本组):按其出边解析至 FINAL 态 fn(语义按「迁至 FINAL」,同 0110,不按字面量 complete)+ `recordTransition(source="action")`;出边无 FINAL → 409(自定义工作流未配收尾);
3. 按 `carryOver` 迁移旧组**非终态成员**(item 状态经项目 item workflow statusType 判定;已完成票不动,留历史段):
   - `to-new`:`replaceMembership(itemId, {groupId=新组}, reason="disposition")`
   - `to-backlog`:`replaceMembership(itemId, {groupId=null, groupType=旧type}, reason="disposition")`
   - `keep`:不调(成员行保留;旧组 completed 后其未完成成员经 backlog 派生谓词「不在 planned/active level-1 组」自动回池可见)
4. `propagateParent` 对新组与每个被收尾旧组各跑一次(0111 联动)。

**复用与否决**:迁移走 0110 `replaceMembership` 管道(旧组先 FINAL 再处置 → live/stale 行清理已内建;reason 服务端给,客户端不可传,同 0201;DB CHECK 白名单 disposition|manual,不引入新值)。否决备选:客户端逐票构造 `dispositions` 行——大 sprint body 超长且时序脆弱,改为服务端按策略批量计算。>1 个旧 active(历史脏态):同策略逐个处理,文档化。

**波及面(实现期实锤)**:reopen(completed→ACTIVE)也命中「目标 ACTIVE」分支 → 重开时存在其他 active 同样需显式决策;web 重开走 0108 语义(纯状态迁移成员不动)恒发 `{closeActive:false}`。存量适配:`ItemsAutoSprintApiTest`(并行激活最早胜出)、`GroupParentApiTest`(父子联动多子并存)、e2e `auto-sprint.spec` 三处并存启动已改显式 `closeActive:false`。

**留痕**:组 transition 史行 ×(新+旧)、member history(reason=disposition;DB CHECK 白名单 disposition|manual,不引入新值避免 migration)、item activity,全部既有机制,零新表、零 migration。

### 2.2 web(`web/app/p/[key]/sprint/[id]/`)

- 新组件 `RolloverDialog.tsx`(形态镜像 `DispositionDialog`):展示旧 sprint 名 + 未完成数(`GET /groups/{oldId}/items` 按非终态计数)+ 去向 radio(移入新 sprint / 回池 Backlog / 留在旧 sprint,默认移入)+ 确认/取消。
- `page.tsx` `startSprint()`:有其他 active 同型 sprint → 改开 RolloverDialog(替换现 `ConfirmFlowDialog("start")` 分支);确认后 `sprintAction(key, id, fn, {closeActive:true, carryOver})`。无其他 active → 保持轻确认直发(现状)。
- `texts.ts` 新键中文外置。

**操作流程(状态×动作真值表)**:

| 场景(当前态 × 点击) | UI | 结果 |
|---|---|---|
| planned,无其他 active | 点「开始」→ 轻确认弹窗 | 确认→激活;取消→无变更(现状) |
| planned,有其他 active | 点「开始」→ RolloverDialog | 确认→新 active+旧 completed+成员按去向;取消→无变更 |
| RolloverDialog 任一去向 | 确认 | 单事务,失败整体回滚(报错条) |
| active/completed 组 | 不适用(动作出边不含 start) | — |

**页面示意图**(RolloverDialog,贴合既有 MUI Dialog 风格):

```
┌─ 开始「{新sprint名}」───────────────────────────┐
│                                                  │
│  检测到进行中的 Sprint:「{旧sprint名}」           │
│  未完成 item:{N} 个(已完成 {M} 个留历史段)       │
│                                                  │
│  旧 Sprint 收尾为「已完成」,未完成 item 去向:    │
│  (•) 移入新 Sprint「{新sprint名}」                │
│  ( ) 回池 Backlog                                │
│  ( ) 留在旧 Sprint(仅收尾,成员不动)            │
│                                                  │
│              [取消]  [开始并收尾]                 │
└──────────────────────────────────────────────────┘
```

### 2.3 契约与文档同步(MUST)

- `backend/script/api.http`:新增 rollover start 示例(三态 + 409 探针)。
- yangzhou skill `Sprint rollover` 纪律节删除,替换为一行 API 用法;`workflow.md` sprint 收口节补一句一键化用法。
- CI/覆盖率门禁不动;无 migration、无 OpenAPI 破坏(字段纯增量)。

### 2.4 测试(实现期必读 backend-testing / frontend-testing skill)

- 后端集成(`ItemGroupApiTest` 风格):①无 active + 带 body → 忽略照常激活;②有 active 无 body → 409;③to-new → 旧 completed、成员迁新组、transition/member history/activity 三处断言;④to-backlog → 回池;⑤keep → 成员行保留 + backlog 可见;⑥closeActive=false+carryOver → 400;⑦旧组无 FINAL 出边 → 409。
- 前端:RolloverDialog 组件测试(默认 to-new、确认上行 body、取消无请求);page startSprint 分支(有/无 active)。

## 3. 手工测试用例(dev,web 3001;前置数据已由 agent 于 2026-12-04 预置)

> **测前一次性动作**:重建 dev 镜像(当前 dev 跑旧版,无本票功能):`cd D:\code\yangzhou && powershell -File script/app-infra.ps1 rebuild dev`。数据一次性;同场景复测需重建同形数据。

### 3.0 前置数据清单(dev 已备,登录 3001 即见)

**项目 `ROL116`「116 rollover 手测(两级组)」**(组类型 Sprint=timed L1 / Epic=L2,三个 Epic 各挂一对 sprint):

| Epic | 旧组(active) | 新组(planned) |
|---|---|---|
| E1 主线 | **Sprint 10**:甲-未完成应迁入11(To Do)、乙-进行中应迁入11(In Progress,负责人=我)、丙-已完成留10(Done) | **Sprint 11**:丁-已在11不动(To Do) |
| E2 备用 | **Sprint 20**:戊-未完成回池预期(To Do)、己-未完成回池预期(To Do) | **Sprint 21**(空) |
| E3 备用 | **Sprint 30**:庚-未完成留守预期(To Do) | **Sprint 31**(空) |

**项目 `ROL116D`「116 手测-无并存」**:仅 **Sprint 40**(planned,项目内无其他组)。

### 3.1 M-116-1 主路径 to-new(两级组 + 父子联动)

**前置**:如 3.0 表 E1 行——两个 sprint:Sprint 10 进行中(甲乙丙,丙已 Done)、Sprint 11 计划中(丁)。

**步骤**:侧栏进 Sprint 11 →「▶ 开始 Sprint」→ 弹窗核对:检测到进行中的 Sprint:「Sprint 10」;未完成 item:2 个(已完成 1 个留历史段);去向默认「移入新 Sprint」→「开始并收尾」。

**预期**:S11 active、S10 completed(徽标 + 历史 banner);甲乙出现在 S11 列表,丙留在 S10 历史段;S10 时间线有甲乙 leave + status→completed 史行;E1 全程 active(父子联动不断链)。

### 3.2 M-116-2 回池 to-backlog(含取消不改态)

**前置**:如 3.0 表 E2 行——Sprint 20 进行中(戊己)、Sprint 21 计划中(空)。

**步骤**:进 S21 →开始 →弹窗选「回池 Backlog」→ 先点「取消」:核对 S21 仍 planned、S20 仍 active、戊己未动 → 再开始 → 选「回池 Backlog」→「开始并收尾」。

**预期**:S21 active、S20 completed;戊己出现在侧栏 Backlog;S20 历史段不再列戊己。

### 3.3 M-116-3 留守 keep

**前置**:如 3.0 表 E3 行——Sprint 30 进行中(庚)、Sprint 31 计划中(空)。

**步骤**:进 S31 →开始 →选「留在旧 Sprint(仅收尾,成员不动)」→「开始并收尾」。

**预期**:S31 active、S30 completed;庚仍在 S30 列表(历史段)+ Backlog 可见(派生谓词,该行为已知非缺陷)。

### 3.4 M-116-4 无并存 → 轻确认直达(无 rollover 弹窗)

**前置**:项目 ROL116D——仅 Sprint 40 planned,无其他组。

**步骤**:进 S40 →「▶ 开始 Sprint」→ 轻确认弹窗(无去向 radio)→ 确认。

**预期**:S40 直接 active,全程无 RolloverDialog。

### 3.5 M-116-5 留痕

**前置**:3.1 完成后检查。

**预期**:S10/S11 详情页时间线:成员进出(join/leave,带甲乙名)+ 状态迁移(planned→active / active→completed)史行齐全。

## 4. As-built(2026-12-04)

**落地差异**(相对 §2):

- 成员迁移 reason=`disposition`(DB CHECK 白名单 disposition|manual,不引入新值免 migration);时间线「随组完成处置」即此 reason 的 UI 映射。
- 波及面按 §2.1「波及面」节落地:reopen(目标 ACTIVE)同样确认制;web 重开恒发 `{closeActive:false}`;`confirmDisposition` 三处中间启动(激活接盘组)显式并行。
- 实现修一回:`startSprint` 分支初版写反(无并存弹确认、并存走 rollover),e2e V12-S3 抓出,已修正为「无并存直发、并存走 rollover 预览」。

**适配清单**(存量测试对齐新契约):后端 `ItemsAutoSprintApiTest`(并行激活)、`GroupParentApiTest`(父子联动多子并存);e2e `auto-sprint.spec`(B 显式并行)、`group-complete-disposition.spec`(`completeAndOpen` 显式并行)、`sprint.spec` V13-S4(重写为 rollover 弹窗流)。

**附带修复**:web Dockerfile pnpm 化(YPJ-346 遗留:仍引 package-lock.json,本地 docker build 即炸;CI 不走 docker build 故未暴露;corepack 按 packageManager 钉版 + frozen-lockfile)。

**验证**:gradle build + integrationTest 全量 379 绿(含 GroupRolloverApiTest 7 例);web 779 绿 + ratio 12.56 + tsc/format 绿;e2e 修复后受影响 2 spec 23/23 绿、用户全量复跑全绿;api.http rollover 段 curl 全序列复现绿 + 验证处理器解析安全化。

**手工用例执行(dev,用户 2026-12-04)**:

- M-116-1 等价场景于 DEMO1107 实测:**两个旧 active(Sprint 6/9)同轮收尾** + 未完成票(DEMO1107-4/6)迁入 Sprint 13,时间线 join(带来源组)+ planned→active 史行齐全 → 主路径与「>1 旧 active」边界双过。
- M-116-2/3/4 未逐项执行(前置数据 ROL116/ROL116D 仍备于 dev,可随时补测);M-116-5 留痕随上条已验。

**开放项**:无。
