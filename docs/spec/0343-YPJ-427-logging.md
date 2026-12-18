# Spec 0343 — YPJ-427 日志:11 条 warn 补异常栈 + logback-spring.xml + dev/test 放宽

> 来源:YPJ-427(2026-12-10 用户拍板立票);调研文档 `D:\obsidian\projects\yangzhou\后端日志与可观测性调研.md`(2026-12-05)。
> **本票显式变更仓库宪法**(AGENTS.md「不加 MDC/自定义 logback 除非新决策」)—— 本票即该新决策(见 §3.5)。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无端点变化;仅日志输出内容与落盘位置变化 |
| 数据面 | 零迁移、零 schema;新增 `logs/` 目录(prod) |
| 可观测面 | 异常栈可见;每行带 `类名:行号` 与线程;dev/test SQL 可见 |
| 回退 | 删 `logback-spring.xml` 即回 Spring Boot 默认(纯控制台);yml 级别回退同理 |

## 1. 需求

1. 11 处 `.onFailure { log.warn("… cause={}", e.message) }` → 把异常对象作**最后参数**传入,SLF4J 自动打栈,保留原 message 的业务上下文。
2. 新增 `backend/api/src/main/resources/logback-spring.xml`:`pattern` 含 `%logger{0}:%L` 与 `[%thread]`;prod/default 落滚动文件(`logs/`,50MB × 14 天,总量 ≤1GB),dev/test 控制台。
3. `application-dev.yml`、`application-test.yml` 放宽:`yangzhou.api.access=DEBUG`、`org.springframework.jdbc.core=DEBUG`、`org.springframework.data.jdbc.jdbc=DEBUG`、`org.springframework.security.web=DEBUG`、`yangzhou=DEBUG`;**prod 不放宽**(SQL 参数明文绕过脱敏)。
4. 同步 `AGENTS.md` 日志条款 + `docs/agent/environment.md` 新增「日志在哪看」。

### 非目标

- 不做结构化日志(JSON)、不做 MDC/traceId(= YPJ-428)、不做指标(= YPJ-430/431)。
- 不改现有 `AccessLogFilter` 的字段与格式(其盘点归 YPJ-154)。

## 2. 现状实锤(改前)

| 项 | 现状 |
|---|---|
| `logback-spring.xml` | **不存在**(`ls backend/api/src/main/resources/` 无该文件) |
| 日志配置 | 仅 `application.yml` 的 `logging.level.yangzhou.api.access: INFO` |
| 异常栈 | 11 处 `log.warn("… cause={}", e.message)` —— 只记 message,**NPE 时 message 为 null,一行字都留不下** |
| 级别 | dev/test 无放宽配置(`application-test.yml` 只有 datasource 与 jwt) |
| 宪法条款 | AGENTS.md §代码与契约:「日志默认 SLF4J/Logback,YAML 配级别,**不加 MDC/关联 ID/自定义 logback 除非新决策**」 |

11 处清单(`rg -n 'onFailure \{ log.warn' backend/api/src/main/kotlin`):

`GithubSyncService`(分支/PR 同步)、`GithubApiClient`(HTTP 调用)、`PatTokenService`/`PatResolver`(令牌解密)、`WorkTimeScheduler`(工时重算)、`CsvImportService`(导入)、`AttachmentService`(S3 存储)、其余按 rg 实际结果补全。**实施时以 rg 一网打尽为准,不按此处估数**(票面 11 条来自调研时点,期间可能增减)。

## 3. 详细设计

### 3.1 异常传递(11 处 → 统一形状)

```diff
-.onFailure { e -> log.warn("GitHub 分支同步失败 ref={} cause={}", ref, e.message) }
+.onFailure { e -> log.warn("GitHub 分支同步失败 ref={}", ref, e) }
```

规则:业务上下文留在 message 的 `{}` 占位;异常对象永远是**最后一个参数**,且不加占位符(SLF4J 会打 `{}` 占位但补栈)。

### 3.2 `logback-spring.xml`(控制台 + 文件双 appender)

```xml
<springProfile name="dev,test">  控制台,pattern 同 prod
<springProfile name="!dev &amp; !test">  控制台 + 滚动文件
  <rollingPolicy>SizeAndTimeBasedRollingPolicy: logs/yangzhou.%d{yyyy-MM-dd}.%i.log.gz,
    maxFileSize 50MB, maxHistory 14, totalSizeCap 1GB
```

pattern:`%d{HH:mm:ss.SSS} %-5level [%thread] %logger{0}:%L - %msg%n`
—— `%logger{0}` = 类简名,`%L` = 行号(**仅 dev/test**;prod 用 `%logger{0}` 无行号,见 §7 D2)。

### 3.3 dev/test 级别放宽

```yaml
# application-dev.yml / application-test.yml
logging:
  level:
    yangzhou.api.access: DEBUG
    yangzhou: DEBUG
    org.springframework.jdbc.core: DEBUG
    org.springframework.data.jdbc.jdbc: DEBUG
    org.springframework.security.web: DEBUG
```

**prod 不放宽**:SQL DEBUG 会把参数原文打进日志,绕过既有脱敏口径。

### 3.4 文档同步

- AGENTS.md §代码与契约 日志条 → 「SLF4J/Logback;`logback-spring.xml` 允许(本票新决策);MDC/traceId 归 YPJ-428」。
- `docs/agent/environment.md` 新增「日志在哪看」:dev/test 控制台 + `docker logs yz-*-api-1`;prod 另见 `logs/`(`app-infra.ps1` 挂卷路径)。

### 3.5 宪法变更(显要标注)

**架构破坏:本票解除 AGENTS.md「不加自定义 logback」的约束**——理由是当前 prod 只有控制台、容器重建即丢日志,排障无法回溯(调研文档 §5 结论)。变更范围仅限 logback 配置文件与日志级别,不引入 MDC/关联 ID(那是 428)。

## 4. 分支真值表

| 场景 | 改后行为 |
|---|---|
| GitHub 同步失败(dev) | 一行 WARN 带业务上下文 + 完整异常栈,栈首行指向出错类与方法行号 |
| 同一失败(prod) | 同上(无行号),并落 `logs/yangzhou.<date>.0.log` |
| 容器重建(prod) | `logs/` 若挂卷则日志留存;未挂卷则随容器丢(部署侧职责,见 §7 D1) |
| dev/test 调 API | 可见 SQL 与绑定参数、401 拒因 |
| prod 调 API | 无 SQL DEBUG |

## 5. 验收标准 / 测试

- `gradle build` + `integrationTest` 绿;`bootRun` 能启动(两份 profile 各启一次:test 与 default)。
- **`LoggingFailFastUnitTest`(或集成)**:断言 11 处 warn 调用点均把异常作最后参数(`rg` 守卫式单测:扫描源码文件断言不存在 `e.message` 作末参的模式)——机械门,防回归。
- 人为制造一次 GitHub 快照失败(假 PAT),日志栈首行指向 `GithubApiClient`/`GithubSyncService` 的行号。
- test 容器日志形如 `… WARN [http-nio-8082-exec-1] GithubSyncService:72 …`。
- test 容器启动后可见 SQL 语句与绑定参数;prod profile 不输出 SQL DEBUG。

## 6. 手工测试用例(供 QA/manual)

- [ ] dev/test 打一次 API,容器日志每行含 `类简名:行号` 与 `[线程]`
- [ ] 制造 GitHub 同步失败(错误 PAT),日志出现完整堆栈(多行 `at …`)
- [ ] test 环境日志可见 SQL 与参数;prod 环境日志无 SQL DEBUG
- [ ] prod 容器内 `logs/` 出现滚动文件(若 D1 拍板落文件)

## 7. 开放决策清单(需用户拍板)

| # | 问题 | 候选 | 建议 |
|---|---|---|---|
| **D1** | prod 是否落文件 | ①落 `logs/`(compose 挂卷)②只控制台 ③两者都要 | **①**——容器重建不丢日志是唯一理由;挂卷由部署侧做,本票只配 appender |
| **D2** | prod 是否保留 `%L` 行号 | ①保留 ②prod 关闭(仅 dev/test) | **①保留**——行号是排障第一需求,成本可忽略;若担心暴露源码结构,可改 ② |
| **D3** | warn 补栈后是否降级部分为 `log.debug` | ①保持 WARN ②按「可自愈」区分降级 | **①保持**——本票只补栈不改级别,分级属 154 盘点范畴 |

## 8. As-built

(编码后补)