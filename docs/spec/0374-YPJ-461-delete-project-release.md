# 0374 — YPJ-461:删除项目连带清 Release(有 release 的项目永远删不掉)

> 票:YPJ-461(V42 插队缓冲区,预估 2h)。发起于 YPJ-460 ACME 种子脚本(实锤 2026-12-12 dev 库)。
> ⚠️ **与票面口径不同(请人复核)**:票面验收写「`release_item` / `release_item_history` → `release`,先子后父」;本 spec **只清 `release_item` 与 `release`,不清 `release_item_history`** —— 依 `V65__release_item_history.sql` 头注释 + spec 0135「history 行永不删(release 删除也不清,审计靠它)」。删 history 会推翻既有审计语义,不在本票授权范围。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `persistence/repository/Repositories.kt` `ProjectDeletionRepository` | 新增 `purgeReleaseItems(pid)`、`purgeReleases(pid)` |
| `api/business/project/ProjectService.kt` `delete()` | 在 `purgeMilestones` 之后、`deleteProject` 之前调用两条 purge |
| `api/src/test/.../ProjectServiceUnitTest.kt` | `DeleteProject.purgesInFkOrder` 补两条有序校验 |
| `api/src/integrationTest/.../ProjectDeletionApiTest.kt` | 新增用例:建项目 + planned release + 挂 item + 发布一个 → 删项目 204,库内 release/release_item 清零、history 保留 |
| `backend/script/api.http` | 第 24 节「清场:删项目」补带 release 的用例 |
| `docs/spec/V30/0135`、`docs/spec/legacy/0046` | 不修订(0135 的「永不删」是本 spec 依据;0046 的删项目链由本 spec 补一条);本 spec 即新增约束的真相源 |

## 1. 设计

- **清法**:`DELETE FROM release_item WHERE release_object_id IN (SELECT object_id FROM release WHERE project_object_id = :pid)` → `DELETE FROM release WHERE project_object_id = :pid`。
  - `release_item` 是无 FK 的弱引用叉表(V64),不先清会留下指向已删 release 的孤儿挂接行;执行顺序仍是先子后父(票面口径的那半条照做)。
  - `release_item_history` **原样保留**:它是审计链(V65 明确永不删),release 本体删除后 history 行本就允许悬空 —— `ReleaseService.delete` 走同一口径(有成员拒删,但历史行随 release 消失留空)。
- **已发布(released)release**:项目物理删是 admin 清场(`adminGuard.requireAdmin()`,spec 0177),**不施加「终态 release 不可删」那条单 release 守卫** —— 整体清场语义优先,否则带已发布 release 的项目依旧删不掉。这是票面验收第 3 条「建议允许」的落地。
- **删除预览**(`deletion-preview`)不加 release 计数:票面未要求,前端也无对应字段(开放决策 1)。
- 附带效果:YPJ-460 种子脚本里「先摘挂接再删 release」的绕行可删(本票不动 YPJ-460 脚本,留其后续清理)。

## 2. 现状实锤

- 生产路径报错(2026-12-12,dev 8081 `yangzhou_dev`):
  `ERROR: update or delete on table "project" violates foreign key constraint "fk_release_project" on table "release"`。
- 约束事实(读迁移):`V63__release.sql:21` 是**唯一**指向 `project` 的 release 侧 FK;`V64__release_item.sql`、`V65__release_item_history.sql` 均无 FK(弱引用,注释写明「挂接清理走代码路径」)。
- 因此本票的最小充分改动 = purge `release_item` + `release`,不是「所有 release 侧表都得清」。
- `ProjectService.delete()` 现有链:`requirements → item_group_members → items → item_groups → item_group_types → item_types → milestones → statuses → project_views → clearLastProjectKey → project`(spec 0046);release 从未进链(YPJ-191 把 Release 做成独立实体后没回填)。

## 3. 用例矩阵

| # | 用例 | 断言 |
|---|---|---|
| 1 | 单测 `DeleteProject.purgesInFkOrder` | `purgeReleaseItems` 在 `purgeReleases` 之前、两者在 `deleteProject` 之前(ordered verify) |
| 2 | 集成:项目 + planned release + 挂 item → 删项目 | 204;`release` / `release_item` 该 pid 下 0 行 |
| 3 | 集成:项目 + 已发布(released)release → 删项目 | 204(不再 409),release 行清零 |
| 4 | 集成:上述删除后 | `release_item_history` 行数**不变**(审计保留) |
| 5 | 集成:对照组项目(无 release) | 仍 204,不受影响 |

## 4.1 As-built(2026-12-21,老二)

- 修复后:`gradle build` 绿;`:api:integrationTest` 全量 12m22s 绿(含新增用例 5 条矩阵全覆盖)。
- 反向探针(未提交):注释掉 `purgeReleaseItems`/`purgeReleases` → 新用例红,日志与实锤报错完全同形:
  `ERROR: update or delete on table "project" violates foreign key constraint "fk_release_project" on table "release"` → HTTP 409;还原后 204。
- `release_item` 断言按 release 对象 id 直接计数(不经 join release),所以旧写法的「join 后恒 0」假绿不存在。
- 未动 `release_item_history`(审计口径保留);本票自验只到 build + integrationTest,api.http/e2e 实跑归 QA。

## 4. 验收标准

1. `gradle build` 与 `gradle integrationTest`(api 模块全量)绿;新用例在修复前必红(反向探针,取证记 As-built)。
2. 删项目对「无 release」「planned release」「released release」三类项目均 204。
3. `backend/script/api.http` 第 24 节含带 release 的清场用例。
4. e2e / api.http 实跑归 QA;本票自验只到 build + integrationTest。

## 5. 开放决策(未在本票落地)

1. `deletion-preview` 是否显示 release 数?**本轮不做**(票面未要求;加字段是契约变更,需单独立票)。
2. `milestone_item`(V55 同类弱引用叉表)在删项目时同样留孤儿 —— 症状与 release_item 同型,但不在本票范围;**建议另立票**(同型清扫)。
3. `release_item_history` 是否该随项目物理删?**保留**(见文首 ⚠️,待用户复核确认)。