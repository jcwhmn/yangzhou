# Spec 0344 — YPJ-428 请求级 traceId(MDC)+ ApiError 响应体 traceId

> 来源:YPJ-428(2026-12-10 用户拍板立票);调研文档 `D:\obsidian\projects\yangzhou\后端日志与可观测性调研.md`(2026-12-05)。
> **本票是 AGENTS.md「不加 MDC/关联 ID」的第二处新决策豁免**——第一处是 427 的 `logback-spring.xml`(spec 0343)。
> 收敛口径:`docs/spec/0342-YPJ-154-logging-observability.md` §3.6 §4.5 —— 「本 spec 不再表态做不做 MDC」,只留两条实施约束(见 §3.4)。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无新端点;**错误响应体多一个字段** `traceId`(5xx 时有值,其余 null) |
| 数据面 | 零迁移、零 schema |
| 契约面 | `ApiError` 加 `traceId: String?`(加法,不改/不删既有字段)→ OpenAPI 自动可见 |
| 可观测面 | 同一请求的访问行、业务 warn/error、异常栈共享 8 位 id |
| 回退 | 删 `MDC.put/remove` + `ApiError.traceId` 两处即回原状 |
| 依赖 | **427 的 `logback-spring.xml`**(本票改它的 pattern 加 `[%X{traceId}]`) |

### 非目标

- 不做跨服务 trace(单体内进程内够用;0342 §4.5 明确「引入第二个服务时重议」)。
- 不做入站 `X-Request-Id` 透传/回写响应头——客户端可伪造,且会让「traceId 唯一」失守。
- 不做前端展示/复制 traceId(票面标「可选」;要做另立票,并需同步 api.http)。
- 不改 `AccessLogFilter` 的字段集与脱敏规则(分级归 154 的 S1)。

## 1. 需求(引自票面)

1. `AccessLogFilter.doFilterInternal` 入口 `MDC.put("traceId", 8 位)`,**finally 清理**。
2. logback pattern 加 `[%X{traceId}]` —— 同请求的访问行、业务 warn、异常栈共享同一 id。
3. `ApiError` 增加可选字段 `traceId`,**仅 5xx 响应返回**;对外只暴露随机 id。
4. 同步 spec 与本票相关 api.http。

## 2. 现状实锤(改前)

| 项 | 现状 |
|---|---|
| MDC | 全仓零使用(`rg -n "MDC" backend/api/src/main` 无命中) |
| `ApiError` | `code/message/path/fields` 四字段(`GlobalExceptionHandler.kt:15`) |
| 错误落日志 | `GlobalExceptionHandler.error()`:5xx → `log.error(…, e)` 带栈;4xx → `log.warn` 一行 |
| 访问日志 | `AccessLogFilter`:每 call 一行(写操作 INFO / 其余 DEBUG),logger `yangzhou.api.access` |
| pattern | 427 已建(本票改一行加 `[%X{traceId}]`) |
| 线程模型 | Tomcat 线程池复用 → 不清理必串号(427 已把「finally 清」写进 0342 §4.5 约束) |

## 3. 详细设计

### 3.1 id 生成与生命周期

```kotlin
// AccessLogFilter.doFilterInternal 开头
val traceId = UUID.randomUUID().toString().take(8)   // 8 位十六进制
MDC.put(TRACE_ID, traceId)
try { chain.doFilter(wrapped, response) }
finally {
    … 现有访问日志行(此时 MDC 仍在 → 行内带 traceId) …
    MDC.remove(TRACE_ID)                              // 必须:线程池复用不串号
}
```

- 8 位十六进制:够 2^32 空间,单机并发下碰撞可忽略;固定长度利于 grep/对齐。
- 不复用入站 header(非目标已写明)。

### 3.2 `ApiError` + 5xx 口径

```diff
 data class ApiError(
     val code: String,
     val message: String,
     val path: String,
     val fields: Map<String, String>? = null,
+    val traceId: String? = null,
 )
```

`GlobalExceptionHandler.error()` 组装时:

```kotlin
ApiError(code, message, req.requestURI, traceId = if (status.is5xxServerError) MDC.get(TRACE_ID) else null)
```

**真值表**

| 响应 | `traceId` | 理由 |
|---|---|---|
| 5xx(INTERNAL / 未归类异常) | 8 位 id(与 ERROR 行同一值) | 用户报错可对上后端栈 |
| 4xx(NOT_FOUND / VALIDATION / 409 / 401 / 429 …) | `null` | 0342 §4.5:「只给 5xx,不要扩成所有响应」——扩了就成对外契约变更 |
| 2xx | 无该字段(非错误体) | — |

- null 照旧序列化(`fields: null` 已是既有形状),不引入 `@JsonInclude`。
- 4xx 想升级成「也给 traceId」是加法,另票;本票按 0342 口径取窄。

### 3.3 日志 pattern

427 的 `backend/api/src/main/resources/logback-spring.xml` 单行改动:

```diff
-%d{HH:mm:ss.SSS} %-5level [%thread] %logger{0}:%L - %msg%n
+%d{HH:mm:ss.SSS} %-5level [%thread] [%X{traceId}] %logger{0}:%L - %msg%n
```

- MDC 为空时 `%X{traceId}` 渲染为空串,故 `[%X{traceId}]` 在无 MDC 的启动行/调度线程行会显示 `[]`——可接受(比 `-` 占位更好 grep 成对)。
- **落地顺序**:427 先合(0342 §4.6 冲突表);本票分支从 main 起,427 合入后 rebase 再改这一行——避免同文件 add/add 冲突。

### 3.4 0342 §4.5 的两条硬约束(照抄执行)

1. pattern 只写一次(427 建、428 改),别在别处再定义 pattern;
2. `traceId` 必须在 `finally` 清 —— 线程池复用串号是后续所有日志分析的地基。

### 3.5 宪法变更标注

**架构破坏(轻)**:本票解除 AGENTS.md「不加 MDC/关联 ID」的约束,范围为**进程内请求级 traceId**(`AccessLogFilter` 一处 put/remove + pattern 一处 `%X`)。不做跨服务传播、不做响应头、不做 MDC 之外的可观测基建。

## 4. 验收标准 / 测试

- **单元**(`AccessLogFilterTest`,直接调 `filter.doFilter(...)` 同步线程):
  - chain 内 `MDC.get("traceId")` 为 8 位十六进制;入口前预置 stale 值被覆盖;
  - `doFilter` 返回后 `MDC.get("traceId") == null`(清理实锤);
  - 访问日志事件的 `MDCPropertyMap["traceId"]` 与响应期一致(logback `ListAppender` 断言,证明 pattern 拿得到)。
- **单元**(`GlobalExceptionHandlerTraceIdTest`):5xx 分支 `ApiError.traceId` == 当前 MDC;4xx 分支为 `null`。
- **集成**(api.http 无法造 5xx → 集成补一条):端点抛未归类异常时响应 `traceId` 匹配 `^[0-9a-f]{8}$`,且与同请求 ERROR 事件 MDC 一致。
- **OpenAPI**:`/v3/api-docs` 的 `ApiError` schema 含 `traceId`(nullable)。
- `gradle build` + `integrationTest` 绿;`bootRun` 能启动。

## 5. 手工测试用例(供 QA/manual)

- [ ] dev(8081)任意 4xx(如不存在的项目 key)→ 响应体 `traceId` 为 `null`,该行日志 `[]` 段为空
- [ ] 人为制造 5xx(停掉 Postgres 后调一次读端点)→ 响应体 `traceId` 为 8 位十六进制,`docker logs yz-dev-api-1` 里同一 id 的 ERROR 行带完整栈
- [ ] 连续打 3 次请求 → 三次 traceId 互不相同(线程复用不串号)

## 6. 开放决策(已按票面 + 0342 取窄,无需再拍)

| # | 问题 | 取法 | 依据 |
|---|---|---|---|
| D1 | 4xx 是否也给 traceId | **不给** | 票面「仅 5xx(及可选 4xx)」+ 0342 §4.5「不要扩成所有响应」 |
| D2 | 前端是否展示 traceId | **不做** | 票面标「可选」,做了要连带 web 改动与 api.http,超本票 |
| D3 | 是否回写 `X-Request-Id` 响应头 | **不做** | 票面未提;改响应头是契约变更,且非目标已写明 |

## 7. As-built

**新文件 `general/TraceId.kt`**:`KEY = "traceId"` + `newId()`(UUID 前 8 位)+ `current()`(读 MDC)。filter 与 `GlobalExceptionHandler` 都只经此对象,不散落字面量。

**`AccessLogFilter`**:`MDC.put` 在建 `ContentCachingRequestWrapper` 之前,`MDC.remove` 在 `finally` 的最后一行(**访问日志行之前不能清**,否则访问行自己丢 id)。`shouldNotFilter`(`/scalar`、`/v3/api-docs`、`/error`)照旧不设 MDC。

**`ApiError` + `GlobalExceptionHandler`**:`ApiError` 加 `traceId: String? = null`(第 5 个参数,前四个位置不变,`validation` 处的位置构造无需改);`error()` 组装时 `traceId = if (status.is5xxServerError) TraceId.current() else null`。4xx/2xx 不动。

**测试**

- 单元 `general/AccessLogFilterTest`(3 例):chain 内 8 位十六进制且覆盖 stale 残留;请求结束 MDC 为 null;连续两次请求 id 不同;访问日志事件的 MDC map 与 chain 内值一致(logback `ListAppender`,证明 pattern 的 `%X` 拿得到)。
  - 实现细节:AccessLogFilter 的 logger 是**具名** `"yangzhou.api.access"`,不是类名 logger(测试里挂 appender 必须按具名)。
- 单元 `error/GlobalExceptionHandlerTraceIdTest`(2 例):5xx 体 `traceId` == 当前 MDC;4xx 为 null。
- **集成黑盒 5xx 未做**:本仓无「可稳定触发 500」的端点(所有业务异常都有专属映射),注入故障属人为改代码 → 黑盒 5xx 走手工用例(§5 第 2 条),不为测试在生产线开口子。
- `api.http` §16 增一段:404 错误体 `traceId === null`(字段存在性 = 契约)。

**filters 顺序(实现时发现,已改)**:`AccessLogFilter` 原来排在最末(默认 order),导致 Spring Security 的 `FilterChainProxy`/`AnonymousAuthenticationFilter` DEBUG 行比 MDC 建得早、id 落成 `[]`——401 排障恰恰要看这几行。加 `@Order(Ordered.HIGHEST_PRECEDENCE)`(早于 `springSecurityFilterChain` 的 -100)。

实跑(8092,test profile):

```text
04:04:54.748 DEBUG [http-nio-8092-exec-1] [e2f4bd78] FilterChainProxy:227 - Securing GET /api/projects/ZZZZZZ
04:04:54.765 DEBUG [http-nio-8092-exec-1] [e2f4bd78] access:65 - method=GET path=/api/projects/ZZZZZZ status=401 durationMs=30
```
同一 id 贯通安全链与访问行;启动行/调度行无请求 → `[]`。

**pattern(427 合入后落地)**

`logback-spring.xml` 的 `PATTERN` 加 `[%X{traceId}]`(放在 `[线程]` 之后、`class:line` 之前)。427 已进 main(33492e0e),本分支 rebase 后改这一行。

**测试补充**:`GlobalExceptionHandlerTraceIdTest` 增一例断言 **5xx 的 ERROR 日志事件** MDC 值 == 响应体 `traceId`(ListAppender 抓事件),即「ERROR 行与控制台 id 一致」不依赖黑盒 500。