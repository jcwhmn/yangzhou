# spec 0233 — YPJ-136 GithubAdapter 超时 + 容器内 GitHub 可达性

## ① 需求

来源:YPJ-136(2026-11-03 实锤;V35,1h)。

- **症状**:`api.http` §12 建 item 分支 ReadTimeout;test 容器 → `api.github.com` HTTP 000,宿主机 200/0.8s。`GithubAdapter` 的 `HttpClient.newHttpClient()` **无 connect/read 超时** → 黑洞时请求无限挂,API 调用方(建分支、webhook 后台路径)一起挂死。
- **目标**:
  - HttpClient 加 connect 5s / request 15s,超时按既有「GitHub 错 → 400」语义返回,不再无限挂。
  - 容器出网策略定案(原 A/B 二选一)。
- **非目标**:不改 VcsGateway 接口形状、不改 webhook 验签/事件语义、不改 GitHub 轮询周期。

## ② 详细设计

### 2.1 出网策略定案(原 A/B)—— 采 A 的结论,**本次零配置改动**

A = compose 传代理 env + ProxySelector(保真实语义);B = test profile 注入 FakeVcsGateway(零外网)。

**2026-12-04 探针实测**(test 容器 `yz-test-api-1` 内):

| 探针 | 结果 |
|---|---|
| `bash /dev/tcp/api.github.com/443` | 通 |
| `openssl s_client -connect api.github.com:443` + GET / | `HTTP/1.1 200 OK` |
| `bash /dev/tcp/host.docker.internal/10090`(宿主代理) | 通(但当前不需要) |

结论:**原症状已消失**,容器当前可直连 GitHub → 本票**不改 compose、不注入代理、不做 Fake**。

- **否决 B**:`api.http` §12 的「幂等清场」直接连 `api.github.com` 删残留分支、随后 API 侧建分支;若 API 侧换成 Fake,清场(真)→ 建分支(fake)两半语义互相打脸,手工脚本失去真实性。Fake 还会把「真实 401/404/422 → 400/409」这条映射从唯一能测的手工路径上摘掉。
- **A 保留为回退配方**(不预置配置,机器差异不该进仓库):若容器再断网,按以下方式重建时注入(proxy 指宿主,`127.0.0.1` 在容器内是容器自己):
  `JAVA_TOOL_OPTIONS=-Dhttps.proxyHost=host.docker.internal -Dhttps.proxyPort=<port> -Dhttp.proxyHost=host.docker.internal -Dhttp.proxyPort=<port>`
  (JDK 默认 ProxySelector 读系统属性,`HttpClient` 无需改代码;写入 `docs/agent/environment.md` 备查。)

### 2.2 超时

改 `GithubAdapter.kt` 三处:

1. 生产客户端构造:`HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()`——抽成 `companion object fun newHttpClient(): HttpClient`,单测可直接断言 5s(否则真实客户端藏在私有字段里测不到)。
2. `get()` 的请求加 `.timeout(Duration.ofSeconds(15))`(read 总超时)。
3. `createBranch` 的 POST refs 请求同样加 `.timeout(Duration.ofSeconds(15))`。

- 单测注入的 `HttpClient` 双参构造不变(测试缝保持)。
- **超时/网络异常归一**:`http.send` 的 `IOException`(`HttpTimeoutException`/`HttpConnectTimeoutException` 均是其子类)当前无人接 → 500。改为 catch 后 `throw VcsApiException(504, "GitHub 网络超时/不可达:$path")`,于是:
  - 建分支路径(`GithubBranchService`)既有 catch 命中 → `400「GitHub API 错误(504):…」`
  - 同步路径(`GithubSyncService.syncAll`)既有 catch 命中 → WARN 后下轮重试(原行为不变)
  - `InterruptedException`:恢复中断标记后同样归一(不让线程中断状态丢失)。
- 文案微调(1 行):`GithubBranchService` 的 400 文案 `先检查 PAT/仓库名` → `检查 PAT/仓库名/网络`(504 时不该只让人查 PAT)。
- **否决**:给 504 单独开 `GatewayTimeoutException`(多一层异常 + HTTP 映射,本票只求不挂死);把 504 塞进 502(语义不对)。

### 2.3 真值表

| 场景 | 修复前 | 修复后 |
|---|---|---|
| 建分支,容器出网正常 | 200/201,回填 | 不变 |
| 建分支,GitHub 不可达(connect 黑洞) | 无限挂 | 5s 后 `400 GitHub API 错误(504)` |
| 建分支,GitHub 连上但不回包 | 无限挂 | 15s 后同上 |
| 建分支,返回 422/404 | 409/400 | 不变 |
| 轮询同步,GitHub 不可达 | 挂住整轮(后续仓库不跑) | 5s/15s 失败 → WARN,下轮重试 |

### 2.4 测试(`GithubAdapterTest`,现 9 例 → 11 例)

| # | 用例 | 断言 |
|---|---|---|
| 1 | `newHttpClient()` connect 超时 | `connectTimeout().get() == 5s` |
| 2 | `listBranches` 请求超时 | 捕获 `HttpRequest.timeout().get() == 15s` |
| 3 | `http.send` 抛 `HttpTimeoutException` | `VcsApiException.status == 504`、message 含路径 |
| 4 | `http.send` 抛普通 `IOException`(连不上) | 同上 504 |

(3/4 合并为一个 `@Nested`?不必;两条各 5 行,直白。既有 9 例不动。)

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-136-1 `gradle :api:test --tests '*GithubAdapter*'` 绿(11 例)
- [ ] M-136-2 `gradle build` 绿
- [ ] M-136-3 test 容器重建后,`api.http` §12 GitHub 段(清场 → 建分支 → 补挂)全过(容器当前可直连;PAT 真值在 gitignored private env)
- [ ] M-136-4 超时不再挂死的旁证:停掉容器出网(可选,需改 hosts 或断网)后建分支 → 5s 内返回 400 而非转圈(成本高,可跳过)