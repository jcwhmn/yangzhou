# 0429 — 通知增量拉取:GET /api/notifications?since=&limit=

> YPJ-666。下游消费方:MIANYANG-90(flow-engine 通知消费队列化)。本票只提供接口能力,不改引擎、不改 schema、不写实现外的东西。

## 0. 影响面清单

| 面 | 变化 |
|---|---|
| 入口 | 仅 `GET /api/notifications` 新增两个可选查询参数 `since` / `limit`;Web 通知中心与首页轮询仍无参调用 → 行为逐字节不变;CLI 不涉及 |
| 数据面 | **只读** `notification` 表:按 `recipient_member_object_id` + `created_at` 过滤,同分按 `id` 升序;无 schema/迁移/写入 |
| 视图 | 无 UI 变化(增量模式只供 flow-engine 消费) |
| 可观测面 | 无新活动日志/指标/通知;非法参数复用 `GlobalExceptionHandler` 既有 4xx WARN 日志与 `ApiError` 形状 |
| 反向操作 | 只读,无撤销/恢复面;`markRead` / `readAll` / `unreadCount` 全不动,增量拉取不改 `read_at` |

## 1. 现状实锤(开工日 main)

- 入口:`NotificationController.list()` 无参 → `NotificationService.list()` → `NotificationRepository.findLatestForRecipient(meId)`。SQL 是「未读段取最近 50 UNION ALL 已读段取最近 50 → 未读优先/`created_at desc`/`id desc` → LIMIT 50」。
- 缺口:单次最多 50 条未读,一轮轮询间隔内突发 >50 条通知时较老未读被截断,且接口没有增量读法,队列侧无从补齐。
- 表 `notification`(`Entities.kt:394`):`id` identity、`object_id uuid`、`recipient_member_object_id`、`created_at timestamptz not null default now()`、`read_at timestamptz?` 等。
- 索引:`V108 idx_notification_recipient_created (recipient_member_object_id, created_at desc)`;`V111 idx_notification_recipient_unread ... where read_at is null`。
- 参数校验先例:`MetricsService.parseInstant` 用 `Instant.parse` + catch `DateTimeParseException` → `BadRequestException`;`GlobalExceptionHandler.badRequest` 统一返回 `ApiError(code/message/path/可选 fields)`。代码库当前没有 `@Validated` / `ConstraintViolationException` 处理器。
- `backend/script/api.http` 目前只有 `GET /api/notifications/unread-count`,**没有** `GET /api/notifications` 条目。

## 2. 需求(契约)

### 2.1 无参(向后兼容,逐字节不变)

`GET /api/notifications` → 200,旧语义不变:未读优先 + 最近 50 条 + 既有排序/字段/`action` 读时现算。

### 2.2 增量模式 `?since=<ISO8601>`

- `since` 为 ISO-8601 Instant(与 `createdAt` 同格式,例 `2020-01-01T00:00:00Z`),`Instant.parse` 解析,失败 → 400。
- 过滤:`recipient_member_object_id = 当前登录成员` AND `created_at >= since`(见 §6-1 边界读法)。
- 已读/未读都返回,`read` 字段照旧(`readAt != null`),不套「未读 50 优先」窗口。
- 排序:`created_at ASC, id ASC`。
- 条数上限:`limit`,缺省 50,最大 200。
- 返回形状与无参完全相同(`List<NotificationDto>`,含 `action` 读时现算)。
- 收件人过滤仍取 `memberService.current().objectId`,只看当前登录用户。

### 2.3 `?limit=<N>`

- 仅增量模式参与查询;`since` 缺省时,即使 `limit` 合法也不生效(旧路径完全不变),但参数校验仍执行(非法值照样 400)。
- 合法范围:`1..200` 的十进制正整数;缺省 50。
- 非整数/0/负数/>200 → 400。

### 2.4 校验与错误形状

- 非法 `since`(`since=not-a-date` / 空串)、非法 `limit` 均 fail-fast 返回 400,body 为既有 `ApiError`: `{code:"BAD_REQUEST", message:"...", path:"/api/notifications"}`(fields 可空)。
- 校验放在 `NotificationService`(抛 `BadRequestException`),复用既有 handler 统一形状,不进 DB。
- **否决的备选**:加 `@Validated` + `@Min/@Max/@Pattern` + 新增 `ConstraintViolationException` 处理器。需扩全局校验基础设施且错误 code 与既有 `BadRequestException` 分支不一致;按代码库先例(`MetricsService`)走 service 校验。

### 2.5 分页/续拉

- 调用方取上次响应最后一条 `createdAt` 作为下一次 `since`;同 `created_at` 并列由调用方按 `notificationId` 去重(已有能力)。
- 不加 `cursor` 字段、不改 `NotificationDto` 形状。

## 3. 详细设计(代码级)

### 3.1 `backend/persistence/.../Repositories.kt` — `NotificationRepository`

新增查询(不动 `findLatestForRecipient`):

```kotlin
/** YPJ-666(spec 0429):增量事件流;>= 含边界(续拉取最后 createdAt 不丢同分截断行,调用方按 notificationId 去重)。 */
@Query(
    """SELECT * FROM notification
       WHERE recipient_member_object_id = :recipientMemberObjectId
         AND created_at >= :since
       ORDER BY created_at ASC, id ASC
       LIMIT :limit""",
)
fun findByRecipientSince(
    recipientMemberObjectId: UUID,
    since: Instant,
    limit: Int,
): List<Notification>
```

- 索引复用 `V108 idx_notification_recipient_created`(向后扫描得 `created_at ASC`);同分 `id ASC` 可能需要 Incremental Sort。表规模小,**本票不改迁移**;实现期对 test 库跑一次 EXPLAIN 确认无全表扫描,若确需新索引另立票。
- 无 schema/迁移变更。

### 3.2 `backend/api/.../notification/NotificationService.kt`

- 从现有 `list()` 的装配段(批量 item/actor/project/status 查询、`action` 现算、`NotificationDto` 组装)抽出私有 `toDtos(rows: List<Notification>): List<NotificationDto>`;`list()` 改为 `toDtos(notifications.findLatestForRecipient(meId))`(返回 `emptyList()` 短路保留)。对外签名/行为不变。
- 新增重载:

```kotlin
fun list(since: String?, limit: String?): List<NotificationDto> {
    val sinceInstant = since?.let(::parseSince)      // 非法 → BadRequestException
    val limitValue = parseLimit(limit)                // 非法/越界 → BadRequestException;缺省 50
    if (sinceInstant == null) return list()           // 旧路径:limit 已校验但忽略
    val meId = memberService.current().objectId!!
    return toDtos(notifications.findByRecipientSince(meId, sinceInstant, limitValue))
}
```

- `parseSince`: `Instant.parse` + catch `DateTimeParseException` → `BadRequestException("since 须为 ISO-8601 Instant")`。
- `parseLimit`: null → 50;`toIntOrNull()` 失败 → `BadRequestException("limit 须为正整数")`;`!in 1..200` → `BadRequestException("limit 须在 1..200 之间")`。
- 常量 `INCREMENTAL_DEFAULT_LIMIT = 50`、`INCREMENTAL_MAX_LIMIT = 200`。
- `unreadCount` / `markRead` / `readAll` **不动**;`NotificationDto` 形状不动。

### 3.3 `backend/api/.../notification/NotificationController.kt`

```kotlin
@GetMapping("/notifications")
fun list(
    @RequestParam(required = false) since: String?,
    @RequestParam(required = false) limit: String?,
): List<NotificationService.NotificationDto> = service.list(since, limit)
```

`limit` 收 `String?` 由 service 解析,保证 `limit=abc` 也走 `BadRequestException` 统一文案;若收 `Int?` 会落到 `MethodArgumentTypeMismatchException`(文案「路径参数类型不合法」,有误导)。

### 3.4 `backend/script/api.http`

在通知相关区段(有可用 Bearer token 处)追加三条:

1. `GET {{host}}/api/notifications?since=2020-01-01T00:00:00Z&limit=5` → 断言 200、数组长度 ≤5、`createdAt` 非递减(逐项比较字符串)。
2. `GET {{host}}/api/notifications` → 断言 200、数组长度 ≤50。
3. `GET {{host}}/api/notifications?since=not-a-date` → 断言 400、`response.body.code == "BAD_REQUEST"`。

### 3.5 测试 `NotificationApiTest`(集成,新增用例)

- 增量过滤/排序/边界:造 `created_at` 固定的通知(接口造数后 jdbc 改 `created_at`,或直接 jdbc 插行)→ 断言 `< since` 不返回、`= since` 返回(§6-1 读法)、`created_at` 升序、同分按 `id` 升序、已读与未读都返回且 `read` 正确、他人通知不混入。
- `>50` 条边界:造 60 条未读 → 无参仍返回 ≤50(旧窗口);`?since=1970-01-01T00:00:00Z&limit=200` 一次返回 60 条;`limit` 缺省返回 50;`limit=5` 返回 5 条。
- 同 `created_at` 截断不丢(若采用 §6-1 `>=`):60 条同 `created_at`、`limit=50` 取前 50;以最后一条 `createdAt` 作下一次 `since` 能拿回全部 60(调用方按 `notificationId` 去重)。
- 400 负例:`since=not-a-date`、`limit=abc`、`limit=0`、`limit=-1`、`limit=201` 各自 400 且 body `code=BAD_REQUEST`;无 `since` 但 `limit=500` 也 400;无 `since` 且 `limit=5` 返回旧窗口(不被截成 5)。
- 无参回归:既有通知用例全绿;另断言无参返回仍是未读优先排序。

## 4. 手工测试用例(供 QA / manual test 阶段)

| 编号 | 步骤 | 期望 |
|---|---|---|
| T1 | api.http:`GET /api/notifications?since=2020-01-01T00:00:00Z&limit=5` | 200,`created_at` 升序增量且条数 ≤5 |
| T2 | api.http:`GET /api/notifications` | 200,无参行为不变(未读优先,最多 50) |
| T3 | api.http:`GET /api/notifications?since=not-a-date` | 400 统一错误形状(`code=BAD_REQUEST`) |
| T4 | backend 下 `./gradlew build integrationTest` | 全绿(含 `NotificationApiTest` 新增用例;需 Docker) |
| T5 | 手工(test 环境):me 账号造 60 条未读通知 → 无参拉取,再 `?since=1970-01-01T00:00:00Z&limit=200` | 无参 ≤50 且未读优先;增量一次返回 60 条且 `createdAt` 升序 |

## 5. 非目标

- 不改 schema/迁移(索引沿用 V108/V111;EXPLAIN 后确需新索引另立票)。
- 不加 cursor 字段、不改 `NotificationDto` 形状、不改 `action`/排序/其他通知读方法。
- 不改 web / CLI / 消费侧队列与水位记账(MIANYANG-90)。

## 6. 开放决策(请人复核)

1. **`since` 边界取 `>=`(与票面「`created_at > since`」字面不同,需确认)**:票面续拉句「since 取上一次返回的最后一条 `createdAt`,同一 `createdAt` 并列由调用方按 `notificationId` 去重」只有在含边界时才成立。严格 `>` 会在「同 `created_at` 行数 > `limit` 被截断」时永久漏掉同分剩余行(违背「一条不丢」;Windows 时钟与同事务批量写入下同分并非理论空集)。本 spec 取 `created_at >= :since`;若坚持严格 `>`,续拉需调用方回退时间或增加 cursor 字段(超出票面范围,需先拍板)。
2. **`limit` 无 `since` 时**:非法值仍 400,合法值忽略(旧路径不变)。与票面推荐读法一致。

## 7. As-built

- 后端按 §3 落地:`NotificationRepository.findByRecipientSince`(created_at >= since、created_at/id ASC、LIMIT)、`NotificationService.list(since, limit)` + 私有 `toDtos`/`parseSince`/`parseLimit`、`NotificationController` 两个可选 `@RequestParam`;`unreadCount`/`markRead`/`readAll` 与无参 `list()` 行为不变。
- 测试:单测 `NotificationServiceUnitTest.IncrementalList`(5 例,校验/默认 limit/忽略规则);集成 `NotificationApiTest` 新增 5 例(边界与同分截断续拉、>50 一次可见、limit 忽略、非法参数 400、收件人隔离);全量 `gradle build` 绿 + `gradle integrationTest` 绿(14m15s)。
- `backend/script/api.http` 已追加三个请求(增量/无参回归/非法 since 400)。
- EXPLAIN 实锤(test 库):`Index Scan Backward using idx_notification_recipient_created` + `Incremental Sort (created_at, id)`,无新增索引/迁移。
- 与 spec 偏差:无;§6-1 `since >=` 边界随 spec v1 通过。
