# Spec 0209 — YPJ-335 后端单测补齐 C:item / project / time / 其余切片

> 票:YPJ-335(task,2d,V33),父票 YPJ-318(S4)。来源:spec 0205 策略 + YPJ-332 基线盘点(缺口明细)。
> **只加测试**,零生产改动(不改任何 `src/main`)。强制依据:基线 `docs/planning/2026-12-02-YPJ-332-覆盖率基线.md`;规则 skill `.agents/skills/backend-testing/SKILL.md`。
> 数据口径:全量 `gradle test` 后 jacoco **类计数**(`class` 节点),与基线表同源;单跑 `--tests` 报告只含本轮类,不作覆盖率结论(handoff 坑④)。

## ① 需求(范围/非目标)

### 现状(main `c8cdcc4a`,334 合并后全量报告)

| 类 | LINE(覆盖/总) | LINE% | 缺口行 |
|---|---|---|---|
| `item/ItemService` | 477/655 | 72.8% | 178 |
| `project/ProjectService` | 137/263 | 52.1% | 126 |
| `time/TimeEntryService` | 65/141 | 46.1% | 76 |
| `release/ReleaseService` | 153/178 | 86.0% | 25 |
| `milestone/MilestoneService` | 131/151 | 86.8% | 20 |
| `dependency/DependencyService` | 75/85 | 88.2% | 10 |
| `projectmember/ProjectMemberService` | 50/59 | 84.7% | 9 |
| `search/SearchService` | 0/6 | 0.0% | 6 |
| `attribute/AttributeService` | 65/70 | 92.9% | 5 |
| `capability/CapabilityService` | 36/41 | 87.8% | 5 |
| `member/MemberService` | 188/192 | 97.9% | 4 |
| `itemtype/ItemTypeService` | 34/36 | 94.4% | 2 |
| `team/TeamService` | 38/40 | 95.0% | 2 |
| `view/ViewService` | 71/74 | 95.9% | 3 |
| `feasibility/FeasibilityService` | 124/127 | 97.6% | 3 |
| `workflow/WorkflowService` | 90/91 | 98.9% | 1 |
| `checklist/ChecklistService` | 33/34 | 97.1% | 1 |
| `notification/NotificationService` | 79/80 | 98.8% | 1 |
| `workday/WorkdayCalculator` | 43/44 | 97.7% | 1 |

业务逻辑范围(4557 行,128 类)当前 **4008/4557 = 88.0%**;api 根计数 4621/5960 = 77.5%。

### 目标

1. 上表全部业务逻辑类 **LINE ≥95%**(类计数)
2. 业务逻辑范围整体 ≥95%(由 88.0% 抬到门禁线)
3. 全部落 `api/src/test`,mockk 注入,不碰 DB / 网络 / Spring;每个新类可单跑
4. `gradle test` 全绿(不回归既有 651 例)

### 非目标

- 不写/不改集成测试(`api/src/integrationTest` 不动),controller 与接口契约归集成
- 不测已由 YPJ-333 覆盖的 `metrics` / `github` / `ExcelExport`(当前已达标)
- 不测基础设施(`general` / `security` / `config`)与 DTO / 纯数据类(门禁范围外)
- 不改业务行为、不重构存量测试断言;只补未覆盖分支

## ② 详细设计

### 测试文件清单(补 14 + 新 2)

| 文件 | 覆盖对象 | 要点 |
|---|---|---|
| `item/ItemServiceUnitTest.kt`(补 4 个 `@Nested`) | `create` 缺口 / `update` 缺口 / `moveBoardOrder` / `applyBoardOrder` / `removeBoardOrder` / `repositionAtEnd` / `applySprintPullSchedule` / `nextWorkMoment` / `todayStart` / `delete` / `restore` / `purge` / `recycleBin` / `activity` / `ensureNoCycle` / `list`(timeEntries) / `get`(gitRefs/attrs) | 复用该类现有 30 mock 夹具与单行「库」;新 nested 内按需补 stub,不复制 setup |
| `project/ProjectServiceUnitTest.kt`(补 4 个 `@Nested`) | `gantt` 全链(groupStartOf/borrowedAnchorOf/depthOf/walk/actual/hist/checklist/minutes)+ `resolveScope` 六分支 + `deletionPreview` + `updateSettings` 缺口 | 复用现有夹具;`LocalDateTime.now()` 口径只断言结构不钉时刻 |
| `time/TimeEntryServiceUnitTest.kt`(补 4 个 `@Nested`) | `report`(全/组/时间窗/非法参数)+ `summary` + `listForItem` + `suggest`(live + 快照回退 + 损坏行) | 复用现有夹具;`buildSuggestions*` 纯函数已有覆盖,补编排层 |
| `release/ReleaseServiceUnitTest.kt`(补) | `history`(项目不匹配/item 已删/actor 缺失)+ `getMembership` + `update` 缺口 | |
| `milestone/MilestoneServiceUnitTest.kt`(补) | `setGateItems`(校验+替换)+ `update` 缺口 + `gateItems` + `resolveOwner` | |
| `dependency/DependencyServiceUnitTest.kt`(补) | `predecessorAnchors`(due 优先/退 start/无锚) | |
| `projectmember/ProjectMemberServiceUnitTest.kt`(补) | `setRole`(合法/级联/校验)+ `assertAssignable` | |
| `search/SearchServiceUnitTest.kt`(新) | `search` 全 6 行(项目解析/查询委托) | 类仅 6 行,单文件 |
| `attribute/AttributeServiceUnitTest.kt`(补) | `update` 改名/重级/未改跳过 | |
| `capability/CapabilityServiceUnitTest.kt`(补) | 剩余 5 行分支 | |
| `member/MemberServiceUnitTest.kt`(补) | `list` 排序/空、`whoami` 缺口 | |
| `itemtype/ItemTypeServiceUnitTest.kt`(补) | `list` / `delete` 缺口 | |
| `team/TeamServiceUnitTest.kt`(补) | `addMember` 幂等 / `list` | |
| `view/ViewServiceUnitTest.kt`(补) | 剩余 3 行 | |
| `feasibility/FeasibilityServiceUnitTest.kt`(补) | 剩余 3 行 | |
| `workflow/WorkflowServiceUnitTest.kt`(补) | `parseTransitions` 坏 JSON→空边 | |

### 夹具约定(沿用 334)

- `Clock.fixed` 只用于注入 Clock 的类(ItemService);`TimeEntryService`/`ProjectService.gantt` 读 `Instant.now()`/`LocalDateTime.now()`,只断言相对结构(桶/排序/是否 null)
- mockk relaxed 的 nullable 返回值不是 null → 需要的 `findByXxx` 显式 `returns null`;`save` 泛型 `answers { firstArg() }`
- 行 DTO 用小工厂函数,不散多参字面量
- 断言用 kotlin.test

### 顺序(三个验证绿点,分三次 commit)

1. **ItemService**(1 文件扩 4 nested)→ `gradle :api:test --tests "yangzhou.api.business.item.*"`
2. **ProjectService + TimeEntryService**(2 文件扩 8 nested)→ 单包 `--tests`
3. **其余切片**(12 文件)→ 全量 `gradle test` + jacoco 复算全部目标类 LINE ≥95% + `gradle ktlintFormat`

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-335)

- [ ] M-335-1 `cd backend && gradle test` 全绿,api 用例数由 651 上升
- [ ] M-335-2 报告复算:① 表全部目标类 LINE ≥95%,业务逻辑范围整体 ≥95%
- [ ] M-335-3 单类可单跑:`gradle :api:test --tests "yangzhou.api.business.item.ItemServiceUnitTest"` 绿
- [ ] M-335-4 无外部依赖:无 Docker/断网环境 `gradle test` 仍绿(不碰 DB/网络/Spring)
- [ ] M-335-5 `gradle ktlintFormat` 后工作树无变更(或仅格式化)

## 验收(票面)

- [ ] 上述切片业务逻辑类 LINE ≥95%;整体业务类达到门禁线
- [ ] 新增用例可单跑
- [ ] `gradle test` 全绿

## ④ As-built(2026-12-02,#311 合并留痕)

- **零生产改动**:`git diff main...feat/YPJ-335-unit-rest-slices` 仅测试 + 文档(spec/手测档);非目标(不碰集成/Controller/生产行为)全部守住。
- **实际文件集与 ② 基本一致**:补 9 个存量测试类 + 新增 `SearchServiceUnitTest.kt`;`ItemServiceUnitTest` 扩 4 个 nested、`ProjectServiceUnitTest` 扩 2 个、`TimeEntryServiceUnitTest` 扩 3 个,存量断言未动。全分支共 +1343 行(含文档)。
- **覆盖率**(全量 `gradle test` 后 jacoco 类计数,权威):ItemService **649/655 = 99.1%**、ProjectService **256/263 = 97.3%**、TimeEntryService **137/141 = 97.2%**、ReleaseService 175/178、MilestoneService 148/151、DependencyService 85/85、ProjectMemberService 59/59、SearchService 6/6、AttributeService 70/70、CapabilityService 40/41、ItemTypeService 35/36;其余存量业务类均 ≥95%(最低 TeamService 95.0%)。
- **整体**:业务逻辑范围(128 类)88.0% → **98.7%(4498/4557)**,spec 0205 门禁线 ≥95% 达成;api 单测 **651 → 729 例 / 0 失败**;api 模块根计数 5124/5960 = 86.0%(含 Controller/DTO/基础设施,不入门禁)。
- **验收轮**:用户环境验收通过(2026-12-02),`gradle build` / `integrationTest` / 手测 M-335-1~5 全过;`gradle ktlintFormat` 后无格式残留。
- **口径备注**:报告 `index.html` Total 为 api 根计数,不是门禁口径(门禁 = 业务逻辑类),详见 ①/②;`ItemService` 余 6 行为冗余二次状态查询与构造行,未强行造断言;`AttributeService.update` 不回填 `categoryName` 属存量语义,测试按实况断言、未固化缺陷。
- **合并**:squash main `c8bf7614`;分支 `feat/YPJ-335-unit-rest-slices` 远端删、本地保留。