# environment — 运行手册

> 由 AGENTS.md §真相源 触发加载:起停容器/查端口/动数据库/杀进程/CLI 中文乱码时必读。

## 三 profile 与端口格局(2026-10-30 重排,YPJ-118 容器化)

**3000(web)+8080 = prod / PM 日常**(default profile,库 `yangzhou`,dogfood 项目 YPJ,真实数据);**3001(web)+8081 = dev**(dev profile,库 `yangzhou_dev`,**仅手工 UI 测试**:含准真实数据,禁止自动清库,自动化测试不得指 dev;空库首启用 `POST /api/auth/bootstrap` 引导);**8082 = test**(test profile,库 `yangzhou_test`,**唯一自动化主场——e2e 与 api.http 都只在这里跑**,globalSetup 会清库属预期;无前端,E2E 前端由 Playwright 拉起;2026-11-08 用户拍板)。常驻起停 `D:/code/mianyang/flow-engine/script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>`;CLI `yz` 的 session 指向谁就写谁的库——动 PM 数据前确认 server 指向 prod(api 8080)。手测/QA 镜像由 detached worktree(`D:\code\yangzhou-mt`/`-qa`)构建:`app-infra.ps1 rebuild` 只烤**当前检出**,不 fetch 不 checkout——复验某分支前先在该 worktree `git fetch` + `git checkout --detach origin/<branch>` 再 rebuild,否则镜像里是旧码(2026-12-16 YPJ-507 实锤:漏 checkout → 修复未生效,复验白跑)。

## 本机开发库

`yangzhou`/`yangzhou_dev`/`yangzhou_test`(外部共享 postgres,已建)。镜像 2 个(api/web),build 先宿主 `bootJar` 再 docker build。rustfs 起停走 `D:/code/mianyang/flow-engine/script/dev-infra.ps1`。调试改码走 IDE/gradle bootRun,但 test profile 须 `--server.port=8082` 且 test 容器已停(8080/8081 归容器)。

**数据库凭据(YPJ-391,2026-12-06)**:`application.yml` **不再带任何默认凭据**,按 profile 分层:

- **default / prod**:只认环境变量 `YANGZHOU_DB_USERNAME` / `YANGZHOU_DB_PASSWORD`;缺任一项启动即失败(`Could not resolve placeholder`,fail-fast 不静默)。容器由 `infra/compose/prod.env`(gitignored)经 `env_file` 注入,必需项见 `prod.env.example`;**改 prod.env 后须 `up -d --force-recreate api`**(env_file 变更不触发重建,同 webhook secret 那条)。
- **dev / test**:`application-dev.yml` / `application-test.yml` 内显式写着本地 scratch 库凭据(本地一次性库,非机密),容器与 CI 零改动。
- **宿主 IDE/gradle bootRun 用 default profile(= prod 库)时**,先在本机 shell 导出这两个变量(值见 `infra/compose/prod.env`);用 `--spring.profiles.active=test|dev` 则无需。

## 基础设施两分法(2026-10-24 拍板,废除旧「不建项目本地 compose」约定)

**postgres = 外部共享实例**(提供方 `F:/code/docker-compose/postgresql`,localhost:5432 不变,库 `yangzhou`/`yangzhou_dev`/`yangzhou_test`)——多项目共用,**不在本项目 compose 定义**;**项目独用服务**(rustfs,及后续 redis/prometheus/grafana)定义进 `infra/compose/docker-compose.yaml`,起停用 `D:/code/mianyang/flow-engine/script/dev-infra.ps1`(up/down/status,postgres 不归它管)。

## 构建与运行

- JDK 25(LTS)。后端在 `backend/`:`gradle build`(单元测试,不含集成)/ `gradle integrationTest`(集成,需 Docker)/ `gradle :domain:run`(引擎 Demo,输出与 prototype S1–S7 可比对)。`./gradlew` 同效;首次需下载发行包,国内网络慢属已知,用本地 gradle 即可。
- CI(GitHub Actions):`backend.yml` 跑 `gradle test`(纯单元,免 Docker;spec 0014);`nightly.yml` 每日全量兜底(含集成,红了必修);`e2e.yml` web/backend 变更起 bootRun + Playwright 整跑 E2E。
- **PM 实例部署形态(已拍板)**:本机常驻即可;Postgres 备份手工期(`pg_dump`),自动化另票。
- **GitHub webhook 入口(2026-12-04 修复,A87)**:funnel 域名 `https://jcw-home1-1.tail33d930.ts.net` 必须指 **prod 8080**(`tailscale funnel --bg http://127.0.0.1:8080` 重设;曾误指 8081/dev 致投递全 403,webhook 自上线起未生效,全靠 scheduler 轮询兜底)。secret 两侧一致:`infra/compose/prod.env` 的 `YANGZHOU_GITHUB_WEBHOOK_SECRET`(gitignored)↔ GitHub hook 702871620 config.secret;改 prod.env 后须 `docker compose -f docker-compose.prod.yaml up -d --force-recreate api`(env_file 内容变更不触发重建)。验证:`gh api repos/jcwhmn/yangzhou/hooks/702871620/deliveries` 看 status_code=202,或带签名直探 funnel URL。
- **容器出网(GitHub)**:2026-12-04 探针实测 test 容器可直连 `api.github.com`(TLS 200)→ 无需代理配置(spec 0233)。若某天再断(表现为 `api.http` §12 建分支 ReadTimeout、容器内 `bash /dev/tcp/api.github.com/443` 不通),按 A 方案注入 JVM 系统属性即可,**不改代码**:重建 test/dev 容器时给 `JAVA_TOOL_OPTIONS=-Dhttps.proxyHost=host.docker.internal -Dhttps.proxyPort=<宿主代理端口> -Dhttp.proxyHost=host.docker.internal -Dhttp.proxyPort=<宿主代理端口>`(`127.0.0.1` 在容器内是容器自己,必须走 `host.docker.internal`)。`GithubAdapter` 已带 connect 5s / request 15s,再断也是 5s 内回 400 而非挂死。

## dev 演示数据 ACME(截图专用,勿改勿删)

README / 手册对外截图**只用 dev 的 ACME 演示项目**,永不用 prod(8080)真实工作数据——仓库公开,真实项目名/人名进 git 历史即永久公开。

- 重建:`cd backend/script && node dev-seed-acme.mjs`(幂等:删 ACME 重建;`--server` 只接受 `localhost/127.0.0.1:8081`,打 8080/8082 直接拒)。
- 依赖 dev `yz` 会话(`yz use http://localhost:8081` + `yz login`)。
- 内容清单与验收见 `docs/spec/V36/0285-YPJ-460-demo-seed.md`;手测见 `docs/testing/manual-cases/2026-12-12-YPJ-460.md`。
- 该项目的 item / 迭代 / 成员都是虚构演示数据;**不要把它当成手测项目在上面跑流程**(重跑脚本即被整棵删掉)。

## 日志在哪看(YPJ-427;430/431 只往本节追加自己那几行,别覆盖)

配置:`backend/api/src/main/resources/logback-spring.xml` + 三个 profile yml 的 `logging.level`。每行格式 `15:04:05.123 WARN  [http-nio-8082-exec-1] GithubSyncService:79 - …`(类简名:行号 + 线程,prod 同款)。

| 环境 | 输出 | 级别 |
|---|---|---|
| dev(8081)/ test(8082) | 仅控制台 → `docker logs yz-dev-api-1` / `docker logs yz-test-api-1` | DEBUG:含 SQL 语句 + 绑定参数、401 拒因 |
| prod(8080) | 控制台 + 滚动文件 `logs/yangzhou.log`(50MB/卷 × 14 天,总量 ≤1GB) | INFO(不放宽:SQL 参数会绕过脱敏) |

- prod 文件在**容器内** `/app/logs/`;执行 `docker exec yz-prod-api-1 ls -l /app/logs` 看,`docker cp yz-prod-api-1:/app/logs ./` 取出。**未挂卷 → 容器重建即失**(部署侧职责,本票只配 appender)。
- 容器 stdout 有 compose `logging` 段兜底(`max-size: 20m`, `max-file: 3`)——JVM 启动失败/OOM 那类不进 logback 的内容不再长满盘。
- 本地 `gradle bootRun` 走 `dev`/`test` profile 即控制台,直接看终端。
- 验证异常栈:制造一次失败(如填错 GitHub PAT 触发同步)→ 日志出现多行 `at …`,首行指向出错类与行号。

### 指标在哪看(YPJ-430;431 起 grafana 后往这里加 prometheus/grafana 行)

actuator 独立管理端口(spec 0342 §4.6 端口表),不经 JWT,宿主只绑 `127.0.0.1`——本机能访、局域网不可访。

| 环境 | 端口 | 起手式 |
|---|---|---|
| prod(8080) | **9090** | `curl -s http://127.0.0.1:9090/actuator/prometheus \| grep -m1 http_server_requests_seconds_count` |
| dev(8081) | **9091** | 同上换 9091 |
| test(8082) | **9092** | 同上换 9092 |

- 业务端口 8080/8081/8082 上 `/actuator/*` 是 **500 `{"code":"INTERNAL"}`**(既不是 404 也不是 401):actuator 路由只在管理端口、业务上下文没挂(spec 0346 §3.3),请求落到 `GlobalExceptionHandler` 的 `Exception::class` 兜底,未映射路径也判 500(2026-12-19 在 test 8082 实测 `/actuator`、`/actuator/health`、`/actuator/prometheus` 三路径同为 500;台账 A140)。**别用业务端口探指标**,一律走 909X。
- 容器内 `MANAGEMENT_SERVER_ADDRESS=0.0.0.0`(否则 docker 端口发布够不到容器 loopback),「不进局域网」靠宿主侧 `"127.0.0.1:909X:909X"` 发布——改之前先看 spec 0346 §3.2。
- 宿主 `gradle bootRun`/IDE:default(=prod)落 9090,`dev`/`test` profile 落 9091/9092,**与容器同号**——起容器前先停 bootRun,否则 `app-infra.ps1 up` 的端口预检会拒(YPJ-430 已把 909X 纳入预检)。
- 健康检查:`curl -s http://127.0.0.1:909X/actuator/health`。
- 指标面零业务代码:`http_server_requests_seconds_*`(QPS / p95 / 错误率)、`hikaricp_connections_*`(连接池)、`jvm_*`、`process_*`。

### Prometheus 与 Grafana 在哪看(YPJ-431;指标端点本体是 YPJ-430,端口表 spec 0342 §4.6)

`D:/code/mianyang/flow-engine/script/dev-infra.ps1 up` 把两者与 rustfs 一起拉起(同一 compose 文件,同一 project):

| 入口 | 地址 | 说明 |
|---|---|---|
| Prometheus UI | `http://localhost:9093` | targets 页 `http://localhost:9093/targets`,三个目标(`prod/dev/test` = 9090/9091/9092)全 **UP** 才算指标链路通 |
| Grafana | `http://localhost:3030` | `admin`/`admin`(可经 `GRAFANA_ADMIN_PASSWORD` 覆盖);数据源已预配,看板在 folder **yangzhou** |

- 两个宿主端口只绑 `127.0.0.1`(局域网不可访),与 actuator 9090-9092 同属「监控段」。
- 状态/日志:`docker ps --filter name=prometheus --filter name=grafana`、`docker logs -f prometheus`、`docker logs -f grafana`;`D:/code/mianyang/flow-engine/script/dev-infra.ps1 status` 会一起列。
- `targets` 显示 DOWN/抓不到:先确认被抽的实例真的在跑(`D:/code/mianyang/flow-engine/script/app-infra.ps1 status prod|dev|test`)且已重建出 430 的 actuator(`curl -s http://127.0.0.1:909X/actuator/prometheus | head`);仍不通看 spec 0347 §3.4 的三条退路,**退路②③要改 430 的绑定口径,先问用户**。
- 数据保留:卷 `prometheus_data`(15 天)/`grafana_data`;`dev-infra.ps1 down` 不带 `-v`,所以停服务不丢历史与看板改动。

## 进程管理(本机实操)

- **严禁 `taskkill /IM node.exe`**——pi 本体就是 node 进程,按进程名杀会自杀;也慎杀全部 java.exe(gradle daemon 可杀,但用完再起更省)。停开发服务一律**按端口找 PID**:`netstat -ano | findstr :3000` → `taskkill /PID <pid> /F`。
- CLI/脚本中文输出在 PowerShell 显示乱码(UTF-8 被按 GBK 解码):先 `chcp 65001` 或改用 Git Bash。
- context-mode 批处理工具实际跑 PowerShell——`&&`、`find`、`/dev/null` 语法会挂;简单命令直接用 Bash;**大输出/多命令优先 context-mode 批处理工具,Bash 仅琐碎命令**。
- headroom 压缩开启时:被压缩的读取输出不可当编辑锚点(原文会被搅坏);大文件读改一律 python 原地处理。
- python 大文件手术:每次切片前 `repr()` 打印边界行断言;prettier 重排会搅行内注释/折行,锚点失配先查现文再改(未写入无损害,零成本重试)。

## agent 身份与凭据(2026-12-26 实锤)

- **老大/老二只是 assign 时写的名字**,不是各自登录:本机所有 agent 共用账号 `me`(admin)的单个会话 token(`~/.yangzhou/sessions/localhost-<port>.json`,按端口分存)。票面显示谁,完全取决于 `yz assign YPJ-N 老大|老二` 写哪个名字。
- 老大/老二的服务端登录账号存在(username 即 `老大`/`老二`),但密码只存 hash 无法回读;共享 `me` 会话是现行约定,wake-watcher 只配了老大即源于此。
- commit 作者一律是同一 git 身份(Jiang Chuanwei),**禁用 `git log --format=%an` 推断开发者**——查原开发者看票面 `item_activity`。
