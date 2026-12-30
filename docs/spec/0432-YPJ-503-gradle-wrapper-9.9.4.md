# 0432 — YPJ-503 依赖升级阶段 1/3:Gradle wrapper 9.6.1 → 9.9.4(spec)

> 状态:已立待实现 · 票:YPJ-503(V42 插队缓冲区)· 类型:依赖升级(构建工具)
> 关联:YPJ-486(依赖升级研判)、YPJ-504(阶段 2/3 Kotlin 2.3.0 → 2.5.0)、YPJ-505(阶段 3/3 Spring Boot 4.2 批次)、spec 0088(ktlint 工具链接入)、spec 0206(jacoco 基线)、spec 0210/0246(覆盖率门禁)

## 需求

### 目的

dependabot 组 PR #450(YPJ-486 研判:436 重建版)把 gradle 9.9.4 + Kotlin 2.5 + Spring Boot 4.2 + Jackson 3.3 + jjwt 0.13 等 14 项一次性升级,`./gradlew build` 直接崩:`org.jetbrains.kotlin.buildtools.api.KotlinToolchains: Provider KotlinToolchainsImpl could not be instantiated`(CI + 本地双复现)。三层硬耦合必须拆阶段,每阶段独立可验证、独立可回退。

本阶段只解决**最底层**那一层:**Gradle 自身**。Kotlin 2.5 在 Gradle 9.6.1 上根本起不来(同上异常),所以 Gradle 必须先走。

### 范围(只此)

| 文件 | 改动 |
|---|---|
| `backend/gradle/wrapper/gradle-wrapper.properties` | `distributionUrl` 中 `gradle-9.6.1-bin.zip` → `gradle-9.9.4-bin.zip`,其余键(`networkTimeout=10000`、`retries=0`、`retryBackOffMs=500`、`validateDistributionUrl=true`、`zipStore*`)保持原样 |
| `backend/gradle/wrapper/gradle-wrapper.jar` | 由 wrapper 任务写入的新 jar(二进制,不可手改) |
| `backend/gradlew`、`backend/gradlew.bat` | wrapper 任务会一并重写脚本;若与旧版逐字节相同则不产生 diff,若不同则随本 commit 一并提交(不手改) |

生成方式(唯一合法路径,禁用手改 properties):

```bash
cd backend
./gradlew wrapper --gradle-version 9.9.4 --distribution-type bin   # 第一遍:旧 gradle 写 properties
./gradlew wrapper --gradle-version 9.9.4 --distribution-type bin   # 第二遍:新 gradle 写 jar + 脚本(Gradle 官方口径,跑两遍)
```

### 非目标(本阶段一律不动)

- **不升 Kotlin**(仍 2.3.0)、**不升 Spring Boot**(仍 4.0.10)、**不升 Jackson / jjwt / mockk / testcontainers / awssdk**、不升 ktlint 插件(仍 15.0.0)——全部留给 YPJ-504 / YPJ-505。
- **不修 Gradle 9.x 报出的 deprecation 警告**(多为 Gradle 10 才移除),只**计数并记录**,供阶段 3 参考。
- **不改 CI 调用方式**(见「观察项 ①」)、不改 `gradle.properties` 任何开关、不动 `backend/*/build.gradle.kts` 逻辑。
- 不做 Gradle 9.6 → 9.9 的重构(如把 `afterEvaluate` 改成 lazy 配置)。

## 术语

- **wrapper 三件**:`gradle-wrapper.properties`(版本与下载策略)+ `gradle-wrapper.jar`(引导器)+ `gradlew`/`gradlew.bat`(脚本)。版本真相源只有 properties 里的 `distributionUrl`。
- **stability 档**:Gradle 稳定版的 deprecation 只在下一个 major 移除;9.9.x 的警告不阻塞本阶段绿。
- **反向探针**:用 grep 证明本阶段**没有**顺手改动别的依赖(见 §手工测试用例 M4)。
- **configuration cache**:`backend/gradle.properties` 里 `org.gradle.configuration-cache=true`,全局开启;跨 minor 升级的 CC 行为变化是本阶段最可能的新红点。

## 现状基线(2026 立 spec 时实测,main + 本票分支同内容)

| 项 | 实测值 | 来源 |
|---|---|---|
| wrapper 版本 | `gradle-9.6.1-bin.zip` | `backend/gradle/wrapper/gradle-wrapper.properties:3` |
| 仓库内 wrapper 副本数 | 1(`backend/` 独一份,web 不涉及) | `find . -name gradle-wrapper.properties` |
| 插件版本 | Kotlin 2.3.0 / Boot 4.0.10 / dependency-management 1.1.7 / ktlint 15.0.0 | `backend/build.gradle.kts:2-7` |
| Gradle 开关 | caching + parallel + **configuration-cache 全开** | `backend/gradle.properties` |
| 本地 JDK | 25.0.2 LTS | `java -version` |
| jacoco | 0.8.14(依赖 Kotlin 2.3 行号映射) | `backend/build.gradle.kts:16` |
| 票面提到的弃用点 | `backend/api/build.gradle.kts:34/37/93` 的 `getting/registering` 委托 —— **今日 HEAD 已不成立**:该文件 88/91 行是 `val integrationTestImplementation by configurations.getting`(稳定 API,非弃用),34/37 行是 `processResources`/`filesMatching`。结论:**弃用基线不能照抄票面,必须构建时实测**(见 M3) | `grep -rn "by getting\|by registering" backend --include=*.kts` |

## 详细设计(代码级修改计划)

### ① 生成与提交

1. 在 `backend/` 跑上述两遍 wrapper 任务(第一遍必然下载 9.9.4 分发,网络耗时算进预估)。
2. `git status` 只允许出现 wrapper 目录下 4 个文件;出现任何 `.kts` / `gradle.properties` diff → 立即还原,说明操作走偏。
3. 单 commit,消息带票号:`YPJ-503: gradle wrapper 9.6.1 → 9.9.4(依赖升级阶段 1/3)`。

### ② 验证顺序(先便宜后昂贵)

`./gradlew build`(含 `check` = test + ktlintCheck + jacoco 门禁)→ `./gradlew integrationTest`(需 Docker,CI 不跑,纪律要求本地全绿)→ `:api:bootRun --spring.profiles.active=test` 起得来 → e2e CI 绿。前一步红即停,先诊断再动下一步(见 `docs/agent/troubleshooting.md`)。

### ③ CC / 弃用处理口径

- `build` 若报 configuration cache 错误:先 `--no-configuration-cache` 复跑确认归因,**但不得把 `--no-configuration-cache` 当修复**(开关是仓库承诺态,CI 与本地都靠它);真红则停在本阶段,带日志回票面讨论。
- 弃用警告一律**只记录不修**:构建日志里计数,把「数量 + 前 5 条特征」写进票面 comment / 完工 As-built 节,供 YPJ-505 参考。
- 若出现的是 **Gradle 10 才会移除** 的常规弃用:接受;若出现 **9.9.4 已移除** 的 API(真红),按 ③ 停手上报,不临时改构建脚本绕。

### 否决的备选

| 备选 | 否决理由 |
|---|---|
| 手改 `distributionUrl` 一行(不跑 wrapper 任务) | jar 与 properties 版本错配,Gradle 官方明确不支持;jar 里校验/分发逻辑会与新版 properties 打架,后续 `./gradlew wrapper` 也会把 jar 换掉,等于留了个半升级态 |
| 用 `--distribution-type all` | 仓库现役是 `bin`,改 all 只为源码提示,会把分发体积翻几倍、拖慢 CI 冷缓存,本阶段无收益 |
| 一次把 9.9.4 与 Gradle 10 移除项一起修 | 违反「一阶段一变更」:弃用修复与新版本行为变化混在一起,红了无法二分 |
| 借本阶段把 CI 从 `gradle` 改走 `./gradlew` | 属 CI 契约变更(见观察项 ①),与依赖升级不同风险面,单独出票 |

## 真值表(分支 × 结果)

| # | 分支 | 判定 | 处置 |
|---|---|---|---|
| G1 | `build` 绿(ktlint + 覆盖率门禁全过) | 本阶段主门通过 | 继续 G2 |
| G2 | `integrationTest` 全绿(547+ 条,需 Docker) | 通过 | 继续 G3 |
| G3 | `:api:bootRun --spring.profiles.active=test` 起得来(端口 8082 被占则用 8099,不碰 dev/prod 端口) | 通过 | 继续 G4 |
| G4 | e2e CI 绿 | 通过 | commit → push → 回读 sha → move QA |
| G5 | `build` 红,报 `KotlinToolchainsImpl could not be instantiated` 类异常 | **不该出现**(本阶段未动 Kotlin;B 面探针未过也会这样) | 停手:先跑 M4 反向探针确认没夹带 Kotlin/Boot 改动,再上报 |
| G6 | `build` 红,CC 相关(serialization / unsupported task type) | 新版本 CC 行为变化 | 按 §详细设计③ 归因,不关闭 CC;真红则停手上报 |
| G7 | `build` 红,插件不兼容(ktlint 15.0.0 / jacoco 0.8.14 拒绝新 Gradle) | 跨层耦合,本阶段无法独立收口 | 停手上报:考虑在本阶段把该单插件跟进(需先问),否则退回 9.6.1 |
| G8 | 仅 deprecation 警告,无错误 | 预期形态 | 计数记录(M3),照常推进 |
| G9 | 回滚(后续阶段发现是 Gradle 这层的问题) | `git revert` 本 commit 即回到 9.6.1 | 因为未动任何 `.kts`/依赖,回滚面 = wrapper 三件,无迁移、无数据、无 API 影响 |

## 手工测试用例(供 QA / manual test 阶段执行)

> 全部在本地,不需要浏览器;自动化部分归 CI(e2e/api.http 不在本票验证清单内)。

**M1 — 版本落地**

```bash
cd backend && ./gradlew --version
# 期望:Gradle 9.9.4;Launcher JVM 25.x;Kotlin 行显示仓库 Kotlin 版本(2.3.0)
```

**M2 — 全量构建**

```bash
cd backend && ./gradlew build --console=plain
# 期望:BUILD SUCCESSFUL;含 ktlintCheck(无格式错)与 jacocoTestCoverageVerification(LINE ≥95% 等门禁全过)
```

**M3 — 弃用计数(只记不修)**

```bash
cd backend && ./gradlew clean build --console=plain --warning-mode all > /tmp/g9494-build.log 2>&1
grep -ci "deprecat" /tmp/g9494-build.log
grep -i "deprecat" /tmp/g9494-build.log | head -5
```

期望:输出一个数字 + 最多 5 行样例;数字与样例抄进票面 comment,并与 9.6.1 下的同口径计数对比(升级前后各跑一次)。

**M4 — 反向探针(证明没夹带)**

```bash
cd D:/code/yangzhou-wt-503
grep -n 'kotlin("jvm") version' backend/build.gradle.kts        # 期望仍 2.3.0
grep -n 'org.springframework.boot") version' backend/build.gradle.kts  # 期望仍 4.0.10
git diff --stat main -- backend/build.gradle.kts backend/*/build.gradle.kts backend/gradle.properties
# 期望:空输出
git diff --stat main -- backend/gradle gradle* 
# 期望:只 gradle-wrapper.properties / gradle-wrapper.jar(脚本若无 diff 则不出现)
```

**M5 — 集成测试**

```bash
cd backend && ./gradlew integrationTest --console=plain
# 前置:Docker 在跑(testcontainers);期望全绿,含 Flyway 迁移与 Jackson 序列化路径
```

**M6 — 后端起得来**

```bash
cd backend && ./gradlew :api:bootRun --args='--spring.profiles.active=test' --console=plain
# 期望:8082 起(被占则改 8099);/actuator/health 返回 UP;Ctrl-C 退出。禁碰 3000/8080(prod)与 3001/8081(dev)
```

## 验收标准

即票面验收标准,不新增:

1. `./gradlew build` 绿(含 ktlintCheck + 覆盖率门禁);
2. 本地 `./gradlew integrationTest` 全绿(547+ 条);
3. `bootRun --spring.profiles.active=test` 能起;
4. e2e CI 绿;
5. Gradle 9.9.4 引入的 deprecation 数量已记录(供阶段 3);
6. Kotlin 仍 2.3.0(反向探针 M4)。

## 观察项(记录,本阶段不处理)

- **① CI 用的是环境里的 `gradle`,不是仓库 wrapper**:`unit.yml` 跑 `gradle check`、`nightly.yml` 跑 `gradle build`、`e2e.yml` 跑 `./gradlew :api:bootRun`(仅此一条用 wrapper)。这意味着本阶段 wrapper 升级**不会自动改变 CI 的 gradle 版本**——CI 绿仍要拿,但它不构成本阶段风险的验证,真正验证靠本地 M2/M5。是否统一到 wrapper 属独立决策,单独出票。
- **② `integrationTest` 从未进 CI**(YPJ-486 研判的最大发现):531+ 条集成测试在 PR 阶段永久空跑,而依赖升级最可能炸的正是 DB/Flyway/Jackson 运行时。本阶段靠本地纪律兜住,是否挂 nightly 另行决策。
- **③ `retries=0`**:Gradle 9.9 支持分发下载重试,当前显式关掉。保持原样,不在本阶段调。

## 开放决策清单

- **D1(需过目)** 本阶段允许的最大「顺手范围」= 仅 wrapper 四件;若构建红是由 ktlint 15.0.0 / jacoco 0.8.14 不兼容所致(G7),是「在本阶段升该单插件」还是「退回 9.6.1 另出票」——建议先退回并出票(保持阶段纯粹),等用户拍板。
- **D2(需过目)** 弃用计数的对比口径:是否要求升级前后「同命令、同 clean 构建」两次计数(M3 已按此写),否则数字不可比。
- **D3(不阻塞)** 阶段 2(YPJ-504)依赖本阶段合入;本阶段 move QA 后是否立即唤醒 504,由用户按 sprint 决定。