# Spec 0336 — YPJ-566 通知列表排序修复(按创建时间,不再拿随机 UUID 当时间)

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | `GET /api/notifications`(`NotificationService.list`);web 通知页 `/notifications`(列表顺序);AppNav 铃铛未读数走 `unread-count`,不受影响。**无新增入口** |
| 数据面 | 无 migration、无列变更;只读 `notification` 表(`created_at` / `id` / `read_at` 均已有),不写 |
| 视图 | 通知页列表顺序变为:未读在前 → 同组按 `createdAt` 倒序 → 同刻按 `id` 倒序;新通知(QA 打回类)回到未读区顶部可见;50 条截断改为截「最新 50」 |
| 可观测面 | 无(log 类改动不涉及) |
| 反向操作 | 纯读路径排序,无状态写入;revert 一个比较器即回退,无数据影响 |

## 1. 需求

### 1.1 范围

修复 `NotificationService.list()` 的排序:现在同组内按 `objectId` 降序,而 `Notification.objectId` 是 `UUID.randomUUID()`(v4,随机、不携带时间序)→ 同组顺序随机,叠加 `.take(50)` 会把最新通知(含 QA 打回类)随机挤出列表 / 沉底。改为按真实时间排序,同刻用单调 `id` 兜底。

### 1.2 非目标

- 不做 SQL 下推(`ORDER BY ... LIMIT 50` 归 YPJ-576;本票只修语义,576 下推时必须保留本票排序语义)。
- 不改「未读在前」的分组口径、不改 50 条上限、不改 `action` 读时现算。
- 不改前端(通知页原样渲染后端顺序)。

## 2. 现状实锤(改前)

| 项 | 值 | 位置 |
|---|---|---|
| 排序比较器 | `compareByDescending<Notification> { it.readAt == null }.thenByDescending { it.objectId }` | `backend/api/src/main/kotlin/yangzhou/api/business/notification/NotificationService.kt:212` |
| objectId 生成 | `UUID.randomUUID()`(v4,随机) | `backend/persistence/src/main/kotlin/yangzhou/persistence/Entities.kt:392` |
| 截断 | 排序后 `.take(50)` | `NotificationService.kt:213` |
| 历史 | 原实现为 `.thenByDescending { it.id }`(identity 单调,正确);YPJ-106 迁移 objectId 时(commit `0cc8e799`,spec 0083)机械替换为 `objectId` 致排序失真 | `git log -L` 实锤 |
| 时间列 | `notification.created_at timestamptz not null default now()`,实体 `createdAt: Instant = Instant.now()` | `V15__notification.sql:19`、`Entities.kt:400` |
| 既有测试 | `NotificationServiceUnitTest.ListView.unreadFirstCapped50AndActionComputed` 只断言首条未读 + 截断 50,未断言同组时间序 | `api/src/test/.../NotificationServiceUnitTest.kt:219` |

## 3. 术语

- **同组**:未读组(`readAt == null`)与已读组(`readAt != null`)。
- **同刻**:两条通知 `createdAt` 相等(JDBC 落库为微秒精度,同批写入可能相等)。

## 4. 数据语义

无 schema 变更。排序键:`readAt == null` 优先 → `createdAt` 降序 → `id` 降序(identity 自增,同刻写入的稳定兜底;`objectId` 不再参与排序)。`take(50)` 仍在排序后执行。

## 5. 分支真值表

| 通知 A | 通知 B | 列表顺序 |
| --- | --- | --- |
| 未读,createdAt 较新 | 未读,createdAt 较旧 | A 在 B 前 |
| 未读 | 已读(任意时间) | 未读在前 |
| 已读,createdAt 较新 | 已读,createdAt 较旧 | A 在 B 前 |
| 同组,createdAt 相等,id 较大 | 同组,createdAt 相等,id 较小 | id 大的在前 |
| 同组,objectId 随机值任意 | — | **不影响顺序**(不再作排序键) |
| 未读 > 50 条 | — | 取未读中最新 50 条;新建的未读(如 QA 打回)必在列表内且靠前 |
| 未读 ≤ 50 条,未读 + 已读 > 50 条 | — | 未读全部保留,已读取最新补齐到 50 |

## 6. 详细设计

| 文件 | 改动 |
|---|---|
| `NotificationService.kt` | `list()` 比较器改为 `compareByDescending<Notification> { it.readAt == null }.thenByDescending { it.createdAt }.thenByDescending { it.id }`;Kdoc 注释同步为「未读在前,同组按创建时间倒序(id 兜底),最近 50 条」 |
| `NotificationServiceUnitTest.kt` | `ListView` 新增两例(见 §7) |

否决的备选:

1. **继续用 `objectId` 降序**(现状)→ 随机 UUID 无时间序,已实锤致乱序,否决。
2. **只用 `createdAt` 降序** → 同刻写入(微秒精度)顺序不稳定;补 `id` 兜底,零成本。
3. **本票直接 SQL 下推**(`@Query ... order by ... limit 50`)→ 与 YPJ-576 改动面重叠、同人串行;本票只修语义,下推由 576 做并保留本排序语义(未读在前 → createdAt 降序 → id 降序)。

## 7. 验收标准 / 测试用例

单测(`NotificationServiceUnitTest.ListView` 新增,必须带):

- `unreadGroupOrderedByCreatedAtDescNotByObjectId`:构造未读组多条,`objectId` 随机(刻意让「时间最新者 objectId 最小」),`createdAt` 交错 → 断言列表按 `createdAt` 倒序,不受 objectId 影响。
- `sameCreatedAtTieBrokenByIdDesc`:同组同 `createdAt` 两条,id 大者在前。
- 既有 `unreadFirstCapped50AndActionComputed` 等全绿。

手工测试用例见 `docs/testing/manual-cases/2026-12-18-YPJ-566.md`。

## 8. 开放决策清单

- 无两可设计,无需用户拍板。交接备注:**YPJ-576 下推 SQL 时须保留本票排序语义(未读在前 → createdAt 降序 → id 降序,limit 50)**。
