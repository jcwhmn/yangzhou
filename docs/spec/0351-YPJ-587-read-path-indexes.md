# 0351 — YPJ-587 读路径补缺失索引(milestone_item / release_item / board_item_order / item_activity)

> 2026-12-19 立项(V40 性能二轮 P0,剧本 `docs/planning/2026-12-19-V40-性能二轮-排期.md` §1 序 2)。
> 来源:`docs/planning/2026-12-19-数据库读取审计.md` §4。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | 四个读路径:`milestone_item.findByItemObjectId`(item 详情)、`release_item.findByItemObjectId`(ReleaseService)、`board_item_order.findByItemObjectId/In`(board 加载与拖拽)、`item_activity.findByKindAndCreatedAtBetween`(站会快照) |
| **数据面** | 新迁移 `V109__read_path_indexes.sql`:纯 `create index`,不动表结构、不动数据;回滚 = `drop index` |
| **视图** | 无变化(索引只影响执行计划) |
| **可观测面** | 无新事件;`pg_indexes` 多 4 行 |
| **反向操作** | `drop index idx_*` 即可完全回退(无迁移数据) |

## 1. 目的与范围

补 4 条缺失索引,让上表 4 条读路径从全表扫转为索引扫。

**范围修正(与票面的差异,显要标注)**:票面写「5 个缺失索引」,其中 **`item_git_ref(repo, kind, ref)` 并不缺** —— `V12__github_config.sql:40` 的 `uk_item_git_ref_repo_kind_ref unique (repo, kind, ref)` 在 Postgres 里就是一个同序唯一索引,`findByRepoAndKindAndRef` 已可用。故本票只建 **4** 条(不重复建同列索引=白占写放大)。

**非目标**:
- 不改任何查询 SQL、不动 `@Query` 形状。
- 不碰「可选」两条:①`notification(recipient_member_object_id, created_at desc) where read_at is null`;②`item_git_ref ... where kind='branch'` —— 等 596 验收数据再定,记入本 spec As-built。
- 不动 `item(project_object_id, status_object_id)` 等 4 个可选索引。

## 2. 术语

- **前导列**:B-tree 索引第一个列;`(a, b)` 索引可服务 `where a=?` 与 `where a=? and b=?`,不能服务 `where b=?`。
- **唯一约束即索引**:Postgres 的 `unique (x, y)` 自动建同名列序唯一索引,不再需要额外 `create index`。

## 3. 现状实锤(2026-12-19,迁移目录逐表核对)

| 表 | 现有索引 | 缺失的读路径 | 结论 |
|---|---|---|---|
| `milestone_item` | `uk_milestone_item_object_id`、`uk_milestone_item(milestone_object_id, item_object_id)` | `findByItemObjectId` | 前导列无 `item_object_id` → 补 |
| `release_item` | `uk_release_item_object_id`、`uk_release_item(release_object_id, item_object_id)` | 同上 | 补 |
| `board_item_order` | `uk_board_item_order_object_id`、`uk_board_item_order_project_item(project_object_id, item_object_id)`、`idx_board_item_order_project(project_object_id, position)` | `findByItemObjectId` / `findByItemObjectIdIn` | 补 |
| `item_activity` | `uk_item_activity_object_id`、`idx_item_activity_item(item_id, created_at desc)` | `findByKindAndCreatedAtBetween` | 补 `(kind, created_at)` |
| `item_git_ref` | `uk_item_git_ref_repo_kind_ref(repo, kind, ref)`、`idx_item_git_ref_item(item_id)` | — | **已覆盖,不建** |

## 4. 修法

`V109__read_path_indexes.sql`:

```sql
create index idx_milestone_item_item on milestone_item (item_object_id);
create index idx_release_item_item   on release_item (item_object_id);
create index idx_board_item_order_item on board_item_order (item_object_id);
create index idx_item_activity_kind_created on item_activity (kind, created_at);
```

命名显式(与 V108/V9 同风格,不用自动名);`CONCURRENTLY` 按 V108 拍板 D2 不用(表规模小)。

## 5. 验证用例矩阵

| 动作 | 断言 | 层 |
|---|---|---|
| `gradle build` + `integrationTest` | Flyway 应用 V109 成功、既有 4 条读路径的集成测仍绿(索引不改语义) | 迁移/集成 |
| `pg_indexes` 查询 | 4 个 `idx_*` 存在,且 indexdef 列序与设计一致 | 手工(验收票/596) |
| `EXPLAIN`(5 条查询) | 走 Index Scan / Bitmap Index Scan | 手工(8082 库,票面贴计划) |

## 6. As-built

- 只建 4 条,`item_git_ref` 已有唯一索引(见 §1)。
- 可选两条未做,理由同上。

## 7. 开放决策

- 无。索引是否生效以 596 验收票的 `EXPLAIN` 数据为准(测试库数据量小,Seq Scan 也可能更优)。
