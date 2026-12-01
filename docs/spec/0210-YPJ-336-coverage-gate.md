# Spec 0210 — YPJ-336 覆盖率门禁落地:业务逻辑 LINE ≥95% 进 CI

> 票:YPJ-336(task,0.5d,V33),父票 YPJ-318(S5)。来源:spec 0205 §②(门禁范围/形态)+ 基线盘点 `docs/planning/2026-12-02-YPJ-332-覆盖率基线.md`。
> 依赖 S1–S4 全 Done(332/333/334/335);当前业务逻辑范围 **4498/4557 = 98.71%**,门禁线 95% 有余量。

## ① 需求(范围/非目标)

### 现状

- jacoco 已接 4 模块(spec 0206),但**报告态**:`backend/build.gradle.kts` 只挂 `test finalizedBy jacocoTestReport`,无任何阈值;CI(`.github/workflows/backend.yml`)只 `gradle test ktlintCheck` + 上传报告。
- `gradle test` 729 例(api 单测)/ 0 失败;业务类 98.71%,`domain` 引擎 100%。

### 目标

1. `domain` + `api` 两模块落 jacoco verification:**LINE COVEREDRATIO ≥ 0.95**,`element = BUNDLE`(范围聚合,不做逐类下限)。
2. 挂 `check` → 本地 `gradle build` 与 CI 同源(`gradle check`),不达标即红;`check` 不拖集成测试(既有解耦不变)。
3. 范围口径与基线同源,可复算:
   - `domain`:`yangzhou.domain.matching.*`(引擎包,当前 52/52 = 100%)
   - `api`:`yangzhou.api.business.*` 且类名(去 `$内部类` 后缀)以 `Service|Calculator|Engine|Parser|Mapper|Rules|Policy|Math` 结尾 → 当前 **4498/4557 = 98.71%**(157 个 class 节点含内部类)
4. 分支覆盖率保持**只报告**,不设阈值(spec 0205)。
5. 阈值、范围清单在配置处注释说明理由与调整入口(票面验收项)。

### 非目标 / 已排除(逐条给理由)

- **cli 不做门禁**(2026-12-02 用户拍板):26 例是进程式冒烟(`tasks.test dependsOn jar`,起 fat-jar 子进程),jacoco agent 结构上进不去,9.6% 为伪值;改进程内测试属大改,不在本票。原票面「业务逻辑类」不含 cli,与 spec 0205 §② 原文一致。
- `persistence`:无测试源集(`test` NO-SOURCE),不配门禁。
- Controller(契约层归集成)、`*Storage`/`*Filter`/`*Config`/`SecurityConfig`(基础设施)——不在后缀口径内,无需额外 excludes。
- 后缀口径外的业务类(`GithubAdapter`/`VcsGateway`/`WebhookSignature`/`GithubSyncScheduler`/`S3ObjectStorage` 等)沿用基线口径**不纳入**;扩范围时改 includes 即可(见 ②)。已知 A74(`GithubAdapter`)挂 YPJ-340,与本票独立。
- 不新增/不修改任何测试,零生产代码改动;不动报告工件口径(报告仍全模块,便于诊断)。

## ② 详细设计

### 改动文件

| 文件 | 改动 |
|---|---|
| `backend/build.gradle.kts` | `subprojects` 内:domain/api 配 `JacocoCoverageVerification`(includes + BUNDLE 规则 + `dependsOn("test")`),并 `check.dependsOn(jacocoTestCoverageVerification)` |
| `.github/workflows/backend.yml` | `gradle test ktlintCheck` → **`gradle check`**(check = test + ktlintCheck + 门禁;上传报告步骤与路径不变) |
| `docs/agent/testing.md` | §测试策略「后端覆盖率门禁」补落点(任务名/命令/阈值/调整入口) |
| `docs/testing/manual-test-cases.md` | 立 §YPJ-336(③ 用例) |

### 配置形态(代码级)

```kotlin
// YPJ-336(spec 0210):覆盖率硬门禁 = 业务逻辑类 LINE ≥95%(口径 spec 0205 §②;数字见 0210 ①)
val coverageGateIncludes = mapOf(
    "domain" to listOf("yangzhou.domain.matching.*"), // 引擎包;根部 DemoKt(沙箱演示)与实体类不在范围
    "api" to listOf(
        "yangzhou.api.business.*Service*", "yangzhou.api.business.*Calculator*",
        "yangzhou.api.business.*Engine*", "yangzhou.api.business.*Parser*",
        "yangzhou.api.business.*Mapper*", "yangzhou.api.business.*Rules*",
        "yangzhou.api.business.*Policy*", "yangzhou.api.business.*Math*",
    ),
)[name]
if (coverageGateIncludes != null) {
    tasks.withType<JacocoCoverageVerification>().configureEach {
        dependsOn("test")
        violationRules { rule { element = "BUNDLE"; includes = coverageGateIncludes
            limit { counter = "LINE"; value = "COVEREDRATIO"; minimum = "0.95".toBigDecimal() } } }
    }
    tasks.named("check") { dependsOn("jacocoTestCoverageVerification") }
}
```

- `element = BUNDLE`:票面/策略要的是「业务逻辑类整体 ≥95%」。逐类下限会假红——内部 DTO 类(`MemberService$ProjectRoleDto` 0/3)天然低,与目标不符。
- includes 用**类名后缀**而非目录:jacoco 的 `*` 跨 `/` 与 `$` 匹配,一条模式即覆盖同名内部类与 `XxxServiceKt` 文件级合成类(±1 行,与基线 4557 差 ≤1,不影响阈值)。`business` 包内无 `*Controller` 匹配后缀,故不需要 excludes。
- `dependsOn("test")`:verification 读 `test` 的 exec 数据;`check` 本身已依赖 `test`,显式声明保证单独调用校验任务时数据就位。
- **调整入口**(两处,均在本段注释旁):① 阈值 = `minimum` 一行;② 范围 = `coverageGateIncludes` 列表。
- 副作用(预期):`gradle :api:test --tests ...` 只跑子集时 exec 数据不全,再单跑 `jacocoTestCoverageVerification` 会红——门禁只对全量 `check`/`build` 有意义。

### 否决备选

- 只做 CI job(不挂 Gradle `check`):违背票面「build 红」,本地反馈滞后一轮 PR。
- 用 `classDirectories` 过滤代替 rule `includes`:报告工件随之变窄,失去「全模块诊断视野」,且与报告态口径要分两套。
- per-CLASS 下限:见上,假红。
- kover:已在 spec 0205 否决(工具耦合/迁移风险)。

### 探测口径(实现期用)

- 门禁实际选中行数验证:临时把 `minimum` 抬到 0.99 → 违规消息报「lines covered ratio is 0.9871」,与基线复算(4498/4557)对齐即证明 includes 选对;domain 用临时 per-CLASS 规则枚举命中类。
- 红/绿探针:临时删一个业务类单测 → `check` 必须红(覆盖率掉);恢复 → 绿。

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-336)

前置:`cd backend`;免 Docker;需全量 `test` 数据(勿用 `--tests` 子集)。

- [ ] M-336-1 `gradle test` 绿,用例数不变(729,本票零测试改动)
- [ ] M-336-2 `gradle build` 绿,且日志含 `jacocoTestCoverageVerification`(api / domain 各一)
- [ ] M-336-3 反面探针:临时注释掉某个业务类单测里的一个 `@Test` → `gradle check` 红并指门禁(覆盖率不足);恢复后绿
- [ ] M-336-4 口径复算:verification 命中的业务逻辑行数与基线同源(4498/4557 ≈ 98.7%);`domain` 引擎 52/52
- [ ] M-336-5 CI:PR 打开后 `backend` workflow 绿,`jacoco-reports` 工件仍可下载;故意漏测的分支 push 后红

## 验收(票面)

- [ ] 故意删一个测试 → CI 红
- [ ] 正常 PR 绿
- [ ] 阈值/排除清单注释说明理由与调整入口