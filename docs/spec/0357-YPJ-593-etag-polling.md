# spec 0357 — YPJ-593 /board、/items 加弱 ETag + If-None-Match(轮询命中 304)

> 来源:票面(`docs/planning/2026-12-18-性能体检.md` §D12、`docs/planning/2026-12-19-性能优化review.md` §4-P2 10)。预估 16h → 2 个垂直切片,每切片各自可合并、各自验绿。契约**纯加法**。

## 1. 目的与范围

30s 轮询的 `/api/projects/{key}/board`、`/api/projects/{key}/items` 每次全量装配 + 序列化 + 传输(294KB / 310KB,gzip 后仍付费)。命 304 后:不装配、不序列化、不传体——只剩 1 次版本聚合查询(项目内几百行索引扫)+ 读门。

范围外见 §6。

## 2. 契约

| 项 | 定义 |
|---|---|
| ETag | 弱校验 `W/"<projectKey>-<投影标记>-<16 位 hex>"`;hex = SHA-256(版本元组) 前 16 位 |
| 请求头 | `If-None-Match`:RFC 9110 弱比较——忽略 `W/` 前缀、逗号分隔多值任一匹配即命中、`*` 命中 |
| 命中 | **304**,无体(无 Content-Length 体),带同一 ETag + 下方 Cache-Control |
| 未命中 | **200**,响应体逐字不变(字段/顺序/类型),带 ETag + 同一 Cache-Control |
| 投影区分 | `/items?view=nav` = 标记 `nav`;`/items` = `items`;`/board` = `board`(三套版本互不串用) |
| 无 If-None-Match | 与现状完全一致:不算版本、不加头以外零开销 |
| 读门 | `projectGuard.requireMember(key)` 仍在版本计算之前 → 403/404 现状不变、不带头 |
| Cache-Control | `private, no-store`(理由与票面「no-cache」的差异见 §8-1) |

## 3. 版本元组(哪些变化必须换 ETag)

一次聚合 SQL(项目内每条子查询走索引扫,量级 550 行;每请求 1 次往返)。凡影响响应体的表都在内:

| 表 | 聚合 | 覆盖 |
|---|---|---|
| `item` | count + max(updated_at),`deleted_at is null` | 增/删/改票、status/assignee/estimate/title |
| `item_attribute` | count + max(updated_at)(join item 限项目) | 属性值 |
| `item_label` | count + max(updated_at) | 标签 |
| `requirement` | count + max(updated_at) | 装配需求 |
| `item_dependency` | count + max(created_at) | 阻塞派生 |
| `item_status_history` | count + max(updated_at) | startedAt / completedAt |
| `time_entry` | count + max(created_at)(项目内) | totalMinutes 落账值、运行中集合 |
| `board_item_order` | count + max(updated_at) | boardOrder |
| `item_group` | count + max(updated_at)(项目) | activeGroups(name/status) |
| `item_group_member` | count + max(created_at)(组属项目) | sprint 归属、看板集合 |
| `status` | count + max(updated_at)(项目) | status 名/图标/类型 |
| `attribute_definition` | count + max(updated_at)(**workspace 级**) | 属性/标签显示名 |
| `member` | count + max(updated_at)(**workspace 级**) | assignee 显示名/头像 |
| 项目行 | `project.updated_at` | 项目本身 |

> 无 `updated_at` 列的表(如 `time_entry` / `item_dependency` / `item_group_member`)按实际 schema 取 `created_at` + count;无审计列则只 count。实现时以「扫全部迁移历史后的最终 schema」为准(台账 A136 同源教训)。

**运行中计时器**:响应里 `totalMinutes` 对 `ended_at is null` 的计时行按「now 折算」,行不变而值在变。故若项目存在运行中计时行,元组追加 `date_trunc('minute', now())`——分钟数每分钟换一次版本(否则永远 304 = 分钟数冻结)。无运行中计时行时不加,保 304 命中率。

## 4. 切片划分

| 切片 | 改动面 | 独立可验 |
|---|---|---|
| **S1 后端** | ①`ProjectVersionRepository` 版本聚合(`@Query`,单条)②`ItemController.list` / `ItemGroupController.board` 接条件 GET(算版本 → 比对 → 304 或无体装配)③集成测试(§7)+ `backend/script/api.http` | 客户端不变;不带头的请求逐字同现状;带头命中 304 |
| **S2 前端** | ①`lib/api.ts` 新增 `apiEtag<T>(path)` → `{notModified:true} \| {data,etag}`(不动 `api()` 签名,零波及)②`useBoardData` 轮询 tick 带上次 ETag,304 时跳过 `setItems`/`setActiveSprints`③vitest | 无 304 时行为不变;304 时零 setState |

## 5. 分支真值表

| 场景 | 改前 | 改后 | 断言 |
|---|---|---|---|
| 首打(无头) | 200 + 全量体 | 200 + 全量体 + ETag | 体逐字一致、无 304 |
| 同项目无写再打(带头) | 200 + 全量体 | **304 无体** | 状态 304、体空、ETag 与上次相同 |
| 改票标题后 | 200 | 200 新 ETag(旧头不命中) | ETag 变化 |
| 挪板序后 | 200 | 200 新 ETag | 同上 |
| 记工时 / 属性 / 标签 / 装配需求 / 状态改名 / 成员改名 后 | 200 | 200 新 ETag | 同上 |
| 运行中计时器,1 分钟内再打 | 200 | 304 | 分钟内命中 |
| 运行中计时器,跨分钟再打 | 200 | 200 新 ETag | 分钟粒度换版本 |
| `/items?view=nav` 与 `/items` 头互串 | — | 各自 304 命中各自 | 拿全量 ETag 打 nav → 200 |
| 头格式:`W/"x"` / `"x"` / `*, "x"` | — | 按弱比较命中 | 前缀与逗号解析正确 |
| 非项目成员(403) | 403 | 403 | 无 ETag 头 |
| 客户端 `api()` 老调用 | 200 | 200 | 前后端解耦,老客户端零感知 |

## 6. 不做

- 不加分页、不加 `since` 增量游标、不加 `Last-Modified`(票面「不做」段)。
- 不动 `/gantt`、`/backlog`、`/sprints`、`/projects/{key}` 等其他轮询端点(后续单独票)。
- 不做响应体服务端缓存:304 只省装配+序列化+传输,版本查询照付。
- 不改 DTO 字段、状态码语义、DB schema(不建 version 列、不加触发器,见 §8-2)。

## 7. 验收标准

- 集成测试:§5 全部行(200/304/写后换版本/投影隔离/弱比较/403);写后换版本对 §3 每张表至少 1 例。
- 单测:If-None-Match 解析(弱前缀、逗号多值、`*`、无体 304);版本元组拼接纯函数。
- `backend/script/api.http`:两打(200 → 304)+ 一次改票后 200 新 ETag。
- 前端 vitest:`apiEtag` 200/304/无 ETag;`useBoardData` 304 不 setItems(引用不变)。
- `gradle build`(ktlint+覆盖率)+ `integrationTest` 绿。
- 票面清单:api.http 一条、`web/e2e/board.spec.ts`(QA)、manual test「30s 轮询 304 灰色」。

## 8. 开放决策(请人复核)

1. **`Cache-Control` 取 `private, no-store`** 而非票面的 `private, no-cache`:前端显式带 `If-None-Match`,不依赖浏览器缓存;`no-store` 才能让 JS 直接看到 304,也不在磁盘留私体(换个账号登录不会误吃旧缓存)。语义更强,属加法。
2. **版本用「每请求聚合 SQL」而非 `project.version` 列 + 触发器**:后者每请求只读 1 列、成本更低,但要新迁移 + 十几张表的触发器(改 schema、Flyway 历史不可逆)。本票按纯代码做;若后续仍觉版本查询贵,再立票。
3. **运行中计时器按分钟粒度换版本**:代价是「有人计时时该项目 304 命中率下降」;不做的代价是计时分钟数冻结。取前者(与现状每 30s 刷新一致)。

## 9. As-built

1. **S1 版本聚合**:`ProjectRepository.responseVersionTuple(projectObjectId)` 一条 `concat_ws('|', …)` 带 14 个子查询(item / item_attribute / item_label / requirement / item_dependency / item_status_history / time_entry / board_item_order / item_group / item_group_member / status / attribute_definition / member / project 行)。`ConditionalGet`(api/general)取 SHA-256 前 16 位 → `W/"<projectKey>-<投影>-<hex>"`,RFC 9110 弱比较(`W/` 前缀、逗号多值、`*`),命中回 304 无体 + `Cache-Control: private, no-store`;`projectGuard.requireMember` 仍在版本计算之前(403/404 不带头)。
2. **两处实锤口径修正(集成测试抓出)**:
   - `board_item_order` 的 `move`/`apply` 走 `saveRow` 写 position,实体 `updatedAt` 是普通 `val`(无 `@LastModifiedDate`)→ 按 `max(updated_at)` 聚合**永远 304**(挪板序不换版本)。改为按 `item_object_id||position` 的 `md5(string_agg)` 值聚合。
   - `item_dependency` 无 `updated_at` 列,删除+新增同 count 时 `max(created_at)` 可能同瞬 → 同样改值聚合。
3. **无审计列的表一律值聚合**:`status`(改名/图标/类型)、`member`(显示名/颜色)实体不映射 `updated_at`,按列值 md5,工作区级(任一成员改名 = 本项目换一次版本,可接受)。
4. **运行中计时器**:`sum(COALESCE(minutes, FLOOR(EXTRACT(EPOCH FROM (COALESCE(ended_at, now()) - started_at)) / 60)))` 已是分钟口径,跨分钟才换版本;首版另加 `date_trunc('minute', now())` 桶属冗余,已删。
5. **S2 前端**:新增 `apiEtag<T>(path, etag, opts)` 独立于 `api()`(不改既有签名,零波及);401 分支抽 `handleUnauthorized` 两处复用——**SSR 语义必须保留**:无 `window` 时不抛「未认证」而按普通错误体兜底(首版回归被既有单测抓出)。`useBoardData` 用 `etagRef` 存上次 ETag,轮询带 `If-None-Match`,304 时整板沿用(引用不变、零 setState);挂载/手刷不带旧头。
6. **验证**:backend `build` 绿(ktlint + 覆盖率门);`integrationTest` **626 / 0 fail**(12m23s);web `vitest` **1213 绿**、`format:check` 绿、`ratio` 2863/178 = 16.08(≥8);`api.http` 三段条件 GET(200 带 ETag / 同头 304 / 写后 200 新 ETag)归 QA(8082)。
7. **已知成本/未做**:每请求仍付 1 次版本聚合 SQL(prod 数据量实测 ~41ms,命中 304 也付);要再降需 `project.version` 列 + 触发器(§8-2,改 schema)。