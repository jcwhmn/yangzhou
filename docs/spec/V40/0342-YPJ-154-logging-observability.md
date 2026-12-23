# 0342 — YPJ-154 日志与可观测性权衡(记录什么 / 怎么记 / 落哪里 / 观测面)

> 2026-12-19 立项。状态:**草案,待用户拍板**(§6 三条真正未决)。本票产出**只有这张权衡 spec**,不实施(票面「产出」原文);
> 前身:spec 0025(YPJ-33 AccessLogFilter)。触发:2026-11-06 T104Z 事故复盘——当时靠 access log 的 body 反推域动作。
>
> **⚠ 2026-12-19 复核(票不是一次建的,必须先读 §3.6)**:本票 2026-11-06 建,晚 34 天的 **2026-12-10 已另立四张票并拍板**
> `YPJ-427`(logback-spring.xml + 滚动文件 + dev/test 放宽)、`YPJ-428`(MDC traceId + ApiError.traceId)、
> `YPJ-430`(actuator + Prometheus 端点)、`YPJ-431`(compose Prometheus + Grafana),四票都指派老二、都在 V40 To Do,
> 上游同一份调研文档 `D:\obsidian\projects\yangzhou\后端日志与可观测性调研.md`(2026-12-05)。
> **本 spec 随之改职:不再「重新拿主意」,只做三件事——①收敛四票与票面之间的口径冲突(§3.6/§4.6)、②补齐四票没覆盖的语义(分级例外、成员关系留痕)、③把四票留白处拍死。**

## 1. 目的与范围

**目的**:把「日志留什么、什么级别、落到哪、被谁看见」四件事一次定死,消掉现行三处含糊:
① 票面以为「4xx 落 WARN」,实现没有;② **日志只有容器 stdout、无轮转上限**——但 12-10 的 YPJ-427 已把落地面改成 logback 滚动文件,本条只剩「prod 是否落文件 + compose 兜底」;**③ 域级留痕有表但「项目成员关系」这一格空着**。
另加一项:四张 12-10 的票之间的**端口与文档节冲突**(§4.6)。

**范围**:后端访问日志分级与落地、指标暴露的最小面、域级留痕缺口清单。
**非范围**:告警规则、Loki/ELK 类外部采集栈、前端埋点、响应体记录。

## 2. 术语

- **访问日志(access log)**:每 API 调用一行,logger 名 `yangzhou.api.access`,由 `AccessLogFilter` 出。
- **域级留痕**:业务动作写入历史表(如 `item_activity`、`item_group_member_history`),可查询、可展示。
- **落地**:日志离开进程后的存放位置(容器 stdout → docker json-file → 文件/卷/采集器)。
- **观测面**:人能看见的入口(容器日志、Grafana、`/actuator/*`)。

## 3. 现状实锤(2026-12-19 读码,含行号)

### 3.1 分级与字段

`backend/api/src/main/kotlin/yangzhou/api/general/AccessLogFilter.kt`:

- 单行字段:`method path status durationMs [handler] [body]`;`handler` 由 `AccessLogHandlerInterceptor` 写 request attr(如 `ItemController#update`)。
- 级别:`method in {POST,PUT,PATCH,DELETE}` → **INFO**,其余 → **DEBUG**;logger `yangzhou.api.access`,yml 可调(`application.yml:54`)。
- body:仅写操作;键名**包含**拒词表 → `***`;截 500 chars;`/api/members/me/password` 整段不记。
- 跳过:`/scalar`、`/v3/api-docs`、`/error`。
- **⚠ 与票面不符**:票面称「4xx 落 WARN」——代码里**没有** WARN 分支,401 也是按方法分级(`AccessLogFilterTest.kt:61` 实锤 401 行存在,但级别随方法)。spec 0025 原文也只写「写操作 INFO / GET DEBUG」。

### 3.2 落地与轮转

- `infra/compose/docker-compose.yaml` / `.dev.yaml` / `.test.yaml`:**零 `logging` 段** → docker 默认 `json-file` 驱动,**未设 max-size/max-file** → 单容器日志无上限增长(prod 是 3000/8080 常驻 + 多 agent 轮询,是唯一真正会写盘的地方)。
- `backend/Dockerfile`:`ENTRYPOINT ["java","-jar","app.jar"]`,无 JVM 日志参数、无文件 appender、仓库内**无 logback-spring.xml**(全走 Boot 默认 ConsoleAppender)。
- 结论:进程退出/容器重建 = 日志即失;"查昨天那次 409"目前做不到。

### 3.3 指标面

- `backend/api/build.gradle.kts` 依赖里**无** `spring-boot-starter-actuator`、**无** micrometer(含 prometheus registry)。
- `SecurityConfig.kt:25-42` 的 `permitAllPaths` 不含 `/actuator/**` → `anyRequest().authenticated()`,**新增 actuator 端点默认要求 JWT**。
- `infra/compose/docker-compose.yaml:8` 仅有注释「后续 redis/prometheus/grafana 按需加在下方」——**没有预留定义**,票面「已预留位」指的就是这行注释。

### 3.4 域级留痕:有哪些、缺哪些

| 动作面 | 留痕表 | 状态 |
|---|---|---|
| item 属性/状态/指派/父子/依赖/清单/里程碑/工时/关系 | `item_activity`(迁移 V9→V99,kind 枚举 + old/new + reason) | **有** |
| 成组成员变更(进/出组、处置/手工) | `item_group_member_history`(spec 0201:from/to 组 + added/removed reason) | **有** |
| 组状态迁移 | `group_status_history`(V72) | **有** |
| **项目成员关系**(加入/移除/`member`↔`leader`) | `project_member` **只有 `created_by`/`updated_by` 列(V34)**,无历史行 | **缺**(票面所指的「靠 access body 反推」正是这一格) |
| 成员池删除/停用/黑名单 | `member` 行 + `member_blacklist`,无独立历史 | 部分 |

→ 票面 #3 的「域级审计缺失」**范围比想象的小**:组籍已留痕(spec 0201 后补齐),真正缺口 = 项目成员关系。这条收窄必须在决策时明确,否则会误立一个「全面审计表」的大票。

### 3.5 现行约定冲突点

`AGENTS.md` §代码与契约:「不加 MDC/关联 ID/自定义 logback 除非新决策」。→ 票面 #5(MDC)属**需要新决策**的项,不是顺手实现项。
**而这条新决策已经发生了**:YPJ-427 票面明写「本票显式变更仓库宪法……实施时同步改 AGENTS.md 该条」,YPJ-428 直接建在其上。

### 3.6 既有四票矩阵(2026-12-10 拍板;本 spec 必须与它们对齐,不得另起口径)

| 票 | 占住的决策 | 票面已定死的细节 | 留下的空白(本 spec 可补) |
|---|---|---|---|
| **427** 日志 warn+logback | 落地方式 = **自定义 logback-spring.xml + 滚动文件**;AGENTS 开禁 | `%logger{0}:%L`、`[%thread]` pattern;prod 滚动 **50MB×14 天、总量 1GB**;dev/test 控制台 + `yangzhou.api.access=DEBUG` 等五项放宽;11 处 `onFailure` 传异常体 | **prod 是否落文件**、上限口径核验、与 compose 的 json-file 谁兜底 |
| **428** MDC traceId | **做 MDC**(赖 427 的 pattern) | `AccessLogFilter` 入口 `MDC.put("traceId", 8 位)` + finally 清;pattern 加 `[%X{traceId}]`;`ApiError.traceId` 仅 5xx(可选 4xx);前端展示可选,做则同步 api.http | 无(本 spec 不再表态做不做) |
| **430** actuator+Prometheus | 接 actuator + micrometer-prometheus | 依赖两项;`exposure.include=health,info,prometheus`;actuator **独立端口 prod/dev/test = 9090/9091/9092**;**不经 JWT**、仅绑 127.0.0.1/容器网络;可选 `yangzhou.github.sync{result}` | 端口号与 431 撞车(§4.6)、loopback 绑定与 compose 映射的可行性 |
| **431** compose Prometheus+Grafana | 起 prometheus + grafana,预配数据源 | prometheus 宿主 **9091**→容器 9090;grafana 宿主 **3002**→3000;`infra/compose/prometheus.yml` 抓 `host.docker.internal:9090/9091/9092`;看板 Import 4701 + 11378,不自造 | 端口号与 430/e2e 撞车(§4.6) |

**读法**:427/428/430/431 是**更新的用户拍板**(12-10),优先于本票 11-06 的早期想象;本 spec 只补它们没写的部分。
本 spec 上一版曾推荐「compose json-file 轮转、不做 MDC、actuator 带 JWT、指标另立票」——**四条全部与上表冲突,已撤回**(见 §4.2/§4.4/§4.5 改写说明)。

## 4. 决策维度与真值表

### 4.1 分级(票面 #1)

| 情形 | 现行 | 方案 A(全 GET 抬 INFO) | 方案 B(例外抬级,推荐) |
|---|---|---|---|
| 写操作 | INFO | INFO | INFO |
| GET 2xx | DEBUG(默认不落) | INFO | DEBUG |
| **GET/任意 4xx·5xx** | 随方法(401 GET → DEBUG,401 POST → INFO) | INFO | **WARN**(不受 `yangzhou.api.access=INFO` 抑制) |
| **慢请求** durationMs ≥ 阈值 | 无 | INFO | **INFO** |
| 量级 | 最小 | = 全部访问量(轮询 30s × 前端标签页 × agent 轮询,最大项) | 写量 + 错误量 + 慢调用量 |

方案 B 的理由:信号在**异常与慢**,不在「所有 GET」;全抬(方案 A)会把 30s 轮询刷成主体,反而埋掉真信号。阈值默认 `500ms`,yml 可调(`yangzhou.api.access.slow-ms`)。

### 4.2 落地(票面 #2)

| 方案 | 改动 | 代价 | 能否「查昨天」 |
|---|---|---|---|
| **A. compose `logging` 段**(json-file `max-size: 20m` / `max-file: 5`) | 三个 compose 各加 5 行 | 零代码、零镜像改动;单容器上限 100MB | ✅(保留数天,`docker logs` 可回溯) |
| B. 文件 appender + 卷挂载 | 新增 `logback-spring.xml` + compose volume | 引入自定义 logback(AGENTS 默认禁,需新决策);多容器同卷写需注意 | ✅(可长期) |
| C. 外部采集(Loki/Vector) | 新服务 + 配置 + 存储 | 最重,运维面扩大 | ✅(可查询聚合) |

**结论(2026-12-19 改)**:落地方式**已被 YPJ-427 拍板为 B(自定义 logback + 滚动文件 50MB×14 天 / 总量 1GB)**,本 spec 撤回原「推荐 A」的意见,不再提供第二个落地方案。
本 spec 在落地面只负责两件 427 留白的事:
1. **prod 是否落文件**:427 票面把这条留给实施时拍板。—— 推荐 **落文件且同 427 的 prod 策略**(否则容器重建即丢,`docker logs` 在 Docker Desktop 下窗口有限)。
2. **compose 是否再加 `logging` 段兜底**:推荐 **加**(`max-size: 20m/max-file: 3`)。理由:logback 文件管得住应用日志,但容器 stdout 还混着 JVM/容器层输出(启动失败、OOM、GC),没人接就会无上限长。两者不冲突(文件是查询面,json-file 是兜底面),**但要在 427 落地时同一 commit 里加,避免两条线各改一次 compose**。

### 4.3 域级留痕缺口(票面 #3)

| 方案 | 内容 | 判定 |
|---|---|---|
| **A. 仅在写路径补结构化 INFO 日志**(推荐) | `PATCH /projects/{key}/members` 等路径输出 `actor=… target=… old=member new=leader path=…`(沿用 access log 单行风格) | 零 schema;能回答「谁改了谁的权限」;不能按成员 SQL 回溯 |
| B. 建 `project_member_history` 表 | 新表 + entity + 写入点 + API 展示 | schema 变更(不可逆,先问);能查询/展示;与 item_activity 同范式 |
| C. 不动 | 继续靠 access body 反推 | 现状;V34 的 created_by 只能答「谁最后改的」 |

**推荐 A 先行**:先证明「有没有人在问这件事」;真需要按人回溯时再立 B(独立票,含迁移)。

### 4.4 指标面(票面 #4)

| 方案 | 内容 | 代价 |
|---|---|---|
| **A. actuator + micrometer-prometheus,但**只放 `/actuator/health` 与 `/actuator/prometheus`,且**显式要求鉴权**(不加入 `permitAllPaths`;由 Prometheus 抓取侧带 token) | 两个依赖 + yml `management.endpoints.web.exposure.include` | 新依赖;prod 暴露面受 JWT 把守 |
| B. 仅应用内计数(自研 JSON 行:| counters | ) | 零依赖,但要 Grafana 侧自行解析,能力远弱 |
| C. 推迟 | 不做 | 现在 504/p95 只能靠 access log 手算 |

**结论(2026-12-19 改)**:指标面**已被 YPJ-430(端点)+ YPJ-431(infra)两张票占住**,本 spec **不再提议另立票、不再重复其验收**。
上表旧推荐「不加入 permitAllPaths、抓取侧带 token」**撤回**:430 已选**独立管理端口 + 不经 JWT + 只绑回环**,比给 prometheus 配 token 简单、也不会让 8080 系列多出攻击面。唯一要补的技术前提:compose 里端口映射必须写成 `"127.0.0.1:909X:909X"`(默认 `909X:909X` 绑 0.0.0.0,与 430「只绑 127.0.0.1」自相矛盾)。
**访问面(用户 2026-12-19 拍死)**:prometheus 与 grafana **都要从宿主浏览器直接打开**,所以两者**都做宿主端口映射**,只是绑 `127.0.0.1`(本机可访、不进局域网),并用不冲突的号。完整端口表见 §4.6。
本 spec 只补 430 没列的一项指标:**Caffeine 缓存命中率**(spec 0340 刚落地,430 建票时还没有)——建议作为 430 的可选补充项,不单独立票。

### 4.5 MDC / 关联 ID(票面 #5)

**结论(2026-12-19 改):做,已由 YPJ-428 拍板。** 本 spec 撤回上一版「不做」的建议——那是拿 11-06 的 AGENTS 原文去否 12-10 的新决策,顺序搞反了。
本 spec 对 MDC 只保留一条**实施约束**:pattern 只写一次(427 建、428 改),`traceId` 必须在 `AccessLogFilter` 的 `finally` 里清(线程池复用串号是后续所有日志分析的地基);`ApiError.traceId` 只给 5xx(4xx 可选)是 428 的口径,**不要扩成所有响应**——扩了就成对外契约变更。

### 4.6 票间口径冲突(2026-12-19 复核,与工作无关的「不是一次建」的代价)

**冲突本质**:上游调研文档(2026-12-05)自己就没把端口图通,四张票照抄了同一段缺口——
调研文档 140/153/156 行:actuator **9090**、prometheus 容器 `ports: ["9091:9090"]`(宿主 **9091**)、grafana `ports: ["3002:3000"]`、
160 行抓取目标 `host.docker.internal:9090/9091/9092`;208/209 行把「9090/9091/9092 还是只给 test 开」「3002 可以吗」列成待拍板——
**但 430/431 建票时没回到这两个问题**(只写「实施时请用户确认」),于是冲突被复制进 V40 To Do:

| # | 撞的东西 | 实锤 | 后果 | 错开方案(已定) |
|---|---|---|---|---|
| **P1** | `9091` = dev actuator(430) **且** = prometheus 容器宿主端口(431) | 调研文档 140/153;430/431 票面 | prometheus 会**抢掉 dev 的 9091**,且 431 的抓取目标 `host.docker.internal:9091` 打到 prometheus 自己 → **自抓自己**,dev 指标永远空 | prometheus 改宿主 **9093**(紧排 actuator 块后);9090/9091/9092 留给 prod/dev/test actuator |
| **P2** | `3002` = grafana(431) **且** = e2e 前端(`web/e2e/.env` `E2E_FRONT_PORT=3002`,testing.md §31「运行期间 3002 独占」A64) | `.env` + testing.md | 起 grafana 后 **e2e 全量必红**(端口占用 / 测到 grafana 的页面) | grafana 改宿主 **3030**(3000/3001 归 web、3002/3004 归 e2e) |
| **P3** | 430「actuator 只绑 127.0.0.1」 vs compose 默认 `909X:909X`(绑 0.0.0.0) | 430 票面 vs docker 默认行为 | 按票面实施必然对不上;写在 yaml 里才真生效 | 三个映射一律写 `"127.0.0.1:<宿主>:<容器>"` |
| **P4** | 427/430/431 三张票**都要改 `docs/agent/environment.md`**(日志在哪看 / actuator 端口 / grafana 地址) | 三票各自的验收清单 | 三次改同一节,后改的覆盖先改的 | 指定 **427 先落地时建节(E1)**,430/431 只往里追加自己的端口行 |

**定稿端口表(2026-12-19 用户拍板;宿主 `netstat` 实测:3000/3001/8080-8082/9000/9001 已占,3030/9090-9093 空)**

| 用途 | 宿主端口 | 容器端口 | 绑定 | 谁来访问 |
|---|---|---|---|---|
| prod actuator | **9090** | 9090 | 127.0.0.1 | prometheus 租 |
| dev actuator | **9091** | 9091 | 127.0.0.1 | prometheus |
| test actuator | **9092** | 9092 | 127.0.0.1 | prometheus |
| **prometheus UI** | **9093** | 9090 | 127.0.0.1 | 浏览器 `http://localhost:9093` |
| **grafana** | **3030** | 3000 | 127.0.0.1 | 浏览器 `http://localhost:3030` |
| rustfs(已有) | 9000 / 9001 | 9000 / 9001 | 127.0.0.1 | — |

选号理由:9090-9093 连成一块「监控段」,一眼认得出;3030 夹在 web(3000/3001)与 e2e(3002/3004)之外的号段;全部 `127.0.0.1` 绑定 = 本机能访、局域网不可访。

**⚠ 一个待验收前提(写进 430/431 验收)**:prometheus 容器要经 `host.docker.internal:9090/9091/9092` 抓 api,而 api 只绑宿主 `127.0.0.1`。Docker Desktop 的 `host.docker.internal` 能到宿主 loopback,但**这不是“应该能”而是必须实测**(targets 页全 UP 才算数)。若抓不到,退路三条:
① 只在 prometheus 的 `extra_hosts` 里加 `host.docker.internal:host-gateway`(已在 prod compose 用此写法);
② api 侧改绑 `0.0.0.0` + Windows 防火墙只放 docker 网段(不推荐,回到“谁改了防火墙就漏”);
③ actuator 与 prometheus 同 compose 网络(需把 api 挤进同一 compose 项目,与“三 profile 三 compose”冲突,不推荐)。

**重叠(不是冲突,但需合并口径)**:

- 427 已把 dev/test 的 `yangzhou.api.access=DEBUG` 打开 → 154 的 4xx/慢请求例外在 dev/test 看不到差异;**该纪律只在 prod 有效**。实施 S1 时验收断言必须用 `properties = ["logging.level.yangzhou.api.access=INFO"]` 模拟 prod,不能靠 dev/test 默认值。
- 427 与 428 改同一个 `logback-spring.xml` pattern、同一段 `doFilterInternal` → 428 已自己写了「依赖 427」。154 的 S1 落第三处,**必须排在这两票之后**(否则三线改同一个方法)。
- 430 与 154 都想要「HTTP p95/错误率」→ 已由 430 零代码拿到,**154 不再立票**。

## 5. 推荐组合(一句话)

**B(例外抬级)+ 427/428/430/431 既定方案原样落地 + A(成员关系日志先行)**:
本 spec 的**自有增量只有两处**——分级例外(4xx/5xx→WARN、慢请求→INFO)与项目成员关系留痕;其余四处口径全部沿用既有票,不自造第二套。

## 6. 开放决策清单(待用户拍板)

**已被既有票拍板、本 spec 不再重开的**:落地(logback 滚动文件,427)、MDC(428)、actuator 与指标端点(430)、infra 起 prometheus/grafana(431)。
\*唯一例外见 §4.2-1:prod 是否落文件(427 明确留给实施拍板)。

真正未决三条:

1. **端口错开**(已定稿,见 §4.6 端口表):actuator 9090/9091/9092 + prometheus **9093** + grafana **3030**,全部 `127.0.0.1` 绑定。430/431 票面按此同步(两票各留了侦察 comment)。
2. **分级例外**取 B(仅 4xx/5xx→WARN + 慢请求→INFO,阈值 500ms 可配)?还是照旧全 GET DEBUG、什么都不加?—— 推荐 B(本 spec 核心增量)。
3. **项目成员关系留痕**取 A(写路径结构化 INFO 日志)、B(建 `project_member_history` 表)、C(不动)?—— 推荐 A 先行,B 另票。

## 7. 切片(拍板后按此推进)

- **S1 分级例外(154 自有,唯一新代码)**:WARN(4xx/5xx)+ 慢请求 INFO(阈值可配)+ `AccessLogFilter*Test` 三层同步。**必须等 427/428 先合**:级别分支与 `traceId` 改同一个 `doFilterInternal`,并行做必冲突。
- **S2 落地**:不另立切片——归 **427**,本 spec 只把 §4.2 的两条补白(+compose `logging` 段)写进 427 票面。
- **S3 成员关系日志(154 自有)**:`PATCH /projects/{key}/members` 与成员池写路径加结构化 INFO + 断言 actor/target/old/new。
- **S4 指标**:不立——归 **430 + 431**。

## 8. 验收标准(本 spec 自身)

- [ ] 三条未决决策各有结论(取哪案 + 数值),无「待定」残留
- [ ] §3.6 四票与本 spec 的口径冲突**逐条消解**(无「compose 轮转 vs logback 文件」两套并存)
- [ ] §4.6 两处端口硬撞给出错开方案,且实施票(430/431)票面同步更新
- [ ] §7 每切片可独立验证绿(单测/集成/e2e/api.http 至少一条)
- [ ] §3 的「票面 4xx 落 WARN 不实」在 §4.1 已被正视(不是绕过)
- [ ] `AGENTS.md` 日志条随 427 一并更新(禁项开禁是 427 票面已认的账)

## 9. 升级触发条件(现在不做,做到要重新拍板)

- 4.2 → Loki/外部采集:需要「跨月检索」或「多实例聚合」,或 50MB×14 天/1GB(427 已定)不够用。
- 4.3 → B(建表):有人按成员回溯权限变更历史,或审计对外承诺。
- 4.5 → 跨服务 trace:引入第二个服务(跳出单体)时重议,现在 428 的进程内 traceId 够用。

## 不做什么

- 不做响应体记录(spec 0025 非目标,保持)。
- 不做告警规则/通知联动。
- 不引入 AOP 形式的埋点(spec 0025 已否决)。
- 不改已有 API 响应形状、不动健康检查探针(`/api/version`)。