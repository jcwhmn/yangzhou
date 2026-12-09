# spec 0271 — YPJ-388 item 活动日志留痕缺口补口(S1)

> 来源:YPJ-161 手测暴露活动日志盲区。事件台账(单一真相源):`docs/architecture/events-item-activity.md`。
> **2026-12-10 用户拍板(范围与拆法)**:
> 1. 388 本体只做 S1(deleted/restored + type/priority + 三处 old 快照 + 前端分页),**不拆子票**(拆子票会让 388 成空架子)。
> 2. 清单/依赖留痕 → 独立票 **YPJ-418**(不挂父子);Release/里程碑留痕 → 独立票 **YPJ-419**(不挂父子)。
> 3. 评论、工时**不进**活动流(各自已有页签,进了是双写双显示)——台账 §五 I2 落定。
> 4. 删除/恢复的商业口径:子树只在**根条目一行汇总**,子条目不留行。
> 5. 分页 = **前端首屏 50 + 加载更多**,后端仍全量(与 spec 0270 组时间线同款)。

## 影响面清单(五列)

| 面 | 答案 |
|---|---|
| 入口 | Web item 详情:类型下拉(`ItemSidebar.tsx:351`)、优先级下拉(`:279`)、回收站删除/恢复;CLI `yz`;`api.http`。清单/依赖/Release/里程碑入口**不在本票**(YPJ-418/419)。 |
| 数据面 | 只写 `item_activity`(现表,无新列);V91 只扩 CHECK 白名单。`deleted`/`restored` 行在软删期间随 item 保留,`purgeSubtree` 时按既有 FK 级联清。无存量回填(旧行 old=null 语义继续可读)。 |
| 视图 | 详情页活动页签(新增 4 类行 + 分页);回收站列表不变;看板/甘特/表格/搜索不变(item 软删本已过滤)。 |
| 可观测面 | 本票主体。台账 §三/§四/§五 同回合更新;`activityLabel`(web)加 4 键。无通知(纯留痕,不打扰)。 |
| 反向操作 | 恢复只写 `restored` 根行,子树随父回;**恢复在已完成父下自动升顶层的 `parent_promoted` 行保持原样**,两行可同时出现(语义不同)。删除后立即恢复:两行都在,顺序 restored → deleted(DESC 阅读为「恢复、删除」)。同值 PATCH(type/priority)不写行。 |

## ① 需求

### 范围

1. `deleted` / `restored`:删除/回收站恢复时,在**子树根条目**写一行。
2. `type_changed` / `priority_changed`:`PATCH` 异值写行,同值跳过。
3. `requirement_changed` / `attribute_changed` / `label_changed`:old 由恒 null 改为**替换前快照**(与 new 同格式),使 `a;b → a;b;c` 可读。
4. 前端活动页签分页:首屏 50 行 + 「加载更多(N)」。
5. 中文标签:4 个新 kind 进 `activityLabel`;台账同步。

### 非目标

- 不拆逐条 `label_added/removed`:整表替换仍是「一行快照」,不引入桥表 diff(如需逐条另立票)。
- 不记清单/依赖/Release/里程碑(YPJ-418/419)。
- 不做存量回填;不改 `old=null` 旧行的渲染。
- 不做后端分页(另立决策)。
- 不动 `item_status_history`(双轨,本票不新增 history)。

## ② 详细设计(代码级)

### 迁移 `V91__item_activity_delete_restore_type_priority.sql`

照 V83 惯例只扩白名单,不建表不加列:

```sql
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in (...V83 全部 18 个..., 'deleted', 'restored', 'type_changed', 'priority_changed'));
```

无新表 → `AbstractApiTest.cleanDatabase()` 清单不用改;`entities.puml` 不画 CHECK,不用改。

### `ItemService`(backend/api/src/main/kotlin/yangzhou/api/business/item/ItemService.kt)

| 位置 | 改动 | old → new |
|---|---|---|
| `update` 的 type 分支(:706) | 校验通过的 `definition.name` 留用;异值时 log | 旧类型显示名(查不到定义则回落 typeKey) → 新 `name` |
| `update` 的 priority 分支(:726) | 异值时 log | 旧值或 `无` → 新值或 `无` |
| `delete`(:1056) | `softDeleteSubtree` 之后 log 根行 | null → 子树子条目数>0 ? `含 N 个子条目` : null |
| `restore`(:1188) | `restoreSubtree` 之后 log 根行 | 同上(计数在恢复前算,子树关系与删不删无关) |
| `replaceRequirements`(:855) | 删之前取旧快照 | 旧摘要 → 新摘要(空 = `(清空)`) |
| `replaceAttributes`(:885) | 删之前 `toAttrDtos(itemAttributes.findByItemObjectId(rowId))` 拼串 | 旧摘要 → 新摘要 |
| `replaceLabels`(:910) | 删之前按 `attrNames` 取旧标签名拼串 | 旧串 → 新串 |

- 快照拼接格式与各 new 完全一致(`属性>=级`、`属性=值`、`a;b`),空一律 `(清空)`。
- actor 统一 `actorId()`(= `memberService.current()`);delete/restore 现无请求上下文之外的调用点。
- 日志与业务写同事务(既有 `logActivity` 行为)。
- 备选(否决):在 `itemTree` 层做批量 `insert ... select` 给每个子条目各写一行 —— 一次删 20 条就刷 21 行,违背台账 §二.6「批量操作一条汇总行」。

类型标签取值口径:优先 `itemTypes.findByProjectObjectIdAndTypeKey(..., typeKey)?.name`,查不到回落 typeKey(与前端兜底回显口径一致)。

### 前端 `web/app/p/[key]/i/[itemId]/components/ActivityTab.tsx`

照 `GroupHistoryLog.tsx`(spec 0270)写法:`PAGE_SIZE = 50`、`visible` state、`shown = activity.slice(0, visible)`、按钮 `加载更多(N)`;`useEffect(() => setVisible(PAGE_SIZE), [activity])` 在数据重载时回第一页。
新增 `ActivityTab.test.tsx`:60 行 → 首屏 50 + 按钮「加载更多(10)」→ 点击后 60 行。

### 测试(backend `ActivityApiTest`)

- 改 type / priority 各一行,old/new 正确;同值 PATCH 不新增行。
- 删父(带 2 子)→ 父 1 行 `含 2 个子条目`,子条目 0 行;restore 同理。
- 叶子删/恢复:new = null(渲染无后缀)。
- 标签/判定/属性改一次:old = 改前快照(能看出加/删)。
- 既有断言依赖 kind 串 — 只加不改。

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-10-YPJ-388.md`,验收逐条勾。

## ④ 开放决策 / 已拍板

- 已拍板见文首 5 条。
- 遗留(不在本票):清单/依赖(YPJ-418)、Release/里程碑(YPJ-419)、评论/工时(不进)、后端分页(另议)。
- 待复核(标假设,不阻塞):标签快照 old 用 DB 行序,new 用请求序,两者排序不一定一致;若观察到顺序噪声,再统一排序(届时是行为变更)。
## As-built(2026-12-10)

**实现与设计一致**,差异与补记:

- `restored` 行写在 `promoteRestoredUnderFinalParent` **之后**(同瞬时,阅读顺序「恢复 → 脱离原父」);删除侧 `deleted` 写在 `subtreeSummary` 之前算好的计数上,即软删后计数(子树关系与删除无关)。
- `type_changed` old 回落链:`定义显示名 → typeKey → 空则 null`;单测覆盖三条分支。
- 三处快照各抽成私有 helper(`requirementSnapshot` / `attributeSnapshot` / `labelSnapshot`),格式与 new 同构,空一律 `(清空)`。
- 前端重置用 `useEffect([activity])`(数据重载回第一页),未按 itemId 特判。

**验证实锤**

- 用户验收(2026-12-10):**e2e 全通过 + api.http 全通过**。用例 13–15(分页 UI)无 e2e 用例,由人工确认;若需钉死另立 e2e 票。
- `gradle build` 绿(1364 单测 + jacoco 分支门禁 0.85;首跑 0.84 红 → 补 5 个单测后绿)。
- `:api:integrationTest` 全量绿(10m8s);`ActivityApiTest` 新增 4 例并扩 1 例(requirement old 快照)。
- web `pnpm test` 898 绿(新增 `ActivityTab.test.tsx` 3 例);`tsc --noEmit` 0 错;`format:check` 绿;backend `ktlintFormat` 无 diff。
- 未跑:bootRun(未起 dev 容器);验收由用户环境承担。
- `api.http` 在 YPJ-161 删除/恢复段补 `deleted`/`restored` 断言(叶子 new=null)。
- 无 schema 变更(只扩 CHECK 白名单)→ `cleanDatabase()` / `entities.puml` 不动,已在集成测试全量绿中反向验证。
