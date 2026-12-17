# Spec 0211 — YPJ-342 data class 三件套/Validator 校验 + catch 分支全覆盖

> 票:YPJ-342(task,2d,V33)。来源:用户日记 `D:\obsidian\projects\yangzhou\thoughts\2026-12-02.md`(2026-12-02 布置)。接续 YPJ-336 / spec 0210(覆盖率门禁),补「凡可执行代码都要单测」的两块欠账。
> 口径依据:`docs/planning/2026-12-02-单测集成归属与漏分支盘点.md` §八(用户纠正)+ 日记原文。

## ① 需求(范围/非目标)

### 现状

- api 单测 821 例(main @ d58ae6e3);业务类 LINE 99.16%(4619/4658)、BRANCH 83.83%(2961/3532)。
- api 模块 **174 个 data class / 42 个源文件**(Request 61 / Response 19 / Dto 76 / 其它 18,含 84 个嵌套类),其中 **27 个类带 44 处 `@field:` 校验注解**。全部无一有显式单测——只被 service 测试间接构造,断的都是下游行为,不是 data class 自身的默认值/注解契约。
- api 模块 **17 处 `catch (_: …)`**:16 处已被单测的异常路径间接踩到;**`WorkflowService:162`(`parseTransitions` 吞坏 JSON)零覆盖**(日记点名)。

### 目标(用户日记原文口径)

1. **data class 三件套**:每个 data class 至少
   - 全量构造 + 属性赋值断言(所有属性逐一 `assertEquals`);
   - 有默认值的追加**缺省构造断言**(逐字段断言默认值);
   - 样板 = 日记给的 `CreateStatusRequest`(默认值 + 必填 `name`)/`UpdateStatusRequest`(全可空默认)各 2 例。
2. **Validator**:27 个带 `@field:` 注解的类,用 `jakarta.validation.Validation.buildDefaultValidatorFactory()` 纯本地校验(不进 Spring):合法输入零违规 + 每个注解至少一个反例(断言违规字段路径)。
3. **catch 分支**:17 处逐条有**意图明确**的测试——构造触发异常的输入,断言「吞掉/转换」后的可观察结果(如坏 JSON → `transitions` 为空、非法 UUID → `BadRequestException`、`DataIntegrityViolationException` → `ConflictException`);不可达的在 As-built 注明理由,不硬凑。

### 非目标(逐条理由)

- **不改任何生产代码**——本票纯测试;若测试过程中发现真缺陷,记台账另开票(如 A74/A75 先例)。
- **不做 Controller/MockMvc 测试**(spec 0014 policy 仍禁;Controller 归集成,结构缺口待用户拍板,盘点 §八)。
- **不动覆盖率门禁阈值/范围**(spec 0210 已定)。
- **不碰 domain / persistence / cli**:domain 引擎已被 15 例单测覆盖;persistence 实体是纯 ORM 记录;cli 是进程式冒烟。
- **不测 Spring Bean 装配类**(ClockConfig/SchedulingConfig/main 等零分支),沿用 336 口径。
- 不追求 100% 分支覆盖:防御性不可达分支注明不硬凑(盘点 §七 已立此口径)。

## ② 详细设计

### 改动文件(全部为**新增测试文件**,零生产改动)

按源包镜像,一包一个 `*DtoTest.kt`(共 31 个新文件;`ItemService` 18 类 + `ItemController` 2 类同包合并):

| 源包 | data class 数 | 新测试文件 |
|---|---|---|
| `business/attachment` | 4 | `AttachmentDtoTest.kt` |
| `business/attribute` | 3 | `AttributeDtoTest.kt` |
| `business/auth` | 3 | `AuthDtoTest.kt` |
| `business/candidate` | 2 | `CandidateDtoTest.kt` |
| `business/capability` | 2 | `CapabilityDtoTest.kt` |
| `business/checklist` | 4 | `ChecklistDtoTest.kt` |
| `business/comment` | 2 | `CommentDtoTest.kt` |
| `business/dashboard` | 4 | `DashboardDtoTest.kt` |
| `business/dependency` | 3 | `DependencyDtoTest.kt` |
| `business/favorite` | 1 | `FavoriteDtoTest.kt` |
| `business/feasibility` | 5 | `FeasibilityDtoTest.kt` |
| `business/github` | 14 | `GithubDtoTest.kt` |
| `business/item` | 20 | `ItemDtoTest.kt` |
| `business/itemgroup` | 17 | `ItemGroupDtoTest.kt` |
| `business/itemtype` | 3 | `ItemTypeDtoTest.kt` |
| `business/member` | 12 | `MemberDtoTest.kt` |
| `business/metrics` | 23 | `MetricsDtoTest.kt` |
| `business/milestone` | 5 | `MilestoneDtoTest.kt` |
| `business/notification` | 2 | `NotificationDtoTest.kt` |
| `business/project` | 9 | `ProjectDtoTest.kt` |
| `business/projectmember` | 3 | `ProjectMemberDtoTest.kt` |
| `business/release` | 6 | `ReleaseDtoTest.kt` |
| `business/search` | 1 | `SearchDtoTest.kt` |
| `business/standup` | 2 | `StandupDtoTest.kt` |
| `business/team` | 4 | `TeamDtoTest.kt` |
| `business/time` | 9 | `TimeDtoTest.kt` |
| `business/view` | 3 | `ViewDtoTest.kt` |
| `business/workflow` | 5 | `WorkflowDtoTest.kt` |
| `config` | 1 | `AttachmentPropertiesTest.kt` |
| `error` | 1 | `ApiErrorTest.kt` |
| `security` | 1 | `VerifiedTokenTest.kt` |

另:catch 测试**追加到既有测试类**(不新建),涉及 `WorkflowServiceUnitTest` / `JwtServiceTest` / `AccessLogFilterUnitTest` / `AttributeServiceUnitTest` 等;`WorkflowService.parseTransitions` 那条走 `listStatuses`(仓库返回坏 JSON 的 `Status` → DTO `transitions` 空)。

### 测试形态(代码级)

样板(日记原文,`WorkflowDtoTest.kt`):

```kotlin
@Test
fun `缺省构造 CreateStatusRequest 用默认值`() {
    val request = CreateStatusRequest(name = "Open")
    assertEquals("Open", request.name)
    assertNull(request.icon)
    assertEquals(StatusType.ACTIVE, request.statusType)
    assertNull(request.position)
    assertFalse(request.requireCloseReason)
}

@Test
fun `全量构造 UpdateStatusRequest 逐字段赋值`() {
    val request = UpdateStatusRequest("In Progress", "clock", StatusType.ACTIVE, 3, true)
    assertEquals("In Progress", request.name)
    assertEquals("clock", request.icon)
    assertEquals(StatusType.ACTIVE, request.statusType)
    assertEquals(3, request.position)
    assertTrue(request.requireCloseReason)
}
```

Validator(纯本地,同一测试类内私有 `validator`):

```kotlin
private val validator = Validation.buildDefaultValidatorFactory().validator

@Test
fun `CreateStatusRequest name 为空白被 NotBlank 拒`() {
    val violations = validator.validate(CreateStatusRequest(name = "   "))
    assertEquals(setOf("name"), violations.map { it.propertyPath.toString() }.toSet())
}

@Test
fun `CreateStatusRequest 合法输入零违规`() {
    assertTrue(validator.validate(CreateStatusRequest(name = "Open")).isEmpty())
}
```

- 依赖已具备:`hibernate-validator 9.0.1` + `tomcat-embed-el 11.0.14` 在 `testRuntimeClasspath`(`spring-boot-starter-validation` 经 `testImplementation extendsFrom implementation`),无需加依赖。
- 断言用 `jakarta.validation` 的 `ConstraintViolation.propertyPath`,不依赖消息文案(文案外置)。
- `assertEquals(expected, actual)` 实参顺序固定(实参写反会静默红,336 踩过);backtick 名禁 `/`、`;`。

### catch 17 处处置表(基线:单测 jacoco 行覆盖)

| # | 位置 | 触发方式 | 期望 | 现状 |
|---|---|---|---|---|
| 1 | `WorkflowService:162` `parseTransitions` | 仓库返回 `transitions = "{bad json"` 的 Status → `listStatuses` | DTO `transitions` 为空(不抛) | **零覆盖,必补** |
| 2 | `WorkflowService:87/99` | `statuses.save` 抛 `DataIntegrityViolationException` | `ConflictException` | 已覆盖,补显式断言 |
| 3 | `JwtService:68` | 非法/篡改 token → `verify` | `null` | 已覆盖(安全测试),补显式 |
| 4 | `AccessLogFilter:66` | 非 JSON 体 | 原样返回(不炸) | 已覆盖(`AccessLogFilterUnitTest`) |
| 5 | `AuditingConfig:26` | `members.current()` 抛 | `Optional.empty()` | 已覆盖 |
| 6 | `AttributeService:103/121` | `save`/`delete` 抛 `DataIntegrityViolationException` | `ConflictException` | 已覆盖(行),补断言 |
| 7 | `ItemGroupService:160` `parseDate` | 日期串非法 | `BadRequestException` | 已覆盖 |
| 8 | `ItemGroupService:224` | 类型 `save` 并发冲突 | `ConflictException` | 已覆盖 |
| 9 | `ItemGroupService:351/518` | `parentGroupId` 非法 UUID | `BadRequestException` | 已覆盖 |
| 10 | `CapabilityService:68` | `save` 抛 `DataIntegrityViolationException` | `ConflictException` | 已覆盖 |
| 11 | `GroupWorkflowService:228` | 迁移 JSON 解析失败 | 按实现断言 | 已覆盖,补显式 |
| 12 | `MilestoneService:126/266` | 同上族异常 | 按实现断言 | 已覆盖,补显式 |
| 13 | `ReleaseService:335` | 同上族异常 | 按实现断言 | 已覆盖,补显式 |

「已覆盖」≠「有断言」:本轮把这些隐式踩过的路径逐个改成**显式断言**(mock 抛异常 → 断言业务异常/降级值),避免未来重构悄悄改变兜底语义。

### 否决备选

- **一个巨型 `AllDtoTest.kt`**:否决——导航差、切片评审困难、与既有 `*UnitTest` 就近命名惯例冲突。
- **反射批量生成断言**:否决——生成的断言读不出「默认值是什么」的语义,坏测试比没测试更贵。
- **用 `@SpringBootTest`/Validator bean 校验**:否决——用户明确要求纯本地 `ValidatorFactory`,且 Spring 启动会让测试源集依赖 Docker/上下文,违反单测隔离。
- **给每个 data class 加 `copy` 测试**:否决——`copy` 是 Kotlin 合成方法,等价性与全量构造重复,不增信息量。

### 切片与绿点(本票 >30 文件,拆分说明)

预估 2d、31 个新测试文件 + 既有测试追加,**超过「触达文件 >30」阈值**。不拆子票的理由:全部是**新增测试文件、零生产改动、切片间无依赖**,拆成多票只增加 PR 仪式、不降低风险;仍按 3 个绿点收口(每个绿点就地 commit + 跑 `gradle :api:test`):

- **A 绿点**:`item` / `itemgroup` / `metrics` / `time` / `member` 五个大切片(76 类)+ Validator 用例 → 用例数显著增长、0 失败。
- **B 绿点**:其余 26 个包 + config/error/security(98 类) → 174 类全覆盖。
- **C 绿点**:17 处 catch 显式断言 + `gradle check` 门禁绿 + BRANCH 数字对比 + As-built。

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-342)

前置:`cd backend`;免 Docker;全量 `test`(勿用 `--tests` 子集,否则用例数不可比)。

- [ ] M-342-1 `gradle :api:test` 绿,用例数 **> 821**(报告新增数),0 失败/0 跳过
- [ ] M-342-2 `gradle :api:test --tests '*DtoTest'` 可单独跑绿(31 个新类可拣选)
- [ ] M-342-3 反向探针:随手删一个 `DtoTest` 里的一条 Validator 反例断言 → 该测试红;恢复绿
- [ ] M-342-4 `gradle check` 绿:覆盖率门禁 LINE ≥95% 仍过,`jacoco-reports` 数字较 336 上升
- [ ] M-342-5 catch 清单核对:spec 0211 ② 表 13 行逐行能在测试里 `rg` 到对应断言(或 As-built 的「不可达」说明)

## ④ As-built(2026-12-02,分支 `feat/YPJ-342-dataclass-catch-tests`)

**落地形态**:31 个新测试文件(28 个 `*DtoTest` + `AttachmentPropertiesTest` / `ApiErrorTest` / `VerifiedTokenTest`)+ 3 个既有测试类追加 catch 断言;**零生产改动**。

**类清单核对**:

- api 模块 `data class` 实际 **178 个**(比 ① 初盘 174 多 4 个,均为嵌套私有类):`FeasibilityService.BatchCtx`、`GithubCommitService.RefFetch`、`GroupWorkflowService.Edge`、`MilestoneService.GateRow` —— **private nested,测试不可达且非对外契约**,不硬凑。
- 可测 **174/174 全覆盖**(脚本按「测试方法名含类名」核对,缺口仅 4 个私有类);其中带默认值 53、带 `@field:` 注解 27(44 处注解)。

**实测数字**(`gradle :api:test --rerun-tasks` + jacoco XML):

| 口径 | 336 合并时 | 本票后 |
|---|---|---|
| api 单测用例 | 821 / 0 失败 | **1132 / 0 失败**(+311) |
| 新增测试文件 | — | 31 |
| api 业务类 LINE | 99.16%(4619/4658) | **99.48%(4634/4658)** |
| api 业务类 BRANCH | 83.83%(2961/3532) | 83.83%(不变)** |
| `gradle build`(含覆盖率门禁 + ktlint) | 绿 | 绿 |

**BRANCH 不变的说明**:data class 构造器与 catch 块在 jacoco 里不产生分支指令,311 个新用例不改变分支分子/分母;分支欠账仍是「`?.` 安全链 / if-when / elvis」形态,归后续票(盘点 §七 清单),本票不承诺提升。

**catch 17 处逐条核对**(证据 = 测试方法/类):

| # | 位置 | 断言所在测试 |
|---|---|---|
| 1 | `WorkflowService:162` parseTransitions | **新增** `WorkflowServiceUnitTest$Transitions > 坏 transitions JSON 被吞,listTransitions 返回空` |
| 2 | `WorkflowService:87` update save 冲突 | `UpdateStatus > integrityViolationBecomesConflict` |
| 3 | `WorkflowService:99` delete 冲突 | `DeleteStatus > integrityViolationBecomesConflict` |
| 4 | `JwtService:68` 验签失败 | `JwtServiceUnitTest > verify 返回 subject+iat,无效 token 返回 null` |
| 5 | `AccessLogFilter:66` 非 JSON 体 | `AccessLogFilterUnitTest > 非 JSON 体原样截断,不炸` |
| 6 | `AuditingConfig:26` 无登录 | `AuditingConfigUnitTest > 无登录上下文——auditor 为空(系统任务列存 NULL)` |
| 7 | `AttributeService:103` 更新冲突 | `AttributeServiceUnitTest$... > integrityViolationBecomesConflict` |
| 8 | `AttributeService:121` 删除被引用 | `AttributeServiceUnitTest$... > referencedAttributeRejected` |
| 9 | `ItemGroupService:160` parseDate | `ItemGroupServiceWriteUnitTest > 非法日期 → BadRequest`(createGroup `startDate="2026/12/01"`) |
| 10 | `ItemGroupService:224` 类型并发冲突 | `ItemGroupServiceUnitTest > 类型 save 冲突 → 409` |
| 11 | `ItemGroupService:351` create parentGroupId 非法 | `ItemGroupServiceWriteUnitTest > createGroupRejectsMissingTypeAndName` 尾部 `parentGroupId="not-a-uuid"` |
| 12 | `ItemGroupService:518` update parentGroupId 非法 | `ItemGroupServiceWriteUnitTest > updateGroupRejectsBlankNameAndIllegalParent`(`parentGroupId="  bad  "`) |
| 13 | `CapabilityService:68` 写入冲突 | `CapabilityServiceUnitTest$... > 写入冲突转 409` |
| 14 | `GroupWorkflowService:228` parseTransitions | **新增** `GroupWorkflowServiceUnitTest > 坏 transitions JSON 被吞,workflow DTO 无出边` |
| 15 | `MilestoneService:126` resolveOwner 非 UUID | **新增** `MilestoneServiceUnitTest$CreateMilestone > ownerMalformedUuidRejected` |
| 16 | `MilestoneService:266` parseDate | `MilestoneServiceUnitTest$CreateMilestone > badDateRejected` |
| 17 | `ReleaseService:335` parseDate | `ReleaseServiceUnitTest > 非法日期 → BadRequest`(create `targetDate="2026/01/01"`) |

**红/绿探针**:临时把 `FavoriteDtoTest` 的 `assertEquals("s", x.key)` 改错 → `:api:test --tests '*FavoriteDtoTest'` 1 例红;还原后绿。

**方法论备注(给后来者)**:

- 174 类的构造/默认值断言由一次性脚本从源码生成骨架(`.scratch/emit.py`,未入仓),字段值取泛型占位(`"s"`/`7`/`sampleId`);有意不写业务语义值——这些测试只锁「构造参数 → 属性」映射与默认值,语义断言归各 `*UnitTest`。
- 51 个 `List<DTO>` 字段用 `emptyList()` + `size == 0` 断言;`ByteArray` 用 `assertContentEquals`;`JsonNode` 用 `ObjectMapper().readTree("\"s\"")`;`UUID` 统一常量 `000...001` 便于比对。
- Validator 走 `Validation.buildDefaultValidatorFactory()`(依赖已在 `testRuntimeClasspath`:`hibernate-validator 9.0.1` + `tomcat-embed-el 11.0.14`,未加依赖);否定用例断言的是 `propertyPath` 而非消息文案。
- 反面:非空类型上的 `@field:NotNull`(如 `AddProjectMemberRequest.memberId: UUID`)无法构造成 null,该注解的反例**结构上不可测**,生成器跳过 —— 与「不可达兜底」同口径。

**待办/遗留**:4 个私有嵌套 data class 不测;`BRANCH ≥90%` 台阶未决(盘点 §八,需用户拍板);Controller 33 类的 CI 结构性缺口未决(同上)。
