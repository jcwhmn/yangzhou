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
   - `api`:`yangzhou.api.business` 下类名含 `Service|Calculator|Engine|Parser|Mapper|Rules|Policy|Math` 的类(含 `$内部类` 与 `*Kt` 文件级合成类)→ 实测 **4571/4633 = 98.66%**(164 个 class 节点)。比基线 4557 行多 76 行,差额全是已覆盖的 `XxxServiceKt` 等合成类,不影响阈值判定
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
// YPJ-336(spec 0210):覆盖率硬门禁 = 业务逻辑类 LINE ≥95%(口径 spec 0205 §②,数字见 spec 0210 ①)
val coverageGateClasses =
    mapOf(
        "domain" to listOf("**/matching/*.class"), // 引擎包;根部 DemoKt 与实体类不在范围
        "api" to
            listOf(
                "**/business/**/*Service*.class", "**/business/**/*Calculator*.class",
                "**/business/**/*Engine*.class", "**/business/**/*Parser*.class",
                "**/business/**/*Mapper*.class", "**/business/**/*Rules*.class",
                "**/business/**/*Policy*.class", "**/business/**/*Math*.class",
            ),
    )[name]
if (coverageGateClasses != null) {
    afterEvaluate { // sourceSets / check 由模块自身插件注册
        val mainClassesDirs = extensions.getByType<SourceSetContainer>()["main"].output.classesDirs
        val gateDirs = files(mainClassesDirs.files.map { dir -> fileTree(dir) { include(coverageGateClasses) } })
        tasks.withType<JacocoCoverageVerification>().configureEach {
            dependsOn("test")
            classDirectories.setFrom(gateDirs) // 范围靠类目录过滤,不用 rule includes(见下)
            violationRules { rule { element = "BUNDLE"
                limit { counter = "LINE"; value = "COVEREDRATIO"; minimum = "0.95".toBigDecimal() } } }
        }
        tasks.named("check") { dependsOn("jacocoTestCoverageVerification") }
    }
}
```

- `element = BUNDLE`:票面/策略要的是「业务逻辑类整体 ≥95%」。逐类下限会假红——内部 DTO 类(`MemberService$ProjectRoleDto` 0/3)天然低,与目标不符。
- **范围用 `classDirectories` 过滤,不用 rule `includes`**:实现期实测,Gradle 9.6 + jacoco 0.8.14 下 `element = BUNDLE` 时 rule `includes` 会把聚合计数器清空(规则静默跳过 → 永远绿),而 `element = CLASS` 时才生效。故改为过滤校验任务的类目录:范围确定性由 `filtered jacocoReport` 复算证实(api 98.66% / domain 100%)。
- 顺序坑:`sourceSets` 与 `check` 由模块自身的 java/kotlin 插件注册,根脚本 `subprojects` 里只能在 `afterEvaluate` 内引用;`JacocoCoverageVerification` 任务内部闭包里 `extensions` 是 Task 的,不是 Project 的。
- **调整入口**:① 阈值 = `minimum` 一行;② 范围 = `coverageGateClasses`。
- 副作用(预期):`gradle :api:test --tests ...` 只跑子集时 exec 数据不全,再单跑校验会红——门禁只对全量 `check`/`build` 有意义。
- **本地探针坑(实测)**:jacoco `test.exec` 默认 append,删测试后旧的执行数据仍在,本地复测会「假绿」;删测试/改测试后复测须先删 `backend/api/build/jacoco/test.exec`(CI 干净工作区不受影响)。同理,Kotlin 增量编译未必清理已删测试的 `.class`,本地删测试探针要连 `build/classes/kotlin/test/<包>` 一起删。

- `element = BUNDLE`:票面/策略要的是「业务逻辑类整体 ≥95%」。逐类下限会假红——内部 DTO 类(`MemberService$ProjectRoleDto` 0/3)天然低,与目标不符。
- includes 用**类名后缀**而非目录:jacoco 的 `*` 跨 `/` 与 `$` 匹配,一条模式即覆盖同名内部类与 `XxxServiceKt` 文件级合成类(±1 行,与基线 4557 差 ≤1,不影响阈值)。`business` 包内无 `*Controller` 匹配后缀,故不需要 excludes。
- `dependsOn("test")`:verification 读 `test` 的 exec 数据;`check` 本身已依赖 `test`,显式声明保证单独调用校验任务时数据就位。
- **调整入口**(两处,均在本段注释旁):① 阈值 = `minimum` 一行;② 范围 = `coverageGateIncludes` 列表。
- 副作用(预期):`gradle :api:test --tests ...` 只跑子集时 exec 数据不全,再单跑 `jacocoTestCoverageVerification` 会红——门禁只对全量 `check`/`build` 有意义。

### 否决备选

- 只做 CI job(不挂 Gradle `check`):违背票面「build 红」,本地反馈滞后一轮 PR。
- rule `includes`(原计划):BUNDLE 下静默失效(见上),已弃。
- per-CLASS 下限:见上,假红。
- kover:已在 spec 0205 否决(工具耦合/迁移风险)。

### 探测口径(实现期用)

- 门禁实际选中行数与类集合验证:临时把同一 filter 套到 `jacocoTestReport` 上出 XML 复算(api 4571/4633、domain 52/52);临时把 `minimum` 抬到 0.999 → 违规消息报 0.986,证明 BUNDLE 计数器确实按过滤后类计。
- 红/绿探针:临时删一个业务类单测 → `check` 必须红(覆盖率掉);恢复 → 绿。

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-336)

前置:`cd backend`;免 Docker;需全量 `test` 数据(勿用 `--tests` 子集)。

- [ ] M-336-1 `gradle test` 绿,用例数不变(729,本票零测试改动)
- [ ] M-336-2 `gradle build` 绿,且日志含 `jacocoTestCoverageVerification`(api / domain 各一)
- [ ] M-336-3 反面探针:临时注释掉某个业务类单测里的一个 `@Test` → `gradle check` 红并指门禁(覆盖率不足);恢复后绿
- [ ] M-336-4 口径复算:verification 命中的业务逻辑行数与基线同源(4498/4557 ≈ 98.7%);`domain` 引擎 52/52
- [ ] M-336-5 CI:PR 打开后 `backend` workflow 绿,`jacoco-reports` 工件仍可下载;故意漏测的分支 push 后红

## 验收(票面)

- [x] 故意删一个测试 → CI 红(agent 侧红探针实证,见 ④)
- [x] 正常 PR 绿(PR #312 `build` pass,2m05s)
- [x] 阈值/排除清单注释说明理由与调整入口(`backend/build.gradle.kts` §coverageGateClasses)

## ④ As-built(2026-12-02,PR #312 合并 `d7f5f8eb`)

**落地形态**(与 ② 一致,无偏离):

- `backend/build.gradle.kts`:domain/api 各一 `jacocoTestCoverageVerification`,`element = BUNDLE` + `LINE COVEREDRATIO ≥ 0.95`,范围过滤走 **`classDirectories`**(`domain` = `matching` 包;api = `business` 包后缀口径),`check.dependsOn(...)`;配置块注释含调整入口。
- `.github/workflows/backend.yml`:`gradle test ktlintCheck` → **`gradle check`**;报告工件步骤不变。
- `docs/agent/testing.md` 补门禁落点;`docs/testing/manual-test-cases.md` 立 §YPJ-336。

**实测数字**(main @ d7f5f8eb,`gradle :api:test :api:jacocoTestReport` / `:domain:...`):

| 口径 | 覆盖 | 用例 |
|---|---|---|
| api 全量单测 | — | **821 例 / 0 失败 / 0 跳过**(167 个结果 XML) |
| api 业务类(LINE) | **99.16%**(4619/4658,166 类) | — |
| api 业务类(BRANCH) | **83.83%**(2961/3532),只报告不设阈值 | — |
| domain matching(LINE) | **52/52 = 100%** | 15 例(domain 模块) |
| domain matching(BRANCH) | 33/34 | — |

**红探针(实证)**:临时改名删掉 `MetricsServiceFlowTest` → `gradle :api:check` 红,消息 `lines covered ratio is 0.92, minimum 0.95`;恢复后绿。

**实现坑(留给后来者)**:

1. `element = BUNDLE` 下 rule 的 `includes` **静默失效**(聚合计数器被清空,规则永远跳过)→ 范围过滤必须走 `classDirectories`;`sourceSets`/`check` 在根脚本 `subprojects` 内需 `afterEvaluate`。
2. 本地复测覆盖率前先删 `api/build/jacoco/test.exec`(默认 append,旧数据会掩盖删测试);删过测试类还要连 `build/classes/kotlin/test/<包>` 一起删。
3. 违规消息只报聚合 ratio,定位漏分支须拿 exec 出 XML 按 `(sourcefile,line)` 对齐。

**顺带产出**:单测 729 → 821;基础设施(AdminGuard / JwtAuthFilter / GithubWebhookController / GlobalExceptionHandler / ProjectGuard / JwtService / AccessLogFilter / S3ObjectStorage / 配置类)从零补到全分支;剩余未覆盖分支清单与补法见 `docs/planning/2026-12-02-单测集成归属与漏分支盘点.md` §七/§八。**遗留**:Controller 33 类仅 nightly 集成覆盖(CI 结构性缺口)、业务类 BRANCH 未设阈值,**均未决**,见盘点 §八「需要拍板」。
