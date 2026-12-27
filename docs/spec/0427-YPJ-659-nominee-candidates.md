# 0427 — 技能提名候选与负载预警(只排序不落笔)

> status: draft(待用户过目拍板) · item: YPJ-659(伞票 YPJ-655 / spec 0422 S3) · date: 2026-12-28 · 老二
> 父 spec:0422 §5.4/§6.5/§9 S3;决策来源:`docs/planning/2026-12-24-待拍板决策登记簿.md` D37②(只排序查询)、D46②(提了就预警)
> 本票只做 S3(候选排序 + WIP 预警 + 已被提名标记 + 前端候选点选);不做提名状态机(S2)、过期兜底(S4)、工时(S5),不做自动落笔(D37②)。

## 0. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | ① 新 REST 端点 `GET /api/items/{itemId}/nominees?role={roleKey}`;② 票详情「提名」表单(先选角色 → 拉候选排序 → 点选候选 → 点「发送提名」才发 POST);③ 既有 `GET /api/items/{itemId}/candidates` 不变;④ `backend/script/api.http` 补候选查询与只读断言;CLI 无新增命令 |
| 数据面 | **不新增表/列/迁移**;只读 `item` / `member` / `status` / `nomination`(pending)/ 角色词表(`attribute_definition kind='role'`);GET **零写入**(不建提名、不改 assignee、不写 `item_activity`、不发通知);无存量数据回填 |
| 视图 | 仅票详情右栏「提名」表单变化(选人方式由下拉改为候选列表);票面其余区、看板、通知中心、成员页、甘特、表格均不变 |
| 可观测面 | **无新增 activity kind / notification / metric**;本端点只读,不产生留痕(留痕仍由 S2 的 `nominate` 写) |
| 反向操作 | 纯读端点,无状态可撤;角色被删/不存在 → 400 `ROLE_NOT_FOUND`;成员停用 → 沿用候选池过滤(不出现);项目成员池变更 → 下次请求即生效,无缓存;提名撤回/接受后再次查询 `alreadyNominated` 立即回 false |

**架构破坏标注**:无。不触碰 ADR-0001/0002/0004/0007;重申 ADR-0003:**工作角色不进匹配引擎输入**——`role` 参数不改变 `rankCandidates` 的匹配/排序,只用于提名上下文与「已被提名」判定(见 §8 待复核)。

## 1. 目的与范围

### 1.1 现状实锤

| 事实 | 出处 |
|---|---|
| 候选排序能力已存在:`rankCandidates(item, members)` = `sortedWith(compareBy(missingCount, totalDelta))`,稳定排序 | `domain/matching/Verdict.kt:109` |
| `GET /api/items/{itemId}/candidates` 已把 `rankCandidates` 直出为 `CandidateDto(rank, memberId, displayName, virtual, signal, missingCount, totalDelta, verdicts)`;候选池 = 项目成员池受限(未配置=全 workspace)+ 排除 `DISABLED` 成员 | `api/business/candidate/CandidateService.kt`、`CandidateController.kt` |
| 提名表已有 pending 唯一索引 `(item, nominee, role)`;查询 `findByItemObjectIdAndStatus(itemId, "pending")` 已有 | `NominationService.kt`、`Repositories.kt` |
| 人 WIP 上限 = 2;计数口径 = 同项目、assignee=该人、未删、非伞票(无未删子票)、statusType=ACTIVE 且列名 ≠ `In Review`,排除当前票自身 | `ItemService.kt:95-97,818-842`(spec 0291 §2.2、0330) |
| 票详情提名表单当前为「被提名人下拉 + 角色下拉 + 落位 + 附言」;`nominate()` 直接 POST | `web/app/p/[key]/i/[itemId]/components/NominationSection.tsx`、`page.tsx:478` |
| 既有 e2e/组件测试按「先选被提名人下拉」操作,改造后须同步 | `web/e2e/item-nomination.spec.ts:35-50`、`NominationSection.test.tsx` |

### 1.2 范围

1. 后端只读端点 `GET /api/items/{itemId}/nominees?role={roleKey}`:复用 `rankCandidates` 排序,每行附 `wipCount` / `wipWarning` / `alreadyNominated`。
2. WIP 计数与开工闸同口径,抽共享计数器保证以后不漂移。
3. 前端提名表单:按角色加载候选排序列表,展示缺门数/WIP 预警/已提名标记;点选候选仅选人,**点「发送提名」才落笔**。
4. 单测、集成测试、组件测试、e2e、api.http 同步。

### 1.3 非目标

- 不自动提名/不自动指派/不自动改票(D37②)。
- 不改 `GET /candidates` 响应、不改匹配引擎算法、不引入加权评分。
- 不按角色筛人(**无成员×角色能力数据**,见 §8)。
- 不做候选人"可接受提名"权限预检(非项目成员本就不在候选池;owner 提名权限仍由 S2 POST 校验)。
- 不做前端缓存/实时推送;不做成员页负载视图(0422 §6.6 成员页属另票)。

## 2. 术语

| 术语 | 定义 |
|---|---|
| **nominee(候选人)** | 可被提名的项目成员;候选池与 `/candidates` 完全一致(成员池 + 排除停用) |
| **候选排序** | 引擎 `rankCandidates` 输出序:缺门数少 → 总差距小,同分保持原输入相对序 |
| **WIP 数** | 该成员在本项目内当前持有的进行中票数(§3.2 口径) |
| **负载预警** | `wipCount > 2` 时 `wipWarning=true`(D46②:预警不禁止) |
| **已被提名** | 本票存在 `status=pending` 且 `nominee=该成员` 且 `role=查询角色` 的提名 |
| **roleKey** | 工作角色词表 key(`attribute_definition.name`,kind=role) |

## 3. 数据语义与接口契约

### 3.1 端点与权限

```http
GET /api/items/{itemId}/nominees?role={roleKey}
```

路径沿用现有一票内端点风格(`/items/{itemId}/...`);`{roleKey}` 为 URL 编码后的角色 key。

- 权限:沿用 `projectGuard.requireMember(item.projectObjectId)`;非项目成员 403。
- item 不存在 → 404(`item 不存在`),同其他 `/items/{itemId}` 端点。
- `role` 必填;`roleKey` 去空白后必须在 item 所属 workspace 的角色词表中存在(kind=role;先调 `attributeService.ensureDefaultRoles` 兜底),不存在/缺失 → 400 `ROLE_NOT_FOUND`。
- 响应:200,按 `rank` 升序的数组(无候选人时 `[]`)。

### 3.2 WIP 计数口径(与开工闸同源)

对候选成员 `m`,在 `item.projectObjectId` 内统计当前 item:

- 条件:`assignee_object_id = m.objectId`、`deleted_at IS NULL`、同项目、非伞票(不存在未删子票)、当前状态 `statusType = ACTIVE` 且状态名 ≠ `In Review`。
- **包含当前查询的这张票**(若它已指派给 m 且满足上述条件):这是 m 的真实当前持有量。
- 先例口径源于 `ItemService` 开工闸;实现时抽出共享 `PersonWipCounter`(§4.2),`ItemService` 的预检改为调它并传 `excludeItemObjectId = current.objectId`(保持既有闸行为不变),`NomineeService` 调它不排除当前票。
- 阈值:上限 2;`wipCount > 2` → `wipWarning = true`(恰好 2 不预警,对应 D46②「提了就预警」)。
- 跨项目不累计(与 YPJ-474 一致)。

### 3.3 已被提名

- `alreadyNominated = nominationRepository.findByItemObjectIdAndStatus(itemId, "pending")` 中存在 `nomineeMemberObjectId == m.objectId && roleObjectId == 当前 role.objectId`。
- 仅看 pending;accepted/declined/cancelled/expired 不算。
- 查询期不触发惰性过期写库(过期判定归 S4;本端点纯读)。逾期未扫的 pending 仍按 pending 标记,可接受(S4 落地后自然收敛)。

### 3.4 响应契约

```jsonc
[
  {
    "rank": 1,                       // 与 rankCandidates 输出序一致,从 1 递增
    "memberId": "uuid",
    "displayName": "老二",
    "virtual": false,
    "signal": "YELLOW",              // 沿用 CandidateDto.signal
    "missingCount": 1,               // 缺门数(升序第一键)
    "totalDelta": 2,                 // 总差距(升序第二键)
    "verdicts": [ /* 同 /candidates 的 VerdictDto 结构 */ ],
    "wipCount": 3,                   // 本项目进行中票数(§3.2)
    "wipWarning": true,              // wipCount > 2
    "alreadyNominated": false        // 同票同人同角色存在 pending 提名
  }
]
```

- 排序与字段断言:同数据下 `nominees` 的 `memberId` 序列 == `MatchingEngine.rankCandidates` 结果 == `GET /candidates` 的 `memberId` 序列。
- 端点**不加写操作**:GET 前后 `nomination` 行数、`item_activity` 行数、`item.assignee_object_id` 均不变。

## 4. 详细设计

### 4.1 文件级修改计划(后端)

| 文件 | 改动 |
|---|---|
| `api/.../business/nomination/NomineeController.kt`(新) | `@RestController @RequestMapping("/api")`;`@GetMapping("/items/{itemId}/nominees") fun nominees(@PathVariable itemId: UUID, @RequestParam role: String): List<NomineeDto>` → `NomineeService.nominees(itemId, role)` |
| `api/.../business/nomination/NomineeService.kt`(新) | 注入 `items`、`projects`、`definitions`、`attributeService`、`candidateService`、`nominations`、`memberService`? 不需要、`projectGuard`、`wipCounter`。流程:① `items.findByObjectId(itemId)` 否则 404 → ② `projectGuard.requireMember` + project 取 workspaceId → ③ `attributeService.ensureDefaultRoles` + `definitions.findByWorkspaceObjectIdAndKindAndName(workspaceId,"role",role.trim())` 否则 400 `ROLE_NOT_FOUND` → ④ `candidateService.candidates(itemId)` 取已排序候选(复用池过滤/引擎装配/映射,不重写排序) → ⑤ 一次取 `nominations.findByItemObjectIdAndStatus(itemId,"pending")` 建 `(nomineeId, roleObjectId)` 集合 → ⑥ 每行补 `wipCount`(`wipCounter.countActive(projectId, memberId)`,不排除当前票)、`wipWarning = wipCount > PERSON_WIP_LIMIT`、`alreadyNominated` → ⑦ 返回 `NomineeDto` |
| `api/.../business/nomination/NominationService.kt` | 不改状态机;仅按需暴露/复用常量,不新增写路径 |
| `api/.../business/item/PersonWipCounter.kt`(新) | `@Component public class PersonWipCounter(items, statuses)`:`PERSON_WIP_LIMIT = 2`、`IN_REVIEW_STATUS_NAME = "In Review"`;`fun countActive(projectObjectId: UUID, assigneeObjectId: UUID, excludeItemObjectId: UUID? = null): Int` 按 §3.2 条件计数 |
| `api/.../business/item/ItemService.kt` | 开工闸 WIP 计算块改为 `wipCounter.countActive(projectObjectId, assigneeObjectId, current.objectId) >= PERSON_WIP_LIMIT`;行为/报错文案不变,常量可移至 counter 引回 |
| `backend/script/api.http` | 提名区后补 `GET /api/items/{{itemId}}/nominees?role=developer` 断言升序与字段;再查一次确认无写入 |
| `backend/api/src/test/.../nomination/NomineeServiceUnitTest.kt`(新) | 见 §6 |
| `backend/api/src/integrationTest/.../nomination/NomineeApiTest.kt`(新) | 见 §6 |

**否决的备选**:① 在 `CandidateService` 里直接加字段返回到 `/candidates` —— 会污染既有指派候选契约与测试,且角色/提名上下文与指派无关;② 单独再写一遍 `rankCandidates` 装配 —— 与 `CandidateService` 漂移风险高;③ 复用 `NomineeService` 自己算 WIP 并复制条件 —— 与开工闸口径必然漂移,故选抽共享计数器。

### 4.2 前端设计

改动文件:`web/app/p/[key]/i/[itemId]/components/NominationSection.tsx`(表单主体)、`page.tsx`(新增 `loadNominees` 回调或把 `itemId`/角色的请求封装传入,沿用现有 `api` helper)、`types.ts`(新增 `NomineeRow` 类型)、`web/lib/texts.ts`(新增候选文案,中文外置)。

表单动作:
- 触发:点「提名」展开表单;不再直接渲染成员下拉,先选角色(沿用现有 `roles` 下拉)。
- 选角色后:`GET /api/items/{itemId}/nominees?role={roleKey}`;加载中显示占位;失败显示错误文案 +「重试」;切换角色清空已选候选与旧列表,并丢弃过期响应(以当前请求序号/角色校验)。
- 候选列表每行(可点):`#rank 姓名`、`缺门 N · 差距 M`、`进行中 K 张`;`wipWarning=true` 显示「负载满」warning chip/文案;`alreadyNominated=true` 显示「已提名」chip 且该行不可选(disabled)。
- **点击可选候选行只更新选中 `memberId`(高亮),不发任何网络请求**;随后点「发送提名」才 `POST /api/items/{itemId}/nominations`(payload 同现有:`nomineeMemberId, roleKey, target, replace, message`)。
- 落位 `target`、改派提示 `replaceHint`、附言、发送失败留表单等既有逻辑不变。
- 发送成功:关闭表单、重置 role/member/target/message、刷新 pending 提名列表(现有行为)。
- 取消:收起并重置选中/候选/错误。

**状态 × 动作 → 行为真值表**:

| 状态 | 动作 | 行为 |
|---|---|---|
| 收起 | 点「提名」 | 展开表单;`role=""`、无候选请求、发送禁用 |
| 展开,未选角色 | 渲染/点发送 | 提示先选角色;发送禁用;不请求 nominees |
| 展开,已选角色 | 选择角色 | 发 GET nominees;loading;旧选中清空 |
| 加载中 | 切换角色 | 丢弃旧响应(序号/角色不符不落地);按新角色重新请求 |
| 加载成功(有空列表/有结果) | 渲染 | 空列表显示「暂无候选人」;有结果显示排序列表+预警/已提名标记 |
| 加载失败 | 渲染 | 显示错误文案 +「重试」;发送禁用 |
| 加载失败 | 点「重试」 | 按当前角色重新 GET |
| 列表已渲染 | 点可选候选行 | 仅高亮选中并填 `memberId`;**零网络请求**;发送变为可用 |
| 列表已渲染 | 点「已提名」行 | 无动作(disabled) |
| 已选候选 | 点「发送提名」 | POST 既有提名端点;成功收起+重置+刷新 pending;失败显示错误、保留表单 |
| 任意编辑中 | 点「取消」 | 收起并重置全部表单态 |

**页面示意图(ASCII,票详情右栏现有提名段)**:

```text
┌ 提名 ───────────────────────────── [提名/收起] ┐
│ [角色: developer ▾]                            │
│ ┌ 候选人(按缺门少→差距小) ──────────────┐    │
│ │ #1 老二   缺门0·差距0  进行中1张        │    │
│ │ #2 老三   缺门1·差距2  进行中3张 [负载满]│    │
│ │ #3 老四   缺门2·差距4  进行中0张 [已提名]│    │
│ │ (点一行只选中高亮,不发请求)             │    │
│ └──────────────────────────────────────────┘    │
│ [落位: 参与人 ▾]   [附言: ______]              │
│ [发送提名] [取消]                               │
└─────────────────────────────────────────────────┘
```

## 5. 手工测试用例

1. **候选排序**:项目内 2 名成员技能不同,建一张有技能需求的票,点「提名」→选角色 `developer`。期望:候选列表按缺门数升序(同缺门按总差距升序),与「指派」候选顺序口径一致。
2. **只排序不落笔**:打开候选列表、点选某候选后**不点发送**。期望:刷新/查库无新提名、无新 `item_activity`、assignee 不变;只有点「发送提名」才出现 pending 提名。
3. **WIP 预警**:让成员 A 在本项目有 3 张 In Progress 票,成员 B 2 张,A/B 同技能。期望:A 行显示「进行中 3 张 + 负载满」,B 行不预警(2 张不标红);候选顺序仍由引擎排序,不由 WIP 改写。
4. **已被提名标记**:对成员 A × 角色 `qa` 发 pending 提名后再次打开 `qa` 的候选列表。期望:A 行显示「已提名」且不可点选;切到 `developer` 角色 A 行不再显示该标记(pending 是 qa 的)。
5. **角色切换/失败**:选角色后快速切换另一个角色;断网模拟 GET 失败再恢复点重试。期望:旧响应不覆盖新列表;失败显示错误与重试,不崩溃,恢复后列表正确。

## 6. 测试与验收

- **后端单元测试** `NomineeServiceUnitTest`:
  - 同数据下 `NomineeService.nominees` 的 `memberId` 序列 == 直接调用 `MatchingEngine.rankCandidates` 的序列(含同分稳定序);
  - `wipWarning` 边界:2→false、3→true;`wipCount` 排除 `In Review`、伞票、其他项目、已删票;
  - `alreadyNominated` 仅匹配同 item+同 nominee+同 role 的 pending;accepted/cancelled 不标记;
  - 角色不存在/为空 → 400 `ROLE_NOT_FOUND`;非成员 403;item 不存在 404;
  - GET 调用前后 nomination/activity 写入次数为 0(mock repo 无 save)。
- **后端集成测试** `NomineeApiTest`(extends AbstractApiTest):
  - 排序与 `GET /api/items/{id}/candidates` 的 memberId 序一致;
  - 构造 3 张 In Progress 的成员 → `wipCount=3, wipWarning=true`;2 张 → false;
  - 建 pending 提名后查 nominees → `alreadyNominated=true`(同角色),其他角色 false;
  - GET 只读断言:前后 `nomination` / `item_activity` 行数与 assignee 不变;
  - 验证绿 = `gradle build` + `integrationTest`(本类+全量)。
- **前端组件测试** `NominationSection.test.tsx`(改)+ `page` 相关单测如有:
  - 先选角色才请求 `/nominees?role=`;
  - 点候选行不发 POST;点发送才 POST 且 payload 含所选 `nomineeMemberId`;
  - WIP 预警渲染、已提名行 disabled、空列表、GET 失败+重试、切换角色清旧选中/丢弃旧响应。
- **e2e**:
  - 更新 `web/e2e/item-nomination.spec.ts` 的 `nominateFromDetail`(先选角色→点候选行→发送),回归三路径仍绿;
  - 新增 `web/e2e/item-nominee-candidates.spec.ts`:候选列表按缺门数升序;WIP 满 3 张的成员出现预警文案;点候选不落笔、发送后才出现「等待 X 回复」。
- **api.http**:`GET /api/items/{{itemId}}/nominees?role=developer` 返回升序数组;断言后再次 GET 确认提名/活动未增。

## 7. 非目标再述

不写提名状态机/过期(S2/S4 既有实现不动);不写成员×角色配置页;不改通知中心与看板;不加缓存;不自动发送提名。

## 8. 待复核 / 开放决策

| # | 问题 | 本 spec 取法(请用户复核) |
|---|---|---|
| Q1 | `role` 参数是否应按成员工作角色筛选候选? | **不筛人**。S1(spec 0424)只落了角色词表与票参与者,无「成员×工作角色」数据;ADR-0003 也规定角色不进匹配输入。`role` 仅校验存在性,用于 `alreadyNominated` 判定与前端上下文。0422 §11 手测 6「改成员角色后候选不含该人」的前提在现有数据不存在,若确实要按角色筛人需先补成员-角色关系(另票)。 |
| Q2 | 候选人 WIP 是否包含当前票? | **包含**(反映真实持有量);开工闸仍排除当前票自身(行为不变)。 |
| Q3 | 已提名候选是否禁止再次点选? | **禁止选择并显示「已提名」**;后端 POST 本身幂等(S2),UI 只是减少误操作。 |
| Q4 | 前端候选列表加载失败是否保留旧成员下拉兜底? | **不保留**,只显示错误+重试;避免两套选人路径并存。 |

## 9. As-built

- 后端按 §4.1 落地:`NomineeController` + `NomineeService`(复用 `CandidateService.candidates` 与 `PersonWipCounter`,GET 只读)、`NomineeApiTest` / `NomineeServiceUnitTest` / `PersonWipCounterTest`,开工闸改调共享计数器(行为不变)。
- 前端按 §4.2 落地:`NominationSection` 改为先选角色拉候选、点选只高亮、发送才 POST;WIP/已提名标记与错误重试、切换角色丢弃过期响应;`NomineeRow` 入 `types.ts`,文案入 `texts.ts`。
- 测试:后端单测全绿 + `NomineeApiTest` 绿 + 全量 `integrationTest` 绿(遗留见交付说明);前端 vitest 1608 全绿;e2e 新增 `item-nominee-candidates.spec.ts` 并更新 `item-nomination.spec.ts`(归 QA 执行);`api.http` 已补。
- 与 spec 偏差:无。
