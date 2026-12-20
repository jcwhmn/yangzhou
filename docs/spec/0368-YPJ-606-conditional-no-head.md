# 0368 — YPJ-606 ConditionalGet 无头不算版本元组(契约变更:无头 200 不带 ETag)

> 2026-12-20 立项(二轮 review §2-P0-2;spec 0362 §2「无头不算版本」口径的补落地)。PM 拍板契约变更可行(2026-12-20「606 给你,开始」)。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | `/api/projects/{key}/board`、`/api/projects/{key}/items`(均经 `ConditionalGet.respond`) |
| **数据面** | 无迁移;纯代码 |
| **契约** | **变更**:无头请求的 200 响应**不再带 ETag**(Cache-Control 保留);带头行为逐字不变 |
| **前端** | 需同步:304 引导链会断(见 §2);`apiEtag` 签名不变 |
| **反向操作** | revert 本票 commit + 前端占位头去掉,即完全回退 |

## 1. 后端(`ConditionalGet.kt:31`)

现状:每次请求都算 `responseVersionTuple`(board/items 每请求最重一条 SQL),无头请求白付。

改:`respond` 里 `ifNoneMatch == null` 早退——`projectByKey` 404 门保持,直接 `200 + Cache-Control(no-store, private) + body`,**不算版本元组、不带 ETag**。

分支真值表:

| 请求 | 版本 SQL | 响应 |
|---|---|---|
| 无头 | **0 条** | 200 + 体 + Cache-Control,**无 ETag** |
| 带头未命中 | 1 条 | 200 + 体 + ETag + Cache-Control(同现状) |
| 带头命中 | 1 条,无 body 装配 | 304 + ETag(同现状) |

`matches`/`etagOf`/投影互不串用等语义逐字不动;`ItemController`/`ItemGroupController` 调用点不动(仍传 `ifNoneMatch`)。

## 2. 前端引导链修复(票面未覆盖,本 spec 补)

**问题**:挂载/手刷传 `null`(无头)→ 新模型下拿不到 ETag;首次轮询 `etagRef.current` 也是 `null` → 同样无头 → `etagRef` 永远存不进值 → **304 机制整体失效**(旧模型靠「无头也回 ETag」引导)。

**修法**(`useBoardData.ts:100`):轮询路径 `etagRef.current == null` 时发占位弱标签 `W/"init"`(必不命中 → 200 + ETag,引导一次,付一次版本 SQL);此后每 tick 带 `etagRef` 正常命中 304。挂载/手刷保持无头(省版本 SQL,正是本票收益);`boardRes.etag ?? etagRef.current` 保留——无头 200 不再冲掉已有 ETag。

轮询会话账:修后 = 1 次引导 SQL + (N−1) 次 304;修前(593)= N 次 + 每次挂载/手刷 1 次。净收益为正。

## 3. 非目标

- 不动 `matches`/弱比较语义;不动 Cache-Control;不做 SSR 相关改动(`apiEtag` 仅客户端轮询用);不删旧 api.http 用例(改写断言)。

## 4. 验收标准

1. api.http:board 无头 200 无 ETag(断言头缺失);带 `If-None-Match`(旧 ETag)未命中 → 200 带 ETag;命中 → 304 无体。
2. 后端集成测试:上述三分支 + 无头不付版本 SQL(SQL 计数断言,若既有 harness 有则复用,否则留语义断言)。
3. 前端单测:占位头引导一次后 `etagRef` 有值;无头 200 不冲掉既有 ETag。
4. e2e:`board-order.spec.ts` 绿(看板主路径)。
5. 手测:board p50/p95 对比修前(少一条重 SQL 的量,并入 608 终测)。

## 5. 开放决策清单

- 外部脚本依赖「每个 200 都有 ETag」者会受影响(仓内未发现;API 无第三方消费者)——已随契约拍板一并确认。
