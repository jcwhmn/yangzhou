# 0422 — 人员、角色与提名流程(通知驱动)

> status: draft(待用户过目拍板) · item: YPJ-656(伞票 YPJ-655) · date: 2026-12-24 · 老二
> 决策来源:`docs/planning/2026-12-24-待拍板决策登记簿.md` §B(参与人/owner)、§E(工时口径)、§F(提名)
> 讨论背景:阶段目标变更——表格视图(spec 0421)暂停,先做人员/角色/提名管理

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 通知中心(新增动作按钮)/ 票详情(提名按钮、参与人区)/ 看板卡片(提名中徽标)/ 成员页(角色、负载)/ 表格(参与者列,依赖 0421)/ 建票对话框(可选提名) |
| 数据面 | **新表** `item_participant`、`nomination`;`notification.newValue` 复用为指针(不改列类型);`item_activity` 新增 kind(nominated/nomination_accepted/nomination_declined/nomination_expired);**迁移**:参与者回填(从活动流/历史/工时);无破坏性列变更 |
| 视图 | 票详情新增「参与人」区与「提名」动作;通知中心出现可操作通知(接受/拒绝);看板卡片徽标;甘特泳道**不变**(仍按 assignee) |
| 可观测面 | 4 个新 activity kind + 通知(kind=nomination 等)+ 站内事件(接受/拒绝/过期);**必须有留痕**(YPJ-161 教训:新增关系零留痕) |
| 反向操作 | 撤提名/拒绝后重提/接受后改派/参与者移出/成员停用或删除/删票/票被认领/租期跨 sprint;**不变量**:任何时刻至多一个 pending 提名 per (item, role) 由同一 nominator 发起?见 §5.1 |

**架构破坏标注**:通知从「被动记录」升格为「**流程动作载体**」。这是一次语义扩张(notification 不再只是"告知"),必须守边界:**流程状态只存于 nomination 表**,通知只是入口指针;通知被删除/读掉不影响流程(§6.4)。

## 1. 目的与范围

### 1.1 现状实锤

| 事实 | 出处 |
|---|---|
| `item.assignee_object_id` 单人;**语义 = 谁当前持票**,不是"谁负责" | `workflow.md §2` |
| `item.reporter_object_id` 单人 | `Entities.kt` |
| 已有**隐式认领**(拉式):空票移入非始非终态 → 自动认领给操作人 + `claimed` 留痕 + 通知 | spec 0291(YPJ-473),`ItemService.kt:790` |
| 通知是**被动记录**:recipient/item/kind/old/new/readAt,**无动作/无过期/无回执** | `Entities.kt:394`、`NotificationController` |
| 通知 kind 仅 6 种:status_changed/assigned/commented/mentioned/parent_promoted/auto_rescheduled | `NotificationService.kt:20-25` |
| 角色只有**权限角色** `MemberRole`(admin/lead/member);无工作角色(dev/qa/po) | `Entities.kt:109` |
| 工时 auto = 分支起点→各 commit→收口的**相邻段**,单段封顶 120min;归属 = 当时 assignee | spec 0254/0257/0258,`WorkTimeEngine.kt` |
| QA 阶段票仍留开发者名下;Runner 从**列**取票,不靠指派 | `workflow.md §6` |
| 提名的候选排序能力已存在:`rankCandidates(missingCount → totalDelta)` | `domain/matching/Verdict.kt` |

**推论**:今天的派工只有"拉"(谁看到谁认领),没有"推"(点名邀请),而"推"是用户原定策略。同时,**工时只度量分支跨度**,QA/手测/评审无任何时间记录。

### 1.2 范围

1. **角色(role)**:工作角色词表(developer/frontend/backend/qa/reviewer/po),workspace 级可配;**与权限角色分离**。
2. **参与者(participant)**:一张票可有多人,各带角色 + 来源;owner 仍唯一。
3. **提名(nomination)**:Nominator 提名 → 目标收通知 → **接受/拒绝/超时**;接受才落 owner 或参与者。
4. **提名与既有机制的关系**:隐式认领、WIP 上限、依赖开工闸、通知、活动留痕。
5. **管理面**:成员页角色/负载、提名待办视图、票面提名徽标。
6. **工时三口径**:分支跨度(现状)、人时(手动)、阶段历时(status_history)——分开呈现,不合成一个数。

### 1.3 非目标

- 不做 AI/Agent 自动派工;机器(CI/Runner)时间不计人时(D38)。
- 不改匹配引擎的"单人 × 需求"判定核心;`Requirement.scope` 属另票(D17)。
- 不做跨项目提名、不做提名竞价/抢单、不做提名排行榜。
- 不做"多人共担 owner"(D20 已定否)。

## 2. 术语

| 术语 | 定义 |
|---|---|
| **owner** | 唯一持票人;UI 仍可叫"负责人";**API 字段名不改**(D18) |
| **participant** | 参与者(多人),带 role 与 source(manual/workflow/derived) |
| **role** | 工作角色词表项;驱动提名目标筛选与需求 scope |
| **nomination** | 一次提名邀请,含 nominee/nominator/role/status/expiresAt |
| **nominee / nominator** | 被提名者 / 提名者(人) |
| **人时(human time)** | 真人投入时长,需显式计时/补录 |
| **阶段历时(phase duration)** | 票在某状态停留的墙钟时长,由 status_history 推导 |
| **分支跨度(branch span)** | 现有 auto 工时口径:分支起点到收口的 commit 间隔之和 |

## 3. 用户故事

| # | 故事 | 验收 |
|---|---|---|
| U1 | 作为开发,我看中一张票但不确定谁做,系统按技能列出候选,我点一个发**提名** | 候选按缺门数/差距排序;提名后票面显示"提名中" |
| U2 | 作为被提名者,我在通知里看到"YPJ-X 邀请你担任 developer",点**接受** → 票归我 | 接受后 assignee=我,留痕,其余 pending 提名作废 |
| U3 | 同上但我**拒绝** → 提名者收到通知,票回到未持有 | 拒绝不自动连发,票状态不变 |
| U4 | 我提名了 A 但 B 直接从看板**认领**了 | pending 提名自动作废,通知提名者"B 已认领";不阻塞认领 |
| U5 | 作为项目 admin,我给成员配角色(backend/frontend/qa) | 角色是工作角色,不影响权限 |
| U6 | 作为 PO,我要看"这 6 张 QA 票谁在验、验了多久" | 参与者列 + QA 阶段历时(墙钟)可查 |
| U7 | 作为开发,我记 30 分钟手测工时 | 手动计时落账,归我名下(而非当时 assignee) |

## 4. 数据语义

### 4.1 角色词表

- 存储:复用 `attribute_definition`,新增 `kind=role`(现有 kind: skill/label/category/custom)。
- 项目/工作区范围:workspace 级(与现有词表一致),项目可启用子集。
- 角色是**工作角色**,与 `MemberRole`(权限)完全分离;参与者角色不进匹配引擎的能力输入(ADR-0003 不变)。
- 列/筛选/通知文案一律按角色 key 取显示名(不写死中文)。

### 4.2 参与者 `item_participant`

```text
id, object_id, item_object_id, member_object_id,
role_object_id        -- 指向 kind=role 的属性定义
source                -- manual | workflow | derived
added_at, removed_at  -- removed_at 非空 = 历史(软移出,不删行)
created_by_object_id
UNIQUE(item_object_id, member_object_id, role_object_id) WHERE removed_at IS NULL
```

- **不存 owner**:owner 仍在 `item.assignee_object_id`(唯一,单一真相源)。
- 写入时机(workflow):票首次进入 ACTIVE → 当前 assignee 作为 `developer`;进入 QA 列 → 操作者作为 `qa`(若有 actor);PR 合并 → reviewer?(后置)。
- 派生(derived,可选):从 `item_activity` 的 assigned/reassigned/claimed + `time_entry.member` + `comment.author` 回填,`source=derived` 且可被 manual 覆盖。
- 参与者**不影响** WIP/通知路由/甘特泳道。

### 4.3 提名 `nomination`

```text
id, object_id
item_object_id
nominee_member_object_id
nominator_member_object_id
role_object_id              -- 落地角色;role=owner 的哨兵值表示"落到 assignee"
target_field                -- "owner" | "participant"(接受后写哪里)
status                      -- pending | accepted | declined | expired | cancelled
message                     -- 可选附言
created_at, responded_at, expires_at
resolution_note             -- 拒绝理由/作废原因
```

状态机(§5.1)是唯一真相源;通知只是它的视图。

### 4.4 工时三口径

| 口径 | 来源 | 用途 | 现状 |
|---|---|---|---|
| 分支跨度 | `WorkTimeEngine` auto 段(120min 封顶补丁) | 过程观察,不能当劳动时间 | 有(会膨胀) |
| 人时 | 手动计时/补录 | 容量、成本、预估复盘 | 有机制,少用 |
| 阶段历时 | `status_history` 相邻迁移时刻差 | 周期、QA 等待、WIP 分析 | **数据有,未计算/未展示** |

- QA 人时:由验证人手动计时,或由验证票(若采纳 D22③)记录;Runner 机器时间入"机器时间"单列(D38),不进人时。
- 分支跨度加非活跃截断(D34)属独立切片,不与本票绑定。

### 4.5 关系总表(不变量)

| 关系 | 规则 |
|---|---|
| owner × 参与者 | owner 唯一;参与者可有同人(同人既是 owner 又是 developer 时只存一行 role=developer) |
| 提名 × owner | pending 提名**不改** owner;接受的瞬间写 owner 并作废同票其它 pending(见 §5.1) |
| 提名 × 认领 | 认领优先,作废 pending(D40②) |
| 提名 × WIP | 提名不占 WIP;接受也不占(ACCEPT 不迁 ACTIVE);开工才校验(YPJ-474) |
| 提名 × 依赖闸 | 接受不改状态,不触发依赖闸(YPJ-472) |
| 提名 × 权限 | 提名者须 project member;仅 editor 可提名 owner;跨项目不可 |
| 角色 × 权限 | 工作角色不影响任何授权判断 |

## 5. 需求细节与状态真值表

### 5.1 提名状态 × 动作

| 当前状态 | 动作 | 执行者 | 结果 | 留痕 | 通知 |
|---|---|---|---|---|---|
| (无) | `nominate` | 项目成员(editor 才能提 owner) | 建 pending;同 item+nominee+role 的 pending 已存在 → 200 幂等返回原提名 | `nominated` | 通知 nominee |
| pending | `accept` | nominee 本人 | status=accepted;`target=owner` → 写 assignee(覆盖前需校验:旧 owner 不同 → 旧的降为 participant role=developer?**见下**);`target=participant` → upsert 参与者;作废同票其它 pending 提名 | `nomination_accepted`(+`assigned`/`reassigned` 若换 owner) | 通知 nominator;若换 owner 通知旧 owner |
| pending | `decline` | nominee 本人 | status=declined + note | `nomination_declined` | 通知 nominator(不自动连发) |
| pending | `cancel` | nominator | status=cancelled | `nomination_cancelled` | 通知 nominee(可选,默认发) |
| pending | 到期 | 系统(定时) | status=expired | `nomination_expired` | 通知 nominator |
| pending | 票被认领/改派 | 系统 | status=cancelled(reason=claimed|reassigned) | `nomination_cancelled` | 通知 nominator |
| pending | 票被删/转终态 | 系统 | status=cancelled | 同上 | 可选 |
| accepted/declined/expired/cancelled | accept/decline | 任意 | 409 `NOMINATION_NOT_PENDING` | — | — |
| 非 nominee | accept/decline | 任意 | 403 | — | — |

**换 owner 的边界**(必须写死,否则会出现"接受后旧 owner 凭空消失"):

- 若票已有 owner 且 ≠ nominee:Nominator 提 owner 时**必须道明是"改派"**;accept 后 old owner → `participant(role=developer)`(保留贡献记录),新 owner = nominee,并给 old owner 发通知。
- 若票无 owner:直接写。
- 若票已在 ACTIVE 且被他人 WIP 满:accept **仍成功**(不占 WIP),但票面提示"对方 WIP 已满";真正阻塞在开工时。

### 5.2 提名与隐式认领的先后

```text
pending 提名 ≠ 锁
认领(空票移入非始非终态)照常进行
认领成功 → 同票 pending 提名统一 cancelled(reason=claimed) → 通知各 nominator
```

### 5.3 通知的可执行化(D43)

- **不扩 notification 表**(不建 action/expiry 列),避免通知数据承担流程状态。
- 约定:`notification.kind = "nomination"`,`newValue` = `nomination.objectId`(指针)。
- 通知中心对 kind=nomination 渲染"接受 / 拒绝"按钮 → 调 nomination 端点 → 端点返回新状态 → 通知标记已读。
- 通知被删/被读掉、区域内通知丢失 → 流程状态不受影响(可从 nomination 表恢复);票面"提名中"徽标同样来自 nomination 查询,不依赖通知。

### 5.4 提名来源

| 来源 | 触发 | 说明 |
|---|---|---|
| 人工提名 | 票详情"提名"按钮(选人;可选角色) | 首选 |
| 技能提名 | 同上,先调候选排序接口,按缺门/差距列出 | 复用 `rankCandidates`,**只排序不自动落笔**(D37②) |
| 兜底提醒 | 无 owner 且超 N 小时(默认 24h 工作时段) | 只发"待提名"提醒给项目 lead,不自动提名(D44③后置) |

## 6. 详细设计

### 6.1 端点

```http
GET    /api/projects/{key}/nominations?status=pending&mine=nominee|nominator
POST   /api/projects/{key}/items/{itemId}/nominations        # {nomineeMemberId, roleKey, target, message, expiresInHours?}
POST   /api/nominations/{nominationId}/accept                # {note?}
POST   /api/nominations/{nominationId}/decline               # {note?}
POST   /api/nominations/{nominationId}/cancel                # {note?}
GET    /api/projects/{key}/items/{itemId}/participants
PUT    /api/projects/{key}/items/{itemId}/participants       # 批量设置(manual 增删)
GET    /api/projects/{key}/roles                              # 工作角色词表
GET    /api/projects/{key}/members/{memberObjectId}/load      # 负载(进行中票数 + 人时周合计)
```

- 全部 `requireMember`;提名 owner 需 `requireEditor`。
- 端点粒度按 item 归属(`/items/{itemId}/nominations` 造,`/nominations/{id}` 回执),防止跨项目操作。

### 6.2 实体与迁移

新增两张表(迁移号取当前最大 +1,开工时以 `ls` 为准):

```sql
CREATE TABLE item_participant (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  object_id UUID NOT NULL UNIQUE,
  item_object_id UUID NOT NULL REFERENCES item(object_id) ON DELETE CASCADE,
  member_object_id UUID NOT NULL REFERENCES member(object_id) ON DELETE CASCADE,
  role_object_id UUID NOT NULL REFERENCES attribute_definition(object_id),
  source VARCHAR(16) NOT NULL CHECK (source IN ('manual','workflow','derived')),
  added_at TIMESTAMPTZ NOT NULL,
  removed_at TIMESTAMPTZ,
  created_by_object_id UUID,
  CONSTRAINT uq_participant_active UNIQUE (item_object_id, member_object_id, role_object_id)
);
CREATE TABLE nomination ( ... status CHECK (...) , expires_at, responded_at ... );
CREATE UNIQUE INDEX uq_nomination_pending ON nomination(item_object_id, nominee_member_object_id, role_object_id) WHERE status='pending';
```

- 索引:`item_participant(item_object_id)`、`nomination(nominee_member_object_id, status)`、`nomination(item_object_id, status)`。
- 回填:一次性脚本按 §4.2 规则写 `source=derived`;**幂等**(以 unique 约束防重),可重跑。

### 6.3 状态机实现(单点)

- 一个 `NominationStateMachine`(纯函数,domain 或 api 内)输出 `(from, action) → to`;非法迁移抛 `NOMINATION_NOT_PENDING`。
- 所有写路径(accept/decline/cancel/expire/claim-cancel)只经它,**不各自 if**。
- 单测锁全真值表(§5.1 每行一例)+ 并发(双 accept → 一个成功一个 409)。

### 6.4 通知与事务

- 复用 `PostCommitEffects`(事务提交后发通知,失败不回滚主键业务):新增 `NominationCreated / NominationAccepted / NominationDeclined / NominationCancelled`。
- 通知失败只记 warn(与现有 assign 通知一致);**流程状态不依赖通知成功**。
- 过期扫描:轻量定时任务(每 5 分钟)或查询期惰性判定(`expires_at < now` 即视为过期并写库);**优先惰性**(零常驻任务)。

### 6.5 技能提名

- `GET /items/{itemId}/nominees?role=developer` → `rankCandidates` 结果 + 每人 WIP 数(>2 标红)+ 是否已被提名。
- 只用于**候选排序**;不自动落 nominate(需人点)。

### 6.6 前端

| 位置 | 变化 |
|---|---|
| 通知中心 | kind=nomination → 显示"邀请你担任 {role} · YPJ-X"+"接受/拒绝";已读但未回执仍可操作(取自 nomination 查询) |
| 票详情 | 「参与人」区(角色 chip + 来源 + 移出);「提名」按钮(选人/角色/附言);pending 显示"等待 X 回复(剩 12h)" |
| 看板卡片 | owner 为空且 pending 提名 → 徽标「提名中」(不占 WIP) |
| 成员页 | 角色配置(工作角色 ≠ 权限)、当前进行中票数、本周人时 |
| 表格 | 参与者列依赖 spec 0421(暂停中),不在本票范围 |

### 6.7 工时(独立切片 YPJ-661)

- 阶段历时:接口 `GET /items/{id}/phase-durations` 与项目级汇总(按状态聚合),数据来自 `status_history`。
- 人时:沿用现有手动计时;新增"补录"入口(已有 `TimeEntryService` 支持 manual)。
- **不改** auto 口径(120min 补丁保留);D34 的非活跃截断属另一张独立票。

### 6.8 反向操作与一致性

| 场景 | 行为 |
|---|---|
| 提名对象被停用/删除 | pending → cancelled(reason=nominee_disabled);accepted 的历史记录保留并显示"已离职/已删除" |
| 角色定义删除 | 参与者行保留(显示 role key 原文);新提名不可再用该角色;启动校验不因历史数据失败 |
| 提名者被移出项目 | 提名作废(reason=nominator_removed) |
| 票转终态 | pending 提名全部 cancelled |
| 票被删(软删→回收站) | 同终态;恢复后不自动恢复提名(需重提) |
| 重复 accept(双击) | 幂等:第二次返回当前状态(不报错)或 409(择一,**建议幂等返回**) |
| 同人会重复成为参与者 | unique 约束保证单行;换角色 = 移出旧行 + 新增新行 |

## 7. 契约细节

```jsonc
// 提名响应
{ "nominationId":"…", "itemId":"…", "nominee":"老二", "nominator":"老大",
  "role":{"key":"qa","label":"QA"}, "target":"participant", "status":"pending",
  "message":"这批 e2e 需要人看", "expiresAt":"2026-12-26T10:00:00Z", "createdAt":"…" }
```

错误码:`NOMINATION_NOT_PENDING`(409)、`NOMINEE_NOT_MEMBER`(400)、`ROLE_NOT_FOUND`(400)、`NOMINATE_OWNER_FORBIDDEN`(403,非 editor)、`NOMINATION_EXISTS`(200 幂等/409,按 §5.1)。

## 8. 分支真值表(权限与边界)

| 情形 | 行为 |
|---|---|
| 提名自己 | 允许(自提 = 认领的另一种表达);留痕 `nominated` + accepted |
| 提名非项目成员 | 400(先邀请入项目) |
| 提 role=owner 但票已有 owner | 需 `replace=true` 显式声明,否则 409 `OWNER_EXISTS` |
| 提名后票被改派(他人手工 assign) | pending → cancelled(reason=reassigned) |
| 同时两个 nominator 提同一 nominee+role | unique 索引 → 第二个 409(或合并为一条,建议 409 让第二个知情) |
| 过期后 nominee 点接受 | 409 `NOMINATION_EXPIRED`,票面提示重提 |
| 非项目成员看通知 | 通知仍可读(历史),但点击动作 403 |

## 9. 垂直切片(按端到端价值切,不按层切)

> 2026-12-24 调整:初稿 T1–T8 有分层味道(T1 只建表、无用户可见价值);改为按「用户可见闭环」重切,并已建子票。

| 切片 | 子票 | 内容 | 依赖 | 验证绿 |
|---|---|---|---|---|
| S1 参与者与角色 | **YPJ-657**(2d) | `item_participant` 表 + `kind=role` 词表 + 回填 + API + 票详情参与人区 | — | 迁移可重跑;回填幂等;开工后票面出现 developer;owner 唯一且不重复 |
| S2 提名闭环 | **YPJ-658**(2d) | `nomination` 表 + 状态机单点 + 5 端点 + 接受落位(owner/participant)+ 认领作废 + 通知 4 事件 + 前端(通知动作/提名按钮/徽标) | S1、D40/D41/D43 | §5.1 真值表每行有测试;并发双 accept 幂等;断开通知流程仍可用;e2e 3 条主路径 |
| S3 技能提名候选 | **YPJ-659**(6h) | `rankCandidates` 候选排序 + WIP 预警 + 已被提名标记(只排序不落笔) | S2、D37② | 排序与引擎一致;WIP 满有预警 |
| S4 过期与兜底 | **YPJ-660**(4h) | 惰性过期 + 作废全链路(reason 区分)+ 无 owner 超时提醒 + 清理 | S2 | clock 注入单测;e2e 过期后接受 409 并提示重提 |
| S5 工时三口径 | **YPJ-661**(1d) | 阶段历时(status_history)+ 人时补录入口 + 三口径分列呈现;不改 auto 口径 | D33/D35 | 与 history 对账;QA 阶段时长正确;人时不混 auto 段 |

**为什么这样切**:S1 单独合入就有用户价值(票上能看到"谁参与、什么角色");S2 是流程主干闭环;S3/S4 是它的增强;S5 与提名链路无依赖,可并行或先做。原 T1(只建表)不单独交付——纯 schema 片属"按层切",违反"每片可独立验证绿"。

## 10. 验收标准

1. §5.1 真值表**每行**有测试(单测或集成),无遗漏。
2. 不变量四条:owner 唯一 / 提名不改 owner / 认领作废提名且不阻塞 / 提名与接受均不占 WIP。
3. 留痕:每次状态变化在 `item_activity` 可见,文案中文、kind 英文。
4. 通知解耦:断开通知(模拟异常)后流程仍可用。
5. 回填幂等:连跑两次数据不变。
6. e2e:提名→接受、提名→拒绝、提名→认领作废、过期→重提 四条主路径。

## 11. 手工测试用例

1. 前提:项目有 3 名成员、角色分别为 backend/frontend/qa。动作:开发在票上点提名→选 QA 人→发。期望:对方通知出现"接受/拒绝";票面显示提名中;owner 仍为空。
2. 动作:被提名者点接受。期望:票面 owner=该人;留痕"提名接受";提名者收到通知;其它 pending 提名消失。
3. 动作:另一张票提名 A,再由 B 从看板认领。期望:提名自动作废;提名者收到"B 已认领";票归 B。
4. 动作:提名后等过期(或用短 TTL 配置)。期望:状态=已过期;接受返回错误并提示重提。
5. 动作:给已有 owner 的票提名别人(不勾"改派")。期望:被拒并提示需显式改派;勾选后接受 → 旧 owner 变参与者。
6. 动作:成员页把某人角色从 qa 改为 frontend,再对 QA 票提名。期望:候选列表不含该人。

## 12. 开放决策(本票需答)

引用登记簿编号;标 ★ 为**开工前必须答**:

| # | 问题 | 建议 |
|---|---|---|
| D13 ★ | 参与者权威来源:派生 / 手填 / 事件物化+可补正 | C |
| D14 ★ | 角色集合(先 developer+qa+reporter?) | 先三选,其余后加 |
| D20 ★ | 一票多 owner | 否 |
| D40 ★ | 提名 vs 认领:pending 不阻塞、认领作废提名 | 是 |
| D41 ★ | 接受语义:role=owner→assignee;其它→参与者 | 是 |
| D42 ★ | 过期 TTL 与兜底(建议 48h 工作时段 + 回未持有 + 通知) | 是 |
| D43 ★ | 通知可执行化:独立 nomination 表 + 指针 | 是 |
| D44 | 提名来源优先级(人工 / 技能 / 兜底) | 人工+技能先做 |
| D45 | 拒绝后是否自动提名下一人 | 否 |
| D46 | 提名时校验对方 WIP(预警 vs 禁止) | 预警 |
| D47 | 管理面范围(成员页/设置/提名看板) | 分片 |
| D48 | 票面"提名中"标记位置 | 徽标 |
| D33–D39 | 工时口径三件事 | 见登记簿 §E |

## 13. As-built

(实现后回填)