# spec 0275 — YPJ-417 升顶层原因结构化 + 父项侧留痕补齐

> 来源:YPJ-387 范围评审(2026-12-09)拆出,独立票(谱系挂 387,不挂 420 容器)。
> 现状实锤(2026-12-11 复核):子项侧 `parent_promoted` 三种原因全塞 `newValue` 中文文案(`ItemService.kt:1089/1233/1275`,常量 `PARENT_PROMOTED_MANUAL` :1595);父项侧只有「随父完成」写 `children_promoted`(:1279)。
> 台账单一真相源:`docs/architecture/events-item-activity.md` §三(parent_promoted/children_promoted 两行)本票同步。

## 影响面清单(五列)

| 面 | 答案 |
|---|---|
| 入口 | `ItemService.detachParent`(手动移出)、`restoreSubtree`(恢复脱离)、`promoteChildrenToTopLevel`(父完成升顶层)、`update` 的 `parentItemId` 分支(挂上父)。前端 SubitemsBlock「移出子条目」、详情父条目选择器,走同端点。 |
| 数据面 | 迁移 **V94**:`item_activity` 加 `reason varchar(20)` + CHECK(`promote_auto`/`promote_restore`/`detach_manual`/`attach_manual`),**存量不回填**(V77 先例);新 kind 不增(`parent_promoted`/`children_promoted` 复用),`parent_attached` 新增 1 个 kind(白名单 28 → 29)。`cleanDatabase` 清单不动(无新表)。 |
| 视图 | 活动页签:子项行标签改中性「脱离原父」,原因按 `reason` 渲染成尾缀;父项行新增 3 类(见下)。甘特/看板/树零改。 |
| 可观测面 | `activityLabel` 键值修正 + `activityReason` 映射;台账 §三两行同步。不进组时间线、不发通知(现状 notifyParentPromoted 不动)。 |
| 反向操作 | 「挂回原父」= `parent_attached`(父侧)+ `parent_changed`(子侧,已有);不造撤销行;软删/恢复既有行为不变。 |

## ① 需求

### 范围

1. **reason 结构化**:`item_activity.reason` 列 + CHECK。`parent_promoted` 三路径写入:
   - `detach_manual`(手动移出,现 `PARENT_PROMOTED_MANUAL` 文案转结构化)
   - `promote_auto`(原父已完成随父升顶层)
   - `promote_restore`(恢复时原父已完成)
2. **父项侧补齐**(现只有随父完成一行):
   - 手动移出 → 父项 `children_promoted` 变体?**否——新 kind `parent_detached`**:old=子编号列表?不,一行一子:old=`KEY-N`,new=null,reason=`detach_manual`。
   - 恢复脱离 → 父项 `children_promoted`?**否——同用 `parent_detached`,reason=`promote_restore`**。
   - 挂上父(`PATCH parentItemId`)→ **新 kind `parent_attached`**:old=null,new=`KEY-N`(只写新父侧,子侧已有 `parent_changed`)。
3. `children_promoted`(父完成批量升顶层)保留现文案不动(reason=`promote_auto`)。
4. 前端:`parent_promoted` 标签改「脱离原父」;`reason` 非空时尾缀渲染(自动=原父已完成 / 恢复=恢复时原父已完成 / 手动=手动移出);`Activity` 类型加 `reason?: string | null`。

### 非目标(写清为什么)

- 不回填存量行(算不出即不造,V77 先例;UI 对 reason 空行不标注)。
- 不动通知(notifyParentPromoted 三调用点零改)。
- 不做组时间线(YPJ-387 自身的范围)。
- 不给 `children_promoted` 拆 reason 明细行:随父完成是批量动作,父项一行汇总编号清单已够(现状行为保留)。

## ② 详细设计(代码级)

### 2.1 迁移 `V94__item_activity_reason.sql`

```sql
alter table item_activity add column reason varchar(20);
alter table item_activity add constraint ck_item_activity_reason
    check (reason in ('promote_auto', 'promote_restore', 'detach_manual', 'attach_manual'));
-- kind 白名单 28 → 29(加 'parent_attached')
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind check (...V93 全部..., 'parent_attached');
```

存量行 `reason` 为 null → 前端不渲染尾缀(与现行为一致,文案仍在 newValue 里)。无新表;`entities.puml` 画领域字段——`ItemActivity` 实体在 puml 中的呈现需同步加 `reason`(只领域字段)。

### 2.2 `ItemActivity`(Entities.kt:153)与 `ItemActivityLogger`

实体加 `val reason: String? = null`;`ItemActivityLogger.log` 加可选参 `reason: String? = null`(既有调用点零改);`ItemService` 私有 `logActivity` 同步加透传参数(默认 null)。`ActivityDto`/`ItemService.activity()` 映射加 `reason`。

### 2.3 四个写入点(全在 `ItemService`)

| 位置 | 子项侧 | 父项侧 |
|---|---|---|
| `detachParent`(:1080) | `parent_promoted`,old=父编号,new=null,reason=`detach_manual`;**newValue 文案废除**(改 null,渲染靠标签+reason 尾缀) | 新增:`parent_detached`,old=`KEY-N`,new=null,reason=`detach_manual` |
| `restoreSubtree`(:1233) | `parent_promoted`,old=父编号,new=null,reason=`promote_restore`(文案废除) | 新增:`parent_detached`,old=`KEY-N`,new=null,reason=`promote_restore` |
| `promoteChildrenToTopLevel`(:1275) | `parent_promoted`,old=父编号,new=null,reason=`promote_auto`(文案废除) | `children_promoted` 照旧(:1279),reason=`promote_auto` |
| `update` parentItemId 分支(:694) | 子侧 `parent_changed` 照旧 | 新增:`parent_attached`,old=null,new=`KEY-N`,reason=`attach_manual`(**同值跳过**,与子侧同条件) |

`parent_detached` 是第 2 个新 kind → 白名单实际 28 → **30**(`parent_attached` + `parent_detached`)。文案常量 `PARENT_PROMOTED_MANUAL` 删除。

### 2.4 DTO 与前端

- `ActivityDto` 加 `reason: String?`;`/api/items/{id}/activity` 响应多一字段(加字段,向后兼容)。
- `web/.../types.ts`:`Activity` 加 `reason?: string | null`;`activityLabel`:`parent_promoted: "脱离原父"`,`parent_detached: "子条目移出"`,`parent_attached: "子条目挂入"`;新增 `activityReason = { detach_manual: "手动移出", promote_auto: "原父已完成", promote_restore: "恢复时原父已完成", attach_manual: "手动挂入" }`。
- `ActivityTab.tsx`:行尾在 old→new 之后追加 `(${activityReason[a.reason]})`(reason 非空才渲染)。注意:**存量行文案已在 newValue 里**(如「升为顶层(手动移出)」),新行 newValue=null —— 渲染逻辑天然兼容两种,无需特判。

### 2.5 真值表

| # | 动作 | 子项侧行 | 父项侧行 |
|---|---|---|---|
| T1 | 手动移出 X(父 P) | `parent_promoted` old=P 编号 new=null reason=detach_manual | `parent_detached` old=X 编号 new=null reason=detach_manual |
| T2 | 完成 P(子 X 升顶层) | `parent_promoted` reason=promote_auto | `children_promoted` 照旧 reason=promote_auto |
| T3 | 恢复 X(原父已完成) | `parent_promoted` reason=promote_restore | `parent_detached` reason=promote_restore |
| T4 | X 挂父 P | `parent_changed` 照旧 | `parent_attached` old=null new=X 编号 reason=attach_manual |
| T5 | X 挂到已是其父的 P | 零行(同值跳过) | 零行 |
| T6 | 无父子 item 手动移出 | no-op 零行 | — |
| T7 | 存量行(无 reason) | 文案在 newValue,渲染不变 | — |

### 2.6 测试矩阵

| 用例 | 断言 |
|---|---|
| U1 集成:手动移出 | 子/父各 1 行,kind/old/reason 对(T1) |
| U2 集成:父完成 | 子 reason=promote_auto;父 children_promoted 照旧(T2) |
| U3 集成:恢复脱离 | 子/父 reason=promote_restore(T3) |
| U4 集成:挂父 | 子 parent_changed + 父 parent_attached(T4);再挂同父零行(T5) |
| U5 集成:activity DTO 带 reason 字段 | 新行有值、存量行(null)不炸 |
| U6 前端 | AT3 改断言:中性标签 + reason 尾缀;存量文案行照常渲染 |

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-11-YPJ-417.md`:

1. item 详情把子条目「移出」→ 子活动「脱离原父(手动移出)」、父活动「子条目移出」。
2. 完成父 → 子活动「脱离原父(原父已完成)」+ 父「子条目升为顶层」。
3. 回收站恢复带已完成父的子 → 双侧 reason 尾缀「恢复时原父已完成」。
4. 给子条目挂父 → 父活动「子条目挂入: → KEY-N」。
5. 旧票(存量无 reason 行)活动页签渲染不炸、尾缀不重复。
6. 中文标签齐全;`api.http` 417 段可复跑。

## 风险

- **newValue 文案废除是渲染口径变更**:新行靠 label+reason,旧行靠 newValue 文案 —— 中间态 UI 若有按文案 grep 的测试需同步(已排 U6)。
- `detachSubtreeFromGroups` 等软删路径不写升顶层行(现状如此,不在本票范围)。
- V94 加列 + 扩两个 CHECK,apply 后 `ItemActivity` 实体构造器加参数 —— persistence 模块单测无,集成覆盖。