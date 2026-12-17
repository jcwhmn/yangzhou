# Spec 0206 — YPJ-332 jacoco 接入 + 覆盖率基线盘点(报告态)

> 票:YPJ-332(task,0.5d,V33),父票 YPJ-318(S1)。来源:spec 0205 §② 子票清单。
> **报告态票**:只建立量能力,**不设任何阈值门禁**(硬门禁由 S5/YPJ-336 落);不改测试代码、不动 integrationTest。

## ① 需求(范围/非目标)

### 现状(2026-12-02)

- 4 模块(domain / api / persistence / cli)均未接覆盖率插件;`backend/build.gradle.kts` 只 `subprojects { apply ktlint }`。
- api 双轨:`tasks.test`(单元,CI 跑)与自定义 `integrationTest`(本地/ nightly)。
- persistence 模块**无测试源集**(jacoco 报告为空,属预期)。
- 沙箱已实测 jacoco 0.8.14 在 Gradle 9.6.1 + Kotlin 2.3.0 + JDK 25 下工作正常(本次基线数字即由此产出)。

### 目标

1. 4 模块统一接 jacoco 0.8.14;执行 `test` 后自动产出 XML + HTML 报告(报告生成挂在 test 之后,无需额外命令)。
2. CI `backend.yml` 上传 jacoco 报告工件(失败也上传,便于诊断)。
3. `docs/planning/2026-12-02-YPJ-332-覆盖率基线.md` 落盘点表:按切片列 LINE/BRANCH 覆盖与缺口行数,数字与 spec 0205 §① 一致。

### 非目标

- 不设 `jacocoTestCoverageVerification` 阈值(S5)。
- 不给 `integrationTest` 挂 jacoco(单测口径;集成不计入覆盖率)。
- 不改任何测试代码、不改业务代码。

## ② 详细设计

### 文件清单(2 改 + 1 新)

```text
backend/build.gradle.kts
+  plugins: id("jacoco") version ... apply false   # 版本随 Gradle 内置,不需显式版本
+  subprojects {
+      apply(plugin = "jacoco")
+      jacoco { toolVersion = "0.8.14" }
+      tasks.withType<Test>().configureEach { finalizedBy(tasks.named("jacocoTestReport")) }
+      tasks.withType<JacocoReport>().configureEach {
+          reports { xml.required.set(true); html.required.set(true) }
+      }
+   }

.github/workflows/backend.yml
+  - uses: actions/upload-artifact@v4   (if: always())
+    with: path: backend/*/build/reports/jacoco/test   # HTML+xml 一并

docs/planning/2026-12-02-YPJ-332-覆盖率基线.md   (新,盘点表)
```

- `finalizedBy` 而非 `dependsOn`:报告挂在 test 之后,test 失败也出报告(诊断需要)。已实测:故意失败的临时用例 → BUILD FAILED,`jacocoTestReport` 仍执行并产出 XML。
- 挂在 `tasks.withType<Test>().configureEach { if (name == "test") ... }`:**实测两坑**——①`tasks.named("test")` 在 root 的 `subprojects {}` 里会因 api 子项目脚本后跑而报 `Task with name 'test' not found`;②api 的 `integrationTest` 同为 `Test` 类型,必须按名称过滤否则一并挂报告。
- Gradle 9.6.1 内置 jacoco 插件,**不能**在 `plugins {}` 写 `jacoco apply false`(核心插件,实测报 `no-op` 错);子项目直接 `apply(plugin = "jacoco")`。
- `jacoco { toolVersion = "0.8.14" }` 显式钉死(Kotlin 2.3 行号映射需 0.8.13+)。
- **persistence 实测例外**:无测试源集 → `test` NO-SOURCE → `jacocoTestReport` SKIPPED、无报告目录。插件生效,将来加测试即自动出报告。
- configuration cache 已开(`gradle.properties`):jacoco 插件与 `finalizedBy` 均兼容,已实测配置缓存命中。

### 否决备选

- **kover**:Kotlin 版本耦合紧、本仓零既有配置、收益不抵迁移风险(spec 0205 已定 jacoco)。
- **只在 api 模块接**:domain 引擎已 100%、cli 26 例,漏掉就无法回答「整体覆盖率」;统一 4 模块成本相同。
- **CI 里跑 `jacocoTestReport` 单独任务**:`gradle test ktlintCheck` 已够;`finalizedBy` 免多一条命令、免忘跑。

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-332)

- [ ] M-332-1 `cd backend && gradle test` 跑完,`api/build/reports/jacoco/test/html/index.html` 与 `.xml` 存在且可打开。
- [ ] M-332-2 4 模块报告齐:domain / api / cli 有数据;persistence `test` NO-SOURCE → 报告 SKIPPED(预期,无测试源集)
- [ ] M-332-3 故意让一个单测失败 → 报告仍产出(诊断能力)。
- [ ] M-332-4 CI 跑一次 PR,`jacoco-reports` 工件可下载,含 XML+HTML。
- [ ] M-332-5 盘点表数字与报告一致(抽 api/business LINE 一处对账)。

## 验收(票面)

- [ ] `gradle test` 跑完即出 jacoco XML,本地可开 HTML
- [ ] CI 能下载报告工件
- [ ] 盘点表数字与 spec 0205 §现状对得上