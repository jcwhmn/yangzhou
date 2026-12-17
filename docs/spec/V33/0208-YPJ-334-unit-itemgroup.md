# Spec 0208 — YPJ-334 后端单测补齐 B:itemgroup

> 票:YPJ-334(task,2d,V33),父票 YPJ-318(S3)。来源:spec 0205 策略 + YPJ-332 基线盘点(缺口 `ItemGroupService` 276 行 / `GroupWorkflowService` 52 行)。
> **只加测试**,零生产改动(不改任何 `src/main`)。强制依据:测试基线 `docs/planning/2026-12-02-YPJ-332-覆盖率基线.md`;规则 skill `.agents/skills/backend-testing/SKILL.md`。

## ① 需求(范围/非目标)

### 现状(`gradle test` 后 jacoco 类计数,2026-12-02 基线)

| 类 | LINE(覆盖/总) | 缺口行 | BRANCH% |
|---|---|---|---|
| `itemgroup/ItemGroupService` | 193/469(41.2%) | 276 | 28.8%(137/482) |
| `itemgroup/GroupWorkflowService` | 56/108(51.9%) | 52 | 27.3%(30/110) |
| `itemgroup/GroupLifecycleTimes` | 2/2(100%) | 0 | 100% |

### 目标

1. 上表两个业务逻辑类(Service 后缀)**LINE ≥95%**(单测口径,`gradle test` 后 jacoco 类计数)
2. 全部落 `api/src/test`,mockk 注入,不碰 DB / 网络 / Spring;每个新类可单跑
3. `gradle test` 全绿(不回归既有 604 例)

### 口径与边界

- 指标取 jacoco **类计数**(`class` 节点,与基线表同源);`ItemGroupService$GroupTimelineDto` 等 DTO 内部类按 spec 0205 业务逻辑类定义**不单独计入**门禁,但其构造/访问行随调用路径顺带覆盖。
- BRANCH 只作参考,不作验收(票面只要求 LINE)。
- **非目标**:不写/不改集成测试(`api/src/integrationTest` 不动);不测 `ItemGroupController`(归集成);不改业务行为;不重构存量测试。

## ② 详细设计

### 测试文件清单(4 新 + 2 补)

| 文件 | 覆盖对象 | 要点 |
|---|---|---|
| `ItemGroupServiceFixture.kt`(新,非测试) | — | 共用夹具基类:`ItemGroupServiceFixture` 持 14 个 mock + service + project/type/group/row 工厂;4 个新测试类继承 |
| `ItemGroupServiceTypeUnitTest.kt`(新) | `listTypes` / `createType` 缺口 / `updateType` / `deleteType` 缺口 / `workflow` / `updateWorkflow` / `parseDate` | typeKey 空→400;level>3 封顶→400;改名校验;中间层删除 409;workflow 委托;日期非法→400 |
| `ItemGroupServiceQueryUnitTest.kt`(新) | `listLevel1Groups` / `listGroups` / `getGroup` / `getGroupTimeline` / `items` / `backlog` / `board` / `boardItemObjectIds` / `groupMemberItemObjectIds` / `formerMembers` | 过滤器三参组合;getGroup 生命周期派生(有/无历史、无成员);timeline join/leave/子组回退/合成创建行/DESC;board 无 active 退化补集;formerMembers 五道门 + 现属组名 |
| `ItemGroupServiceWriteUnitTest.kt`(新) | `createGroup` 缺口 / `updateGroup` / `deleteGroup` 缺口 / `action` / `propagateParent` / `recomputeParentStatus` / `applyDispositions` | 父组全否决链;改父新旧父回退;级联三层截断;完成处置四类校验 + 成功落库 |
| `ItemGroupServiceMembershipUnitTest.kt`(新) | `replaceMembership` 缺口 / `boardMembership` / `boardMembershipInternal` / `startGroup` | 非叶 409/目标 FINAL 409/幂等 timed/stale 清理;S0 标记、有组挂 active/planned 自动激活、无组可挂 409、退板双路 |
| `GroupWorkflowServiceUnitTest.kt`(补) | `workflow` / `updateWorkflow` / `statusType` / `statusNameByType` / `applyAction` 错误路径 / `template` release / `toDto` 解析 | 出边全量替换 + 九类校验;label/icon 裁剪;坏 JSON→空边;缺状态/缺目标 `error` |

### 夹具约定

- `Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"))` 钉死时间断言
- 行 DTO 用小工厂函数(`row(name, statusType, transitions)` 沿用存量写法),不散 12 参字面量
- `save` 用 `firstArg()` 或 `slot()` 取实体断言(mockk relaxed 泛型擦除坑,见 handoff ⑤)
- 现有 `ItemGroupServiceUnitTest` 的 307 行与 `GroupWorkflowServiceUnitTest` 的 129 行**保持不动**,新用例只补未覆盖分支,避免重复断言
- 断言用 kotlin.test(`assertEquals` / `assertFailsWith` / `assertNull` / `assertTrue`)

### 顺序(三个验证绿点,分三次 commit)

1. **type + workflow**(1 新文件 + 1 补)→ `gradle :api:test --tests "yangzhou.api.business.itemgroup.*"` + jacoco 复算 `GroupWorkflowService`
2. **query**(1 新文件)→ 同上复算 `ItemGroupService` 第一批
3. **write + membership**(2 新文件)→ 复算两目标类 LINE ≥95%;最后 `gradle test` 全量绿

## ③ 手工测试用例(后端票,落档 `docs/testing/manual-test-cases.md` §YPJ-334)

- [ ] M-334-1 `cd backend && gradle test` 全绿,api 用例数由 604 上升
- [ ] M-334-2 报告复算:`ItemGroupService`、`GroupWorkflowService` 两类 LINE ≥95%
- [ ] M-334-3 单类可单跑:`gradle :api:test --tests "yangzhou.api.business.itemgroup.ItemGroupServiceQueryUnitTest"` 绿
- [ ] M-334-4 无外部依赖:无 Docker/断网环境 `gradle test` 仍绿(不碰 DB/网络/Spring)
- [ ] M-334-5 `gradle ktlintFormat` 后工作树无变更

## 验收(票面)

- [x] itemgroup 业务逻辑类 LINE ≥95%
- [x] 新增用例可单跑
- [x] `gradle test` 全绿

## ④ As-built(2026-12-02,#310 合并留痕)

- **零生产改动**:`git diff main...feat/YPJ-334-itemgroup-tests` 仅测试 + 文档;spec ① 的非目标(不碰集成/Controller/生产行为)全部守住。
- **实际文件集与 ② 一致**:新增 `ItemGroupServiceFixture.kt` + `ItemGroupServiceType/Query/Write/MembershipUnitTest.kt` 4 类;`GroupWorkflowServiceUnitTest.kt` 补 6 例,存量 307/129 行断言未动。夜间共 +1501 行(含文档)。
- **覆盖率**(全量 `gradle test` 后 jacoco 类计数,权威):`ItemGroupService` **467/469 = 99.6%**(余 2 行为 `GroupTypeDto`/`MembershipRequest` 默认参构造行)、`GroupWorkflowService` **108/108 = 100%**;BRANCH 394/482、86/110(票面不作验收)。api 单测 **604 → 651 例/0 失败**;api 根计数 57.7% → **77.5%**,业务逻辑范围(4557 行)66.7% → **88.0%**。
- **验收轮**:用户环境 `gradle build` 过、`gradle integrationTest` 全过、手测 M-334-1~5 全过;用户自报覆盖率 73%(聚合口径待核,与上文 jacoco XML 口径的差异见行末备注)。
- **台账**:A75——`formerMembers` 终态过滤 itemId 误比 statusObjectId(谓词恒真),本票只走通该行、未把缺陷固化进断言;已立 **YPJ-341**(0.5h,backlog)。
- **合并**:squash main `e2630a52`;分支 `feat/YPJ-334-itemgroup-tests` 远端删、本地保留。
- 口径备注:M-334-2 的数字以全量 `gradle test` 的 XML 类计数为准;单跑 `--tests` 时报告只含本轮执行类,不可用于覆盖率结论(handoff 坑④)。