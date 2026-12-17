# spec 0254 — YPJ-271(259b)工时段落账引擎:事件 → time-entries 映射、幂等去重、手工修正不覆盖

> 状态:**已过目(2026-12-07,开放决策全按推荐值拍板)——待对应票开工后编码**。
> 票:YPJ-271(父 YPJ-259;上承 270/spec 0253 事件出口,下启 272/spec 0255 展示与修正 UI)。
> 本切片只做「把已采集事件自动写进工时账」,不做界面改造。
> ⚠️ 本 spec §工作窗裁剪(v2-3/trimToWorkday)已被 0258(YPJ-399)取代:休息语义改为全包休息窗才减;其余口径沿 0257/0258 指针。

## 一之零、口径修订 v2(2026-12-07 用户口述;取代下方 §一 范围与 §四 决策 #1–#5,#6/#9/#10 保留)

> 状态:**待过目**。v1(commit 分段式)保留在下方作记录,冲突处以本节为准。
> 2026-12-07:v2-1…v2-7 **全部按推荐值拍板**(含冻结列 `item_git_ref.work_started_at`)。v2 段已过目,可开工。
> 新鲜度(2026-12-07 用户定):**不破前端轮询**——定时重算 + 刷新页面看到更新即可;窗口内最大陈旧 = 一个定时周期(默认 5 分钟)。v1 #9 保持推荐值(定时 5min + FINAL 即时),**不加 webhook 即时落账**。

### 工时来源三分

| 源 | 定义 | 起点 | 终点 | 区间? |
|---|---|---|---|---|
| **S1 分支区间(主)** | 分支存在即视为在干活,**与有无 commit 无关** | 冻结的 `item_git_ref.work_started_at`(首见时算一次,已见上) | 首次进 FINAL ∪ 首次 `pr_merged` 取**早**;未收口 → now 或 idle 兜底(待拍板 v2-7) | 是 |
| **S2 手工计时** | 工时 tab 开表 | `time_entry.started_at` | 用户停 / 0129 Done 停表;未停 → now | 是 |
| **S3 手工补时** | 工时 tab 补录 | 无 | 无 | 否(只进总数) |

S1 起点**只在首次发现分支时算一次并冻结落库**,后续 commit 不重算:**重算幂等之必需** —— 事件表可能 backfill 出更早的 commit(读时兜底),若每次重算重取 min,起点会向后漂、已落工时跟着变。

- 新增 `item_git_ref.work_started_at timestamptz null`(新迁移):引擎首次见到分支时写入 = `min(ref.created_at, first_commit − lead)`;已有值则永不改写;UI 建分支时可直接落值(等于 `created_at`)。
- 后续 commit 对**起点**零作用;对**终点**仅作活性信号(见下 idle 兜底)。

```
start = frozen(item_git_ref.work_started_at)
      = min(ref.created_at, first_commit.occurred_at - lead)   // lead 默认 2h,yaml 可配;0 = 关
```

- UI 建分支 → `created_at` 在 commit 之前,取它(不会被 lead 拖到建分支之前,除非首 commit 落在 2h 内,偏差 ≤ lead,可接受);
- 同步落的分支 → `created_at` 必晚于 push,公式自动回退到 `首 commit − 2h`,覆盖“分支是在推了代码之后才被系统看见”的盲区;
- 建了分支但从未推送且非 UI 建 → 无 ref、无起点 = 完全盲区(接受);
- lead 不跨物 item 边界去重合:跨 item 重合罕见,不扣减(用户明示只需大致示意)。

### 并集口径(用户明确:1 与 2 重合只算并集)

```
total(item) = Σ S3.minutes + |∪(S1 区间 ∪ S2 区间 ∪ 起止补录区间)|
```

- 重合区只计一次;S1 已被 S2 覆盖的片段不重复计。
- 归属:手工区间各归其主;S1 扣除手工覆盖后的残留片段归 item 负责人(`assignee`);两者皆无 → 跳过并 warn(沿用 #6)。
- 精度定位:用户明示「工时不需要精确,大致示意即可」→ S1 不设每日上限,按分支存活粗算,允许高于实际工时。

### 切段与上限(v1 降级为可选;**切段主策略已被 spec 0257/YPJ-398 取代:逐 commit 分段+每段 2h 封顶,见 0257**)

- 主口径**不切段**:S1 一整段(裁剪后)落账。
- 裁剪:按项目 `workdayStart/End` + `workMode`(`work` 跳周末),复用 `WorkdayCalculator`("裁不裁"见待拍板 3)。
- **commit 分段降为可选策略(默认关)**:yaml `yangzhou.worktime.commit-segment-cap: 2h`,仅用于「有 commit 但分支锚缺失」的孤儿 commit 兜底;无任何锚的孤立 commit 仍按 v1 兜底 15 分钟(#2)。

### 落库与幂等(替换 v1 的对账式 source_key)

区间边界随 now 生长,故 `source_key` **不能**用起止做身份:

- 未冻结 `source='auto'` 行:**按 item 全删重建**(单事务),幂等由此保证;
- 已冻结行(手工编辑过的 auto 行)→ 视同手工区间参与并集,永不改写;
- 272 的删除抑制墓碑 → 重算时把这些区间从 S1 挖掉;
- `time_entry.source`(manual/auto)迁移 + DTO 暴露 `source` 不变(§〇 数据面)。

### 真值表

| 场景 | 结果 |
|---|---|
| 分支建 3 天、只在第 1 天有 commit、未 Done | 3 天区间(裁剪后)到 now |
| UI 建分支后 5 小时才有首 commit | 起点 = 建分支时刻(不提前) |
| GitHub 侧建分支、推了首 commit,系统首次同步才看到 | 起点 = 首 commit − 2h |
| 同上,但 lead 配为 0 | 起点 = 首 commit |
| 分支推完首 commit 后 3 天没新 commit、也未 Done | v2-7 关 → 涨到今天;v2-7 开 → 停在末 commit+2h |
| 首 commit 后系统又 backfill 到更早的 commit | 起点不变(冻结),不漂 |
| 同上,期间手动计时 2h 且落在区间内 | 总数不变(并集),2h 归本人,S1 残留归负责人 |
| 同上,手动计时发生在分支区间外(如分支建前) | 两段相加 |
| 手动计时 + 补时 30m | 并集 + 30m |
| 起止补录(建议落账)落在 S1 内 | 并集只计一次 |
| item 进 FINAL | S1 与该 item 的 S2 同时收口(0129 停表) |
| 分支建了、从没推过、也没人开表 | 无区间(系统不知道) |
| 只见过一个孤儿 commit、无分支锚 | 15 分钟兜底(#2);配置开 commit 分段则按 2h 上限 |

### v2 待拍板(编码前)

| # | 决策 | 推荐值 | 备选 |
|---|---|---|---|
| v2-1 | 收口锚取哪个 | **FINAL 与 pr_merged 取早** | 只 FINAL / 只首次 FINAL |
| v2-2 | 未收口分支区间持续到 now | **是**(否则「停表前每次取值要更新」不成立) | 停在前一日 24:00 |
| v2-3 | 是否裁 workday/周末 | **裁**(复用 `WorkdayCalculator`;不裁会把睡眠时段计入) | 不裁(纯原始区间,最粗) |
| v2-4 | 多人手工重合 | **各计各的**(罕见,不拆) | 只算一次 |
| v2-5 | commit 2h 分段默认 | **关**(仅孤儿 commit 兜底) | 默认开 |
| v2-6 | 首 commit 前 lead(拉早) | **2 小时**,yaml 可配,0=关 | 1h / 4h / 不拉早 |
| v2-7 | 未收口终点的 idle 兜底 | **✅ 已拍板(2026-12-07):max(已冻结起点, 末 commit/建分支) + 2h,取 min(now, 它)**,且 Done/pr_merged 到达时锚点优先 | 纯 now(无限涨) |
| v2-8 | 新鲜度 | **✅ 已拍板(2026-12-07):定时重算 + 刷新页面即见;不做前端轮询、不加 webhook 即时落账** | webhook 即时落账(0254 v1 #9 备选) |

### v2 对下游的影响

- 0253(270)事件表**不改**:S1 起点读 `item_git_ref`,不需要 `branch_created` 事件;commit 事件仅作可选分段与孤儿兜底。
- 0255(272)展示/修正:自动行仍以普通行呈现;冻结/墓碑语义沿用 §〇。
- 验收(票面)按 v2 改写一条:“分支建好(可不推 commit)→ 进详情页/等一轮定时 → `time-entries` 出现一段 `source=auto`,起止 = 分支建 → now;转 Done 后区间停在 Done”。

## 〇、影响面清单(development.md 硬门)

| 面 | 回答 |
|---|---|
| 入口 | 定时重算(默认 5 分钟,yaml 可关/调频);item 首次进 FINAL 即时重算。**无新 REST 端点**,`GET /items/{id}/time-entries` 的 DTO 增 `source` 字段(契约加列,同步 api.http) |
| 数据面 | `time_entry` 加 `source`(manual/auto) + `source_key`(自动段唯一身份,部分唯一索引);新表 `work_time_dismissal`(自动段删除后的抑制墓碑,272 写、本片读);读 `work_activity_event`(0253) / `item_status_history` / `item` / `member` / `project`。存量 `time_entry` 全部回填 `source='manual'`,零改写 |
| 视图 | 甘特「实际工时」/项目工时报表/Excel 工时明细的数值将**包含自动条目**(既有统计口径不变,非 UI 改版);详情工时 tab 在 272 落地前,自动条目呈现为普通行 |
| 可观测面 | SLF4J warn(归属失败/单 item 重算失败);无通知、无指标 |
| 反向操作 | 编辑/确认自动条目 → `source='manual'`,引擎永久不再覆盖该行;删除自动条目 → 写抑制墓碑,引擎不再重建(端点属 272);删 item → time_entry 与墓碑均级联;事件被删(无端点,仅测试)→ 引擎回收孤儿自动行 |

## 一、需求

### 背景(票面 + 实锤)

V8 工时全靠手动(计时器/补录);V16-3 工时建议只出草稿、手工点「落账」(spec 0125 §语义拍板当时确定不自动落账,2026-11-22 的 YPJ-259 已翻案为自动)。0253 落地后,commit / PR 活动已是 append-only 事件;状态迁移的出口是 `item_status_history`。本片把它们映射为 `time_entry`。

### 范围

1. 事件 → 工时段规则(活动点、切段、收口锚、工作日历裁剪、归属);
2. 幂等落库(key 唯一 + 对账式增删改);
3. 手工数据保护(`source='manual'` 零触碰;自动行被编辑即冻结);
4. 触发:定时重算 + FINAL 即时重算;
5. `time_entry.source/source_key` 迁移 + DTO 暴露 `source`。

### 非目标

- 展示/修正/争议 UI(272);
- commit 主动轮询、事件表结构改动(0253 已定);
- 回溯 270 上线前的历史 commit(事件不存在 → 不补账;既有手动条目不动);
- 多成员同段拆分(见 §二.6 已知限);
- 通知、指标、事件重放;
- 工作日历/节假日表(复用项目 workdayStart/End + workMode,周六日的判定沿用 `WorkdayCalculator` 口径)。

### 验收(票面 → 可验证化)

- [ ] **分支建好(可不推 commit)→ 一轮定时后 `time-entries` 出现一段 `source=auto`,起止 = 冻结起点 → min(now, 末 commit+2h)**;
- [ ] 起点冻结:事件 backfill 出更早 commit / 重启重算 → 起点不漂;
- [ ] 并集:同时手动计时且落在分支区间内 → 总数不变(只算一次);分支区间外的手动/补时 → 相加;
- [ ] 收口:进 Done 或 PR merge(取早)→ 分支区间收口;0129 停表同时停手工计时;
- [ ] 幂等:重复定时重算 → 条数/区间/总数不变(未冻结 auto 行全删重建);手工行不受影响;
- [ ] 归属:手工区间各归其主;分支残留片段归 item 负责人;两者皆无 → 跳过并 warn;
- [ ] 口径可解释:并集、裁剪(workday/周末)、lead 2h、idle 2h 均有纯函数与单测;
- [ ] 既有计时/补录/建议/报表/甘特行为不回归。

## 二、详细设计

### 0. 现状实锤

- `time_entry`(V17/V36):startedAt/endedAt/minutes/note + 审计四元组;`minutes` 空 = 读时按起止折算(`TimeEntryService.minutesOf`);CHECK `minutes>0`、`ended_at>started_at`;
- 工时建议口径(已存在,用户已接受为草稿):per ref,≥2 dated commit → 首→末 commit 一段;单 commit + FINAL 锚 → commit→Done(spec 0125);
- 状态迁移流:`item_status_history`(from/to status、source、actor、created_at),`findByItemObjectIdOrderByCreatedAtAsc` 已有;
- 日历:`workdayBounds(project)`(internal,`ItemService.kt:1395`)+ `WorkdayCalculator`(workday 窗 + `skipWeekends = workMode=="work"`),`hoursBetween` 纯函数;
- 归属材料:`member.github_username` + `MemberRepository.findByWorkspaceObjectIdAndGithubUsername`(GithubSyncService 既有用法);`item.assigneeObjectId`;
- 事件表(0253):`work_activity_event(kind,source,occurred_at,actor_login,dedupe_key,payload)`;commit payload 含 `sha/ref`,PR payload 含 `number/state/headRef`;
- 无调度先例除 `GithubSyncScheduler`(@Scheduled + yaml 开关),照抄。

### 1. 规则(可拍板项集中 §四)

**R1 活动点(每 item 每 ref 一条流)**
- `commit` 事件的 `occurred_at` + payload `sha` + `actor_login`;
- `pr_opened` 事件的 `occurred_at`,ref 取 payload `headRef`,`actor_login` = PR 作者。
- `pr_merged` / `pr_closed` 不作活动点,只作收口锚(见 R4)。

**R2 切段(会话)**
- 同一 ref 的活动点按时间升序;相邻间隔 **> 120 分钟**、或距段首 **> 8 小时** → 开新段;
- 不按午夜切段(跨日由 R5 逐日裁剪产生多条);
- 段身份 = 段首活动点(commit sha / `pr<号>open`)。

**R3 段界**
- 多活动点段:段止 = 末活动点(V16-3 既有口径);
- 单活动点段(见 R4)。

**R4 单活动段的收口锚**
- 收口锚 = 该 item 的 FINAL 迁移时刻 ∪ 同 ref 的 `pr_merged` 时刻;
- 取 `start < 锚 < 同 ref 下一活动点` 且 `锚 ≤ start+8h` 中最早者作段止;无 → `start+15min`;
- 理由:单 commit 本身不携带时长;FINAL/合并是唯一可解释的收口信号,沿用 0125「单提交→Done」语义并加 8h 上限防「一提交三天的段」。
- 段最短 1 分钟;不足 1 分钟的裁剪片段不出条目。

**R5 工作日历裁剪**
- 段区间按本地日(`ZoneId.systemDefault()`,容器 TZ Asia/Shanghai,ClockConfig 先例)切分;
- 每日片段与项目 workday 窗求交(`workdayBounds` + `WorkdayCalculator` 同款;`workMode=work` 跳周末);
- 交集 ≥1 分钟才落账 → **一段可能落多行(一天一行)**,每行区间即裁剪后区间,`minutes` 留空(读时折算);
- 例:项目 09:00–18:00,commit 17:30 与 19:00(间隔 90 分)→ 一段,落账 17:30–18:00(30 分)。

**R6 归属**
- 段内第一个可解析的 `actor_login` → 成员(`github_username` 映射);
- 无 → `item.assigneeObjectId`;
- 仍无 → 跳过该段 + warn(不落 0 人或虚构成员)。
- 已知限:同段内多成员的 commit 不拆分,归首个可解析者。

**R7 幂等键(确定性)**
- `source_key = "auto:" + sha256hex(repo|ref|段身份|本地日期) 前 32 位 + ":" + 本地日期`,如 `auto:9f2c…ab:2026-12-07`;
- 同输入必得同键(重放/重算/重启均幂等);repo/ref 长度不受限(哈希);
- `time_entry.source_key` 部分唯一索引(`where source_key is not null`)。

**R8 对账式落库(逐 item,单事务)**
- 期望集 = R1–R6 计算的 (key → {member, start, end});
- `work_time_dismissal` 里已有的 key → 跳过(人工删过);
- 已有同 key 行:`source=auto` → 区间/成员变化才 update;`source=manual` → 跳过(冻结);
- 无行 → insert(`source='auto'`);
- 回收:该 item 的 `source='auto'` 行中 key ∉ 期望集 → 删除(引擎自己的行,无需墓碑);
- `source='manual'` 的行**永不 update/delete**。

**R9 手工修正契约(跨切片)**
- 「修正/确认」由 272 的 PATCH 端点实现:编辑或确认后 `source='manual'`(保留 `source_key` 作冻结锚);
- 「删除」由 272 的 DELETE 端点实现:硬删行 + 若 `source_key` 非空则写 `work_time_dismissal`;引擎见墓碑即跳过。
- 本片以 repository 直置/直删覆盖上述契约的集成测试(272 只接端点与 UI)。

**R10 冲突可见规则(供 272 消费)**
- 引擎**不因**手动条目重叠而跳过或改写自动段(否则先手动后自动 vs 先自动后手动行为不一致,且丢失证据);
- 自动段与同成员手动段区间重叠 → 由 272 标「争议」;合计可能重复,由人修正/确认/删除。

### 2. 数据面(迁移 `V86__time_entry_auto_source.sql`;已核 85 被 0253 占用)

```sql
-- YPJ-271(spec 0254,259b):自动落账来源与抑制墓碑
alter table time_entry add column source varchar(16) not null default 'manual';
alter table time_entry add column source_key varchar(100);
alter table time_entry add constraint ck_time_entry_source check (source in ('manual', 'auto'));
create unique index uk_time_entry_source_key on time_entry (source_key) where source_key is not null;

create table work_time_dismissal (
    id           bigint generated always as identity primary key,
    object_id    uuid        not null,
    item_object_id uuid      not null,
    source_key   varchar(100) not null,
    dismissed_at timestamptz not null,
    created_at   timestamptz not null default now(),
    constraint uk_work_time_dismissal_object_id unique (object_id),
    constraint uk_work_time_dismissal_source_key unique (source_key),
    constraint fk_work_time_dismissal_item foreign key (item_object_id) references item (object_id) on delete cascade
);
```

- 实体 `TimeEntry` 加 `source: String = "manual"`、`sourceKey: String? = null`;新实体 `WorkTimeDismissal`(append-only,无 updatedAt/审计人列——系统动作);
- `WorkTimeDismissalRepository`:`findByItemObjectId`、`findBySourceKey`;
- `AbstractApiTest.cleanDatabase` 第二段加 `work_time_dismissal`(在 `time_entry` 前);
- `entities.puml` 同步(time_entry 两列 + 新表 + note),`hide empty members`;
- 存量行 `source` 默认 `manual`,无需回填 SQL。

### 3. 代码落点

**`business/time/WorkTimeService.kt`**(新)

- 纯函数(companion,单测):
  - `splitBursts(moments, gap=120m, maxSpan=8h): List<Burst>`;
  - `singleMomentEnd(start, anchors, nextMoment, maxSpan=8h, fallback=15m): Instant`;
  - `clipToWorkdays(start, end, zone, workdayStart, workdayEnd, skipWeekends): List<Pair<Instant, Instant>>`;
  - `sourceKey(repo, ref, momentId, localDate): String`;
- `reconcileItem(itemObjectId)`:R8 全流程;读 events(`WorkActivityEventRepository.findByItemObjectIdOrderByOccurredAt`)、status history、item、project、member、existing entries、dismissals;单事务;单段异常 warn 不中断其余段。
- `reconcileAll()`:取 distinct item ids(@Query `select distinct item_object_id from work_activity_event`),逐个 `reconcileItem`,单 item 失败 warn 继续。

**`business/time/WorkTimeScheduler.kt`**(新,照抄 GithubSyncScheduler 形态)

```kotlin
@Scheduled(fixedDelayString = "\${yangzhou.worktime.reconcile-interval-ms:300000}",
           initialDelayString = "\${yangzhou.worktime.reconcile-interval-ms:300000}")
fun poll() = service.reconcileAll()
```

`@ConditionalOnProperty(prefix="yangzhou.worktime", name=["reconcile-enabled"], havingValue="true", matchIfMissing=true)`。

**`business/item/ItemFinalizeService.kt`**:在既有「停表」之后追加 `runCatching { workTime.reconcileItem(itemObjectId) }.onFailure { warn }`(FINAL 即时重算;best-effort,不阻塞状态迁移)。

**`business/time/TimeEntryService.kt`**:`TimeEntryDto` 加 `source: String`;`toDto` 透传;`minutesOf` 不变。

**仓库扩展**(`Repositories.kt`,派生优先):
- `WorkActivityEventRepository.findByItemObjectIdOrderByOccurredAt` + `@Query` distinct item ids;
- `WorkTimeDismissalRepository.findByItemObjectId`;
- `TimeEntryRepository` 既有查询够用(按 item 取全部)。

### 4. 否决的备选

- **只落「建议草稿」等人工点落账**:违背 259 票面「无需人工操作」;
- **每 commit 一条固定 15 分钟条目**:伪造工时、不可解释,与甘特覆盖口径冲突;
- **单段不裁剪工作日历 / 不设 8h 上限**:会产生跨夜与超长条目,合计失真;
- **引擎跳过与手动段重叠的自动段**:先后顺序不同行为不一致,且丢失证据;改由 272 标争议;
- **复用 `item_commit_snapshot` 作事件源**:快照可变、无 sha 级幂等行(0253 §二.5 同判);
- **同 item 多 ref 合并成一段**:V16-3 既有 per-ref 口径,合并会掩盖分支并行;
- **按成员拆段**:同段多成员是少数场景,拆段规则无法从事件判定,留已知限;
- **`deleted_at` 软删 time_entry**:需改全部工时查询(filter 扩散);改用墓碑表,爆炸半径最小。

### 5. 测试设计

**单元(src/test)**
- `splitBursts`:间隔恰 120 分(不切)/ 121 分(切)、跨 8h 切、跨午夜不切、单活动点;
- `singleMomentEnd`:有锚(取最早)、锚晚于下一活动点(不延伸)、锚 >8h(回落 15 分)、无锚(15 分);
- `clipToWorkdays`:24h 窗(逐日恒等)、09–18 窗(裁剪)、work 模式跳周末、交集为零跳过、跨日多片;
- `sourceKey`:确定性(同输入同键)、不同日期/ref/sha 不同键;
- `WorkTimeService`:归属解析优先级(mock 仓库)、单段异常不中断其余段。

**集成(src/integrationTest,extends AbstractApiTest)**
- 事件种子(repository 直写)→ `reconcileItem` → 条目存在、`source=auto`、区间/成员/分钟正确;
- 幂等:连续两次 reconcile → 行数与区间不变;
- 新增 commit(third event)→ 末段延伸(同 key,起止更新);
- 间隔 >120 分 → 两条;
- FINAL 锚:单 commit + Done → 区间到 Done;无锚 → +15 分;
- 工作日历:项目 09–18,commit 17:30/19:00 → 一条 30 分;
- 归属:login 映射成员;无映射 → assignee;都无 → 无条目 + 无 500;
- 冻结:自动行被置 `source=manual` 后 reconcile 零改写;删除(直删 + 墓碑)后 reconcile 不重建;
- 回收:删一条事件 → 其自动行被回收;
- `GET /items/{id}/time-entries` 返回 `source`;既有 summary/report/甘特合计含自动条目;
- FINAL 钩子触发(page 无 UI 变化,断言条目出现)。

**api.http**:`time-entries` GET 响应示例加 `source`;无新端点(272 再加 PATCH/DELETE)。

### 6. 交付面

- 前端不动;
- 手工用例档:开工即立 `docs/testing/manual-cases/<日期>-YPJ-271.md`(本 spec §三 为内容蓝本);
- 台账:自动落账口径写入本 spec;271 不改 `events-*` 架构文档(0253 已记事件流)。

## 三、手工测试用例(用户 build/debug;dev 8081 + 查库/直调)

> 272 未落地时,通过 `GET /api/items/{itemId}/time-entries` 或查库验证;查库客户端连 `localhost:5432/yangzhou_dev`。

1. **即时落账**:项目挂 GitHub + PAT + webhook;在含 `KEY-N` 分支推 3 个 commit(间隔 ≤2h)→ 等 ≤5 分钟(或把 item 标 Done 即时触发)→ time-entries 出现 `source=auto`,起止 = 首/末 commit;
2. **切段**:再推 1 个 commit 间隔 >2h → 新增第二条自动条目;
3. **收口锚**:单 commit 分支 → item 标 Done → 自动条目为 commit→Done(≤8h);超过 8h → commit+15 分;
4. **工作日历**:项目设置工作日 09:00–18:00、work 模式;在 17:30 与 19:00 各推一 commit(同分支)→ 条目 17:30–18:00(30 分),不跨夜;
5. **幂等**:重启 api / 等两轮定时 → 条目数、起止不变;
6. **冻结**:把一条 `source=auto` 的行手工改 `source='manual'` 并改 minutes → 等一轮 → 该行不被引擎改动;
7. **抑制**:删除一条自动行 + 插入 `work_time_dismissal`(模拟 272 删除)→ 等一轮 → 不重建;
8. **归属**:GitHub 登录未映射成员、item 无负责人 → 不落条目,日志有 warn;补映射/指派后下一轮补账;
9. **级联**:删除测试 item → 其 time_entry 与墓碑消失;
10. **回归**:计时/补录/建议落账行为不变;工时报表/甘特合计把自动条目计入(数值变大属预期)。

探针:

```sql
select source, source_key, started_at, ended_at, minutes, note
from time_entry
where item_id = (select id from item where number = 271)
order by started_at;

select count(*) from work_time_dismissal
where item_object_id = (select object_id from item where number = 271);
```

## 四、开放决策(编码前请拍板;不同意请指出项号)

| # | 决策 | 推荐值 | 备选 |
|---|---|---|---|
| 1 | 会话切分间隔(相邻活动) | **120 分钟** | 90 / 180 |
| 2 | 单活动段兜底时长(无收口锚) | **15 分钟** | 30 分钟 |
| 3 | 单活动段向收口锚延伸上限 | **8 小时**(超过回落 15 分) | 不延伸 / 4h |
| 4 | 单段最大跨度(多活动点) | **8 小时**(超过切新段) | 不设 / 4h |
| 5 | 工作日历裁剪 | **按项目 workday 窗 + work 模式跳周末** | 不裁剪 |
| 6 | 归属优先级 | **活动 actor → item 负责人 → 跳过** | 负责人优先 |
| 7 | 跨 ref | **不并段**(per ref) | 并段 |
| 8 | 与手动重叠 | **不跳过,由 272 标争议** | 引擎跳过重叠段 |
| 9 | 新鲜度 | **定时 5 分钟 + FINAL 即时** | 事件记录后即时(需改 0253 记录器) |
| 10 | 自动条目 minutes | **留空(读时按裁剪后起止折算)** | 落库显式分钟 |

## 五、As-built(2026-12-07,分支 feat/YPJ-271-worktime-engine)

### 落点(与 §〇 影响面逐条对照)

| 计划 | 实际 | 偏差 |
|---|---|---|
| 入口 = 定时 + FINAL | `WorkTimeScheduler`(yangzhou.worktime.reconcile-enabled / reconcile-interval-ms,缺省 5min)+ `ItemFinalizeService.onFinalized` 尾追 `reconcileItem`(best-effort) | 一致;**无 webhook 即时**(v2-8 用户定) |
| `time_entry` 加 source/source_key | **只有 `source`**(V86,manual/auto,回填 manual);**未落 `work_time_dismissal` 墓碑、未落 `source_key`** | **有意偏差**:v2 改「未冻结 auto 行全删重建」为幂等机制,`source_key` 无消费方;墓碑归 272(删除抑制时再造) |
| DTO 增 `source` | `TimeEntryDto.source`(manual/auto),`api.http` 注释同步 | 契约加列 |
| 归属 | 分支残留归 `item.assigneeObjectId`;无 assignee → 该 item 不落 auto 行(**当前实现是"清空+跳过"而非 v1 的"actor 兜底"**——v2 区间无 actor 概念,commit actor 未参与) | 简化,待 272 若要按人拆再引入 |
| 裁剪 | `trimToWorkday` 按 **UTC** 判星期与工作窗(复用 `workdayBounds`+`WorkdayCalculator`) | **待用户拍板**:+08 时区下周末判定偏移半天 |

### 模块图

- `business/time/WorkIntervalMath.kt` —— 纯函数(merge/subtract/leadStart/idleEnd/trimToWorkday/unionMinutes),27 单测
- `business/time/WorkTimeEngine.kt` —— reconcileItem(冻结起点→区间→并集扣减→裁剪→全删重建 auto 行),10 单测
- `business/time/WorkTimeScheduler.kt` —— @Scheduled 入口
- V86 迁移;`Repositories.kt` 加 `deleteAutoByItemObjectId`(人写 @Modifying)与 `findItemObjectIdsWithBranch`

### 验证

- `gradle build` 绿;全量 `integrationTest` 绿(用户本机,2026-12-07);`api.http` 手测过(含 time-entries 响应 source 列)
- 单测:WorkIntervalMathTest 27 + WorkTimeEngineUnitTest 10;`jacocoTestCoverageVerification` branch 门禁绿
- e2e 全量 1 红单独重跑绿(projects.spec.ts,环境性);CI merge 后由 webhook 推票状态

### 已知限

- 起点/终点锚:`pr_merged` 取**最早一次**;重开再 Done 的新 FINAL 不会刷新锚(item 二次生命周期另票)
- 孤儿 commit(无 branch ref)当前**不落账**(v1 的 15 分钟兜底未实现;S1 口径下盲区等同"分支不存在",接受)
- 跨成员手工区间重叠各计各(v2-4)