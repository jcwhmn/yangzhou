# spec 0273 — YPJ-418 item 活动日志二期:清单 / 依赖留痕

> 来源:YPJ-388 拆出(2026-12-10 用户拍板 B:拆独立票,当时不挂父子;2026-12-10 再拍板挂到容器票 YPJ-420 下)。
> 台账单一真相源:`docs/architecture/events-item-activity.md`(§三 kind 清单 / §四 缺口 / §五 拍板)。本票同步 §三、§四。
> 范围守住 388 的边界:**只补留痕,不动清单/依赖本身的语义**(勾选不高频记录、阻塞判定不动)。

## 影响面清单(五列)

| 面 | 答案 |
|---|---|
| 入口 | `POST /api/items/{itemId}/checklist`(加条目)、`DELETE /api/checklist/{entryId}`(删条目)、`POST /api/items/{itemId}/dependencies`(加依赖)、`DELETE /api/dependencies/{dependencyItemId}`(删依赖)。CLI/`api.http` 走同一组端点。`PATCH /api/checklist/{entryId}`(**勾选/改文本不改留痕**,见非目标)。 |
| 数据面 | 只写 `item_activity`(现表);迁移 **V92** 再扩 `ck_item_activity_kind` 白名单 22 → 26,不建表不加列。无存量回填。软删 item 时清单/依赖行随既有语义保留(软删只标记 `deleted_at`),活动行同样保留。 |
| 视图 | item 详情「活动」页签:新增 4 类行(通用 old→new 渲染,无新组件);清单页签/依赖列表本身不变。看板/甘特/表格/搜索不变。 |
| 可观测面 | 本票主体:4 个新 kind + `activityLabel` 4 键中文;台账 §三/§四 同回合更新。不进组时间线(那是组级事件)、不造通知。 |
| 反向操作 | 删条目/删依赖各一行(old 有值,new=null);**不做撤销**;软删后恢复 item,清单/依赖仍在且活动行仍在(与被删期间的行并存,顺序按时刻);同一条目"删了再加"产生两行(语义正确)。批量操作(如拉入处置)不涉及清单/依赖。 |

## ① 需求

### 范围

1. `checklist_added` / `checklist_removed`:加/删清单条目各一行;old=被删条目文本,new=新增条目文本,另一侧 null。
2. `dependency_added` / `dependency_removed`:加/删依赖各一行,old/new = 对方编号 `YPJ-N`(本 item 是被依赖方视角的一行,不双向写)。
3. 迁移 V92 扩 4 kind;`activityLabel` 加 4 键中文;台账 §三/§四 同步。
4. actor = 当前登录成员(与 388 同口径)。

### 非目标(写清为什么)

- **勾选 `done` 与改条目文本不记**(`PATCH /api/checklist/{entryId}`):勾选是高频噪声,台账 §五 拍板「评论区/勾选不进活动流」同款理由。
- 不记依赖的**环校验失败/阻塞态变化**(那是派生视图,不是编辑动作)。
- 不做清单/依赖的前端新渲染(通用 old→new 已够),不改 ActivityTab。
- 不改清单/依赖的权限、排序、级联语义;不引 schema 新列。
- 不补 `release_changed`/`milestone_changed`(YPJ-419,各自迁移)。

## ② 详细设计(代码级)

### 2.1 迁移 `V92__item_activity_checklist_dependency.sql`

照 V78/V81/V83/V91 惯例只扩白名单:

```sql
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in (...V91 全部 22 个...,
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed'));
```

无新表 → `AbstractApiTest.cleanDatabase()` 清单不动;`entities.puml` 不画 CHECK,不动。

### 2.2 抽公共写入口 `ItemActivityLogger`(新增 `backend/api/.../business/item/ItemActivityLogger.kt`)

现状:`ItemService.logActivity` 是 private(`ItemService.kt:1282`),清单/依赖 service 无法写。抽成一个薄组件,`ItemService` 私有方法改为一行委托(调用点零改动):

```kotlin
@Component
class ItemActivityLogger(private val activityRepo: ItemActivityRepository) {
    fun log(itemObjectId: UUID, kind: String, oldValue: String?, newValue: String?, actorId: UUID) {
        activityRepo.save(ItemActivity(itemObjectId = itemObjectId, kind = kind, oldValue = oldValue, newValue = newValue, actorMemberObjectId = actorId))
    }
}
```

- 不做接口/抽象类(只有一个实现);`ItemService.logActivity` 保留为薄委托,避免改 20+ 调用点。
- 备选(否决):让清单/依赖 service 注入 `ItemService` —— `ItemService` 已注入 `DependencyService`(ItemService.kt:63),反向注入成循环依赖;且把整张 item 写服务拖进 logger 调用链,口径过重。

### 2.3 `ChecklistService`

| 位置 | 改动 | 行 |
|---|---|---|
| `add`(:40) | save 之后 `log(item.objectId!!, "checklist_added", null, entry.text, actor)` | new = 条目文本 |
| `remove`(:74) | 删之前取条目 + item(现已有/补查)→ `log(item.objectId!!, "checklist_removed", entry.text, null, actor)` | old = 条目文本 |
| `update`(:55) | **不动**(勾选/改文本不留痕) | — |

- 新增注入:`ItemActivityLogger`、`MemberService`(取 `current()`;两者都无循环:`MemberService` 不依赖 item 业务 service)。
- 与业务写同事务(Spring `@Transactional` 已覆盖 `add`/`remove`)。
- 删条目的 item 归属:现码 `remove(entryObjectId)` 按 entry 找 item,补一行查询即可(已有 repository 方法)。

### 2.4 `DependencyService`

| 位置 | 改动 | 行 |
|---|---|---|
| `add`(:65) | save 之后 `log(itemId, "dependency_added", null, "${project.key}-${target.number}", actor)` | new = 对方编号 |
| `remove`(:95) | 删之前按 row 取 item / target / project → `log(itemId, "dependency_removed", "${project.key}-${target.number}", null, actor)` | old = 对方编号 |

- 编号口径与 DTO `number`(`"${project?.key}-${it.number}"`)一致;查不到项目/目标时回落 `?` 的不写(直接跳过留痕,防脏数据)——**实现时只对可解析的行留痕**,并在 As-built 说明。
- 新增注入:`ItemActivityLogger`、`MemberService`。

### 2.5 前端 `web/app/p/[key]/i/[itemId]/types.ts`

`activityLabel` 加 4 键:

```ts
checklist_added: "清单新增",     // new = 条目文本
checklist_removed: "清单删除",   // old = 条目文本
dependency_added: "依赖新增",    // new = YPJ-N
dependency_removed: "依赖移除",  // old = YPJ-N
```

ActivityTab 通用 old→new 渲染即可,不改组件。

### 2.6 真值表(状态 × 动作 → 行为)

| # | 动作 | 写入行 | old | new |
|---|---|---|---|---|
| T1 | 加清单条目「写集成测试」 | 1 × `checklist_added` | null | 写集成测试 |
| T2 | 勾选 / 取消勾选该条目 | **无行** | — | — |
| T3 | 改条目文本 | **无行** | — | — |
| T4 | 删条目 | 1 × `checklist_removed` | 写集成测试 | null |
| T5 | item X 加依赖 Y | 1 × `dependency_added`(写在 X 上) | null | `YPJ-Y` |
| T6 | 删该依赖 | 1 × `dependency_removed`(写在 X 上) | `YPJ-Y` | null |
| T7 | 加依赖时环校验失败 400 | 无行(先校验后写) | — | — |
| T8 | 软删 X 再恢复 | 存量行全保留;不新增行 | — | — |
| T9 | 重复删同一条目(第二次 404) | 无行 | — | — |

### 2.7 测试矩阵(实现时按 backend-testing skill 落地)

| 用例 | 断言 |
|---|---|
| U1 集成:清单加/删 | `GET /api/items/{id}/activity` 出现 2 行,kind/old/new 与 T1/T4 一致 |
| U2 集成:勾选与改文本 | 活动行数不变(T2/T3) |
| U3 集成:依赖加/删 | 2 行,old/new = `{key}-N`(T5/T6) |
| U4 集成:环校验失败 | 400,且活动行数不变(T7) |
| U5 集成:CHECK 白名单 | 直插非法 kind 被 DB 拒(扩白名单的存量断言模式,同 V91 用例) |
| U6 单测 | `ItemActivityLogger.log` 落库一次(若 jacoco 分支门禁需要;logger 无分支则免) |
| U7 前端单测 | `activityLabel` 4 键存在(ActivityTab 渲染已有通用用例) |

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-10-YPJ-418.md`(front matter 必填,CI `scripts/manual-cases.test.mjs` 会验):

1. item 详情「清单」页签加一条 → 「活动」页签出现「清单新增:写集成测试」。
2. 勾选该条 → 活动页签**无**新行。
3. 删除该条 → 「清单删除:写集成测试」。
4. 「依赖」加 YPJ-418 → 活动页签「依赖新增:YPJ-390」(对方编号)。
5. 删该依赖 → 「依赖移除:YPJ-390」。
6. 中文标签齐全,不露英文 kind。
7. `api.http` 对应段可复跑。

## 风险

- 依赖/清单被非请求上下文调用(如将来定时/批量)时 `memberService.current()` 会抛「未认证」——当前只有 controller 调用,已在设计里接受;若新增后台调用点,须像 387 的 `recordTransition` 一样显式传 actor。
- 活动行随 `purgeSubtree` 级联删(与 388 同);回收站软删期间行保留,恢复后与旧行并存,顺序按时刻。

## As-built(2026-12-10)

落地与 §② 一致,偏差两处:

| 文件 | 改动 |
|---|---|
| `persistence/.../V92__item_activity_checklist_dependency.sql` | 白名单 22 → 26(§2.1 原文照落) |
| `api/.../business/item/ItemActivityLogger.kt` | 新增 `@Component` 薄组件(§2.2) |
| `api/.../business/item/ItemService.kt` | 构造器加 `activityLogger`;私有 `logActivity` 体改一行委托(20+ 调用点零改) |
| `api/.../business/checklist/ChecklistService.kt` | `add`/`remove` 各一行留痕;`remove` 把内联 guard 提取为局部 `item`(行为不变,为取 `objectId`) |
| `api/.../business/dependency/DependencyService.kt` | `add`/`remove` 各一行留痕;编号解析不出(项目/目标已不可查)→ 跳过留痕,删除照常 |
| `web/.../i/[itemId]/types.ts` | `activityLabel` 加 4 键(§2.5) |
| `backend/script/api.http` | 补 418 段(清单加/勾改/删 + activity 核对;原先无清单段) |
| `docs/architecture/events-item-activity.md` | §三 24 → 26 行、§四 缺口 8 置 ✅ |

测试落地:

| 用例 | 位置 |
|---|---|
| U1/T1/T2/T3/T4/T9 | `activity/ActivityChecklistDependencyApiTest` 第 1 例 |
| U3/T5/T6/T7 | 同文件第 2 例(含不双向写) |
| U7 | `ActivityTab.test.tsx` AT3 增 4 行 |
| U6 | 免(logger 无分支,且不属 `*Service*` 门禁口径) |
| **U5(直插非法 kind 被 DB 拒)** | **未实现**:仓库硬约束禁 JDBC client,集成层无直插通道;白名单正确性由 4 个 happy-path 集成用例隐式覆盖(未扩白名单则插入失败) |