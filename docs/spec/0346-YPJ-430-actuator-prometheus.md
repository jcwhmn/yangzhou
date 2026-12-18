# Spec 0346 — YPJ-430 后端接入 Actuator + Prometheus 指标端点

> 来源:YPJ-430(2026-12-10 用户拍板立票);调研文档 `D:\obsidian\projects\yangzhou\后端日志与可观测性调研.md`(2026-12-05)。
> 端口与「不经 JWT / 只绑回环」口径**不在本 spec 新开**:全部沿用 spec 0342 §4.6(2026-12-19 用户拍板端口表)。本 spec 只补 0342 没写死的两处实施细节(§3.2 容器内绑定地址、§3.5 集成测试端口冲突)。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | **新增** `GET /actuator/health|info|prometheus`,在**独立端口** 9090(prod)/9091(dev)/9092(test);业务端口 8080/8081/8082 上 `/actuator/*` 仍 404(管理端口不同 ⇒ 业务上下文无该路由) |
| 数据面 | 零迁移、零 schema、零业务代码改动(指标由 Micrometer 自动埋) |
| 契约面 | **不加 JWT**:管理端口走独立子上下文,不挂 `SecurityFilterChain`(§3.3 有集成测试守) |
| 回退 | 删两项依赖 + `management.*` 配置即回现状,零数据残留 |
| 文档 | `docs/agent/environment.md` 在 427 建的「日志在哪看」节内追加指标行(0342 §4.6 P4:427 建节,430/431 只追加) |

## 1. 需求

1. `backend/api/build.gradle.kts` 加 `spring-boot-starter-actuator` + `io.micrometer:micrometer-registry-prometheus`(版本走 Boot BOM)。
2. `application.yml`(default=prod)/ `application-dev.yml` / `application-test.yml` 分别定管理端口 9090 / 9091 / 9092,暴露 `health,info,prometheus`。
3. 三份 compose 的 api 服务加 `"127.0.0.1:909X:909X"` 映射(票面验收项 3:不许写成 `909X:909X`)。
4. `script/app-infra.ps1` 把三个管理端口纳入占用预检,`up` 后打印指标地址。
5. `docs/agent/environment.md` 追加:三端口、「怎么看指标」、`gradle bootRun` 时按 profile 落在哪。

### 非目标

- **不做** `GithubSyncService` 的 `yangzhou.github.sync{result}` 计数器(票面标「可选」):零代码已拿 `http_server_requests`/`hikaricp`/`jvm`,计数器要新写业务代码 + 测试,收益只在「轮询成功率」一格,**留给真需要时另立票**。
- 不做告警规则、不做 Grafana(→ YPJ-431,spec 0347)、不做日志(427/428/154)。
- 不改 `SecurityConfig`(`permitAllPaths` 一行不加,理由见 §3.3)。
- actuator 不带 JWT,也**不做** IP 白名单/基本认证(Token):入口已由宿主回环绑定兜住(§3.2 进/退路)。

## 2. 现状实锤(改前,2026-12-19 读码)

| 项 | 现状 |
|---|---|
| 依赖 | `backend/api/build.gradle.kts` 无 actuator、无 micrometer(spec 0342 §3.3 已核,本次复核仍无) |
| yml | 三个 profile 均无 `management.*` 键 |
| 业务端口 | `application.yml` 无 `server.port`(靠 env/默认 8080);dev/test compose 映射 8081/8082 |
| 安全 | `SecurityConfig` `anyRequest().authenticated()`;`/actuator/**` 不在 `permitAllPaths` |
| compose | 三个文件各一个 api 服务,无 909X 映射;`extra_hosts: host.docker.internal:host-gateway` 已就位(431 抓取要用) |

## 3. 详细设计

### 3.1 依赖与暴露面

```kotlin
implementation("org.springframework.boot:spring-boot-starter-actuator")
runtimeOnly("io.micrometer:micrometer-registry-prometheus")
```

```yaml
# application.yml(default = prod)
management:
  server:
    port: ${MANAGEMENT_SERVER_PORT:9090}
    address: ${MANAGEMENT_SERVER_ADDRESS:127.0.0.1}
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
```

dev / test 的 yml 只覆盖 `management.server.port`(9091 / 9092),`address` 继承 127.0.0.1。

- `exposure.include` 用**白名单**:只开三项,`env`/`beans`/`heapdump` 默认不开也不进白名单。
- 指标面由此零代码到手:`http_server_requests_seconds_*`(含 `uri`/`status`/`outcome` 标签)、`hikaricp_connections_*`、`jvm_*`、`process_*`。
- **`management.metrics.distribution.percentiles-histogram.http.server.requests: true`**:计时器默认只出 `_count`/`_sum`/`_max`,**没有 `_bucket`** → `histogram_quantile()` 查 p95 得空(实测 `NONE`)。开原生直方图才有分位,YPJ-431 看板的「p95」面板依赖它;代价是 bucket 序列基数(每 uri×status 一组 le)。
- **`management.metrics.tags.application: ${spring.application.name}`**:Boot 4 不再自动加 `application` 标签(实测抓取结果只有 `env`/`instance`),而 YPJ-431 要导入的社区看板 4701/11378 恰恰用 `label_values(application)` 做变量 —— 不补这一行,看板变量为空、面板全 No data。一行换来「community 看板直接可用」,不自己造。
- health 细节默认 `never`(不暴露 db/磁盘细节),不动。

### 3.2 ⚠ 容器内必须绑 `0.0.0.0`(票面「只绑 127.0.0.1」的正确落地口径)

**这一点与票面字面冲突,必须显要标注**:`management.server.address=127.0.0.1` 在**容器内**会让端口只在容器 loopback 上听,docker 的端口发布(dnat 打到容器 eth0)**够不到**,宿主 `127.0.0.1:9090` 永远拒连。

所以拆成两处置:

| 场景 | 应用绑定 | 宿主暴露 |
|---|---|---|
| 宿主 `gradle bootRun` / IDE | `127.0.0.1`(yml 默认,符合票面「只绑回环」) | 无映射,本机直接访问 |
| 容器(prod/dev/test) | `0.0.0.0`(**compose env 覆盖**,仅容器内网可见) | `"127.0.0.1:909X:909X"` ⇒ 宿主只回环,局域网不可访(票面验收项 3 的原意) |

「不进局域网」的边界在**宿主侧 docker 端口发布**上,不在容器内绑定地址上 —— 后者没有可见性语义,只有可达性语义。

### 3.3 不经 JWT 的机制(要有断言守)

**原假设错了一条,实施时被集成测试打回(保留在这里,警示后人)**:原以为「管理端口 ≠ 业务端口 ⇒ Boot 起独立管理子上下文,主上下文 `SecurityFilterChain` 不作用于它」。**Boot 4 实测不是**:无 token 打 `http://localhost:<管理端口>/actuator/prometheus` → **401 UNAUTHORIZED**(走的就是主链 `anyRequest().authenticated()`)。

落地方式:`SecurityConfig.permitAllPaths` 显式加 `/actuator/**`(与 `/api/version` 同一张白名单,单一真相源)。

- 管理端口:`/actuator/health|info|prometheus` 放行 → 200,Prometheus 无 token 可抓。
- 业务端口:放行后没有 handler —— 但**不是票面写的 404**:既有 `GlobalExceptionHandler` 把 Spring 的 `NoResourceFoundException`(无静态资源/无 handler)当 `INTERNAL` 处理 → 实测 **500 INTERNAL**。这是**仓内既有缺陷,不在本票范围**(记一笔:任何错路径 API 都回 500 而不是 404)。所以断言写成「业务端口**不返回指标**」,不锁 status。
- 代价:`/actuator/**` 一旦被挪回业务端口就自动公开 —— 所以**管理端口独立(909X)是安全前提,不是可选装饰**;谁删 `management.server.port` 就必须重新评估。

断言(集成测试 `ActuatorApiTest`):

- 管理端口无 token `GET /actuator/prometheus` → 200 且响应体含 `http_server_requests_seconds_count`;
- 业务端口(随机口)`GET /actuator/prometheus` → 响应体**不含** `http_server_requests_seconds_count`。

### 3.4 compose 三份映射 + 应用绑定

```yaml
# docker-compose.prod.yaml / .dev.yaml / .test.yaml 的 api 服务
environment:
  MANAGEMENT_SERVER_ADDRESS: 0.0.0.0   # 容器内全接口;宿主侧只回环(§3.2)
ports:
  - "127.0.0.1:9090:9090"   # prod;dev=9091,test=9092
```

### 3.5 集成测试端口冲突(票面验收「注意测试上下文端口冲突」)

`application-test.yml` 把管理端口定死 9092 是给 **docker test 实例**用的;`gradle integrationTest` 在宿主起多个 Spring 上下文,若也绑 9092:

- 与同时在线 `yz-test-api-1`(发布 9092)**直接撞**;
- 多个启动中的上下文之间也会抢。

处置:`AbstractApiTest` 的 `@SpringBootTest` 加 `properties = ["management.server.port=0"]`(随机端口,不落任何 yml),测试用 `@LocalManagementPort` 取实际端口。**不**改 `application-test.yml` 的 9092(docker test 实例要它)。

### 3.6 文档与脚本

- `docs/agent/environment.md`(追加到 427 的「日志在哪看」节,紧跟容器日志表):
  3 行指标端口表 + `curl -s http://127.0.0.1:9092/actuator/prometheus | grep http_server_requests` 起手式 + 「`gradle bootRun` 按 profile 落 9090/9091/9092,与容器同号 ⇒ 起容器前先停 bootRun」。
- `script/app-infra.ps1`:每个 env 多一个管理端口纳入 `Assert-PortsFree`,`up` 后多打印一行指标地址(不动现有 web/api 打印逻辑)。

## 4. 验收标准

- [ ] 三实例 `GET http://127.0.0.1:9090|9091|9092/actuator/prometheus` 可访问,含 `http_server_requests_seconds_count{uri=…,status=…}`
- [ ] 业务端口 8080/8081/8082 上 `/actuator/*` **不提供指标**(实测 500 INTERNAL:既有 GlobalExceptionHandler 把 NoResourceFoundException 当 500;票面写 404,实施时保留差异并记账)
- [ ] compose 映射为 `"127.0.0.1:909X:909X"`,局域网访问 9090-9092 不通(宿主 `netstat` 显示 127.0.0.1:909X,不是 0.0.0.0:909X)
- [ ] `gradle build` + `gradle integrationTest` 绿(新增 `ActuatorApiTest` 两断言;测试上下文用随机管理端口)
- [ ] `docs/agent/environment.md` 补指标端口与看法
- [ ] `script/app-infra.ps1 rebuild <env>` 后生效

## 5. 开放决策

无。端口号(spec 0342 §4.6 用户拍板)、不经 JWT(票面)、只回环(票面)三项均已定;本 spec 只把「容器内绑定地址」与「测试端口」两处 0342 未覆盖的实施细节写死。

## 6. As-built(实施后补)

| 文件 | 改动 |
|---|---|
| `backend/api/build.gradle.kts` | +`spring-boot-starter-actuator`、`runtimeOnly micrometer-registry-prometheus`;`integrationTest` 加 `systemProperty("management.server.port","0")`(§3.5) |
| `backend/api/src/main/resources/application.yml` | `management.server.port ${MANAGEMENT_SERVER_PORT:9090}` / `address ${MANAGEMENT_SERVER_ADDRESS:127.0.0.1}` / `exposure.include=health,info,prometheus` |
| `.../application-dev.yml` / `...-test.yml` | `management.server.port: 9091` / `9092` |
| `backend/api/src/main/kotlin/yangzhou/api/security/SecurityConfig.kt` | `permitAllPaths` +`/actuator/**`(§3.3:Boot 4 管理端口仍走主链,原假设被打回) |
| `backend/api/src/test/.../SecurityConfigUnitTest.kt` | +一条白名单断言(prod 语义也要有 `/actuator/**`) |
| `backend/api/src/integrationTest/.../general/ActuatorApiTest.kt` | 新建:管理端口无 token 抓指标 200 + 业务端口不含指标 |
| `infra/compose/docker-compose.{prod,dev,test}.yaml` | api 加 `MANAGEMENT_SERVER_ADDRESS: 0.0.0.0` + `"127.0.0.1:909X:909X"` |
| `script/app-infra.ps1` | 9090/9091/9092 纳入占用预检,`up` 后打印指标地址 |
| `docs/agent/environment.md` | 「日志在哪看」节内追加「指标在哪看」子节 |

**两处与票面字面不符(均已在上文写死原因)**:

1. 容器内绑 `0.0.0.0`,不是 `127.0.0.1`(§3.2:否则 docker 端口发布够不到);「不进局域网」靠宿主侧 `127.0.0.1:909X:909X`。
2. 业务端口 `/actuator/*` 实测 **500 INTERNAL**,不是票面的 404(§3.3:既有 `GlobalExceptionHandler` 把 `NoResourceFoundException` 当 500 —— **既有缺陷,另计**);断言改写成「不返回指标」。

验证:

- `gradle build` 绿(含 ktlint + 覆盖率门禁)。
- `gradle :api:integrationTest --tests "yangzhou.api.general.ActuatorApiTest"` 绿(2 例:管理端口指标 200 / 业务端口不含指标)。
- 三实例 9090/9091/9092 实跑与 compose 映射验收:见 `## 验证清单`(票面,交 QA)。
### 6.1 实施踩坑(保留,警示)

1. **`application.yml` 里插块把 `server.compression` 挤走了**:第一版把 `management:` 插在 `server.error` 与 `server.compression` 之间 → YAML 里 `compression` 缩进到 `management` 下,`server.compression` 静默失效。全量 `integrationTest` 的 `PerfP0ApiTest > responseCompression` 立刻红(`>1KB 响应应压缩,实际头=[…]`),单测与 build 全绿也发现不了。**教训:往 yml 顶层插块,一定插在整块结束之后,单元测试抓不到配置语义回归,只有集成测/handler 级断言能。**
2. **自动 checkpoint commit 会混进分支历史**:实施中工作区被自动提交成 `WIP …(工作区 checkpoint,未完)`,导致 spec 不是第一个 commit → `reset --soft` 到 main 重排成「spec 提交 → 实现提交」两笔。

### 6.2 验证记录

- `gradle build` 绿(ktlint + 覆盖率门禁 + 全量单测)。
- `gradle integrationTest` **全量绿 601 例 14m56s**(含新增 `ActuatorApiTest` 2 例、`SecurityConfigUnitTest` 新增 1 条、"responseCompression" 回归位)。
- **实跑(2026-12-19,dev/test 容器)**:`rebuild dev` / `rebuild test` 后 `GET 127.0.0.1:9091|9092/actuator/prometheus` → 200,含 `http_server_requests_seconds_count`;`netstat` 显示 `127.0.0.1:9091` / `127.0.0.1:9092` LISTENING(不是 0.0.0.0)。**prod 9090 未验**:prod 容器的 `up` 需要 `infra/compose/prod.env`(gitignored,只在主 checkout),worktree 重建时 `docker compose up -d` 直接报 `env file not found` —— prod 的重建/验收在 430 **合入 main 后**从主 checkout 做。
- prometheus 抓取侧实测(431 的 targets 页):`env=dev`/`env=test` 两目标 **UP**,**证实 Docker Desktop 的 `host.docker.internal` 能到宿主只绑 `127.0.0.1` 的端口**(spec 0342 §4.6 那个「待实测前提」的正向结论)。
