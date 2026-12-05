# item 活动日志事件台账(item activity)

> **定位**:item 详情页「活动」页签(ActivityTab)的**事件单一真相源**。凡涉及"item 活动日志记什么/怎么记"的票,必读本文件并在合并前更新 §三、§四。
> **主票**:无单一主票——建表在 V9(spec 0007),后续增量票:YPJ-11(日志页签)、YPJ-189(actor 显示)、YPJ-263/329/330(归属留痕)、YPJ-274(关闭理由)、YPJ-320(标签)、YPJ-161(升顶层)。当前挂靠父票:YPJ-328(Done)。
> 维护规矩:任何修改 item 活动记录的票,若单独立票 → **挂到 YPJ-328 同一父链下**,并把影响因素写进 §三/§四。

## 一、现状机制(勘察实据,2026-12-06)

- 表:`item_activity`(V9 建,V13/V14/V16/V40/V71/V76/V78/V81 扩 kind 白名单)。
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

## 三、事件目录(现有 17 个 kind)

| kind | 中文标签 | 写入点 | old → new 语义 | 触发动作 |
|---|---|---|---|---|
| `created` | 创建 | `ItemService.create` | null → 标题 | 建 item(含子条目) |
| `status_changed` | 状态变更 | `ItemService.update` | 旧状态名 → 新状态名(+`(理由)`/`(理由:备注)`) | 状态迁移(手工/UI) |
| `title_changed` | 标题变更 | `ItemService.update` | 旧 → 新 | 改标题 |
| `description_changed` | 描述变更 | `ItemService.update` | 旧 → 新(整段文本) | 改描述 |
| `assigned` | 指派 | `ItemService.assign` | 旧负责人名 → 新负责人名 | 指派 |
| `unassigned` | 取消指派 | `ItemService.assign` | 旧负责人名 → null | 清空负责人 |
| `requirement_changed` | 需求变更 | `ItemService.replaceRequirements` | null → 摘要串 | 整体替换需求 |
| `attribute_changed` | 属性变更 | `ItemService.replaceAttributes` | null → 摘要串 | 整体替换属性 |
| `label_changed` | 标签变更 | `ItemService.replaceLabels` | null → `a;b;c`(空 = `(清空)`) | 整体替换标签 |
| `dates_changed` | 日期变更 | `ItemService.update` | `旧起~旧止` → `新起~新止`(`—` = 空) | 改起止(含互算重算) |
| `estimate_changed` | 预估变更 | `ItemService.update` | 旧预估 → 新预估 | 改预估(含按起止互算) |
| `close_reason_changed` | 关闭理由变更 | `ItemService.update` | 旧理由标签 → 新理由标签 | 终态票改理由 |
| `membership_changed` | 归属变更 | `ItemGroupService.replaceMembership` / rollover | 来源组名/Backlog → 去向组名/Backlog(+`(随组完成处置)`) | 进出组、sprint 收尾迁移 |
| `github_status_changed` | GitHub 流转 | `GithubSyncService.applyEvent` | 旧状态名 → `新状态名(event detail)`,WIP 满之类跳过也记 | PR/分支事件自动推进(actor 空) |
| `github_branch_created` | GitHub 分支 | 分支创建流程 | null → 引用串 | yz 建分支 |
| `children_promoted` | 子条目升为顶层 | `ItemService.promoteChildrenToTopLevel` | null → `已升为顶层:YPJ-2、YPJ-3` | 父进终态且确认处置(spec 0247) |
| `parent_promoted` | 脱离原父(原父已完成) | 同上 | 原父编号 → `升为顶层(原父已完成,本条目脱离原父级)` | 同上(子条目侧) |

## 四、缺口目录(该记而没记 —— 待立票)

| # | 事件 | 现状 | 为什么该记 | 预案 |
|---|---|---|---|---|
| 1 | **重新挂父**(`PATCH {parentItemId}`) | ✅ 已补(V83,spec 0247 D5,2026-12-06) | 层级变化影响依赖/甘特/看板父前缀,却查无此事 | `parent_changed`:old=原父编号(null=原本无父) → new=新父编号;升为顶层走 `parent_promoted` |
| 2 | 删除 / 回收站恢复 | 🟡 恢复侧部分(FIN 父下自动升顶层记 `parent_promoted`;恢复本身与删除仍无行) | item 从所有视图消失/回来,无迹可查 | `deleted` / `restored`(子树批量 = 一条汇总 + 根编号) |
| 3 | 类型变更(`type`) | ❌ | 影响匹配/过滤/列表列 | `type_changed`:旧 → 新 |
| 4 | 优先级变更 | ❌ | 排期权重 | `priority_changed` |
| 5 | 终态**自动**关闭(GB 路径)的关闭理由 | 🟡 只体现在 status_changed 值里 | 审计要能筛"自动 vs 人工" | 现由 actor 空 + source 推断,够用 |
| 6 | 工时开始/停止 | 🟡 在 `time_entry`,不在活动流 | 活动页签看不到"干了多久" | 投影或复制一行(需拍板) |
| 7 | 里程碑 / release 挂摘 | ❌ | 汇总层级变化 | `milestone_changed`(低价值,可缓) |

## 五、待拍板

| # | 问题 | 备选 |
|---|---|---|
| I1 | 缺口 1/2/3/4 是否一批做完 | (a) 一次补 4 个 kind(推荐,同一迁移);(b) 只补 `parent_changed` |
| I2 | 工时/里程碑是否进活动流 | (a) 不进(推荐,页签分工明确);(b) 投影 |
| I3 | 活动日志是否分页 | (a) 前端分页(与组时间线一致);(b) 现状全量(行数少) |

## 六、连带约束(改动时易漏)

- `activityLabel`(web)同回合加键。
- `backend/script/api.http` 若有该端点断言 → 同步。
- 集成测试既有断言依赖 kind 串;新增 kind 不改旧行。
- `item_activity` 在回收站/项目删除时按 FK 级联清理(勿加孤行)。
- 若事件同时产生站内通知:`notification.kind` 有自己的 CHECK 白名单(迁移扩值)+ 通知页标签 `t.notif.kinds`(web/lib/texts.ts),与本文件的中文标签是**两处**,都要加(如 `parent_promoted`:item 活动「脱离原父(原父已完成)」/ 通知「随父完成升为顶层」)。