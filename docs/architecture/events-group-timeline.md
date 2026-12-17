# 组时间线事件台账(group timeline)

> **定位**:组详情页「时间线」区块的**事件单一真相源**。凡涉及"组时间线记录什么"的票,必读本文件并在合并前更新 §三。
> **主票**:YPJ-284(Done,spec 0175「组生命周期时间线」)。二期票:YPJ-387(2026-12-06 用户拍板:已完成主票不再挂父子,等 YPJ-389 通用关联落地后接入;**2026-12-09 收窄**:成员进出原因/操作人 + 组级事件 + 前端分页,取消 item 活动投影)。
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
| `actorMemberObjectId` | 操作人(空 = 系统/GitHub/迁移脚本) | ✅ YPJ-387(V90 三源补列;存量空) |
| `kind` | 事件类型(封闭白名单,CHECK 约束,迁移扩值) | status / member / group |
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
| 3 | **操作人**(谁开始/收尾/退回) | ✅(YPJ-387) | `group_status_history.actor_member_id`(V90) | actor |
| 4 | 组成员加入 / 移出 | ✅ | member_history | item 编号+标题+来源/去向+reason |
| 5 | **成员进出的操作人** | ✅(YPJ-387) | `item_group_member_history.actor_member_id`(V90) | actor |
| 6 | 组改名 / 改起止 / 搬父组 | ✅(YPJ-387) | `group_activity`(V90);**改类型无入口,不做** | 字段名 + old→new |
| 7 | 组删除 | 🚫不做(2026-12-09) | `deleteGroup` 硬删且 UI/CLI 无入口,自身时间线无受众 | — |
| 8 | 收尾聚合「完成 X,携带 N 条到 Y」 | ✅(YPJ-387) | `group_activity.kind=closure` | 计数 + 去向 |
| 9 | 成员 item 被软删/进回收站 | ✅(spec 0261 B2 已修) | member_history leave(reason=deleted) | item 编号 + 因删除移出 |

### B. 成员 item 的动态(2026-12-09 用户拍板:整节取消投影)

组时间线**不显示 item 自身动态**:这些事件在 item 活动页签已有,组视角属重复与噪声。

| # | 事件 | 结论 |
|---|---|---|
| 10 | 状态迁移 | 🚫不做(2026-12-09 拍板) |
| 11 | 子树升为顶层 | 🚫不进组时间线(记录完整性另立 YPJ-417) |
| 12 | 指派 / 改派 | 🚫不做 |
| 13 | 起止 / 预估变更 | 🚫不做 |
| 14 | GitHub PR / 分支 | 🚫不做 |
| 15 | 工时开始 / 结束 | 🚫不做 |
| 16 | 加入方式(新建直挂 / 迁入 / 重开 / 看板拉入) | ✅(YPJ-387):`added_reason` 扩值 created/manual/disposition/restore/reopen/board |

### C. 建议不做(噪声)

| # | 事件 | 理由 |
|---|---|---|
| 17 | 评论 / 标签 / 属性 / 描述变更 | 高频低信号,item 活动页签已够 |
| 18 | 每次字段编辑的逐键记录 | 同上 |

## 四、实施路径(2026-12-09 收窄后,唯一真相)

1. **成员进出**:`item_group_member_history` 补 `actor_member_id` + `added_reason`/`removed_reason` 白名单扩值(created/manual/disposition/restore/reopen/board;leave=manual/disposition/deleted);补新建直挂/reopen/看板拉入三类写点。覆盖 §三 A 的 4/5/16。
2. **组级事件**:新表 `group_activity`(kind/group/from/to/actor/created_at)+ `updateGroup`(改名/起止/搬父)、收尾聚合(`closure`)、`start`/`complete` 行;`group_status_history` 补 `actor_member_id`。覆盖 §三 A 的 2/3/6/8。
3. **前端分页**:page size 50,「加载更多」;后端仍全量。

spec:`docs/spec/V36/0270-YPJ-387-group-timeline-phase2.md`。

## 五、已拍板(2026-12-09)

| # | 问题 | 结论 |
|---|---|---|
| G1 | 成员离开后的历史事件是否保留 | 保留(历史事实,member 行按任期原样留下) |
| G2 | 投影路是否含 GitHub/工时 | 不做投影,G2 作废 |
| G3 | 组事件是否双写进 item 活动 | 不双写 |
| G4 | 子树升顶层是否进组时间线 | 不进(2026-12-09 用户拍板;记录完整性见 YPJ-417) |
| G5 | 组删除是否留痕 | 不留(deleteGroup 硬删且无入口) |