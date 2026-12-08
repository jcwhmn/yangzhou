# 组时间线事件台账(group timeline)

> **定位**:组详情页「时间线」区块的**事件单一真相源**。凡涉及"组时间线记录什么"的票,必读本文件并在合并前更新 §三。
> **主票**:YPJ-284(Done,spec 0175「组生命周期时间线」)。二期票:YPJ-387(2026-12-06 用户拍板:已完成主票不再挂父子,等 YPJ-389 通用关联落地后接入)(投影+设施+前端分页)。
> 维护规矩:任何修改时间线记录的票,若单独立票 → **挂到本文件所属主票的同一父链下**,并把影响因素写进 §三。

## 一、现状机制(勘察实据,2026-12-06)

- 端点:`GET /api/projects/{key}/groups/{groupId}/timeline` → `List<GroupTimelineDto>`(ItemGroupService.getGroupTimeline)。
- **这是一张拼装视图,不是事件表**:只有两个数据源。

| 数据源 | 表 | 覆盖 | 缺口 |
|---|---|---|---|
| 组状态迁移 | `group_status_history`(V72) | created / action / cascade,from→to | **无 actor 列**(不知道谁开始/收尾) |
| 成员进出 | `item_group_member_history`(YPJ-54 起) | join=addedAt、leave=removedAt,来源/去向组名,reason(disposition/manual/deleted/restore) | **无 actor 列**;软删留 leave(deleted),恢复回原组留 join(restore)(spec 0261 B2) |

- 组自身更新(`ItemGroupService.updateGroup`:改名 / 起止 / 父组 / 类型)**零留痕**;`deleteGroup` 零留痕。
- item 级事件全在 `item_activity`(有 actor),但与组**无关联字段** → 从未投影进组视图。
- 排序 DESC(后进先见,2026-11-26 拍板);**无分页**(全量返回,UI 一次渲染)。
- 前端:`GroupHistoryLog.tsx`(caption 行,~40 行;member 行渲染编号+标题+来源/去向)。

## 二、记录规范(新增事件必须满足)

每条组时间线事件 = 一条可独立渲染的行,字段底线:

| 字段 | 语义 | 现状可用性 |
|---|---|---|
| `createdAt` | 事件时刻,**UTC Instant**,统一时间列 | ✅ |
| `actorMemberObjectId` | 操作人(空 = 系统/GitHub/迁移脚本) | ❌ 现有两表都没有 → MVP 二期须补列 |
| `kind` | 事件类型(封闭白名单,CHECK 约束,迁移扩值) | status/member 两值 |
| `objectId` | 行身份(渲染 key) | ✅ |
| 对象引用 | 组 / item(objectId + 编号 + 当时标题快照) | ⚠️ 标题走现查,item 改标题后历史漂移 |
| `from` / `to` | 迁移类事件的两端(状态名 / 组名 / 父组) | ✅(member 行) |
| `reason` | 处置/手工/自动,封闭白名单 | ✅ |
| 幂等锚 | 同一动作重试不重复落行 | 由写入点保证(如 carryOver 单事务) |

硬约束(沿本仓既有规矩):

1. 新增 kind = **迁移扩 `CHECK` 白名单**(不建表改列另开票);禁用 JDBC client,一律 repository。
2. 时间一律 `Clock` 注入,不裸 `Instant.now()`。
3. 渲染层不 500:物名解析失败兜底 `—` / `-`(既有实现惯例)。
4. 分页在前端(2026-12-06 拍板),后端仍全量返回;后端分页属另一个决策。

## 三、事件目录(影响组时间线的事件)

图例:✅已记录 · 🟡部分(需补语义) · ❌未记录 · 🚫建议不做

### A. 组级事件

| # | 事件 | 现状 | 数据源/需新增 | 记录内容 |
|---|---|---|---|---|
| 1 | 组创建 | ✅ | status_history(合成兜底 created) | 时间 |
| 2 | 组状态迁移(planned→active→completed / 退回) | ✅ | status_history | from/to + source |
| 3 | **操作人**(谁开始/收尾/退回) | ❌ | 需给 `group_status_history` 补 `actor_member_id` | actor |
| 4 | 组成员加入 / 移出 | ✅ | member_history | item 编号+标题+来源/去向+reason |
| 5 | **成员进出的操作人** | ❌ | 需给 `item_group_member_history` 补 actor | actor |
| 6 | 组改名 / 改起止 / 搬父组 / 改类型 | ❌ | 需新 `group_activity`(updateGroup 当前零留痕) | 字段名 + old→new |
| 7 | 组删除 | ❌ | 同上 | 时间 + 删除者 |
| 8 | 收尾聚合「完成 X,携带 N 条到 Y」 | ❌(只有逐条 leave) | 同上 | 计数 + 目标组 |
| 9 | 成员 item 被软删/进回收站 | ❌(软删不清组籍 → 连 leave 都没有) | member_history 补一句 leave(或 `group_activity`) | item 编号 + 因删除移出 |

### B. 成员 item 的动态(2026-12-06 用户明确要求补齐)

| # | 事件 | 现状 | 数据源 | 记录内容 |
|---|---|---|---|---|
| 10 | **状态迁移**(To Do→In Progress→Done,含关闭理由) | ❌ | ✅ `item_activity.status_changed`(有 actor) | actor + from/to + 理由 |
| 11 | **子树升为顶层**(spec 0247) | ❌ | ✅ `item_activity.parent_promoted / children_promoted` | actor + 原父编号 + 被升清单 |
| 12 | 指派 / 改派 | ❌ | ✅ `item_activity.assigned / unassigned` | actor + old/new 负责人 |
| 13 | 起止 / 预估变更(sprint 承诺变化) | ❌ | ✅ `item_activity.dates_changed / estimate_changed` | actor + old→new |
| 14 | GitHub PR 状态 / 分支 | ❌ | ✅ `item_activity.github_status_changed / github_branch_created` | actor 空 + 事件串 |
| 15 | 工时开始 / 结束 | ❌ | ✅ `time_entry`(需投影,非 item_activity) | actor + 起止 |
| 16 | 加入方式是"新建"还是"从别组迁来" | 🟡 | member_history(from=null 无法区分直挂新建) | addedReason 扩值或加 source |

### C. 建议不做(噪声)

| # | 事件 | 理由 |
|---|---|---|
| 17 | 评论 / 标签 / 属性 / 描述变更 | 高频低信号,item 活动页签已够 |
| 18 | 每次字段编辑的逐键记录 | 同上 |

## 四、实施路径(YPJ-387 两条路都要)

1. **投影路(先做)**:服务端把 `item_activity` 按「事件时刻落在该 item 的成员任期 `[addedAt, removedAt)`」并进时间线 → 覆盖 §三 B 全部(数据源现成),DTO 加 `actor`。零迁移。
2. **设施路(随后)**:新表 `group_activity`(kind/group/item?/from/to/reason/actor/created_at)+ 在 `updateGroup`/`deleteGroup`/`start`/`complete`/成员变动处埋点;并给 `group_status_history`、`item_group_member_history` 补 `actor_member_id`。覆盖 §三 A 的 3/4/6/7/8/9。
3. 前端分页(两路共用):page size 50,「加载更多」。

## 五、待拍板

| # | 问题 | 备选 |
|---|---|---|
| G1 | 成员离开后的历史事件是否保留 | (a) 保留(推荐,历史事实) (b) 随成员离开从组视图消失 |
| G2 | 投影路是否含 GitHub/工时(非 item_activity 源) | (a) 只投影 item_activity(推荐,先做) (b) 一并投影 time_entry |
| G3 | 组事件是否双写进 item 活动 | (a) 不双写(推荐) (b) 双写 |