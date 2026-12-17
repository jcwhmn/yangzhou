# Spec 0207 — YPJ-333 后端单测补齐 A:metrics / ExcelExport / github

> 票:YPJ-333(task,2d,V33),父票 YPJ-318(S2)。来源:spec 0205 策略 + YPJ-332 基线盘点(缺口 metrics 290 / github 287 / ExcelExport 56,合计约 630 行)。
> **只加测试**,唯一生产改动 = GithubAdapter 的 HttpClient 注入缝(2 行,见 ②)。
> 强制依据:测试基线 `docs/planning/2026-12-02-YPJ-332-覆盖率基线.md`;规则 skill `.agents/skills/backend-testing/SKILL.md`。

## ① 需求(范围/非目标)

### 现状(YPJ-332 实测)

| 类 | LINE | 未覆盖 |
|---|---|---|
| `metrics/MetricsService` | 0/290 | 10 个端点方法全零覆盖(仅纯函数 `MetricsMathTest` 覆盖 helper) |
| `github/GithubAdapter` | 0/80 | 解析 + HTTP 全零(HTTP 走 `java.net.http`,`private val http` 不可注入) |
| `github/GithubConfigService` | 0/66 | 全零 |
| `github/GithubBranchService` | 0/63 | 全零 |
| `github/GithubSyncService` | 70/111 | `syncRepo` 主体 −33、`eventForState` −5 |
| `github/GithubCommitService` | 53/90 | `snapshotForItem` −15、`fetchPrCommits` −8、`upsertSnapshot` −9 |
| `project/ExcelExportService` | 0/56 | 全零 |

### 目标

1. 上表 7 个类的 **LINE ≥95%**(单测口径,`gradle test` 后 jacoco 报告)
2. 全部落 `api/src/test`,mockk 注入,不碰 DB / 网络 / Spring;每个新类可单跑
3. `gradle test` 全绿(不回归既有 565 例)

### 非目标

- 不写/不改集成测试;不动 `GithubWebhookController`(归集成)
- 不改业务行为(唯一例外见 ② 的 HttpClient 缝)
- 不为 `MetricsController` / `GithubConfigController` 等 Controller 写单测(归集成)

## ② 详细设计

### 生产改动(唯一一处,2 行)

```kotlin
@Component
class GithubAdapter(
    private val mapper: ObjectMapper,
    private val http: HttpClient,     // ← 由构造注入;生产走下方次构造
) : VcsGateway {
    @Autowired constructor(mapper: ObjectMapper) : this(mapper, HttpClient.newHttpClient())
```

理由:Adapter 的 80 行里 60 行是 HTTP 收发,`private val http = HttpClient.newHttpClient()` 使这些行**物理不可测**。
只加构造注入、不改任何请求逻辑,可逆、无契约影响。**否决备选**:①抽出 `HttpTransport` 接口(多一层抽象,收益相同);②起本地 HttpServer(违反「不碰网络」);③只测解析(达不到 95% 验收)。

### 测试文件清单(9 新 + 2 补)

| 文件 | 覆盖对象 | 要点 |
|---|---|---|
| `metrics/MetricsServiceWorkloadTest.kt` | `workload` + `requireProject` | 状态/负责人(含未指派)/类型分组;类型定义缺失回退 key;未知项目 404 |
| `metrics/MetricsServiceFlowTest.kt` | `throughput` / `flowTimes` / `reopenRate` / `window` | 日/周分桶;非 final→final 首达;重开计数;窗口校验(非法 bucket、from≥to、>365 天、非法 Instant) |
| `metrics/MetricsServiceSnapshotTest.kt` | `cfd` / `aging` | 逐日状态重放(首条 history 前不计);WIP 停留天数排序 + queueWidth |
| `metrics/MetricsServiceSprintTest.kt` | `burndown` / `burnup` / `scopeChange` / `velocity` / `sprintData` | 缺起止日期 400;sprint 不存在 404;episode 覆盖回放;velocity 只取有起止的组 |
| `project/ExcelExportServiceTest.kt` | `export` | 真 POI 工作簿 → 读回断言:sheet1 树序行/负责人空值/超期中文;sheet2 计时中「(计时中)」与 minutes 优先 |
| `github/GithubConfigServiceTest.kt` | 全文 | token 尾 4 位 hint / 空 token 400 / repo 格式与重复 409 / 删他人 repo 404 / 规则槽位补齐四事件 / 未知事件与跨项目状态 400 |
| `github/GithubBranchServiceTest.kt` | 全文 | 建分支 422→409、404→400、其他 400;链接+活动+applyEvent 副作用;`attach` 五条拒绝路径 + createdAt 校正 |
| `github/GithubAdapterTest.kt` | 全文 | 假 HttpClient:200 解析 / ≥300 抛 `VcsApiException` / 404 归一空表 / `createBranch` POST 体;`toRepoPr` 三态;`parseCommit` author 回退 |
| `github/GithubSyncServiceUnitTest.kt`(补) | `syncRepo` / `eventForState` | 分支已入册跳过;PR 行状态扇出;PR 新行 head 多票扇出 + head 键回退;作者自动指派 + 不在池跳过 |
| `github/GithubCommitServiceUnitTest.kt`(补) | `snapshotForItem` / `fetchPrCommits` / `upsertSnapshot` | PR 路径取提交;快照 upsert 与空表不写 |

### 夹具约定

- `Clock.fixed(...)` 钉死时刻(时间敏感断言必须确定,skill 硬规则)
- 行 DTO 用小工厂函数(`row(from, to, at)` 同 `MetricsMathTest` 既有写法),避免 12 参字面量散落
- `save` 用 `firstArg()` 或 `slot()` 取实体断言(P0 坑:泛型擦除)
- 断言用 kotlin.test(`assertEquals` / `assertFailsWith` / `assertTrue`)

### 顺序(三个验证绿点,分三次 commit)

1. **metrics**(4 文件)→ `gradle :api:test --tests "yangzhou.api.business.metrics.*"` + jacoco 复算 MetricsService
2. **ExcelExport**(1 文件)→ 同上复算
3. **github**(4 文件 + 2 补)→ 同上复算;最后 `gradle test` 全量绿

## ③ 手工测试用例(后端票,落档 `docs/testing/manual-test-cases.md` §YPJ-333)

- [ ] M-333-1 `cd backend && gradle test` 全绿,api 用例数由 524 上升
- [ ] M-333-2 报告复算:`MetricsService` / `ExcelExportService` / `GithubAdapter` / `GithubConfigService` / `GithubBranchService` / `GithubSyncService` / `GithubCommitService` 七类 LINE ≥95%
- [ ] M-333-3 单类可单跑:`gradle :api:test --tests "yangzhou.api.business.metrics.MetricsServiceWorkloadTest"` 绿
- [ ] M-333-4 无外部依赖:断网/无 Docker 环境跑 `gradle test` 仍绿(不碰 DB/网络/Spring)
- [ ] M-333-5 `gradle ktlintFormat` 后工作树无变更

## 验收(票面)

- [ ] 三切片业务逻辑类 LINE ≥95%(jacoco 报告)
- [ ] 新增用例可单跑
- [ ] `gradle test` 全绿