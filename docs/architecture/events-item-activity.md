# item 活动日志事件台账(item activity)

> **定位**:item 详情页「活动」页签(ActivityTab)的**事件单一真相源**。凡涉及"item 活动日志记什么/怎么记"的票,必读本文件并在合并前更新 §三、§四。
> **主票**:无单一主票——建表在 V9(spec 0007),后续增量票:YPJ-11(日志页签)、YPJ-189(actor 显示)、YPJ-263/329/330(归属留痕)、YPJ-274(关闭理由)、YPJ-320(标签)、YPJ-161(升顶层)。当前挂靠父票:YPJ-328(Done)。
> 维护规矩:任何修改 item 活动记录的票,若单独立票 → **挂到 YPJ-328 同一父链下**,并把影响因素写进 §三/§四。

## 一、现状机制(勘察实据,2026-12-06)

- 表:`item_activity`(V9 建,V13/V14/V16/V40/V71/V76/V78/V81/V83/V91 扩 kind 白名单;V117 增 participant_added/participant_removed;V118 提名五事件;V119 增 nomination_reminder)。
- 列:`item_object_id` · `kind`(CHECK 白名单)· `old_value` / `new_value`(**纯字符串**,语义按 kind 各自约定)· `actor_member_object_id`(空 = 系统)· `created_at`。
- 端点:`GET /api/items/{itemId}/activity` → `List<{objectId,kind,oldValue,newValue,actorMemberId,createdAt}>`(DESC)。
- 渲染:`ActivityTab.tsx` → `时间 · 操作人 · activityLabel[kind] · old → new`;kind 中文标签表在 `web/app/p/[key]/i/[itemId]/types.ts` §`activityLabel`。
- 与 `item_status_history` 双轨:状态迁移两处都写(activity 给人看,history 给 Flow 指标算),**新增 kind 不等于新增 history**。

## 二、记录规范(新增事件必须满足)

1. **kind 封闭白名单**:新增 = Flyway 迁移 `drop/add constraint ck_item_activity_kind`(先例 V78/V81),不许绕过。
2. **中文标签同比落地**:`activityLabel` 必须同回合加键,否则 UI 直接露英文 kind(YPJ-161 实锤漏过一次,已回填)。
3. **old/new 语义按 kind 定,写清在 §三**;null = 不适用(不是空串)。已改名/已换状态的实体在值里用**当时人读的字符串**(状态名/成员名/组名)。
4. **actor 必填**手工路径;系统路径(GitHub/迁移)留空。
5. 时间走 `Clock` 注入;日志写入与业务写同事务(失败一起回滚)。
6. 不做逐键/逐字段编辑记录(噪声);批量操作一条汇总行。
7. 只在**领域状态改变**时写;幂等动作(重复设同值)由"同值跳过"守卫拦截,避免日志刷屏。
8. **详情页每个可编辑处都必须有留痕**(2026-12-10 用户定):新增可编辑入口时,同票补 kind + 标签 + 本台账,或立票承接——不得"先上了再说"。

## 三、事件目录(现有 30 个 kind;V94 起行带 `reason` 列,CHECK 四值 promote_auto/promote_restore/detach_manual/attach_manual,存量不回填——spec 0275)

| kind | 中文标签 | 写入点 | old → new 语义 | 触发动作 |
|---|---|---|---|---|
| `created` | 创建 | `ItemService.create` | null → 标题 | 建 item(含子条目) |
| `status_changed` | 状态变更 | `ItemService.update` | 旧状态名 → 新状态名(+`(理由)`/`(理由:备注)`) | 状态迁移(手工/UI) |
| `title_changed` | 标题变更 | `ItemService.update` | 旧 → 新 | 改标题 |
| `description_changed` | 描述变更 | `ItemService.update` | 旧 → 新(整段文本) | 改描述 |
| `assigned` | 指派 | `ItemService.assign` | 旧负责人名 → 新负责人名 | 指派 |
| `unassigned` | 取消指派 | `ItemService.assign` | 旧负责人名 → null | 清空负责人 |
| `requirement_changed` | 需求变更 | `ItemService.replaceRequirements` | **替换前快照** → 摘要串(空 = `(清空)`);spec 0271 起 old 不再恒 null | 整体替换需求 |
| `attribute_changed` | 属性变更 | `ItemService.replaceAttributes` | **替换前快照** → 摘要串(空 = `(清空)`) | 整体替换属性 |
| `label_changed` | 标签变更 | `ItemService.replaceLabels` | **替换前快照** → `a;b;c`(空 = `(清空)`) | 整体替换标签 |
| `dates_changed` | 日期变更 | `ItemService.update` | `旧起~旧止` → `新起~新止`(`—` = 空) | 改起止(含互算重算) |
| `estimate_changed` | 预估变更 | `ItemService.update` | 旧预估 → 新预估 | 改预估(含按起止互算) |
| `close_reason_changed` | 关闭理由变更 | `ItemService.update` | 旧理由标签 → 新理由标签 | 终态票改理由 |
| `membership_changed` | 归属变更 | `ItemGroupService.replaceMembership` / rollover | 来源组名/Backlog → 去向组名/Backlog(+`(随组完成处置)`) | 进出组、sprint 收尾迁移 |
| `github_status_changed` | GitHub 流转 | `GithubSyncService.applyEvent` | 旧状态名 → `新状态名(event detail)`,WIP 满之类跳过也记 | PR/分支事件自动推进(actor 空) |
| `github_branch_created` | GitHub 分支 | 分支创建流程 | null → 引用串 | yz 建分支 |
| `children_promoted` | 子条目升为顶层 | `ItemService.promoteChildrenToTopLevel` | null → `已升为顶层:YPJ-2、YPJ-3`;reason=`promote_auto` | 父进终态且确认处置(spec 0247;0275 起 reason 结构化,文案不动) |
| `parent_promoted` | 脱离原父(标签中性,原因看 reason 尾缀) | `detachParent` / `promoteChildrenToTopLevel` / `promoteRestoredUnderFinalParent` | 原父编号 → null(reason 结构化:detach_manual=手动移出 / promote_auto=随父完成 / promote_restore=恢复时原父已完成);**存量行文案仍在 newValue,reason=null** | 移出子条目 / 父完成升顶层 / 恢复脱离(0275 起) |
| `parent_detached` | 子条目移出(父侧) | `detachParent` / `promoteRestoredUnderFinalParent` | 子编号 → null;reason=`detach_manual`/`promote_restore` | 手动移出 / 恢复脱离,一行一子(0275 起) |
| `parent_attached` | 子条目挂入(父侧) | `ItemService.update`(parentItemId 分支) | null → 子编号;reason=`attach_manual` | 挂上父(子侧已有 `parent_changed`);同值跳过零行(0275 起) |
| `deleted` | 删除 | `ItemService.delete` | null → `含 N 个子条目`(叶子 = null) | 软删子树,**只在根条目一行** |
| `restored` | 恢复 | `ItemService.restore` | null → `含 N 个子条目`(叶子 = null) | 回收站恢复子树,同样只根条目一行 |
| `type_changed` | 类型变更 | `ItemService.update` | 旧类型**显示名**(查不到定义回落 typeKey,空 = null) → 新显示名 | 改类型(同值跳过) |
| `priority_changed` | 优先级变更 | `ItemService.update` | 旧值或 `无` → 新值或 `无` | 改/清优先级(同值跳过) |
| `checklist_added` | 清单新增 | `ChecklistService.add` | null → 条目文本 | 加清单条目(spec 0273) |
| `checklist_removed` | 清单删除 | `ChecklistService.remove` | 条目文本 → null | 删清单条目;勾选/改文本**不记** |
| `dependency_added` | 依赖新增 | `DependencyService.add` | null → 对方编号 `KEY-N` | 加依赖(本 item 视角一行,不双向写) |
| `dependency_removed` | 依赖移除 | `DependencyService.remove` | 对方编号 `KEY-N` → null | 删依赖(同上;编号解析不了则跳过留痕) |
| `milestone_changed` | 里程碑变更 | `MilestoneService.setGateItems` | 里程碑名(移出)→ null / null → 里程碑名(加入) | 里程碑全量替换按差集逐 item 留痕,同集合重放零行(spec 0274) |
| `release_changed` | 发布变更 | `ReleaseService.setMembership` | 原 release 名 → null(摘)/ null → 新 release 名(挂) | item 挂/摘 release;幂等与 409 路径零行(spec 0274) |
| `participant_added` | 参与者新增 | `ParticipantService.replace` / `materializeOnStatusChange` | null → `成员显示名(roleKey)` | 人工 PUT 新增或工作流物化(首次进 ACTIVE→developer;进 QA→qa);幂等零行(spec 0424) |
| `participant_removed` | 参与者移出 | `ParticipantService.replace` | `成员显示名(roleKey)` → null | 人工 PUT 全集缺省 → 软移出(removed_at 非空,行保留)(spec 0424) |
| `nominated` | 提名发起 | `NominationService.create` | null → `被提名人名(roleKey)` | 建 pending 提名(spec 0422) |
| `nomination_accepted` | 提名接受 | `NominationService.accept` | null → `被提名人名` | 同回合另记 `reassigned`(换 owner 时);其余 pending 作废走 `nomination_cancelled`+reason=superseded |
| `nomination_declined` | 提名拒绝 | `NominationService.decline` | null → `被提名人名` | 拒绝不自动连发 |
| `nomination_cancelled` | 提名作废 | `NominationService.cancel` / `NominationCleanup` / 认领改派路径 | null → `被提名人名`,reason=claimed\|reassigned\|superseded\|item_closed\|item_deleted\|nominee_disabled\|nominator_removed | actor 可为空(系统/停用/离项目路径);条件 UPDATE 命中才落一行(spec 0428 §3) |
| `nomination_expired` | 提名过期 | `NominationService` 惰性过期(读路径 + 回执路径) | null → `被提名人名` | 不靠常驻扫描;`expires_at` 是墙钟 TTL(spec 0428 §2) |
| `nomination_reminder` | 待提名提醒 | `NominationService.remindUnowned`(定时 5 分钟) | null → null | 无 owner 超 N 工作小时提醒项目 lead;该行**同时用作同票只提醒一次的去重键**,actor 空(spec 0428 §4) |

## 四、缺口目录(该记而没记)

| # | 事件 | 现状 | 为什么该记 | 预案 |
|---|---|---|---|---|
| 1 | **重新挂父**(`PATCH {parentItemId}`) | ✅ 已补(V83,spec 0247 D5) | 层级变化影响依赖/甘特/看板父前缀,却查无此事 | `parent_changed`:old=原父编号(null=原本无父) → new=新父编号;升为顶层走 `parent_promoted` |
| 2 | 删除 / 回收站恢复 | ✅ 已补(spec 0271,YPJ-388) | item 从所有视图消失/回来,无迹可查 | `deleted` / `restored`;子树只在根条目一行汇总 |
| 3 | 类型变更(`type`) | ✅ 已补(spec 0271) | 影响匹配/过滤/列表列 | `type_changed`,显示名口径 |
| 4 | 优先级变更 | ✅ 已补(spec 0271) | 排期权重 | `priority_changed` |
| 5 | 终态**自动**关闭(GB 路径)的关闭理由 | 🟡 只体现在 status_changed 值里 | 审计要能筛"自动 vs 人工" | 现由 actor 空 + source 推断,够用 |
| 6 | 工时手动动作(补录/开始/停止/编辑/删除) | ✅ 已补(spec 0281,YPJ-423) | 部门审计要能回答"谁在何时为何补时/改时/删时"(2026-12-12 用户翻案 I2 部分:用户可达操作全留痕) | `time_logged`/`time_started`/`time_stopped`(含开新自动停旧)/`time_edited`/`time_deleted`(V96);系统计算/自动派生不进(维持) |
| 7 | 里程碑 / release 挂摘 | ✅ 已补(spec 0274,YPJ-419) | 汇总层级变化 | `milestone_changed` / `release_changed`(同一迁移 V93);old/new = 名称 |
| 8 | 清单 / 依赖增删 | ✅ 已补(spec 0273,YPJ-418) | 详情页可编辑处(2026-12-10 新规) | `checklist_added/removed`(勾选不记)、`dependency_added/removed` |
| 9 | 升顶层原因结构化 + 父项侧挂入/移出留痕 | ✅ 已补(spec 0275,YPJ-417) | 三种升顶层原因全塞中文文案,父侧查无此事 | `reason` 列(V94,四值 CHECK,存量不回填);新 kind `parent_attached`/`parent_detached` |
| 10 | 关联(relates to)建删 | ✅ 已补(spec 0278,YPJ-389) | 纯阅览关系,详情可编辑处新规 | `relation_added`/`relation_removed`(V95 同迁移扩白名单);old/new = 对方编号;幂等命中不留痕 |

## 五、待拍板(已定,2026-12-10)

| # | 问题 | 结论 |
|---|---|---|
| I1 | 缺口 1/2/3/4 是否一批做完 | ✅ 一批做,但拆三票:388(删除恢复 + type/priority + old 快照 + 分页)、418(清单/依赖)、419(Release/里程碑);388 不拆子票 |
| I2 | 工时/里程碑是否进活动流 | 2026-12-12 **修订(YPJ-423/spec 0281)**:工时**手动动作进**(time_* 5 kind,原则:用户可达操作全留痕);系统计算/自动派生**不进**(维持);里程碑**进**(YPJ-419) |
| I3 | 活动日志是否分页 | ✅ 前端分页(首屏 50 + 加载更多),后端仍全量(spec 0271) |

## 六、连带约束(改动时易漏)

- `activityLabel`(web)同回合加键。
- `backend/script/api.http` 若有该端点断言 → 同步。
- 集成测试既有断言依赖 kind 串;新增 kind 不改旧行。
- `item_activity` 在回收站/项目删除时按 FK 级联清理(勿加孤行)。
- 若事件同时产生站内通知:`notification.kind` 有自己的 CHECK 白名单(迁移扩值)+ 通知页标签 `t.notif.kinds`(web/lib/texts.ts),与本文件的中文标签是**两处**,都要加(如 `parent_promoted`:item 活动「脱离原父」(0275 起标签中性)/ 通知「随父完成升为顶层」)。