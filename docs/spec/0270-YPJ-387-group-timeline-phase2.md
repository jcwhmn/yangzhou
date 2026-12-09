# spec 0270 — YPJ-387 组时间线二期:成员进出原因/操作人 + 组级事件 + 前端分页

> 来源:YPJ-161 手测发现组时间线只是两张旧表拼装视图,不是事件流。事件台账(单一真相源):`docs/architecture/events-group-timeline.md`。
> **2026-12-09 用户拍板范围收窄**:原 A 投影路(item 状态/升顶层/指派/起止/GitHub/工时并入组时间线)取消;删组留痕取消(deleteGroup 硬删、UI/CLI 无入口)。升顶层记录完整性另立 YPJ-417。

## 影响面清单

| 面 | 内容 |
|---|---|
| 入口 | 读:web 组详情时间线(`GroupHistoryLog`)、`api.http` timeline。写:`updateGroup`(改名/起止/搬父)、组动作 `start/complete/rollover`、成员归属 `replaceMembership`(拉入/移出/处置/退板/软删/恢复)、看板拉入自动挂载、item 创建直挂、reopen 自动回组、组状态迁移 `recordTransition`。CLI/Webhook 无新增入口。 |
| 数据面 | 新表 `group_activity`;`group_status_history` + `actor_member_id`;`item_group_member_history` + `actor_member_id`、reason CHECK 白名单扩值。存量行不补(算不出即不造,V72/V31 先例)。组删除级联清两张史表(现状,不在本票修)。 |
| 视图 | 组详情时间线新增组级事件行(改名/起止/搬父/收尾聚合)与操作人;首屏 50 行 + 加载更多。看板/甘特/详情/搜索无变化。 |
| 可观测面 | 本票即可观测面本体;合并前同步 `events-group-timeline.md` §三/§四/§五。 |
| 反向操作 | 软删→leave(deleted);恢复→join(restore);退板→leave(manual);reopen 回组→join(reopen);看板拉入→join(board);跨组处置→leave(disposition)+join(disposition)。撤销/重开不产生重复组级事件行(只有真实差异才落行)。 |

## ① 需求

### 现状

- 组时间线 = `group_status_history` + `item_group_member_history` 的拼装,DESC。
- 两表都**没有操作人**;"谁开始/收尾/退回/拉入/移出"一律不可见。
- 进出的 `reason` 只有 `manual/disposition/deleted/restore`;新建直挂、reopen 回组、看板拉入三类 `recordAdd` **不带原因**,`from` 又为 null,事后分不清"新建时就在这组"还是"后来被拉入"。
- `updateGroup`(改名/起止/搬父)与收尾聚合**零留痕**。

### 需求

1. 成员进出行的**原因**补齐且封闭白名单:join ∈ `created|manual|disposition|restore|reopen|board`;leave ∈ `manual|disposition|deleted`。
2. 成员进出、组状态迁移、组级事件三类行都带**操作人**;系统/GitHub 触发留空,前端显示「系统」。
3. 组级事件落新表 `group_activity`:改名 / 起止 / 搬父 各一行(old→new);收尾聚合一行(移出 N 条 → 去向)。
4. 时间线前端分页:首屏 50 行 + 「加载更多」,后端仍全量返回(2026-12-06 拍板)。

### 范围 / 非目标

- **不做**:item 活动投影(状态/升顶层/指派/起止/GitHub/工时);组删除留痕;组"改类型"事件(**现状无改组类型入口**,只有组类型定义编辑);后端分页;指标。
- 不做存量回填;旧行 `actor` 为空按「系统」渲染。
- 不改时间线排序语义(DESC 后进先见)。

## ② 详细设计(代码级)

### 迁移 V90(`backend/persistence/src/main/resources/db/migration/V90__group_timeline_phase2.sql`)

```sql
-- 操作人列(系统/GitHub 触发留空)
alter table group_status_history add column actor_member_id uuid;
alter table group_status_history add constraint fk_group_status_history_actor
    foreign key (actor_member_id) references member (object_id);
alter table item_group_member_history add column actor_member_id uuid;
alter table item_group_member_history add constraint fk_igmh_actor
    foreign key (actor_member_id) references member (object_id);

-- 原因白名单扩值(两类列分别封闭;null 合法=存量/不标注)
alter table item_group_member_history drop constraint ck_item_group_member_history_reason;
alter table item_group_member_history add constraint ck_item_group_member_history_reason
    check (added_reason in ('created','manual','disposition','restore','reopen','board')
       and removed_reason in ('manual','disposition','deleted'));

-- 组级事件
create table group_activity (
    id              bigint generated always as identity primary key,
    object_id       uuid        not null,
    group_object_id uuid        not null,
    kind            varchar(20) not null,
    from_value      text,
    to_value        text,
    actor_member_id uuid,
    created_at      timestamptz not null default now(),
    constraint uk_group_activity_object_id unique (object_id),
    constraint fk_group_activity_group foreign key (group_object_id) references item_group (object_id) on delete cascade,
    constraint fk_group_activity_actor foreign key (actor_member_id) references member (object_id),
    constraint ck_group_activity_kind check (kind in ('renamed','dates_changed','parent_changed','closure'))
);
create index idx_group_activity_group on group_activity (group_object_id, created_at);
```

### 后端

1. `Entities.kt`:新增 `GroupActivity`(id/objectId/groupObjectId/kind/fromValue/toValue/actorMemberObjectId/createdAt);`GroupStatusHistory`、`ItemGroupMemberHistory` 增 `actorMemberObjectId: UUID? = null`。
2. `Repositories.kt`:新增 `GroupActivityRepository : CrudRepository<GroupActivity, Long>` + `findByGroupObjectIdOrderByCreatedAtAsc(kind 派生查询无需)`;`recordAdd/recordRemove` 增 `actorMemberObjectId: UUID? = null` 参数。
3. `ItemGroupService`(注入 `MemberRepository`、`MemberService`):
   - `recordTransition(...)` 增 `actorMemberObjectId` 参数,6 处调用传当前操作人(created/action/cascade 均为触发请求的人)。
   - `updateGroup`:save 后比对 `name/startDate/endDate/parentObjectId`,有差异各写一行 `group_activity`(from/to 文本:名称、日期区间、父组名,父为 null 记「顶层」);actor=当前人。
   - `act` 迁至 FINAL:处置落库后写 `closure` 行,`fromValue`=处置移出条数,`toValue`=去向组名(去重逗号拼接)/「Backlog」。
   - `rollover` 收尾旧组:每个被收尾组写一行 `closure`(fromValue=携带条数,toValue=目标组名/「Backlog」)。
   - `replaceMembership`:已有 reason;补 actor 传参。
   - `boardMembershipInternal`:recordAdd 补 reason=`board` + actor。
   - `getGroupTimeline`:追加 `group_activity` 行(kind=`group`,action=kind,from/to);三源 actorMemberObjectId 一次查名(空→null);仍按 createdAt DESC 稳定排序。
4. `ItemService`:创建直挂(父组/显式 sprint)recordAdd reason=`created`;reopen 自动回组 reason=`reopen`;软删/恢复沿用 `deleted`/`restore`,补 actor。
5. `GroupTimelineDto` 增 `actor: String?`(显示名;解析失败/null = 系统)。

### 前端(`GroupHistoryLog.tsx`)

- 行类型增 `kind: "status"|"member"|"group"`、`actor`。
- 行前缀:`{时间} · {actor ?? "系统"} ·`;status/member 原样;group 行按 `action` 映射:
  - `renamed`:`组改名 · {from} → {to}`
  - `dates_changed`:`起止变更 · {from} → {to}`
  - `parent_changed`:`父组变更 · {from ?? 顶层} → {to}`
  - `closure`:`收尾 · 移出 {from} 条 → {to}`
- reason 中文映射增:`created`=新建直挂、`reopen`=重开回组、`board`=看板拉入。
- 分页:`visible` state 首屏 50;`加载更多` 按钮每次 +50;`groupId`/`ver` 变化重置为 50。

### 测试

- 后端集成(`ItemGroupApiTest` 内新增):
  - 改名/起止/搬父各产生一行 group 行,from→to 正确、actor=我;
  - start/complete 行 actor=我;无操作人场景(直接造史? 用 jdbc 插入旧行)actor 为 null 且端点 200;
  - 新建直挂/reopen/看板拉入三类 join 行 reason 分别为 created/reopen/board;
  - 收尾聚合 closure 行计数与去向正确;
  - DESC 排序与既有断言不回归。
- 前端(`GroupHistoryLog.test.tsx`):50 行首屏截断、加载更多、切组重置、group 行文案、actor 回退「系统」。
- `AbstractApiTest.cleanDatabase()` 删除清单加 `group_activity`(位于 `group_status_history` 之后、`item_group` 之前)。

### 否决的备选

- **只加 actor 不加 reason**:新建直挂/reopen/拉入三类仍然分不清,user 明确要求"进出原因"。
- **组级事件写进 item_activity 双写**:组事件无对应 item,且会污染 item 活动页(events 台账 G3 推荐不双写)。
- **closure 存 JSONB 明细**:前端只需一行文案,text 快照够用;结构化明细等有查询需求再做。
- **后端分页**:2026-12-06 已拍板前端分页,后端分页另立决策。

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-09-YPJ-387.md`(交付时给勾选清单)。

## As-built(2026-12-09)

与 §② 一致,无架构偏离。实现落点:

- 迁移 `V90__group_timeline_phase2.sql`(三表改动一次成型;列名按 Spring Data JDBC 属性推导用 `actor_member_object_id` —— 初版误写 `actor_member_id`,集成测试首跑即 500 实锤后纠正)。
- `ItemGroupService`:注入 `GroupActivityRepository`/`MemberRepository`/`MemberService`;`recordTransition` 增 actor 参数(6 处调用走默认当前人);`updateGroup` 真实差异落 renamed/dates_changed/parent_changed;`action` 终态 + dispositions 落 closure;`rollover` 收尾落 closure;`replaceMembership`/看板拉入/新建直挂/reopen 补 actor 与 reason。
- `ItemService`:创建直挂 reason=created、reopen reason=reopen(其它路径沿用既有 reason,actor 经 `replaceMembership` 自动带)。
- `getGroupTimeline`:三源合并 + 一次批量查操作人名;`GroupTimelineDto.actor` 为显示名。
- `GroupHistoryLog.tsx`:actor 前缀/组级事件文案/reason 标签 + 首屏 50/加载更多/ver 重置。
- 连带:迁移入 `cleanDatabase` 清单;`api.http` 时间线注释;`entities.puml` 补 actor 字段与 `GroupActivity`;事件台账 §二/§三/§四/§五 同步收窄口径。

### 验证实锤(agent 本地)

| 层 | 结果 |
|---|---|
| 后端单测 + 覆盖率门禁 | `gradle build` **绿**(首跑 BRANCH 0.84 < 0.85 红 → 补 updateGroup/时间线单测后绿) |
| 后端集成 | `gradle integrationTest` 全量 **绿**(9m58s);首跑红两类:列名错 500、直挂 join 旧断言 reason 空(按新语义改断言) |
| 前端 | `npm test` **895 例全绿**;`npx tsc --noEmit` 0 错;`format:check` 绿;`ratio` 13.90 PASS |
| 手工/环境验收 | **用户实跑 e2e + api.http 全通过(2026-12-10)**;用例清单 `docs/testing/manual-cases/2026-12-09-YPJ-387.md`(1–11 已勾,12–15 由 e2e 覆盖) |

### 未覆盖 / 已知边界

- **reopen reason=reopen** 无集成用例(需构造「终态→非终态且无 live sprint」链),由手工用例覆盖;代码为单行传参。
- 「新建直挂」与「手工拉入」均 from=null,靠 reason 区分(本票目的);跨组迁入靠 `from` 组名。
- 存量行 actor 恒空,不回填。
- 组删除仍无痕(硬删级联),§非目标。